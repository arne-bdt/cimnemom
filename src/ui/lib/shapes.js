import { PREFIXES, localName } from '@cimnemom/cim'
import { readTerms } from './patch.js'
import { levelOf, severityText } from './severities.js'

/** Sets of SHACL shapes and the reports of a validation. */

const PREFIX = 'cgmes:shapes:'
const SH = 'http://www.w3.org/ns/shacl#'
const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'

// [impl->dsn~ui-shapes~2]
/** The graph for a file. The name of the graph is the name of the file without the words that all of these files have. */
export function shapesGraph(file) {
  const name = file.replace(/\.[a-z]+$/i, '').replace(/[-_.]SHACL$/i, '').replace(/[^A-Za-z0-9._-]+/g, '-').replace(/^-+|-+$/g, '')
  return name ? PREFIX + name : null
}
export const shapesName = (graph) => graph.slice(PREFIX.length)
export const shapesType = (file) => /\.(rdf|xml|owl)$/i.test(file) ? 'application/rdf+xml' : 'text/turtle'
export const shapesPath = (base, branch, graph) => `${base}/data?${new URLSearchParams({ branch, graph })}`

export const SHAPES = `${PREFIXES}PREFIX sh: <${SH}>
PREFIX owl: <http://www.w3.org/2002/07/owl#>
PREFIX dcterms: <http://purl.org/dc/terms/>
SELECT ?graph (MIN(?t) AS ?title) (MIN(?v) AS ?version) (COUNT(DISTINCT ?shape) AS ?count) WHERE {
  GRAPH ?graph {
    { ?shape a sh:NodeShape } UNION { ?shape a sh:PropertyShape }
    OPTIONAL { ?file a owl:Ontology . OPTIONAL { ?file dcterms:title ?t } OPTIONAL { ?file owl:versionInfo ?v } }
  }
  FILTER(STRSTARTS(STR(?graph), "${PREFIX}"))
}
GROUP BY ?graph
ORDER BY ?graph`
export const readShapes = (rows) => rows.filter((row) => row.graph).map((row) => ({ graph: row.graph.value, name: shapesName(row.graph.value), title: row.title?.value ?? '', version: row.version?.value ?? '', count: Number(row.count.value) }))

// [impl->dsn~ui-validation~3]
/** The results of a report in the format N-Triples. */
export function readReport(text) {
  const nodes = new Map()
  for (const line of text.split('\n')) {
    if (!line.trim() || line.startsWith('#')) continue
    const [subject, property, value] = readTerms(line)
    if (!nodes.has(subject.value)) nodes.set(subject.value, new Map())
    const own = nodes.get(subject.value)
    own.set(property.value, [...own.get(property.value) ?? [], value])
  }
  /** A path can be a list or an inverse path. The user sees the properties in it. */
  const pathOf = (term, depth = 0) => !term || depth > 9 ? [] : term.type === 'uri' ? term.value.startsWith('http://www.w3.org/1999/02/22-rdf-syntax-ns#nil') ? [] : [term.value]
    : [...nodes.get(term.value) ?? []].flatMap(([property, values]) => values.flatMap((value) => pathOf(value, depth + 1).map((item) => property === `${SH}inversePath` ? `^${item}` : item)))
  return [...nodes.values()].filter((node) => node.get(TYPE)?.some((type) => type.value === `${SH}ValidationResult`)).map((node) => {
    const one = (name) => node.get(SH + name)?.[0]
    const published = localName(one('resultSeverity')?.value ?? 'Violation').toUpperCase()
    return { graph: node.get('https://arne-bdt.github.io/cimnemom/vocabulary#shapes')?.[0].value ?? '', object: one('focusNode'), path: pathOf(one('resultPath')), value: one('value'), published, severity: published, message: (node.get(`${SH}resultMessage`) ?? []).map(({ value }) => value).sort().join(' '),
      shape: one('sourceShape')?.type === 'uri' ? one('sourceShape').value : '' }
  })
}

/** The results with the severities of the rule set. The member "rules" of a report contains them for each rule. Without it, the published ones apply. */
export function withOwnSeverities(results, rules = []) {
  const own = new Map(rules.map((rule) => [JSON.stringify([rule.shapes, rule.shape, rule.published]), rule.severity]))
  return own.size ? results.map((result) => ({ ...result, severity: own.get(JSON.stringify([shapesName(result.graph), result.shape || null, result.published])) ?? result.severity })) : results
}

const keyOf = (result) => JSON.stringify([result.graph, result.object?.value, result.path, result.value?.type === 'bnode' ? '' : result.value?.value, result.shape, result.message])
/** Mark the results that the old data does not have. */
export function markNew(results, old) {
  const known = new Set(old.map(keyOf))
  return results.map((result) => ({ ...result, isNew: !known.has(keyOf(result)) }))
}

/** One group for each shape: first the violations, and then the groups with the most results. */
export function groupResults(results) {
  const groups = new Map()
  for (const result of results) {
    const key = JSON.stringify([result.graph, result.shape, result.published, result.message])
    if (!groups.has(key)) groups.set(key, { key, graph: result.graph, shape: result.shape, severity: result.severity, published: result.published, message: result.message, results: [], newCount: 0 })
    const group = groups.get(key)
    group.results.push(result)
    if (result.isNew) group.newCount++
  }
  return [...groups.values()].sort((a, b) => levelOf(a.severity) - levelOf(b.severity) || b.results.length - a.results.length || (a.key < b.key ? -1 : 1))
}

/** A table for other programs. A text that a spreadsheet can execute as a formula gets an apostrophe. */
export function reportTable(results, names, unitOf = () => '') {
  const cell = (value = '') => `"${(/^[=+@\t\r]|^-(?![\d.])/.test(value) ? `'${value}` : value).replaceAll('"', '""')}"`
  const rows = results.map((result) => [severityText(result.severity), severityText(result.published), names.get(result.object?.value)?.name, localName(names.get(result.object?.value)?.type ?? ''), result.object?.value, result.path.map(localName).join(' / '),
    result.value?.value, unitOf(result.path.at(-1)), result.message, result.shape, shapesName(result.graph)])
  return `\ufeff${[['Severity', 'Published severity', 'Name', 'Type', 'Identifier', 'Property', 'Value', 'Unit', 'Message', 'Shape', 'Set of shapes'], ...rows].map((row) => row.map(cell).join(',')).join('\r\n')}\r\n`
}

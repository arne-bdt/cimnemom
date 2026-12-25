import { PREFIXES, localName } from './schema.js'
import { readTerms } from './patch.js'

/** Sets of SHACL shapes and the reports of a validation. */

const PREFIX = 'cgmes:shapes:'
const SH = 'http://www.w3.org/ns/shacl#'
const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'

// [impl->dsn~ui-shapes~1]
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

/** The settings of the user for one dataset: the sets that the validation does not use, and the shapes that are off. */
export function readSettings(dataset, storage = localStorage) {
  try {
    const { without = [], off = [] } = JSON.parse(storage.getItem(`cimnemom.shapes.${dataset}`)) ?? {}
    return { without: without.filter((graph) => typeof graph === 'string'), off: off.filter((item) => item?.graph && item.shape) }
  } catch {
    return { without: [], off: [] }
  }
}
export const writeSettings = (dataset, settings, storage = localStorage) => storage.setItem(`cimnemom.shapes.${dataset}`, JSON.stringify(settings))

// [impl->dsn~ui-validation~1]
export function validationPath(base, context, graph, off = []) {
  const parameters = new URLSearchParams(context)
  parameters.set('shapes', graph)
  for (const item of off) if (item.graph === graph) parameters.append('disable', item.shape)
  return `${base}/shacl?${parameters}`
}

const LEVELS = ['Violation', 'Warning', 'Info']

/** The results of a report in the format N-Triples. */
export function readReport(text, graph) {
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
    const severity = localName(one('resultSeverity')?.value ?? 'Violation')
    return { graph, object: one('focusNode'), path: pathOf(one('resultPath')), value: one('value'), severity, message: (node.get(`${SH}resultMessage`) ?? []).map(({ value }) => value).sort().join(' '),
      shape: one('sourceShape')?.type === 'uri' ? one('sourceShape').value : '' }
  })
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
    const key = JSON.stringify([result.graph, result.shape, result.severity, result.message])
    if (!groups.has(key)) groups.set(key, { key, graph: result.graph, shape: result.shape, severity: result.severity, message: result.message, results: [], newCount: 0 })
    const group = groups.get(key)
    group.results.push(result)
    if (result.isNew) group.newCount++
  }
  const level = ({ severity }) => LEVELS.includes(severity) ? LEVELS.indexOf(severity) : LEVELS.length
  return [...groups.values()].sort((a, b) => level(a) - level(b) || b.results.length - a.results.length || (a.key < b.key ? -1 : 1))
}

/** A table for other programs. A text that a spreadsheet can execute as a formula gets an apostrophe. */
export function reportTable(results, names) {
  const cell = (value = '') => `"${(/^[=+@\t\r]|^-(?![\d.])/.test(value) ? `'${value}` : value).replaceAll('"', '""')}"`
  const rows = results.map((result) => [result.severity, names.get(result.object?.value)?.name, localName(names.get(result.object?.value)?.type ?? ''), result.object?.value, result.path.map(localName).join(' / '),
    result.value?.value, result.message, result.shape, shapesName(result.graph)])
  return `\ufeff${[['Severity', 'Name', 'Type', 'Identifier', 'Property', 'Value', 'Message', 'Shape', 'Set of shapes'], ...rows].map((row) => row.map(cell).join(',')).join('\r\n')}\r\n`
}

/** Do the tasks with a limit for the number of tasks at the same time. Each result is a value or an error. */
export async function inParallel(tasks, report = () => {}, limit = 3) {
  const results = new Array(tasks.length)
  let next = 0
  let ready = 0
  await Promise.all(Array.from({ length: Math.min(limit, tasks.length) }, async () => {
    while (next < tasks.length) {
      const index = next++
      try {
        results[index] = { value: await tasks[index]() }
      } catch (error) {
        if (error.name === 'AbortError') throw error
        results[index] = { error }
      }
      report(++ready)
    }
  }))
  return results
}

import { PREFIXES, localName } from '@cimnemom/cim'
import { query } from './api.js'
import { versionParameters } from './model.js'
import { PUBLISHED } from './severities.js'
import { shapesName } from './shapes.js'

/** All rules in the sets of shapes. There can be more than 10,000. */

// [impl->dsn~ui-rule-list~1]
const SH = 'http://www.w3.org/ns/shacl#'
const START = `${PREFIXES}PREFIX sh: <${SH}>\n`
const IN_SHAPES = 'FILTER(STRSTARTS(STR(?graph), "cgmes:shapes:"))'
const SHAPE = '{ ?shape a sh:NodeShape } UNION { ?shape a sh:PropertyShape } UNION { ?owner sh:property ?shape }'
const NO_CONDITION = 'sh:path, sh:name, sh:description, sh:message, sh:severity, sh:order, sh:group, sh:deactivated, sh:targetClass, sh:targetNode, sh:property'
/**
 * A rule with more than one text has more than one row. The query names only the severities that are not the usual one.
 * GROUP BY with MIN gives one row, but it needs 8 seconds for the rules of ENTSO-E. This query needs less than one.
 */
export const RULES = `${START}SELECT ?graph ?shape ?name ?message ?severity WHERE {
  GRAPH ?graph {
    { SELECT DISTINCT ?shape WHERE { ${SHAPE} FILTER(isIRI(?shape)) } }
    OPTIONAL { ?shape sh:name ?name }
    OPTIONAL { ?shape sh:message ?message }
    OPTIONAL { ?shape sh:severity ?severity FILTER(?severity != sh:Violation) }
  }
  ${IN_SHAPES}
}`
/** The node shapes with a condition of their own. All others only contain rules. */
export const CONDITIONS = `${START}SELECT DISTINCT ?shape WHERE {
  GRAPH ?graph { ?shape a sh:NodeShape ; ?property ?value FILTER(isIRI(?shape) && STRSTARTS(STR(?property), "${SH}") && ?property NOT IN (${NO_CONDITION})) }
  ${IN_SHAPES}
}`
export const GROUPS = `${START}SELECT DISTINCT ?shape ?rule WHERE {
  GRAPH ?graph { ?shape sh:property ?rule }
  ${IN_SHAPES} FILTER(isIRI(?shape) && isIRI(?rule))
}`
/** A list such as sh:path is also a blank node. It is a rule only if it has a condition. */
export const NAMELESS = `${START}SELECT ?graph (COUNT(DISTINCT ?shape) AS ?count) WHERE {
  GRAPH ?graph {
    ${SHAPE}
    ?shape ?property ?value
  }
  ${IN_SHAPES} FILTER(isBlank(?shape) && STRSTARTS(STR(?property), "${SH}")
    && ?property NOT IN (${NO_CONDITION}))
}
GROUP BY ?graph
ORDER BY ?graph`

const order = new Intl.Collator('en', { numeric: true })
/**
 * All rules with an IRI. One rule can be in more than one set, and its severity applies in all of them.
 * @param isGroup the shape has no condition of its own. It only contains other rules, thus only "off" has an effect on it.
 */
export function readRuleList(rows, groups, conditions = []) {
  const own = new Set(conditions.map(({ shape }) => shape.value))
  const parts = new Map()
  for (const { shape, rule } of groups) parts.get(shape.value)?.push(rule.value) ?? parts.set(shape.value, [rule.value])
  const list = new Map()
  for (const row of rows) {
    if (!row.shape) continue
    const [iri, set] = [row.shape.value, shapesName(row.graph.value)]
    const known = list.get(iri)
    if (known) { if (!known.sets.includes(set)) known.sets.push(set); continue }
    const [name, message] = [row.name?.value.trim(), row.message?.value.trim()]
    const rules = parts.get(iri) ?? []
    list.set(iri, { iri, sets: [set], name: name || message || localName(iri), message: name && message !== name ? message ?? '' : '', parts: rules,
      isGroup: rules.length > 0 && !own.has(iri), published: localName(row.severity?.value ?? 'Violation').toUpperCase() })
  }
  return [...list.values()].map((rule) => ({ ...rule, text: `${rule.name} ${rule.message} ${rule.iri}`.toLowerCase() })).sort((a, b) => order.compare(a.name, b.name) || (a.iri < b.iri ? -1 : 1))
}
export async function loadRules(base, at, signal) {
  const [rows, groups, conditions, nameless] = await Promise.all([RULES, GROUPS, CONDITIONS, NAMELESS].map((text) => query(base, new URLSearchParams(versionParameters(at)), text, signal)))
  return { list: readRuleList(rows, groups, conditions), nameless: nameless.filter((row) => row.graph).map((row) => ({ name: shapesName(row.graph.value), count: Number(row.count.value) })) }
}

export const NO_RULE_FILTER = { text: '', set: '', published: '', own: '' }
/** The groups have no severity, thus they are a value of the same filter. */
export const GROUP = 'GROUP'
/** @param own the entries of the rule set, by their shape */
export function filterRules(rules, filter, own) {
  const words = filter.text.toLowerCase().split(/\s+/).filter(Boolean)
  return rules.filter((rule) => (!filter.set || rule.sets.includes(filter.set)) && (!filter.published || (rule.isGroup ? GROUP : rule.published) === filter.published)
    && (!filter.own || (filter.own === 'ANY' ? own.has(rule.iri) : own.get(rule.iri)?.severity === filter.own)) && words.every((word) => rule.text.includes(word)))
}
/** The sets that a rule set can use. With "profiles", the data selects them, thus all sets are possible. */
export const isUsed = (rule, set) => rule.profiles || rule.shapes.includes(set)
/** The sets for the filter. A rule can also be in a set that this rule set does not use. */
export const setsOf = (rule, rules) => [...new Set(rules.flatMap((item) => item.sets))].filter((set) => isUsed(rule, set)).sort()

/** The own severities without an effect: the rule does not exist now, or this rule set does not use its set. */
export function withoutEffect(ruleSet, rules) {
  const known = new Map(rules.map((rule) => [rule.iri, rule]))
  return { unknown: ruleSet.severities.filter((entry) => !known.has(entry.shape)),
    unused: ruleSet.severities.filter((entry) => known.has(entry.shape) && !known.get(entry.shape).sets.some((set) => isUsed(ruleSet, set))) }
}
/** The rules that do not operate because a group around them is off, with the name of this group. */
export function offByGroup(rules, own) {
  const found = new Map()
  for (const rule of rules) if (rule.parts.length && own.get(rule.iri)?.severity === 'OFF') for (const part of rule.parts) found.set(part, rule.name)
  return found
}
/** What a new severity does with a selection. A severity other than "off" has no effect on a group. */
export function splitSelection(rules, severity) {
  const isAll = severity === 'OFF' || severity === PUBLISHED
  return { applies: rules.filter((rule) => isAll || !rule.isGroup), groups: isAll ? [] : rules.filter((rule) => rule.isGroup) }
}

import { inGraphs, iri, namespaces } from './queries.js'
import { localName, profileOf } from './schema.js'

/**
 * The contract of a package tells which classes and properties its functions use. It is the file contract.json of the package:
 *
 *   functions  the functions, each with a title
 *     needs    the function operates only if the data contains one or more names of "any", for each entry of the list
 *     uses     names that the function also reads. Without them, a detail is absent.
 *     writes   the function makes data with these names. Thus the schemas must contain them.
 *     profiles the usual profiles of CGMES. They are only a help for the user. The loaded schemas decide.
 *
 * The names have no namespace, because each version of CIM has its own.
 */

/** All names that some functions of a contract use. Without a list, the result is for the complete contract. */
export const namesOf = (contract, functions = Object.keys(contract.functions)) => [...new Set(functions.flatMap((name) => {
  const { needs, uses, writes = [] } = contract.functions[name]
  return [...needs.flatMap((need) => need.any), ...[...uses, ...writes].flatMap((group) => group.names)]
}))]

const list = (classes, names) => namespaces(classes).flatMap((namespace) => names.map((name) => iri(namespace + name))).join(' ')

/** Which of the names are in the loaded schemas, and in which profiles? */
export const knownQuery = (classes, contracts) => `SELECT DISTINCT ?graph ?name WHERE {
  VALUES ?name { ${list(classes, [...new Set(contracts.flatMap((contract) => namesOf(contract)))])} }
  GRAPH ?graph { ?name a ?type }
  FILTER(STRSTARTS(STR(?graph), "cgmes:schema:"))
}`
/** The result is a map from the name to the profiles. */
export function readKnown(rows) {
  const known = new Map()
  for (const row of rows) {
    const name = localName(row.name.value)
    known.set(name, [...new Set([...known.get(name) ?? [], profileOf(row.graph.value)])].sort())
  }
  return known
}

/** Which of the necessary names are in the data? The query stops at the first statement with a name. */
export const foundQuery = (classes, graphs, contracts) => {
  const names = [...new Set(contracts.flatMap((contract) => Object.values(contract.functions).flatMap(({ needs }) => needs.flatMap((need) => need.any))))]
  return `SELECT ?name WHERE {
  VALUES ?name { ${list(classes, names)} }
  FILTER(EXISTS { ${inGraphs(graphs, '?s ?name ?o')} } || EXISTS { ${inGraphs(graphs, '?s a ?name')} })
}`
}
export const readFound = (rows) => new Set(rows.map((row) => localName(row.name.value)))

// [impl->dsn~package-contracts~1]
/**
 * Compare a contract with the schemas and the data.
 * @param known the result of readKnown
 * @param found the result of readFound
 * @returns for each function { title, isAvailable, gaps }. A gap has the type "schema" or "data", the names and the profiles.
 */
export const available = (contract, known, found) => Object.fromEntries(Object.entries(contract.functions).map(([name, { title, needs, writes = [] }]) => {
  const gaps = [
    ...needs.filter(({ any }) => !any.some((item) => found.has(item))).map(({ any, profiles }) => {
      const loaded = any.filter((item) => known.has(item))
      return loaded.length ? { type: 'data', names: loaded, profiles: [...new Set(loaded.flatMap((item) => known.get(item)))].sort() } : { type: 'schema', names: any, profiles }
    }),
    ...writes.map(({ names, profiles }) => ({ type: 'schema', names: names.filter((item) => !known.has(item)), profiles })).filter(({ names }) => names.length),
  ]
  return [name, { title, isAvailable: !gaps.length, gaps }]
}))

const either = (names) => names.length > 1 ? `${names.slice(0, -1).join(', ')} or ${names.at(-1)}` : names[0]
/** Tell the user what is absent. One sentence is for all gaps with the same profiles. */
export function explain({ gaps }) {
  const groups = new Map()
  for (const { type, names, profiles } of gaps) {
    const key = `${type} ${profiles}`
    if (!groups.has(key)) groups.set(key, { type, profiles, texts: [] })
    groups.get(key).texts.push(either(names))
  }
  return [...groups.values()].map(({ type, profiles, texts }) => type === 'data'
    ? `This context contains no data of the profile ${either(profiles)} with ${texts.join(', and with ')}.`
    : `The dataset has no schema with ${texts.join(', and with ')}. It is usually in the profile ${either(profiles)}.`).join(' ')
}

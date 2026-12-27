import { inGraphs, iri } from '@cimnemom/cim'
import { nameFilter } from './objects.js'

/** The names that other systems use for the objects, for example the numbers of a GIS. Each list is one graph. */

const START = 'cgmes:names:'
const IDENTIFIER = iri('http://purl.org/dc/terms/identifier')
export const LIMIT = 1000
const IS_LIST = `FILTER(STRSTARTS(STR(?list), "${START}"))`

/** The system and the short form of the authority from the name of the graph. */
export function readList(graph) {
  const [system, authority = ''] = graph.slice(START.length).split(':')
  return { graph, system, authority }
}
const compare = (a, b) => a.localeCompare(b, 'en', { numeric: true })
const byList = (a, b) => compare(a.system, b.system) || compare(a.authority, b.authority) || compare(a.name ?? '', b.name ?? '')

// [impl->dsn~ui-external-names~2]
export const namesOfObjectQuery = (object) => `SELECT ?list ?name WHERE { GRAPH ?list { ${iri(object)} ${IDENTIFIER} ?name } ${IS_LIST} }`
export const readNamesOfObject = (rows) => rows.map((row) => ({ ...readList(row.list.value), name: row.name.value })).sort(byList)

const isIn = (graphs) => `EXISTS { ${inGraphs(graphs, '?object a ?type')} }`

/** The objects of the context with such a name in a different system. */
export const findQuery = (search, graphs) => `SELECT ?list ?object ?name WHERE {
  GRAPH ?list { ?object ${IDENTIFIER} ?name . FILTER(${nameFilter(search.trim())}) }
  ${IS_LIST}
  FILTER ${isIn(graphs)}
}
LIMIT ${LIMIT}`
/** A map from the object to its names. */
export function readFound(rows) {
  const found = new Map()
  for (const row of rows) found.set(row.object.value, [...found.get(row.object.value) ?? [], { ...readList(row.list.value), name: row.name.value }].sort(byList))
  return found
}

export const LISTS = `SELECT ?list (COUNT(?name) AS ?count) WHERE {
  GRAPH ?list { ?object ${IDENTIFIER} ?name }
  ${IS_LIST}
}
GROUP BY ?list`
/** The number of the names with more than one object. This can be correct, for example for a line with many segments. */
export const SHARED = `SELECT ?list (COUNT(?name) AS ?count) WHERE {
  { SELECT ?list ?name WHERE { GRAPH ?list { ?object ${IDENTIFIER} ?name } ${IS_LIST} } GROUP BY ?list ?name HAVING (COUNT(?object) > 1) }
}
GROUP BY ?list`
/** The number of the names whose object is not in the graphs of the context. */
export const unknownQuery = (graphs) => `SELECT ?list (COUNT(?name) AS ?count) WHERE {
  GRAPH ?list { ?object ${IDENTIFIER} ?name }
  ${IS_LIST}
  FILTER NOT ${isIn(graphs)}
}
GROUP BY ?list`

/** The page shows only the first names of a list. The numbers are for all names. */
export const SHOWN = 100
export const sharedNamesQuery = (list) => `SELECT ?name (COUNT(?object) AS ?count) WHERE {
  GRAPH ${iri(list)} { ?object ${IDENTIFIER} ?name }
}
GROUP BY ?name
HAVING (COUNT(?object) > 1)
ORDER BY ?name
LIMIT ${SHOWN}`
export const unknownNamesQuery = (list, graphs) => `SELECT ?object ?name WHERE {
  GRAPH ${iri(list)} { ?object ${IDENTIFIER} ?name }
  FILTER NOT ${isIn(graphs)}
}
ORDER BY ?name ?object
LIMIT ${SHOWN}`

/** Read the lists with their numbers, and the first names with a problem. */
export async function readLists(ask, graphs) {
  const [lists, shared, unknown] = await Promise.all([ask(LISTS), ask(SHARED), graphs.length ? ask(unknownQuery(graphs)) : []])
  const number = (rows, graph) => Number(rows.find((row) => row.list?.value === graph)?.count.value ?? 0)
  const found = await Promise.all(lists.filter((row) => row.list).map(async ({ list: { value: graph } }) => {
    const numbers = { count: number(lists, graph), sharedCount: number(shared, graph), unknownCount: number(unknown, graph) }
    const [names, objects] = await Promise.all([numbers.sharedCount ? ask(sharedNamesQuery(graph)) : [], numbers.unknownCount ? ask(unknownNamesQuery(graph, graphs)) : []])
    return { ...readList(graph), ...numbers, shared: names.map((row) => ({ name: row.name.value, count: Number(row.count.value) })),
      unknown: objects.map((row) => ({ name: row.name.value, object: row.object.value })) }
  }))
  return found.sort(byList)
}

export const listPath = (base, version, { system, authority }) => `${base}/names/${encodeURIComponent(system)}?${new URLSearchParams({ ...version, mas: authority })}`
export const problemOfSystem = (name) => /^[A-Za-z0-9._-]{1,50}$/.test(name.trim()) ? '' : 'Use letters, numbers, dots, hyphens and underscores for the name of the system.'

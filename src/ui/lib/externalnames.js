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

// [impl->dsn~ui-external-names~1]
export const namesOfObjectQuery = (object) => `SELECT ?list ?name WHERE { GRAPH ?list { ${iri(object)} ${IDENTIFIER} ?name } ${IS_LIST} }`
export const readNamesOfObject = (rows) => rows.map((row) => ({ ...readList(row.list.value), name: row.name.value })).sort(byList)

/** The objects with such a name in a different system. */
export const findQuery = (search) => `SELECT ?list ?object ?name WHERE {
  GRAPH ?list { ?object ${IDENTIFIER} ?name . FILTER(${nameFilter(search.trim())}) }
  ${IS_LIST}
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
/** One name for more than one object. This can be correct, for example for a line with many segments. */
export const SHARED = `SELECT ?list ?name (COUNT(?object) AS ?count) WHERE {
  GRAPH ?list { ?object ${IDENTIFIER} ?name }
  ${IS_LIST}
}
GROUP BY ?list ?name
HAVING (COUNT(?object) > 1)
LIMIT ${LIMIT}`
/** Names whose object is not in the graphs of the context. */
export const unknownQuery = (graphs) => `SELECT ?list ?object ?name WHERE {
  GRAPH ?list { ?object ${IDENTIFIER} ?name }
  ${IS_LIST}
  FILTER NOT EXISTS { ${inGraphs(graphs, '?object a ?type')} }
}
LIMIT ${LIMIT}`

export function readLists(lists, shared, unknown) {
  const of = (rows, graph, read) => rows.filter((row) => row.list?.value === graph).map(read).sort((a, b) => compare(a.name, b.name))
  return lists.filter((row) => row.list).map((row) => ({ ...readList(row.list.value), count: Number(row.count.value),
    shared: of(shared, row.list.value, (item) => ({ name: item.name.value, count: Number(item.count.value) })),
    unknown: of(unknown, row.list.value, (item) => ({ name: item.name.value, object: item.object.value })) })).sort(byList)
}

export const listPath = (base, version, { system, authority }) => `${base}/names/${encodeURIComponent(system)}?${new URLSearchParams({ ...version, mas: authority })}`
export const problemOfSystem = (name) => /^[A-Za-z0-9._-]{1,50}$/.test(name.trim()) ? '' : 'Use letters, numbers, dots, hyphens and underscores for the name of the system.'

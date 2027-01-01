import { localName, rank } from './schema.js'

/** Parts of queries for the data of a context. */

/** An IRI in a query. An incorrect IRI must not change the query. */
export const iri = (value) => `<${value.replace(/[\u0000-\u0020<>"{}|^`\\]/g, (character) => encodeURIComponent(character))}>`
export const text = (value) => `"${value.replace(/[\\"]/g, '\\$&').replace(/\n/g, '\\n').replace(/\r/g, '\\r')}"`

/**
 * Use the pattern in each graph. The names of a context are texts here, because the service rejects the name of a graph that has gaps.
 * The pages show these gaps. The full name of a stored graph is always an IRI, because it is not a part of a context.
 */
export function inGraphs(graphs, pattern) {
  const stored = graphs.filter((graph) => graph.split(':').length > 3)
  const names = graphs.filter((graph) => !stored.includes(graph))
  return [
    ...names.length ? [`{ VALUES ?graphName { ${names.map(text).join(' ')} } BIND(IRI(?graphName) AS ?graph) GRAPH ?graph { ${pattern} } }`] : [],
    ...stored.map((graph) => `{ GRAPH ${iri(graph)} { ${pattern} } BIND(${iri(graph)} AS ?graph) }`),
  ].join(' UNION ')
}

/**
 * The graphs that contain a class with this name, with the start of the names of its properties.
 * Each version of CIM has its own namespace, thus a context can have more than one.
 */
export function sourcesOf(classes, graphs, name) {
  return [...classes.keys()].filter((item) => localName(item) === name).map((item) => ({ namespace: item.slice(0, -name.length), graphs: graphs.filter((graph) => rank(classes, item, graph) === 0) }))
    .filter((source) => source.graphs.length)
}
/** Gives the IRI of a class or a property in a query. */
export const names = (namespace) => (name) => iri(namespace + name)

/** Each CIM version has its own namespace, and extensions have more. */
export const namespaces = (classes) => [...new Set([...classes.keys()].map((item) => item.slice(0, -localName(item).length)))]

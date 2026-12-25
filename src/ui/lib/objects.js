import { PREFIXES, commonProperties, homes, localName, profileOf, rank } from './schema.js'

/** Queries for objects, and functions that change the results into the content of the pages. */

export const ROWS = 50
const SEARCH_LIMIT = 1000
export const LINK_LIMIT = 300
const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'

/** An IRI in a query. An incorrect IRI must not change the query. */
export const iri = (value) => `<${value.replace(/[\u0000-\u0020<>"{}|^`\\]/g, (character) => encodeURIComponent(character))}>`
export const text = (value) => `"${value.replace(/[\\"]/g, '\\$&').replace(/\n/g, '\\n').replace(/\r/g, '\\r')}"`
const list = (iris) => iris.map(iri).join(' ')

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

const compare = (a, b) => a.localeCompare(b, 'en', { numeric: true, sensitivity: 'base' })
const bestName = (names) => [...names].sort(compare)[0] ?? ''

/** A fact that not each object has. Without a known property, the query has no results for it. */
const optional = (classes, name, variable) => `OPTIONAL { VALUES ${variable}Property { ${list(commonProperties(classes, name))} } ?object ${variable}Property ${variable} }`

export const typesQuery = (graphs) => `SELECT ?graph ?type (COUNT(?s) AS ?count) WHERE {
  ${inGraphs(graphs, '?s a ?type')}
}
GROUP BY ?graph ?type`

// [impl->dsn~ui-types~1]
/** The types with the number of their objects. A type that no profile creates here has isCreated = false. */
export function readTypes(rows, classes) {
  const types = new Map()
  for (const row of rows) {
    const type = row.type.value
    if (!types.has(type)) types.set(type, [])
    types.get(type).push({ type, graph: row.graph.value, count: Number(row.count.value) })
  }
  return [...types].map(([type, entries]) => {
    const found = homes(classes, entries)
    return { type, name: localName(type), graphs: found.map(({ graph }) => graph), count: found.reduce((sum, { count }) => sum + count, 0),
      isCreated: rank(classes, type, found[0].graph) < 2 }
  }).sort((a, b) => compare(a.name, b.name) || compare(a.type, b.type))
}

export const commentsQuery = (iris) => `${PREFIXES}
SELECT ?item (MIN(?text) AS ?comment) WHERE {
  VALUES ?item { ${list(iris)} }
  GRAPH ?graph { ?item rdfs:comment ?text }
  FILTER(STRSTARTS(STR(?graph), "cgmes:schema:"))
}
GROUP BY ?item`

/** One page of the objects of a type, sorted by name. One more row than necessary tells if there is a next page. */
export const objectsQuery = ({ type, graphs }, classes, page = 0) => `SELECT ?object (MIN(?n) AS ?name) (MIN(?d) AS ?description) WHERE {
  ${inGraphs(graphs, `?object a ${iri(type)} . ${optional(classes, 'name', '?n')} ${optional(classes, 'description', '?d')}`)}
}
GROUP BY ?object
ORDER BY LCASE(MIN(STR(?n))) ?object
LIMIT ${ROWS + 1} OFFSET ${page * ROWS}`

/** The identifiers of many objects, sorted by name. Use only the graphs that create the objects: an object without a name in one graph has no smallest name. */
export const allObjectsQuery = (type, graphs, classes, limit) => `SELECT ?object WHERE {
  ${inGraphs(graphs, `?object a ${iri(type)} . ${optional(classes, 'name', '?n')}`)}
}
GROUP BY ?object
ORDER BY LCASE(MIN(STR(?n))) ?object
LIMIT ${limit}`

/** "a*" finds names that start with "a". Without a wildcard, the text can be at each position in the name. */
export function nameFilter(search) {
  if (!/[*?]/.test(search)) return `CONTAINS(LCASE(STR(?name)), ${text(search.toLowerCase())})`
  const pattern = search.replace(/[.+^${}()|[\]\\]/g, '\\$&').replaceAll('*', '.*').replaceAll('?', '.')
  return `REGEX(STR(?name), ${text(`^${pattern}$`)}, "i")`
}

/** The IRI if the text is the identifier of an object, or null. */
export function identifier(search) {
  const uuid = /^(?:urn:uuid:|_|#_)?([0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})$/i.exec(search.trim())
  return uuid ? `urn:uuid:${uuid[1].toLowerCase()}` : /^(https?|urn):\S+$/.test(search.trim()) ? search.trim() : null
}

// [impl->dsn~ui-search~1]
export const searchQuery = (search, graphs, classes, type = '') => `SELECT ?graph ?object ?type ?name WHERE {
  ${inGraphs(graphs, `VALUES ?np { ${list(commonProperties(classes, 'name'))} } ?object ?np ?name . FILTER(${nameFilter(search.trim())}) ?object a ?type .`)}
  ${type.length ? `FILTER(?type IN (${[type].flat().map(iri).join(', ')}))` : ''}
}
LIMIT ${SEARCH_LIMIT}`

export function readSearch(rows, classes) {
  const objects = readObjects(rows, classes)
  return { objects: [...objects.values()].sort((a, b) => compare(a.name, b.name) || compare(a.iri, b.iri)), isComplete: rows.length < SEARCH_LIMIT }
}

export const namesQuery = (iris, graphs, classes) => `SELECT ?graph ?object ?type ?name WHERE {
  VALUES ?object { ${list(iris)} }
  ${inGraphs(graphs, `?object a ?type . ${optional(classes, 'name', '?name')}`)}
}`

/** The type and the name of each object, from the profile that creates it. */
export function readObjects(rows, classes) {
  const found = new Map()
  for (const row of rows) {
    const key = row.object.value
    if (!found.has(key)) found.set(key, [])
    found.get(key).push({ graph: row.graph.value, type: row.type.value, name: row.name?.value ?? '' })
  }
  return new Map([...found].map(([key, entries]) => {
    const home = homes(classes, entries)
    return [key, { iri: key, type: home[0].type, graph: home[0].graph, name: bestName(new Set(home.map(({ name }) => name).filter(Boolean))) }]
  }))
}

export const factsQuery = (object, graphs) => `SELECT ?graph ?property ?value WHERE {
  ${inGraphs(graphs, `${iri(object)} ?property ?value`)}
}`

export const propertiesQuery = (properties) => `${PREFIXES}
SELECT ?property ?graph ?comment ?unit ?multiplier ?isEnumeration WHERE {
  VALUES ?property { ${list(properties)} }
  GRAPH ?graph {
    ?property a rdf:Property .
    OPTIONAL { ?property rdfs:comment ?comment }
    OPTIONAL { ?property cims:dataType ?type .
      OPTIONAL { ?u rdfs:domain ?type ; rdfs:label ?ul ; cims:isFixed ?unit FILTER(STR(?ul) = "unit") }
      OPTIONAL { ?m rdfs:domain ?type ; rdfs:label ?ml ; cims:isFixed ?multiplier FILTER(STR(?ml) = "multiplier") } }
    BIND(EXISTS { ?property rdfs:range ?range . ?range cims:stereotype uml:enumeration } AS ?isEnumeration)
  }
  FILTER(STRSTARTS(STR(?graph), "cgmes:schema:"))
}`

/** Some descriptions in the RDFS files contain HTML entities. */
export const readComment = (comment = '') => comment.replace(/&(lt|gt|quot|amp);/g, (_, name) => ({ lt: '<', gt: '>', quot: '"', amp: '&' })[name])

const SYMBOLS = { ohm: 'Ω', deg: '°', degC: '°C', Vs: 'V·s', none: '' }

export function readProperties(rows) {
  const properties = new Map()
  for (const row of rows) {
    const key = row.property.value
    if (properties.has(key)) continue
    const unit = row.unit?.value ?? 'none'
    const multiplier = row.multiplier?.value ?? 'none'
    properties.set(key, { comment: readComment(row.comment?.value), isEnumeration: row.isEnumeration?.value === 'true',
      unit: unit === 'none' ? '' : `${multiplier === 'none' ? '' : multiplier}${SYMBOLS[unit] ?? unit}` })
  }
  return properties
}

export const linkCountsQuery = (object, graphs) => `SELECT ?property (COUNT(DISTINCT ?s) AS ?count) WHERE {
  ${inGraphs(graphs, `?s ?property ${iri(object)}`)}
}
GROUP BY ?property`
export const linksQuery = (object, graphs) => `SELECT DISTINCT ?property ?s WHERE {
  ${inGraphs(graphs, `?s ?property ${iri(object)}`)}
}
LIMIT ${LINK_LIMIT}`

// [impl->dsn~ui-object~1]
/**
 * Put the facts of one object into groups, one for each profile. The first group is the profile that creates the object.
 * A property that occurs in more than one profile is only in the first group that contains it. A different value is a contradiction.
 */
export function readFacts(rows, classes) {
  const facts = rows.map((row) => ({ graph: row.graph.value, property: row.property.value, value: row.value }))
  const types = facts.filter(({ property }) => property === TYPE).map(({ graph, value }) => ({ graph, type: value.value }))
  const home = types.length ? homes(classes, types) : []
  const homeGraphs = new Set(home.map(({ graph }) => graph))
  const isCreated = home.some(({ type, graph }) => rank(classes, type, graph) < 2)
  const graphs = [...new Set(facts.map(({ graph }) => graph))].sort((a, b) => homeGraphs.has(b) - homeGraphs.has(a) || compare(profileOf(a), profileOf(b)))
  const same = (a, b) => a.value === b.value && a.type === b.type
  const shown = new Map()
  const contradictions = []
  const groups = graphs.map((graph) => {
    const own = new Map()
    for (const fact of facts) if (fact.graph === graph && fact.property !== TYPE) own.set(fact.property, [...own.get(fact.property) ?? [], fact.value])
    const properties = []
    for (const [property, values] of [...own].sort(([a], [b]) => compare(localName(a), localName(b)))) {
      const first = shown.get(property)
      if (!first) {
        shown.set(property, { graph, values })
        properties.push({ property, name: localName(property), values })
      } else if (values.some((value) => !first.values.some((other) => same(value, other)))) {
        contradictions.push({ property, name: localName(property), graph, values, firstGraph: first.graph })
      }
    }
    return { graph, profile: profileOf(graph), isHome: isCreated && homeGraphs.has(graph), properties }
  })
  const nameOf = (name) => shown.get(commonProperties(classes, name).find((property) => shown.has(property)))?.values[0].value ?? ''
  return { type: home[0]?.type ?? '', name: nameOf('name'), isCreated, groups: groups.filter(({ properties, isHome }) => properties.length || isHome), contradictions }
}

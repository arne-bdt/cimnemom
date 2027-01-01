import { PREFIXES, commonProperties, homes, inGraphs, iri, localName, profileOf, rank, text, withSubclasses } from '@cimnemom/cim'
import { isEquipmentRoot } from '@cimnemom/hierarchy'
import { marksOf, targetText } from './references.js'
import { unitOf } from './units.js'

/** Queries for objects, and functions that change the results into the content of the pages. */

export const ROWS = 50
export const LINK_LIMIT = 300
const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'

const list = (iris) => iris.map(iri).join(' ')

const compare = (a, b) => a.localeCompare(b, 'en', { numeric: true, sensitivity: 'base' })
const bestName = (names) => [...names].sort(compare)[0] ?? ''

/** A fact that not each object has. Without a known property, the query has no results for it. */
const optional = (classes, name, variable) => `OPTIONAL { VALUES ${variable}Property { ${list(commonProperties(classes, name))} } ?object ${variable}Property ${variable} }`

export const typesQuery = (graphs) => `SELECT ?graph ?type (COUNT(?s) AS ?count) WHERE {
  ${inGraphs(graphs, '?s a ?type')}
}
GROUP BY ?graph ?type`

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

// [impl->dsn~ui-types~4]
/**
 * All concrete classes of the schemas, also without objects.
 * The members "creators" and "describers" are the profiles that create the objects, and the profiles that only add values.
 */
export function allTypes(types, classes) {
  const all = new Map(types.map((item) => [item.type, { ...item, creators: [...new Set(item.graphs.map(profileOf))], describers: [] }]))
  for (const [type, profiles] of classes) {
    const concrete = [...profiles].filter(([, entry]) => entry.concrete)
    const creators = concrete.filter(([, entry]) => !entry.described).map(([profile]) => profile).sort(compare)
    if (!creators.length && !all.has(type)) continue
    all.set(type, { type, name: localName(type), graphs: [], count: 0, isCreated: true, ...all.get(type), ...creators.length && { creators },
      describers: concrete.filter(([, entry]) => entry.described).map(([profile]) => profile).sort(compare) })
  }
  return [...all.values()].sort((a, b) => compare(a.name, b.name) || compare(a.type, b.type))
}

// [impl->dsn~ui-types~4]
/**
 * Each type with its subtypes. The member "total" also counts the objects of the subtypes, and "parts" has the subtypes with objects.
 * A general class that no profile creates is in the list if it has such subtypes. For it, "isGeneral" is true.
 */
export function withSubtypes(types, classes) {
  const byType = new Map(types.map((item) => [item.type, item]))
  const isCounted = (item) => Boolean(item?.count && item.isCreated)
  const names = new Set([...byType.keys(), ...classes.keys()])
  return [...names].flatMap((type) => {
    const known = byType.get(type)
    const parts = withSubclasses(classes, type).slice(1).map((name) => byType.get(name)).filter(isCounted).sort((a, b) => b.count - a.count || compare(a.name, b.name))
    // SSH describes a line as equipment. These objects are already in the number of the lines.
    const own = parts.length && !known?.isCreated ? null : known
    if (!own && !parts.length) return []
    const item = own ?? { type, name: localName(type), graphs: [], count: 0, isCreated: true, isGeneral: true, creators: [...new Set(parts.flatMap(({ creators }) => creators))].sort(compare), describers: [] }
    return [{ ...item, parts, total: parts.reduce((sum, { count }) => sum + count, item.count) }]
  }).sort((a, b) => compare(a.name, b.name) || compare(a.type, b.type))
}
/** The types whose objects a page must read for a type, with the graphs that create them. */
export function membersOf({ type, count, graphs, parts }) {
  const items = [...count || !parts.length ? [{ type, graphs }] : [], ...parts]
  return { types: items.map((item) => item.type), graphs: [...new Set(items.flatMap((item) => item.graphs))] }
}

// [impl->dsn~ui-usual-types~1]
/**
 * The types that most users look for: the substations, and the equipment with the most objects. The links to the containers tell which classes are equipment.
 * A subtype is a part of its more general type. For a different schema, the types with the most objects apply.
 */
export function usualTypes(types, classes, most = 9) {
  const used = types.filter((item) => item.total && !item.isGeneral && item.isCreated).sort((a, b) => b.total - a.total || compare(a.name, b.name))
  const equipment = new Set([...classes.keys()].filter(isEquipmentRoot).flatMap((root) => withSubclasses(classes, root)))
  const found = used.filter(({ type }) => equipment.has(type))
  if (!found.length) return used.slice(0, most)
  const below = new Set(found.flatMap(({ parts }) => parts.map(({ type }) => type)))
  return [...used.filter(({ name }) => name === 'Substation'), ...found.filter(({ type }) => !below.has(type))].slice(0, most)
}

// [impl->dsn~ui-columns~1]
/**
 * One page of the objects of a type. One more row than necessary tells if there is a next page.
 * @param types the type and its subtypes
 * @param sort the property, or "description". An empty text means the name.
 * @param all  all graphs of the context, because a different profile can contain the property
 */
export function objectsQuery({ types, graphs }, classes, page = 0, { sort = '', isDown = false, all = graphs } = {}) {
  const key = !sort ? 'LCASE(MIN(STR(?n)))' : sort === 'description' ? 'LCASE(MIN(STR(?d)))' : 'MIN(?v)'
  return `SELECT ?object (SAMPLE(?kind) AS ?type) (MIN(?n) AS ?name) (MIN(?d) AS ?description) WHERE {
  ${inGraphs(graphs, `VALUES ?kind { ${list(types)} } ?object a ?kind . ${optional(classes, 'name', '?n')} ${optional(classes, 'description', '?d')}`)}
  ${sort && sort !== 'description' ? `OPTIONAL { ${inGraphs(all, `?object ${iri(sort)} ?v`).replaceAll('?graph', '?other')} }` : ''}
}
GROUP BY ?object
ORDER BY ${isDown ? `DESC(${key})` : key} ?object
LIMIT ${ROWS + 1} OFFSET ${page * ROWS}`
}

/** Some properties of the objects on one page. */
export const cellsQuery = (objects, properties, graphs) => `SELECT ?graph ?object ?property ?value WHERE {
  VALUES ?object { ${list(objects)} } VALUES ?property { ${list(properties)} }
  ${inGraphs(graphs, '?object ?property ?value')}
}`
/** The values for each object and property. If more than one profile contains the property, the profile that creates the object applies. */
export function readCells(rows, homes = []) {
  const cells = new Map()
  for (const row of rows.toSorted((a, b) => homes.includes(b.graph.value) - homes.includes(a.graph.value))) {
    const key = `${row.object.value} ${row.property.value}`
    if (!cells.has(key)) cells.set(key, { graph: row.graph.value, values: [] })
    if (cells.get(key).graph === row.graph.value) cells.get(key).values.push(row.value)
  }
  return new Map([...cells].map(([key, { values }]) => [key, values]))
}
// [impl->dsn~ui-profiles~1]
/** The profiles that supply the values of each property. If the objects do not get a value, the schemas decide. */
export function readSources(rows, homes = [], fields = new Map()) {
  const sources = new Map()
  for (const property of new Set(rows.map((row) => row.property.value))) {
    const graphs = [...new Set(rows.filter((row) => row.property.value === property).map((row) => row.graph.value))]
    const home = graphs.filter((graph) => homes.includes(graph))
    sources.set(property, [...new Set((home.length ? home : graphs).map(profileOf))].sort(compare))
  }
  for (const [profile, properties] of fields) for (const property of properties.keys()) {
    if (!sources.has(property) || sources.get(property).isPossible) sources.set(property, Object.assign([...sources.get(property) ?? [], profile], { isPossible: true }))
  }
  return sources
}

/** The objects to which objects without a name refer. */
export const targetsQuery = (iris, graphs, classes) => `SELECT ?object ?property (MIN(?n) AS ?name) (MIN(?p) AS ?reference) WHERE {
  VALUES ?object { ${list(iris)} }
  {
  ${inGraphs(graphs, '?object ?property ?target . FILTER(ISIRI(?target))')}
  ${inGraphs(graphs, `VALUES ?np { ${list(commonProperties(classes, 'name'))} } ?target ?np ?n`).replaceAll('?graph', '?other')}
  }${marksOf(classes).links.size ? ` UNION { ${inGraphs(graphs, `VALUES ?property { ${list([...marksOf(classes).links.keys()])} } ?object ?property ?p`)} }` : ''}
}
GROUP BY ?object ?property`
// [impl->dsn~ui-names~2]
/** For each object: the name of the first object to which it refers. If it refers to a property of a schema, all names and the property. */
export function readTargets(rows, classes) {
  const sorted = rows.filter((item) => item.object && (item.name || item.reference)).toSorted((a, b) => compare(localName(a.property.value), localName(b.property.value)))
  return new Map([...Map.groupBy(sorted, (row) => row.object.value)].map(([object, own]) => [object, targetText(own.filter((row) => row.name).map((row) => ({ property: row.property.value, name: row.name.value })),
    own.filter((row) => row.reference).map((row) => ({ property: row.property.value, value: row.reference.value })), classes)]))
}

/** The identifiers of many objects, sorted by name. Use only the graphs that create the objects: an object without a name in one graph has no smallest name. */
export const allObjectsQuery = (types, graphs, classes, limit) => `SELECT ?object WHERE {
  ${inGraphs(graphs, `VALUES ?kind { ${list(types)} } ?object a ?kind . ${optional(classes, 'name', '?n')}`)}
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

// [impl->dsn~ui-search~2]
/** One more row than the limit tells if there are more objects. A caller uses one limit for the query and for its rows, because the limits can arrive between them. */
export const searchQuery = (search, graphs, classes, type, limit) => `SELECT ?graph ?object ?type ?name WHERE {
  ${inGraphs(graphs, `VALUES ?np { ${list(commonProperties(classes, 'name'))} } ?object ?np ?name . FILTER(${nameFilter(search.trim())}) ?object a ?type .`)}
  ${type.length ? `FILTER(?type IN (${[type].flat().map(iri).join(', ')}))` : ''}
}
LIMIT ${limit + 1}`

/** The symbol of a breaker has the same name as the breaker. The user usually wants the breaker. */
export const isPicture = ({ type }) => /^(\w*DiagramObject|Location)$/.test(localName(type ?? ''))
/** @param limit the same value as in the query */
export function readSearch(rows, classes, limit) {
  const objects = readObjects(rows.slice(0, limit), classes)
  return { objects: [...objects.values()].sort((a, b) => compare(a.name, b.name) || isPicture(a) - isPicture(b) || compare(a.iri, b.iri)), isComplete: rows.length <= limit }
}

export const namesQuery = (iris, graphs, classes) => `SELECT ?graph ?object ?type ?name WHERE {
  VALUES ?object { ${list(iris)} }
  ${inGraphs(graphs, `?object a ?type . ${optional(classes, 'name', '?name')}`)}
}`

/** The objects with exactly these names. The names are in each part of the query, thus the server uses its index. */
export const namedQuery = (names, graphs, classes) => `SELECT ?graph ?object ?type ?name WHERE {
  ${inGraphs(graphs, `VALUES ?name { ${names.map(text).join(' ')} } VALUES ?np { ${list(commonProperties(classes, 'name'))} } ?object ?np ?name . ?object a ?type .`)}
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

/**
 * The descriptions of classes, properties and values of enumerations. The parts of a data type are in rows of their own: with a filter for each part,
 * this query needs 20 times more time.
 */
export const termsQuery = (names) => `${PREFIXES}
SELECT ?item ?graph ?kind ?comment ?datatype ?part ?fixed ?range ?stereotype WHERE {
  VALUES ?item { ${list(names)} }
  GRAPH ?graph {
    ?item a ?kind .
    OPTIONAL { ?item rdfs:comment ?comment }
    OPTIONAL { ?item cims:dataType ?datatype }
    OPTIONAL { ?item cims:dataType/^rdfs:domain ?p . ?p cims:isFixed ?fixed ; rdfs:label ?part }
    OPTIONAL { ?item rdfs:range ?range . OPTIONAL { ?range cims:stereotype ?stereotype } }
  }
  FILTER(STRSTARTS(STR(?graph), "cgmes:schema:"))
}`

/** Some descriptions in the RDFS files contain HTML entities, and entities for the elements of a list. */
export const readComment = (comment = '') => comment.replace(/&(lt|gt|quot|amp);/g, (_, name) => ({ lt: '<', gt: '>', quot: '"', amp: '&' })[name]).replace(/<\/?(ul|ol|p|br|b|i)\s*\/?>/gi, ' ').replace(/<li>/gi, ' • ').replace(/<\/li>/gi, '').replace(/ {2,}/g, ' ').trim()

// [impl->dsn~ui-terms~1]
export function readTerms(rows) {
  const terms = new Map()
  for (const row of rows) {
    const key = row.item.value
    if (!terms.has(key)) {
      const kind = localName(row.kind.value)
      terms.set(key, { kind: kind === 'Property' ? 'property' : kind === 'Class' ? 'class' : 'value', comments: new Map(), profiles: [], isEnumeration: false,
        datatype: localName(row.datatype?.value ?? ''), range: row.range?.value ?? '', parts: {} })
    }
    const term = terms.get(key)
    const profile = profileOf(row.graph.value)
    if (!term.profiles.includes(profile)) term.profiles.push(profile)
    if (row.comment) term.comments.set(profile, readComment(row.comment.value))
    if (row.stereotype?.value.endsWith('#enumeration')) term.isEnumeration = true
    if (row.part) term.parts[row.part.value] ??= row.fixed.value
  }
  return new Map([...terms].map(([key, { parts, comments, ...term }]) => {
    // Two profiles can describe the same property in different ways.
    const descriptions = [...Map.groupBy([...comments.keys()].sort(compare), (profile) => comments.get(profile))].filter(([text]) => text).map(([text, profiles]) => ({ text, profiles }))
    return [key, { ...term, descriptions, comment: descriptions[0]?.text ?? '', profiles: term.profiles.sort(compare), unit: unitOf(parts.unit, parts.multiplier, term.datatype) }]
  }))
}

/** The description of a name in one profile. If this profile has none, the result is the first one of the others. */
export const describe = (term, profile) => term?.descriptions.find(({ profiles }) => profiles.includes(profile))?.text ?? term?.comment ?? ''

export const linkCountsQuery = (object, graphs) => `SELECT ?property (COUNT(DISTINCT ?s) AS ?count) WHERE {
  ${inGraphs(graphs, `?s ?property ${iri(object)}`)}
}
GROUP BY ?property`
export const linksQuery = (object, graphs) => `SELECT DISTINCT ?property ?s WHERE {
  ${inGraphs(graphs, `?s ?property ${iri(object)}`)}
}
LIMIT ${LINK_LIMIT}`

// [impl->dsn~ui-object~2]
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

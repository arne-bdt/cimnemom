import { PREFIXES, inGraphs, iri, localName, profileOf } from '@cimnemom/cim'
import { creatable, withSubclasses } from './edit.js'

/**
 * Objects with their parts. A part is an object that must have a link to a different object, for example a terminal of a line.
 * The schemas tell this with the multiplicity. Thus the program contains no list of classes.
 */

/** With more parts, the object is probably not equipment. For example, all voltage levels need their base voltage. */
export const MOST_PARTS = 500
const MOST_LEVELS = 12

/** The links without which an object is not complete. */
export const NECESSARY_LINKS = `${PREFIXES}
SELECT DISTINCT ?property ?domain ?range WHERE {
  GRAPH ?graph {
    ?property cims:multiplicity ?multiplicity ; rdfs:domain ?domain ; rdfs:range ?range .
    OPTIONAL { ?property cims:AssociationUsed ?used }
    FILTER(REGEX(STR(?multiplicity), "M:1(\\\\.\\\\.|$)") && (!BOUND(?used) || STR(?used) = "Yes"))
    FILTER NOT EXISTS { ?property cims:dataType ?datatype }
    FILTER NOT EXISTS { ?range cims:stereotype uml:enumeration }
  }
  FILTER(STRSTARTS(STR(?graph), "cgmes:schema:"))
}`
export const readLinks = (rows) => rows.map((row) => ({ property: row.property.value, domain: row.domain.value, range: row.range.value }))

const values = (name, iris) => `VALUES ?${name} { ${iris.map(iri).join(' ')} }`
export const usersQuery = (targets, graphs) => `SELECT ?graph ?part ?property ?target WHERE {
  ${values('target', targets)}
  ${inGraphs(graphs, '?part ?property ?target . FILTER(ISIRI(?part))')}
}`
export const statementsQuery = (objects, graphs) => `SELECT ?graph ?object ?property ?value WHERE {
  ${values('object', objects)}
  ${inGraphs(graphs, '?object ?property ?value')}
}`

// [impl->dsn~ui-copy~1]
/**
 * The parts of an object, and the parts of its parts.
 *
 * @param ask    does a query
 * @param links  the necessary links of the schemas
 * @param graphs the stored graphs with the data of the same authority, without results
 * @param home   the graph that creates the object
 * @returns { iri, needs, isShared } for the object and each part. A different object of the grid also uses a shared part.
 */
export async function findParts(ask, object, links, graphs, home) {
  const necessary = new Set(links.map((link) => link.property))
  const found = new Map([[object, { iri: object, needs: [], isShared: false }]])
  const others = []
  let level = [object]
  for (let i = 0; level.length && i < MOST_LEVELS; i++) {
    const next = []
    for (const row of await ask(usersQuery(level, graphs))) {
      const [part, target] = [row.part.value, row.target.value]
      if (part === target) continue
      if (!necessary.has(row.property.value)) {
        if (row.graph.value === home) others.push([part, target])
        continue
      }
      if (!found.has(part)) {
        found.set(part, { iri: part, needs: [], isShared: false })
        next.push(part)
      }
      const { needs } = found.get(part)
      if (!needs.includes(target)) needs.push(target)
    }
    if (found.size > MOST_PARTS) throw new Error(`More than ${MOST_PARTS} objects need this object. A copy of all of them is not useful.`)
    level = next
  }
  for (const [user, part] of others) if (part !== object && !found.has(user)) found.get(part).isShared = true
  return [...found.values()]
}

/** The parts that the copy gets. Without a part, the objects that need it are also not in the copy. */
export function selectedParts(parts, omitted) {
  const without = new Set(omitted)
  for (let size = -1; size !== without.size;) {
    size = without.size
    for (const part of parts) if (part.needs.some((target) => without.has(target))) without.add(part.iri)
  }
  return parts.filter((part) => !without.has(part.iri))
}

/** Many names of parts contain the name of their equipment. */
export const newName = (name, before, after) => before && name.includes(before) ? name.replace(before, () => after) : name

const isName = (property) => localName(property) === 'IdentifiedObject.name'
/**
 * The statements of the copy.
 *
 * @param statements { graph, object, property, value } for the original objects
 * @param identifier gives a new identifier for each object
 * @param nameIn     { graph, property } for the name, if the original has none
 */
export function copyOf(statements, selected, { before, after, identifier, nameIn }) {
  const names = new Map(selected.map((part) => [part.iri, identifier()]))
  const root = selected[0].iri
  const changes = statements.filter(({ object }) => names.has(object)).map(({ graph, object, property, value }) => ({ isAdded: true, graph, subject: names.get(object), property,
    value: value.type === 'uri' ? { ...value, value: names.get(value.value) ?? value.value }
      : localName(property) === 'IdentifiedObject.mRID' ? { ...value, value: names.get(object).replace('urn:uuid:', '') }
      : isName(property) ? { ...value, value: object === root ? after : newName(value.value, before, after) } : value }))
  const hasName = statements.some(({ object, property }) => object === root && isName(property))
  if (after && nameIn && !hasName) changes.push({ isAdded: true, ...nameIn, subject: names.get(root), value: { type: 'literal', value: after } })
  return { object: names.get(root), changes }
}

/**
 * The types of the parts that a user can add to an object, and the property with the link.
 * @param models the working data of the context, without results
 */
export function possibleParts(links, models, classes, type) {
  const possible = new Set(creatable(models, classes))
  const found = links.filter(({ range }) => withSubclasses(classes, range).includes(type))
    .flatMap(({ property, domain }) => withSubclasses(classes, domain).filter((part) => possible.has(part)).map((part) => ({ type: part, property })))
  return [...new Map(found.map((item) => [`${item.type} ${item.property}`, item])).values()].sort((a, b) => localName(a.type).localeCompare(localName(b.type), 'en'))
}

/**
 * The stored graphs that a copy reads: the inputs of the authority of the object. A calculation makes the results again.
 * @param isResult true for the graphs with results, see topologyOf
 */
export function inputsOf(entries, stored, home, isResult = false) {
  const known = new Map(entries.map((entry) => [entry.data.data, entry]))
  return stored.filter((graph) => graph === home && !isResult || known.get(graph)?.kind === 'grid' && Boolean(known.get(graph).result) === isResult && known.get(graph).data.mas === known.get(home)?.data.mas)
}
/** The same inputs for the other scenario times, for example the SSH of each hour. A different version of the creating profile is a different grid. */
export function otherTimesOf(entries, stored, home, isResult = false) {
  const all = entries.filter((entry) => profileOf(entry.data.data) !== profileOf(home)).map((entry) => entry.data.data)
  return inputsOf(entries, all, home, isResult).filter((graph) => !stored.includes(graph))
}
/**
 * In a grid without connectivity nodes, only the topology tells where a terminal has its connection. Then it is an input, and the copy needs it.
 * @param statements the inputs of the original objects
 * @param results    their statements in the results
 */
export function topologyOf(statements, results) {
  const connected = new Set(statements.filter(({ property }) => localName(property) === 'Terminal.ConnectivityNode').map(({ object }) => object))
  const places = new Set(results.filter(({ object, property }) => localName(property) === 'Terminal.TopologicalNode' && !connected.has(object)).map(({ graph, object }) => `${graph} ${object}`))
  return results.filter(({ graph, object }) => places.has(`${graph} ${object}`))
}
/** The terminals without a node, for example because the topology is not in the context. */
export function openTerminals(statements) {
  const having = (names) => new Set(statements.filter(({ property }) => names.includes(localName(property))).map(({ object }) => object))
  const connected = having(['Terminal.ConnectivityNode', 'Terminal.TopologicalNode'])
  return [...having(['Terminal.ConductingEquipment'])].filter((terminal) => !connected.has(terminal))
}
/** The objects to which an object must have a link. The page then looks which of them are in the same graph. */
export function ownersOf(statements, links) {
  const necessary = new Set(links.map((link) => link.property))
  return [...new Set(statements.filter(({ property, value }) => necessary.has(property) && value.type === 'uri').map(({ value }) => value.value))]
}

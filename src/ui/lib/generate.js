import { inGraphs, iri } from './objects.js'
import { PREFIXES, localName, rank } from './schema.js'
import { namedIdentifier } from './uuid.js'

/** Change a calculated drawing into statements of the profile for diagrams. */

const XSD = 'http://www.w3.org/2001/XMLSchema#'
const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
const OWN = 'https://arne-bdt.github.io/cimnemom/vocabulary#'
const uri = (value) => ({ type: 'uri', value })
const literal = (value, datatype) => ({ type: 'literal', value: `${value}`, ...datatype && { datatype: XSD + datatype } })

/** The profile that creates diagrams in the loaded schemas, or null. */
export function diagramProfile(classes) {
  for (const [type, profiles] of classes) if (localName(type) === 'Diagram') {
    const profile = [...profiles.keys()].find((name) => rank(classes, type, `cgmes:model:${name}`) === 0)
    if (profile) return { profile, namespace: type.slice(0, -'Diagram'.length) }
  }
  return null
}

// [impl->dsn~diagram-identifiers~1]
/** The identifier of a diagram. The name is not a part of it, thus the user can change the name and make the diagram again. */
export const diagramIdentifier = ({ graph, substations, isDetailed }) =>
  `urn:uuid:${namedIdentifier(['diagram', graph, isDetailed ? 'equipment' : 'substations', ...substations ? [...substations].sort() : ['all']].join('\n'))}`

// [impl->dsn~diagram-data~1]
/**
 * The statements of a diagram as { subject, property, value }.
 * @param items the result of drawGrid
 * @param nameOf gives the name of an object
 */
export function diagramStatements(items, { id, name, namespace, nameOf }) {
  const statements = []
  const add = (subject, property, value) => statements.push({ subject, property: property === TYPE ? TYPE : namespace + property, value })
  const describe = (subject, type, title) => {
    add(subject, TYPE, uri(namespace + type))
    add(subject, 'IdentifiedObject.mRID', literal(subject.slice('urn:uuid:'.length)))
    add(subject, 'IdentifiedObject.name', literal(title))
  }
  describe(id, 'Diagram', name)
  add(id, 'Diagram.orientation', uri(`${namespace}OrientationKind.negative`))
  const count = new Map()
  for (const item of items) {
    const kind = item.text ? 'text' : 'item'
    const number = (count.get(`${kind} ${item.object}`) ?? 0) + 1
    count.set(`${kind} ${item.object}`, number)
    const own = `urn:uuid:${namedIdentifier([id, kind, item.object, number].join('\n'))}`
    describe(own, item.text ? 'TextDiagramObject' : 'DiagramObject', item.text || nameOf(item.object) || localName(item.object).slice(0, 60))
    add(own, 'DiagramObject.Diagram', uri(id))
    add(own, 'DiagramObject.IdentifiedObject', uri(item.object))
    if (item.text) add(own, 'TextDiagramObject.text', literal(item.text))
    if (item.rotation) add(own, 'DiagramObject.rotation', literal(item.rotation, 'float'))
    item.points.forEach(([x, y], i) => {
      const point = `urn:uuid:${namedIdentifier([own, 'point', i + 1].join('\n'))}`
      add(point, TYPE, uri(`${namespace}DiagramObjectPoint`))
      add(point, 'DiagramObjectPoint.DiagramObject', uri(own))
      add(point, 'DiagramObjectPoint.sequenceNumber', literal(i + 1, 'integer'))
      add(point, 'DiagramObjectPoint.xPosition', literal(Math.round(x * 10) / 10, 'float'))
      add(point, 'DiagramObjectPoint.yPosition', literal(Math.round(y * 10) / 10, 'float'))
    })
  }
  return statements
}

/** All statements about a diagram that exists. */
export const diagramQuery = ({ namespace, graph, id }) => {
  const property = (name) => iri(namespace + name)
  return `SELECT ?s ?p ?o WHERE { GRAPH ${iri(graph)} {
  { BIND(${iri(id)} AS ?s) } UNION { ?s ${property('DiagramObject.Diagram')} ${iri(id)} } UNION { ?item ${property('DiagramObject.Diagram')} ${iri(id)} . ?s ${property('DiagramObjectPoint.DiagramObject')} ?item }
  ?s ?p ?o } }`
}

const keyOf = ({ subject, property, value }) => `${subject} ${property} ${value.type} ${value.value} ${value.datatype ?? ''}`
/** Only the differences between the old and the new diagram. The same input gives no changes. */
export function differences(graph, before, after) {
  const [old, now] = [before, after].map((list) => new Map(list.map((item) => [keyOf(item), item])))
  return [...[...old].filter(([key]) => !now.has(key)).map(([, item]) => ({ isAdded: false, graph, ...item })), ...[...now].filter(([key]) => !old.has(key)).map(([, item]) => ({ isAdded: true, graph, ...item }))]
}
const PLAIN = `${XSD}string`
export const readStatements = (rows) => rows.map((row) => ({ subject: row.s.value, property: row.p.value,
  value: row.o.datatype === PLAIN ? { type: row.o.type, value: row.o.value } : row.o.type === 'typed-literal' ? { ...row.o, type: 'literal' } : row.o }))

export const informationQuery = (graph) => `SELECT ?s ?p ?o WHERE { GRAPH ${iri(graph)} { ${iri(graph.replace(/^(cgmes:\w+)-info:/, '$1:'))} ?p ?o BIND(${iri(graph.replace(/^(cgmes:\w+)-info:/, '$1:'))} AS ?s) } }`
export const profileQuery = (profile) => `${PREFIXES}SELECT ?profile WHERE { GRAPH ${iri(`cgmes:schema:${profile}`)} { ?s <http://www.w3.org/2002/07/owl#versionIRI> ?profile } }`

/** The place for the diagrams of an authority: data that exists in the context, or new data next to its grid. */
export function targetOf(models, grid, profile) {
  const existing = models.find((item) => item.graph === `cgmes:model:${profile}` && item.mas === grid.mas)
  return existing ? { graph: existing.data, isNew: false } : { graph: grid.data.replace(/^cgmes:model:[^:]+:/, `cgmes:model:${profile}:`), isNew: true }
}
/** The models of the context that create substations. */
export const gridsOf = (models, classes) => {
  const substations = [...classes.keys()].filter((type) => localName(type) === 'Substation')
  return models.filter((item) => item.graph.startsWith('cgmes:model:') && substations.some((type) => rank(classes, type, item.graph) === 0)).sort((a, b) => (a.data < b.data ? -1 : 1))
}

/** Which model contains each substation. The names in a context do not tell this. */
export const ownersQuery = (classes, grids) => `SELECT ?data ?s WHERE { VALUES ?type { ${[...classes.keys()].filter((type) => localName(type) === 'Substation').map(iri).join(' ')} } ${inGraphs(grids.map((grid) => grid.data), '?s a ?type').replaceAll('AS ?graph', 'AS ?data')} }`
/** The model with the most of the substations. It is the proposal for the owner of the diagram. */
export function mainOwner(owners, substations) {
  const count = new Map()
  for (const id of substations) if (owners.has(id)) count.set(owners.get(id), (count.get(owners.get(id)) ?? 0) + 1)
  return [...count].sort(([a, one], [b, two]) => two - one || (a < b ? -1 : 1))[0]?.[0] ?? ''
}

const PROFILES = /[#/](Model\.profile|conformsTo)$/
const OMITTED = /[#/](Model\.description|title|description|identifier)$/
/**
 * The information about new data. It has the same authority and the same time as the grid. Without this information, the service rejects the data.
 * @param rows the information about the grid
 */
export function informationStatements(rows, { grid, graph, profile, profileIri }) {
  const subject = graph
  const oldProfile = grid.split(':')[2]
  const statements = readStatements(rows).filter(({ property, value }) => !property.startsWith(OWN) && value.type !== 'bnode' && !PROFILES.test(property) && !OMITTED.test(property))
    .map((item) => ({ ...item, subject, value: item.value.type === 'literal' && item.value.value === oldProfile ? { ...item.value, value: profile } : item.value }))
  const property = rows.map((row) => row.p.value).find((name) => PROFILES.test(name))
  return [...statements, ...property ? [{ subject, property, value: rows.find((row) => row.p.value === property).o.type === 'uri' ? uri(profileIri) : literal(profileIri) }] : [], { subject, property: `${OWN}uses`, value: uri(grid) }]
    .map((item) => ({ isAdded: true, graph: graph.replace(/^(cgmes:\w+):/, '$1-info:'), ...item }))
}

export const substationPositionsQuery = ({ namespace, graphs }) => {
  const property = (name) => iri(namespace + name)
  return `SELECT ?object ?x ?y ?n WHERE { ${inGraphs(graphs, `?location ${property('Location.PowerSystemResources')} ?object . ?point ${property('PositionPoint.Location')} ?location ; ${property('PositionPoint.xPosition')} ?x ; ${property('PositionPoint.yPosition')} ?y OPTIONAL { ?point ${property('PositionPoint.sequenceNumber')} ?n }`)} }`
}
/** One position for each substation. For the calculation, a degree of latitude is longer than a degree of longitude. */
export function readPositions(rows, substations) {
  const found = new Map()
  for (const row of [...rows].sort((a, b) => Number(a.n?.value ?? 0) - Number(b.n?.value ?? 0) || (a.x.value < b.x.value ? -1 : 1))) {
    const [x, y] = [Number(row.x.value), Number(row.y.value)]
    if (substations.has(row.object.value) && !found.has(row.object.value) && Number.isFinite(x) && Number.isFinite(y)) found.set(row.object.value, [x, -y * (Math.abs(y) <= 90 ? 1.5 : 1)])
  }
  return found
}

const PART = 20000
/** Large changes in more than one request, because each request has a time limit. The information is in the first part. */
export const inParts = (changes) => Array.from({ length: Math.ceil(changes.length / PART) }, (_, i) => changes.slice(i * PART, (i + 1) * PART))

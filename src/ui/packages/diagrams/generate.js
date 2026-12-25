import { iri, localName, rank } from '@cimnemom/cim'
import { namedIdentifier } from './uuid.js'

/** Change a calculated drawing into statements of the profile for diagrams. */

const XSD = 'http://www.w3.org/2001/XMLSchema#'
const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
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

// [impl->dsn~diagram-data~2]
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

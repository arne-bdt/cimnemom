import { inGraphs, iri, names } from '@cimnemom/cim'
import { MAX_POINTS, pointsOf } from '@cimnemom/drawing'

/** Read the diagrams of the data. */

export function diagramsQuery({ namespace, graphs }) {
  const cim = names(namespace)
  return `SELECT ?graph ?diagram (MIN(?n) AS ?name) (COUNT(DISTINCT ?item) AS ?count) WHERE {
  ${inGraphs(graphs, `?diagram a ${cim('Diagram')} OPTIONAL { ?diagram ${cim('IdentifiedObject.name')} ?n } OPTIONAL { ?item ${cim('DiagramObject.Diagram')} ?diagram }`)}
}
GROUP BY ?graph ?diagram`
}
export function diagramItemsQuery({ namespace, graphs }, diagram) {
  const cim = names(namespace)
  return `SELECT ?item ?object ?rotation ?polygon ?order ?text ?orientation WHERE {
  ${inGraphs(graphs, `?item ${cim('DiagramObject.Diagram')} ${iri(diagram)} OPTIONAL { ${iri(diagram)} ${cim('Diagram.orientation')} ?orientation }
    OPTIONAL { ?item ${cim('DiagramObject.IdentifiedObject')} ?object } OPTIONAL { ?item ${cim('DiagramObject.rotation')} ?rotation } OPTIONAL { ?item ${cim('DiagramObject.isPolygon')} ?polygon }
    OPTIONAL { ?item ${cim('DiagramObject.drawingOrder')} ?order } OPTIONAL { ?item ${cim('TextDiagramObject.text')} ?text }`)}
}`
}
export function diagramPointsQuery({ namespace, graphs }, diagram) {
  const cim = names(namespace)
  return `SELECT ?item ?x ?y ?n WHERE {
  ${inGraphs(graphs, `?item ${cim('DiagramObject.Diagram')} ${iri(diagram)} . ?point ${cim('DiagramObjectPoint.DiagramObject')} ?item ; ${cim('DiagramObjectPoint.xPosition')} ?x ; ${cim('DiagramObjectPoint.yPosition')} ?y
    OPTIONAL { ?point ${cim('DiagramObjectPoint.sequenceNumber')} ?n }`)}
}
LIMIT ${MAX_POINTS + 1}`
}
/** The diagrams that contain an object. */
export const placesQuery = ({ namespace, graphs }, object) => `SELECT DISTINCT ?diagram ?name WHERE {
  ${inGraphs(graphs, `?item ${names(namespace)('DiagramObject.IdentifiedObject')} ${iri(object)} ; ${names(namespace)('DiagramObject.Diagram')} ?diagram OPTIONAL { ?diagram ${names(namespace)('IdentifiedObject.name')} ?name }`)}
}`

// [impl->dsn~ui-diagram~1]
/**
 * The items of a diagram in the sequence for the drawing. In the result, y always becomes larger from top to bottom, as in the browser.
 * The orientation "negative" has the same direction, and "positive" has the opposite direction.
 */
export function readDiagram(itemRows, pointRows) {
  const { items: points, skipped } = pointsOf(pointRows)
  const items = new Map()
  for (const row of itemRows) {
    const own = points.get(row.item.value)
    if (!own || items.has(row.item.value)) continue
    const isUp = row.orientation?.value.endsWith('.positive') ?? false
    items.set(row.item.value, { id: row.item.value, object: row.object?.value ?? '', points: own.map(({ x, y }) => [x, isUp ? -y : y]), rotation: Number(row.rotation?.value ?? 0) || 0,
      isPolygon: ['true', '1'].includes(row.polygon?.value), order: Number(row.order?.value ?? 0) || 0, text: row.text?.value ?? '' })
  }
  return { items: [...items.values()].sort((a, b) => a.order - b.order || b.points.length - a.points.length), skipped }
}

import { inGraphs, names, sourcesOf } from '@cimnemom/cim'
import { diagramItemsQuery, diagramPointsQuery, drawGrid, readDiagram } from '@cimnemom/diagrams'
import { MAX_POINTS, neededTerminals, terminalsQuery, valuesQuery } from '@cimnemom/drawing'
import { locationsQuery, positionsQuery, readMap } from '@cimnemom/map'

/** The small drawing of the grid next to the results. It reads only the ends of the lines and the points of one drawing. */

// [impl->dsn~ui-results-drawing~1]
/** The diagrams with the number of their objects that have a limit. The best one is the first. */
const diagramsQuery = ({ namespace, graphs }, terminals, owners) => {
  const cim = names(namespace)
  return `SELECT ?diagram (MIN(?n) AS ?name) (COUNT(DISTINCT ?object) AS ?count) WHERE {
  { SELECT DISTINCT ?object WHERE {
    { { SELECT DISTINCT ?t WHERE { ${inGraphs(owners, `?set ${cim('OperationalLimitSet.Terminal')} ?t`)} } } ${inGraphs(terminals, `?t ${cim('Terminal.ConductingEquipment')} ?object`)} }
    UNION { ${inGraphs(owners, `?set ${cim('OperationalLimitSet.Equipment')} ?object`)} }
  } }
  ${inGraphs(graphs, `?item ${cim('DiagramObject.IdentifiedObject')} ?object ; ${cim('DiagramObject.Diagram')} ?diagram OPTIONAL { ?diagram ${cim('IdentifiedObject.name')} ?n }`)}
}
GROUP BY ?diagram`
}
/** The node of each end with its container. The node of a boundary is in a different graph, thus it has no container here. */
const endsQuery = ({ namespace, graphs }, needed, node) => `SELECT ?a ?node ?container WHERE { ${needed} ${inGraphs(graphs, `?a ${names(namespace)(`Terminal.${node}`)} ?node OPTIONAL { ?node ${names(namespace)(`${node}.ConnectivityNodeContainer`)} ?container }`)} }`

/**
 * What the drawing must know about the grid, whatever its source is.
 * @param ends       rows of [terminal, node, container]
 * @param terminals  rows of [terminal, object]
 * @param containers rows of [graph, container, property, container above it]
 * @returns { substations, endsOf, stationsOf }
 */
export function readPlaces({ ends, terminals, containers }) {
  const [stationOfLevel, levelOfBay] = [new Map(), new Map()]
  for (const [, container, property, above] of containers) (property.endsWith('Bay.VoltageLevel') ? levelOfBay : stationOfLevel).set(container, above)
  const substations = new Set(stationOfLevel.values())
  const stationOf = (container) => substations.has(container) ? container : stationOfLevel.get(levelOfBay.get(container) ?? container)
  const objectOf = new Map(terminals)
  const endsOf = new Map()
  for (const [terminal, node, container] of ends) {
    const object = objectOf.get(terminal)
    if (!object) continue
    if (!endsOf.has(object)) endsOf.set(object, [])
    endsOf.get(object).push(stationOf(container) ?? node)
  }
  return { substations: [...substations], endsOf, stationsOf: (object) => stationOfLevel.has(object) ? [stationOfLevel.get(object)] : [...new Set(endsOf.get(object) ?? [])].filter((place) => substations.has(place)) }
}

/**
 * A calculated drawing: the substations and the lines between them.
 * @param wanted the substations with a problem, or null for all. Each one brings the substations next to it.
 */
export function calculatedItems({ substations, endsOf }, wanted = null) {
  const lines = [...endsOf].filter(([, ends]) => ends.length === 2 && ends[0] !== ends[1] && (!wanted || ends.some((end) => wanted.has(end))))
  const all = new Set(substations)
  const shown = wanted ? [...new Set([...wanted, ...lines.flatMap(([, ends]) => ends)])].filter((place) => all.has(place)) : substations
  const structure = { substations: shown, equipment: new Map(lines.map(([object, ends]) => [object, ends.map((node) => ({ node, object }))])), levels: [], nodes: new Set(), nodeContainer: (node) => node, substationOf: (place) => all.has(place) ? place : undefined,
    containerOf: () => undefined, levelOf: () => undefined, levelOfNode: () => undefined, voltagesOf: () => [], detailOf: () => ({}) }
  return shown.length ? drawGrid(structure, (id) => ({ name: id, symbol: 'line' }), {}) : []
}
/** The substations that a part of a large grid shows: those with the worst objects first, and not more than the limit. */
export function substationsWith(places, objects, most) {
  const found = new Set()
  for (const object of objects) for (const station of places.stationsOf(object)) if (found.size < most) found.add(station)
  return found
}

/** Does the data of a time contain a diagram? A diagram can apply only to one of the times. */
export const hasDiagram = ({ classes, graphs }) => sourcesOf(classes, graphs, 'Diagram').length > 0
/** Can the large page show this drawing at a different time? */
export const isDrawnIn = (drawing, { graphs }) => drawing.graphs.every((graph) => graphs.includes(graph))

/**
 * Find the drawing: the diagram with the most objects that have a limit, or the map, or a calculated drawing.
 * @param objects  all objects with a limit
 * @param wanted   the diagram that the user selected, or an empty text
 * @param most     the largest number of substations in a calculated drawing
 * @returns null without a substation. Otherwise { kind, id, title, others, items, places, graphs }. The items are null if the grid is too large for a complete drawing.
 */
export async function findDrawing({ classes, graphs, ask, table }, { objects, wanted = '', most }) {
  const sources = (name) => sourcesOf(classes, graphs, name)
  const many = async (name, read) => (await Promise.all(sources(name).map(read))).flat()
  const graphsOf = (name) => [...new Set(sources(name).flatMap((source) => source.graphs))]
  const [owners, terminalGraphs] = [graphsOf('OperationalLimitSet'), graphsOf('Terminal')]
  if (!owners.length || !terminalGraphs.length) return null
  const needed = ({ namespace }) => neededTerminals({ namespace, graphs: terminalGraphs }, owners, { withLosses: true })
  const ends = async (name, node) => many(name, (source) => table(endsQuery(source, needed(source), node)))
  const [terminals, nodes, containers, diagrams] = await Promise.all([many('Terminal', (source) => table(terminalsQuery(source, needed(source)))), ends('Terminal', 'ConnectivityNode'),
    table(valuesQuery(classes, graphs, ['VoltageLevel.Substation', 'Bay.VoltageLevel'])), many('Diagram', (source) => table(diagramsQuery(source, terminalGraphs, owners)))])
  // A bus-branch model has only topological nodes.
  const places = readPlaces({ terminals, containers, ends: nodes.length ? nodes : await ends('TopologicalNode', 'TopologicalNode') })
  const list = diagrams.filter(([id, , count]) => id && Number(count) > 0).map(([id, name, count]) => ({ id, name: name || 'without a name', count: Number(count) })).sort((a, b) => b.count - a.count || (a.id < b.id ? -1 : 1))
  const isUseful = (items) => { const drawn = new Set(items.map(({ object }) => object)); return objects.some((object) => drawn.has(object) || places.stationsOf(object).some((station) => drawn.has(station))) }
  for (const { id, name } of [...list.filter((item) => item.id === wanted), ...list.slice(0, 1)]) {
    const [items, points] = await Promise.all([diagramItemsQuery, diagramPointsQuery].map((sparql) => many('Diagram', (source) => ask(sparql(source, id)))))
    if (points.length <= MAX_POINTS) return { kind: 'diagram', id, title: name, others: list, items: readDiagram(items, points).items, places, graphs: graphsOf('Diagram') }
  }
  const [items, points] = await Promise.all([many('Location', (source) => ask(locationsQuery(source))), many('PositionPoint', (source) => ask(positionsQuery(source)))])
  const map = points.length && points.length <= MAX_POINTS ? readMap(items, points).items : []
  if (isUseful(map)) return { kind: 'map', id: '', title: 'Map', others: [], items: map, places, graphs: graphsOf('Location') }
  if (!places.substations.length) return null
  const isSmall = places.substations.length <= most
  return { kind: 'calculated', id: '', title: isSmall ? 'Grid' : 'Substations with a problem', others: [], items: isSmall ? calculatedItems(places) : null, places, graphs: [] }
}

const [RING, SMALL_RING, MARK] = [8, 5, 1.5]
/** With more rings, large ones hide each other. */
const FEW_RINGS = 60
/**
 * The parts of the drawing. The grid is one line, and only the objects with a problem have a place of their own.
 * @param shown the objects with a problem or a selection, with the worst one first
 * @param unit  the size of one point of the screen
 * @returns { route, marks, spots, absent, radius } A spot is a line or a ring. The list "absent" contains the objects without a place.
 */
export function partsOfDrawing({ items, places }, shown, unit) {
  const [lines, points, drawn] = [[], [], new Map()]
  const stations = new Set(places.substations)
  const path = (item) => `M${item.points.map(([x, y]) => `${x} ${y}`).join('L')}${item.isPolygon ? 'Z' : ''}`
  for (const item of items) {
    if (item.points.length > 1) lines.push(item)
    else if (stations.has(item.object)) points.push(item)
    // A line is a better place than a symbol of the same object.
    if (item.object && !(drawn.get(item.object)?.points.length > 1)) drawn.set(item.object, item)
  }
  const size = MARK * unit
  const [spots, absent] = [[], []]
  for (const object of shown) {
    const item = drawn.get(object.object) ?? places.stationsOf(object.object).map((station) => drawn.get(station)).find(Boolean)
    if (!item) absent.push(object)
    else spots.push(item.points.length > 1 ? { ...object, points: item.points, d: path(item) } : { ...object, points: item.points, d: '', x: item.points[0][0], y: item.points[0][1] })
  }
  return { route: lines.map(path).join(''), marks: points.map(({ points: [[x, y]] }) => `M${x - size} ${y - size}h${2 * size}v${2 * size}h${-2 * size}Z`).join(''), spots, absent, radius: (spots.length > FEW_RINGS ? SMALL_RING : RING) * unit }
}
/** One ring for each place. Its color and its first object come from the worst object there. */
export const ringsOf = (spots) => [...Map.groupBy(spots.filter(({ d }) => !d), ({ x, y }) => `${x} ${y}`).values()].map((own) => ({ ...own[0], all: own }))

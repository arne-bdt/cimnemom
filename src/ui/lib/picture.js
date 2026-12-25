import { inGraphs, iri } from './objects.js'
import { localName, rank } from './schema.js'
import { symbolFor } from './symbols.js'

/** Functions for diagrams and maps. They change the points of the data into lines and symbols, and they do not use the document. */

export const MAX_POINTS = 60000

/**
 * The graphs that contain a class with this name, with the start of the names of its properties.
 * Each version of CIM has its own namespace, thus a context can have more than one.
 */
export function sourcesOf(classes, graphs, name) {
  return [...classes.keys()].filter((item) => localName(item) === name).map((item) => ({ namespace: item.slice(0, -name.length), graphs: graphs.filter((graph) => rank(classes, item, graph) === 0) }))
    .filter((source) => source.graphs.length)
}
const names = (namespace) => (name) => iri(namespace + name)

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
export function locationsQuery({ namespace, graphs }) {
  const cim = names(namespace)
  return `SELECT ?item ?object ?system WHERE {
  ${inGraphs(graphs, `?item ${cim('Location.PowerSystemResources')} ?object OPTIONAL { ?item ${cim('Location.CoordinateSystem')}/${cim('CoordinateSystem.crsUrn')} ?system }`)}
}`
}
export function positionsQuery({ namespace, graphs }) {
  const cim = names(namespace)
  return `SELECT ?item ?x ?y ?n WHERE {
  ${inGraphs(graphs, `?point ${cim('PositionPoint.Location')} ?item ; ${cim('PositionPoint.xPosition')} ?x ; ${cim('PositionPoint.yPosition')} ?y OPTIONAL { ?point ${cim('PositionPoint.sequenceNumber')} ?n }`)}
}
LIMIT ${MAX_POINTS + 1}`
}
/** The diagrams that contain an object. */
export const placesQuery = ({ namespace, graphs }, object) => `SELECT DISTINCT ?diagram ?name WHERE {
  ${inGraphs(graphs, `?item ${names(namespace)('DiagramObject.IdentifiedObject')} ${iri(object)} ; ${names(namespace)('DiagramObject.Diagram')} ?diagram OPTIONAL { ?diagram ${names(namespace)('IdentifiedObject.name')} ?name }`)}
}`
/** The points of each item in the correct sequence. A point without two numbers is not usable. */
function pointsOf(rows) {
  const items = new Map()
  let skipped = 0
  for (const row of rows) {
    const [x, y] = [row.x, row.y].map((term) => term.value.trim() ? Number(term.value) : NaN)
    if (!Number.isFinite(x) || !Number.isFinite(y)) skipped++
    else items.set(row.item.value, [...items.get(row.item.value) ?? [], { x, y, n: Number(row.n?.value ?? 0) }])
  }
  for (const points of items.values()) points.sort((a, b) => a.n - b.n)
  return { items, skipped }
}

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

const LIMIT = 85
/** Longitude and latitude in the Mercator projection, with the longitude as the unit. */
export const project = ([longitude, latitude]) => [longitude, -Math.log(Math.tan(Math.PI / 4 + Math.min(LIMIT, Math.max(-LIMIT, latitude)) * Math.PI / 360)) * 180 / Math.PI]
export const latitudeOf = (y) => (Math.atan(Math.exp(-y * Math.PI / 180)) - Math.PI / 4) * 360 / Math.PI
const isDegrees = (system) => /EPSG:[^:]*:4326$|CRS84$|EPSG:4326$/i.test(system)

// [impl->dsn~ui-map~1]
/** The locations on a map. A map can show only one type of coordinates. Longitude and latitude have priority. */
export function readMap(itemRows, pointRows) {
  const { items: points, skipped } = pointsOf(pointRows)
  const all = [...new Map(itemRows.map((row) => [`${row.item.value} ${row.object.value}`, { id: `${row.item.value} ${row.object.value}`, object: row.object.value, own: points.get(row.item.value), system: row.system?.value ?? '' }])).values()].filter((item) => item.own)
  const inDegrees = (item) => isDegrees(item.system) && item.own.every(({ x, y }) => Math.abs(x) <= 180 && Math.abs(y) <= 90)
  const known = all.filter(inDegrees)
  const system = known.length ? known[0].system : all[0]?.system ?? ''
  const shown = known.length ? known : all.filter((item) => item.system === system)
  return { system, hasDegrees: known.length > 0, hidden: all.length - shown.length, skipped,
    items: shown.map(({ id, object, own }) => ({ id, object, points: own.map(({ x, y }) => known.length ? project([x, y]) : [x, -y]), rotation: 0, isPolygon: false, order: 0, text: '' })).sort((a, b) => b.points.length - a.points.length) }
}

/** The area that contains all points, with an edge around it. */
export function boxOf(items, size = 0) {
  let [left, top, right, bottom] = [Infinity, Infinity, -Infinity, -Infinity]
  for (const { points } of items) for (const [x, y] of points) {
    left = Math.min(left, x); right = Math.max(right, x); top = Math.min(top, y); bottom = Math.max(bottom, y)
  }
  if (left > right) return { x: 0, y: 0, width: 1, height: 1 }
  const edge = Math.max((right - left) * 0.04, (bottom - top) * 0.04, size * 2) || 1
  return { x: left - edge, y: top - edge, width: right - left + 2 * edge, height: bottom - top + 2 * edge }
}

const SAMPLES = 200
/** The size of the symbols in the unit of the drawing. The data contains no size. Thus it comes from the usual distance between two symbols. */
export function sizeOf(items) {
  const symbols = items.filter((item) => item.points.length === 1 && item.symbol !== 'dot' && item.symbol !== 'text').map((item) => item.points[0])
  const box = boxOf(items)
  const length = Math.max(box.width, box.height)
  if (symbols.length < 2) return length / 40
  const step = Math.max(1, Math.floor(symbols.length / SAMPLES))
  const distances = symbols.filter((_, i) => i % step === 0).map(([x, y]) => symbols.reduce((best, [a, b]) => {
    const distance = Math.hypot(a - x, b - y)
    return distance > 0 && distance < best ? distance : best
  }, Infinity)).filter(Number.isFinite).sort((a, b) => a - b)
  return distances.length ? Math.min(length / 10, distances[Math.floor(distances.length / 2)] * 0.6) : length / 40
}

/** Make the visible area smaller or larger. The point (x, y) stays at its location on the screen. */
export function zoom(view, whole, factor, x = view.x + view.width / 2, y = view.y + view.height / 2) {
  const width = Math.min(whole.width * 2, Math.max(whole.width / 5000, view.width * factor))
  const scale = width / view.width
  return { x: x - (x - view.x) * scale, y: y - (y - view.y) * scale, width, height: view.height * scale }
}
/** The area around one item. */
export const around = (item, whole, size) => {
  const box = boxOf([item], size)
  const width = Math.max(box.width, size * 30, whole.width / 2000)
  const height = Math.max(box.height, width * whole.height / whole.width)
  return { x: box.x + box.width / 2 - width / 2, y: box.y + box.height / 2 - height / 2, width, height }
}
export const isVisible = (item, view) => item.points.some(([x, y]) => x >= view.x && x <= view.x + view.width && y >= view.y && y <= view.y + view.height)

const MAX_LABELS = 250
/**
 * The names that fit into the visible area without an overlap. Titles come first, then objects with a value, then long lines, then other objects.
 * @param unit the size of one point of the screen
 */
export function labelsOf(items, unit, size) {
  const rank = (item) => item.isTitle ? 0 : item.value ? 1 : item.symbol === 'line' ? 2 : 3
  const seen = new Set()
  const all = items.filter((item) => item.name && item.symbol !== 'dot' && !item.isWire).map((item) => {
    const isLine = item.points.length > 1
    const center = isLine ? middle(item.points) : { x: item.points[0][0], y: item.points[0][1] }
    const text = item.value ? `${item.name} · ${item.value}` : item.name
    return { id: item.id, text, isTitle: item.symbol === 'text', rank: rank({ ...item, isTitle: item.symbol === 'text' }), length: center.length ?? 0, key: `${item.object} ${text}`,
      x: center.x + (isLine ? 7 * unit : item.symbol === 'text' ? 0 : size * 0.6), y: center.y - (item.symbol === 'text' ? 0 : 5 * unit) }
  }).filter((label) => label.rank !== 2 || label.length > 20 * unit).sort((a, b) => a.rank - b.rank || b.length - a.length || (a.id < b.id ? -1 : 1))
  const [width, height] = [6.4 * unit, 13 * unit]
  const cells = new Map()
  const labels = []
  for (const label of all) {
    if (labels.length === MAX_LABELS) break
    if (seen.has(label.key)) continue
    const [left, right, top, bottom] = [label.x, label.x + label.text.length * width, label.y - height, label.y]
    const near = []
    for (let row = Math.floor(top / height); row <= Math.floor(bottom / height); row++) near.push(row)
    if (near.some((row) => cells.get(row)?.some((other) => left < other[1] && right > other[0] && top < other[3] && bottom > other[2]))) continue
    for (const row of near) cells.has(row) ? cells.get(row).push([left, right, top, bottom]) : cells.set(row, [[left, right, top, bottom]])
    seen.add(label.key)
    labels.push(label)
  }
  return labels
}

/** The point in the middle of a line, the direction of the line there in degrees, and the length of its longest part. */
export function middle(points, isForward = true) {
  const lengths = points.slice(1).map(([x, y], i) => Math.hypot(x - points[i][0], y - points[i][1]))
  let rest = lengths.reduce((sum, length) => sum + length, 0) / 2
  let i = 0
  while (i < lengths.length - 1 && rest > lengths[i]) rest -= lengths[i++]
  const [[x, y], [a, b]] = [points[i], points[i + 1]]
  const part = lengths[i] ? rest / lengths[i] : 0
  return { length: Math.max(...lengths), x: x + (a - x) * part, y: y + (b - y) * part, angle: Math.atan2(b - y, a - x) * 180 / Math.PI + (isForward ? 0 : 180) }
}

/** The lines for longitude and latitude in the visible area. */
export function degreeLines(view) {
  const step = [0.001, 0.002, 0.005, 0.01, 0.02, 0.05, 0.1, 0.2, 0.5, 1, 2, 5, 10, 20, 45].find((item) => view.width / item <= 10) ?? 90
  const digits = Math.max(0, Math.ceil(-Math.log10(step)))
  const steps = (from, to) => Array.from({ length: Math.max(0, Math.floor(to / step) - Math.ceil(from / step) + 1) }, (_, i) => (Math.ceil(from / step) + i) * step)
  const label = (value, [plus, minus]) => `${Math.abs(value).toFixed(digits)}° ${value < 0 ? minus : plus}`
  return { x: steps(view.x, view.x + view.width).map((value) => ({ at: value, text: label(value, 'EW') })),
    y: steps(latitudeOf(view.y + view.height), latitudeOf(view.y)).filter((value) => Math.abs(value) <= LIMIT).map((value) => ({ at: project([0, value])[1], text: label(value, 'NS') })) }
}

/** Add what the pages know about the objects: the name, the type, the symbol and the state. Only a part with one point gets a symbol. */
export const describe = (items, found, classes, structure) => items.map((item) => {
  const object = found.get(item.object)
  const type = object?.type ?? ''
  const detail = structure.detailOf(item.object)
  const symbol = item.points.length > 1 ? 'line' : item.text ? 'text' : type ? symbolFor(classes, type, { ...detail, unit: found.get(detail.unitId)?.type }) : 'dot'
  return { ...item, type, name: item.text || object?.name || '', symbol, isOpen: structure.states.get(item.object) ?? false }
})

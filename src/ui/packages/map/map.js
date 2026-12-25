import { inGraphs, iri, names } from '@cimnemom/cim'
import { MAX_POINTS, pointsOf } from '@cimnemom/drawing'

/** Read the locations of the data, and calculate their places on a map. */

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

/** The lines for longitude and latitude in the visible area. */
export function degreeLines(view) {
  const step = [0.001, 0.002, 0.005, 0.01, 0.02, 0.05, 0.1, 0.2, 0.5, 1, 2, 5, 10, 20, 45].find((item) => view.width / item <= 10) ?? 90
  const digits = Math.max(0, Math.ceil(-Math.log10(step)))
  const steps = (from, to) => Array.from({ length: Math.max(0, Math.floor(to / step) - Math.ceil(from / step) + 1) }, (_, i) => (Math.ceil(from / step) + i) * step)
  const label = (value, [plus, minus]) => `${Math.abs(value).toFixed(digits)}° ${value < 0 ? minus : plus}`
  return { x: steps(view.x, view.x + view.width).map((value) => ({ at: value, text: label(value, 'EW') })),
    y: steps(latitudeOf(view.y + view.height), latitudeOf(view.y)).filter((value) => Math.abs(value) <= LIMIT).map((value) => ({ at: project([0, value])[1], text: label(value, 'NS') })) }
}

export const objectPositionsQuery = ({ namespace, graphs }) => {
  const property = (name) => iri(namespace + name)
  return `SELECT ?object ?x ?y ?n WHERE { ${inGraphs(graphs, `?location ${property('Location.PowerSystemResources')} ?object . ?point ${property('PositionPoint.Location')} ?location ; ${property('PositionPoint.xPosition')} ?x ; ${property('PositionPoint.yPosition')} ?y OPTIONAL { ?point ${property('PositionPoint.sequenceNumber')} ?n }`)} }`
}
/** One position for each object. For the calculation, a degree of latitude is longer than a degree of longitude. */
export function readPositions(rows, objects) {
  const found = new Map()
  for (const row of [...rows].sort((a, b) => Number(a.n?.value ?? 0) - Number(b.n?.value ?? 0) || (a.x.value < b.x.value ? -1 : 1))) {
    const [x, y] = [Number(row.x.value), Number(row.y.value)]
    if (objects.has(row.object.value) && !found.has(row.object.value) && Number.isFinite(x) && Number.isFinite(y)) found.set(row.object.value, [x, -y * (Math.abs(y) <= 90 ? 1.5 : 1)])
  }
  return found
}

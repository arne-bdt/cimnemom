import { symbolFor } from './symbols.js'

/** Functions for all drawings: the points, the symbols, the names and the visible area. They do not use the document. */

export const MAX_POINTS = 60000

/** The points of each item in the correct sequence. A point without two numbers is not usable. */
export function pointsOf(rows) {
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
/** With more parts, the names do not avoid the lines and the symbols. The user sees only a small part of such a drawing in detail. */
const MAX_OBSTACLES = 3000
const [LETTER, LINE] = [6.4, 13]
/** The cost of a hidden symbol and of a crossed line. A name with the cost of a symbol or a higher one waits for a larger picture. */
const [SYMBOL, CROSSED] = [10, 3]
/** Is a part of the line in the rectangle [left, right, top, bottom]? */
export function crosses([x, y], [a, b], [left, right, top, bottom]) {
  let [from, to] = [0, 1]
  for (const [start, step, least, most] of [[x, a - x, left, right], [y, b - y, top, bottom]]) {
    if (!step) { if (start < least || start > most) return false; continue }
    const [one, two] = [(least - start) / step, (most - start) / step]
    from = Math.max(from, Math.min(one, two))
    to = Math.min(to, Math.max(one, two))
    if (from > to) return false
  }
  return true
}
/** Other places along a line, if the middle is not free */
const SHARES = [0.35, 0.65, 0.2, 0.8]
const covers = (a, b) => a[0] < b[1] && a[1] > b[0] && a[2] < b[3] && a[3] > b[2]
/** What a name must not hide. A symbol is more important than a line. */
function obstaclesOf(items, size) {
  const symbols = items.filter((item) => item.points.length === 1 && item.symbol !== 'text' && item.symbol !== 'dot').map(({ points: [[x, y]] }) => [x - size / 2, x + size / 2, y - size / 2, y + size / 2])
  const lines = items.filter((item) => item.points.length > 1).flatMap(({ points }) => points.slice(1).map((point, i) => [points[i], point]))
  return (box) => SYMBOL * symbols.filter((other) => covers(box, other)).length + CROSSED * lines.filter(([from, to]) => crosses(from, to, box)).length
}
/**
 * The names that fit into the visible area without an overlap. Titles come first, then objects with a value and the worst ones first, then long lines, then other objects.
 * Each name has some possible places, and the one that hides the least applies. The name of a line can also be beside a different part of it.
 * If the name does not fit, its value can still fit. The edge of the visible area cuts no name.
 * @param unit the size of one point of the screen
 * @param view the visible area, or null for all parts
 */
export function labelsOf(items, unit, size, view = null) {
  const rank = (item) => item.isTitle ? 0 : item.value ? 1 : item.symbol === 'line' ? 2 : 3
  const seen = new Set()
  const all = items.filter((item) => item.name && item.symbol !== 'dot' && !item.isWire).map((item) => {
    const isLine = item.points.length > 1
    const center = isLine ? middle(item.points) : { x: item.points[0][0], y: item.points[0][1] }
    const isTitle = item.symbol === 'text'
    const centers = isLine ? [center, ...SHARES.map((share) => middle(item.points, true, share))] : [center]
    return { id: item.id, object: item.object, name: item.name, value: item.value ?? '', isTitle, isLine, centers, rank: rank({ ...item, isTitle }), weight: item.loading?.percent ?? 100 * Math.abs((item.perUnit ?? 1) - 1), length: center.length ?? 0, key: `${item.object} ${item.name} ${item.value ?? ''}` }
  }).filter((label) => label.rank !== 2 || label.length > 20 * unit).sort((a, b) => a.rank - b.rank || (a.rank === 1 ? b.weight - a.weight : 0) || b.length - a.length || (a.id < b.id ? -1 : 1))
  const height = LINE * unit
  const placesAt = ({ x, y }, { isTitle, isLine }, width) => {
    if (isTitle) return [[x, y], [x, y - height], [x - width - 5 * unit, y], [x, y + height]]
    const [side, low] = isLine ? [7 * unit, 5 * unit] : [size * 0.6, 5 * unit]
    return [[x + side, y - low], [x - side - width, y - low], [x + side, y + low + height * 0.7], [x - side - width, y + low + height * 0.7], [x - width / 2, y + side + height], [x - width / 2, y - side - 2 * unit]]
  }
  const hides = items.length > MAX_OBSTACLES ? () => 0 : obstaclesOf(items, size)
  const inView = ([x, y]) => !view || x >= view.x && x <= view.x + view.width && y >= view.y && y <= view.y + view.height
  /** A place at the edge moves into the visible area. The name of an object outside of this area waits until the object is visible. */
  const moved = ([x, y], width) => view ? [Math.max(view.x, Math.min(view.x + view.width - width, x)), Math.max(view.y + height, Math.min(view.y + view.height, y))] : [x, y]
  const cells = new Map()
  const rowsOf = ([, , top, bottom]) => { const rows = []; for (let row = Math.floor(top / height); row <= Math.floor(bottom / height); row++) rows.push(row); return rows }
  const labels = []
  for (const label of all) {
    if (labels.length === MAX_LABELS) break
    if (seen.has(label.key)) continue
    const texts = label.value ? [[label.name, label.value], ['', label.value]] : [[label.name, '']]
    let best = null
    for (const [name, value] of texts) {
      // A value has bold letters.
      const width = ([name, value].filter(Boolean).join(' · ').length * LETTER + value.length * 1.5 + 3) * unit
      const places = label.centers.filter(({ x, y }) => inView([x, y])).flatMap((center) => placesAt(center, label, width))
      places.map((place) => moved(place, width)).forEach(([x, y], i) => {
        const box = [x, x + width, y - height, y]
        // Two names in one row need a gap. Without it, they look like one name.
        const wide = [x - 5 * unit, x + width + 5 * unit, y - height, y]
        if (rowsOf(box).some((row) => cells.get(row)?.some((other) => covers(wide, other)))) return
        const cost = hides(box) + i / 100
        if (!best || cost < best.cost) best = { x, y, box, cost, name, value }
      })
      if (best?.cost < SYMBOL) break
    }
    // A name can wait for a larger picture. It must not hide a symbol.
    if (!best || !label.isTitle && best.cost >= SYMBOL) continue
    for (const row of rowsOf(best.box)) cells.has(row) ? cells.get(row).push(best.box) : cells.set(row, [best.box])
    seen.add(label.key)
    labels.push({ id: label.id, object: label.object, isTitle: label.isTitle, x: best.x, y: best.y, name: best.name, value: best.value, text: [best.name, best.value].filter(Boolean).join(' · ') })
  }
  return labels
}

/** The point in the middle of a line or at a different share of it, the direction of the line there in degrees, and the length of its longest part. */
export function middle(points, isForward = true, share = 0.5) {
  const lengths = points.slice(1).map(([x, y], i) => Math.hypot(x - points[i][0], y - points[i][1]))
  let rest = lengths.reduce((sum, length) => sum + length, 0) * share
  let i = 0
  while (i < lengths.length - 1 && rest > lengths[i]) rest -= lengths[i++]
  const [[x, y], [a, b]] = [points[i], points[i + 1]]
  const part = lengths[i] ? rest / lengths[i] : 0
  return { length: Math.max(...lengths), x: x + (a - x) * part, y: y + (b - y) * part, angle: Math.atan2(b - y, a - x) * 180 / Math.PI + (isForward ? 0 : 180) }
}

/** Add what the pages know about the objects: the name, the type, the symbol and the state. Only a part with one point gets a symbol. */
export const describe = (items, found, classes, structure) => items.map((item) => {
  const object = found.get(item.object)
  const type = object?.type ?? ''
  const detail = structure.detailOf(item.object)
  const symbol = item.points.length > 1 ? 'line' : item.text ? 'text' : type ? symbolFor(classes, type, { ...detail, unit: found.get(detail.unitId)?.type }) : 'dot'
  return { ...item, type, name: item.text || object?.name || '', symbol, isOpen: structure.states.get(item.object) ?? false }
})

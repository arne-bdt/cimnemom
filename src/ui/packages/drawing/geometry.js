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

/** Add what the pages know about the objects: the name, the type, the symbol and the state. Only a part with one point gets a symbol. */
export const describe = (items, found, classes, structure) => items.map((item) => {
  const object = found.get(item.object)
  const type = object?.type ?? ''
  const detail = structure.detailOf(item.object)
  const symbol = item.points.length > 1 ? 'line' : item.text ? 'text' : type ? symbolFor(classes, type, { ...detail, unit: found.get(detail.unitId)?.type }) : 'dot'
  return { ...item, type, name: item.text || object?.name || '', symbol, isOpen: structure.states.get(item.object) ?? false }
})

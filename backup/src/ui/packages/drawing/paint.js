import { middle } from './geometry.js'
import { hasState } from './symbols.js'

/** The colors and the texts of a drawing. The colors are in style.css. The functions only select the name of a color. */

// [impl->dsn~ui-voltage-colors~1]
/** The groups of voltages in kV, each with its color. Groups that are frequently next to each other have a large difference in color. */
const GROUPS = [[500, 1], [360, 2], [280, 3], [180, 4], [140, 5], [90, 6], [40, 7], [0, 8]]
const SHADES = 4
/**
 * The color of each nominal voltage. The value is important and not the object: two base voltages with 380 kV get the same color.
 * Similar voltages have the same color with a different shade. All voltages of the context decide, thus the colors are equal in all its diagrams.
 */
export function voltageColors(voltages) {
  const used = new Map()
  return new Map([...new Set(voltages)].sort((a, b) => b - a).map((value) => {
    const [, color] = GROUPS.find(([least]) => value >= least) ?? GROUPS.at(-1)
    const shade = Math.min(used.get(color) ?? 0, SHADES - 1)
    used.set(color, shade + 1)
    return [value, `v${color}${shade ? ` s${shade}` : ''}`]
  }))
}

export const LOADS = [[0, 'load1', 'less than 50 %'], [50, 'load2', '50 % to 80 %'], [80, 'load3', '80 % to 100 %'], [100, 'load4', 'more than 100 %']]
/** The value 100 % satisfies the limit. */
export const isOverload = (percent) => percent > 100
export const loadColor = (percent) => LOADS.findLast(([least]) => least === 100 ? isOverload(percent) : percent >= least)?.[1] ?? 'load1'
/** The classes for the voltage, relative to the nominal voltage. The middle is grey. */
export const DEVIATIONS = [[-Infinity, 'low3', 'less than 0.90'], [0.9, 'low2', '0.90 to 0.95'], [0.95, 'low1', '0.95 to 0.98'], [0.98, 'normal', '0.98 to 1.02'], [1.02, 'high1', '1.02 to 1.05'], [1.05, 'high2', '1.05 to 1.10'], [1.1, 'high3', '1.10 or more']]
export const deviationColor = (value) => DEVIATIONS.findLast(([least]) => value >= least)[1]

const round = (value, digits = 0) => value.toLocaleString('en', { maximumFractionDigits: digits, minimumFractionDigits: digits })
const kilovolts = (value) => `${value.toLocaleString('en', { maximumFractionDigits: 2 })} kV`
export const showVoltage = kilovolts

/** The text for a loading. It names the limit, because a value without its limit is not clear. */
export const showLoading = ({ percent, value, limit, unit, count, isNominal }) =>
  `${round(percent)} %: ${round(value)} ${unit} of ${round(limit)} ${unit}, permanent limit (PATL)${count > 1 ? `, the lowest of ${count}` : ''}${isNominal ? ', calculated with the nominal voltage' : ''}`

const MODES = { loading: 'Loading', voltage: 'Voltage', supply: 'Supply' }
export const MODE_NAMES = { '': 'Voltage levels', ...MODES }
export const readMode = (mode) => MODES[mode] ? mode : ''

/** The color, the value and the lines of the tooltip for each part of the drawing. */
export function paint(items, { mode, needsFlow = false, colors, structure, results, supply }) {
  return items.map((item) => {
    const voltages = item.object ? structure.voltagesOf(item.object) : []
    const result = results?.results.get(item.object)
    const perUnit = result?.voltage ?? (item.object ? results?.voltageAt(item.object) : undefined)
    const hasSupply = supply?.hasSupply(item.object)
    const tones = voltages.map((value) => colors.get(value) ?? 'plain')
    const same = (tone) => [tone]
    const chosen = mode === 'loading' ? same(result?.loading ? loadColor(result.loading.percent) : 'plain')
      : mode === 'voltage' ? same(perUnit === undefined ? 'plain' : deviationColor(perUnit))
      : mode === 'supply' ? hasSupply === false ? same('dead') : tones : tones
    const flow = result?.flows.find(Boolean)
    const lines = [voltages.length ? [...new Set(voltages.filter(Boolean))].map(kilovolts).join(' / ') : '', hasState(item.symbol) ? item.isOpen ? 'open' : 'closed' : '',
      flow ? `${round(Math.abs(flow.p), 1)} MW, ${round(flow.q, 1)} Mvar${result.origin ? ` (${result.origin})` : ''}` : '',
      result?.loading ? showLoading(result.loading) : '', perUnit === undefined ? '' : voltages.length === 1 ? `${round(perUnit * voltages[0], 1)} kV, ${round(perUnit, 3)} of the nominal voltage` : `${round(perUnit, 3)} of the nominal voltage`, hasSupply === false ? 'no supply' : ''].filter(Boolean)
    const value = mode === 'loading' && result?.loading ? `${round(result.loading.percent)} %` : mode === 'voltage' && perUnit !== undefined && item.symbol !== 'line' ? round(perUnit, 3) : !mode && needsFlow && flow ? `${round(Math.abs(flow.p), 1)} MW` : ''
    return { ...item, voltages, tones: chosen.length ? chosen : ['plain'], lines, value, loading: result?.loading ?? null, perUnit, flow: result?.flows.length === 2 ? result.flows : null }
  })
}

/** The objects with the highest loading, or with the largest distance from the nominal voltage. Objects with the same voltage value occur one time only. */
export function highest(items, mode, count = 10) {
  const all = [...new Map(items.toSorted((a, b) => hasState(a.symbol) - hasState(b.symbol)).filter((item) => item.object && (mode === 'loading' ? item.loading : mode === 'voltage' && item.perUnit !== undefined && item.symbol !== 'line')).reverse().map((item) => [mode === 'loading' ? item.object : `${item.voltages[0]} ${round(item.perUnit, 3)}`, item])).values()]
  const size = (item) => mode === 'loading' ? item.loading.percent : Math.abs(item.perUnit - 1)
  return all.sort((a, b) => size(b) - size(a) || a.name.localeCompare(b.name, 'en') || (a.object < b.object ? -1 : 1)).slice(0, count)
}

// [impl->dsn~ui-flow~1]
const LEAST_FLOW = 0.05
/**
 * The distance between places of the drawing and the two sides of an object. The data does not tell which end of a drawn line belongs to which terminal.
 * Thus the function compares the ends with the drawn neighbours of the terminals.
 */
function readNeighbours(items, structure) {
  const places = new Map()
  const put = (id, points) => { if (id) places.set(id, [...places.get(id) ?? [], ...points]) }
  for (const item of items) put(item.object, item.points.length > 2 ? [item.points[0], item.points.at(-1)] : item.points)
  const neighbours = new Map()
  for (const terminal of structure.terminals.values()) for (const node of new Set([terminal.node, terminal.topological])) if (node) neighbours.has(node) ? neighbours.get(node).push(terminal.object) : neighbours.set(node, [terminal.object])
  const near = (terminal, own) => {
    const others = [...new Set([terminal.node, terminal.topological].flatMap((node) => neighbours.get(node) ?? []))].filter((object) => object !== own)
    const direct = [terminal.id, terminal.node, terminal.topological, ...others].flatMap((id) => places.get(id) ?? [])
    return direct.length ? direct : [structure.nodeContainer(terminal.node), ...others.map(structure.containerOf)].flatMap((container) => places.get(structure.substationOf(container)) ?? [])
  }
  const distance = ([x, y], list) => Math.min(...list.map(([a, b]) => Math.hypot(a - x, b - y)))
  /** Less than 0 if the first place belongs to the first terminal, more than 0 if it belongs to the second terminal, and 0 if it is not clear. */
  return (object, first, last) => {
    const terminals = structure.equipment.get(object) ?? []
    if (terminals.length !== 2) return 0
    const [one, two] = terminals.map((terminal) => near(terminal, object))
    const sum = (a, b) => (a.length ? distance(first, a) : 0) + (b.length ? distance(last, b) : 0)
    const difference = one.length || two.length ? sum(one, two) - (two.length ? distance(first, two) : 0) - (one.length ? distance(last, one) : 0) : 0
    return Math.abs(difference) < 1e-9 ? 0 : difference
  }
}

/** Give each circle of a transformer the color of its side. Diagrams can contain a transformer upside down. */
export function turnWindings(items, structure) {
  const sideOf = readNeighbours(items, structure)
  return items.map((item) => {
    if ((item.symbol !== 'transformer2' && item.symbol !== 'phaseShifter') || item.voltages.length !== 2 || item.tones.length !== 2) return item
    const [[x, y], angle] = [item.points[0], item.rotation * Math.PI / 180]
    const [a, b] = [Math.sin(angle) * 1e-3, -Math.cos(angle) * 1e-3]
    // The numbers of the windings and of the terminals can have a different sequence.
    const isReversed = structure.ends.get(item.object)[0].terminal === structure.equipment.get(item.object)?.[1]?.id
    const side = sideOf(item.object, [x + a, y + b], [x - a, y - b])
    return side && (side > 0) !== isReversed ? { ...item, tones: item.tones.toReversed() } : item
  })
}

/**
 * The arrows for the direction of the active power. If the neighbours give no clear answer, there is no arrow.
 */
export function arrows(items, structure) {
  const sideOf = readNeighbours(items, structure)
  return items.flatMap((item) => {
    if (item.points.length < 2 || !item.flow) return []
    const power = item.flow[0] ? item.flow[0].p : -item.flow[1].p
    const side = Math.abs(power) < LEAST_FLOW ? 0 : sideOf(item.object, item.points[0], item.points.at(-1))
    return side ? [{ id: item.id, power: Math.abs(power), ...middle(item.points, (side < 0) === (power > 0)) }] : []
  })
}

const CELLS = 160
// [impl->dsn~ui-voltage-map~1]
/**
 * A coarse picture of the voltages: the value of a cell is the mean of the near values, with more weight for a shorter distance.
 * A cell without a near value stays empty. The result has four bytes for each cell.
 */
export function heat(points, box) {
  const size = Math.max(box.width, box.height) / CELLS
  const [width, height] = [Math.max(1, Math.ceil(box.width / size)), Math.max(1, Math.ceil(box.height / size))]
  const radius = Math.round(CELLS / 12)
  const [sum, weight, nearest] = [new Float64Array(width * height), new Float64Array(width * height), new Float64Array(width * height).fill(Infinity)]
  for (const { x, y, value } of points) {
    const [cx, cy] = [(x - box.x) / size, (y - box.y) / size]
    for (let row = Math.max(0, Math.floor(cy - radius)); row < Math.min(height, cy + radius); row++) for (let column = Math.max(0, Math.floor(cx - radius)); column < Math.min(width, cx + radius); column++) {
      const square = (column + 0.5 - cx) ** 2 + (row + 0.5 - cy) ** 2
      if (square > radius * radius) continue
      const cell = row * width + column
      const own = 1 / (square + 0.5)
      sum[cell] += own * value
      weight[cell] += own
      nearest[cell] = Math.min(nearest[cell], square)
    }
  }
  const bytes = new Uint8ClampedArray(width * height * 4)
  for (let cell = 0; cell < sum.length; cell++) {
    if (!weight[cell]) continue
    const deviation = Math.max(-1, Math.min(1, (sum[cell] / weight[cell] - 1) / 0.1))
    const edge = 1 - Math.sqrt(nearest[cell]) / radius
    const [r, g, b] = deviation < 0 ? [37, 125, 224] : [220, 60, 61]
    const part = Math.min(1, Math.abs(deviation) * 2)
    bytes.set([128 + (r - 128) * part, 128 + (g - 128) * part, 128 + (b - 128) * part, 255 * Math.min(1, edge * 2) * (0.12 + 0.58 * Math.abs(deviation) ** 0.7)], cell * 4)
  }
  return { width, height, bytes, box: { x: box.x, y: box.y, width: width * size, height: height * size } }
}

/**
 * Positions of the steps in the diagram of a workflow. All sizes are in rem, and nobody stores them. The same steps always give the same picture.
 * The method is the usual one for graphs with a direction: columns, few crossings, then heights near the neighbors.
 */
// [impl->dsn~ui-workflow-diagram~1]
export const SIZE = { width: 11, height: 6.75, end: 2.75, endGap: 1.5, gap: 4.75, row: 1.5, line: 1, label: { width: 4.6, line: .87, above: .4, gap: .15, side: -1, most: [4, 3] } }
/** The same for the direction from top to bottom. The box "End" is then at the right of its step, and the space for a label is its width. */
export const DOWN = { width: 14, height: 4.25, end: 8, endGap: 1.75, gap: 3.25, row: 1.5, line: 1.5, label: { height: 2.7, letter: .44, button: 1.6, longest: 10.5, line: 1, above: .15, gap: .4, side: 1, most: [Infinity, Infinity] } }
/** How often the calculation improves the picture. More than "items" places in the columns get fewer turns, thus also the largest permitted definition is ready quickly. */
const TURNS = { crossings: 12, exchange: 20, heights: 24, items: 1500 }
const turnsOf = (name, columns) => Math.max(2, Math.round(TURNS[name] * Math.min(1, TURNS.items / columns.reduce((sum, { length }) => sum + length, 0))))

function meanOf(list, name) {
  let sum = 0
  for (const item of list) sum += item[name]
  return sum / list.length
}
const round = (value) => Math.round(value * 1000) / 1000

/** Least squares with a minimum distance: move the wanted places only as far as necessary. */
function spread(wanted, weights, distance) {
  let offset = 0
  const offsets = []
  /** Neighbors that touch each other. They move together. */
  const blocks = []
  wanted.forEach((value, index) => {
    if (index) offset += distance(index)
    offsets.push(offset)
    const block = { sum: (value - offset) * weights[index], weight: weights[index], first: index }
    while (blocks.length && blocks.at(-1).sum / blocks.at(-1).weight >= block.sum / block.weight) {
      const last = blocks.pop()
      block.sum = last.sum + block.sum
      block.weight = last.weight + block.weight
      block.first = last.first
    }
    blocks.push(block)
  })
  let present = 0
  return offsets.map((by, index) => {
    if (blocks[present + 1]?.first === index) present++
    return blocks[present].sum / blocks[present].weight + by
  })
}

/** The column of each step: the longest way from a start. */
function setColumns(items, links) {
  // The service accepts no definition with a loop. Without this limit, a loop would stop the browser.
  for (let turn = 0, isDone = false; !isDone && turn <= items.size; turn++) {
    isDone = true
    for (const { from, to } of links) if (items.get(to).column <= items.get(from).column) { items.get(to).column = items.get(from).column + 1; isDone = false }
  }
}

/** A link over more than one column gets a free place in each column between, thus it never crosses a box. */
function wayOf({ from, to }, number, items, size) {
  const way = [items.get(from)]
  for (let column = way[0].column + 1; column < items.get(to).column; column++) way.push({ id: `${number}/${column}`, isLine: true, column, up: size.line / 2, down: size.line / 2, before: [], after: [] })
  way.push(items.get(to))
  way.slice(1).forEach((item, index) => { way[index].after.push(item); item.before.push(way[index]) })
  return way
}

const setNumbers = (columns) => columns.forEach((column) => column.forEach((item, index) => { item.index = index }))
/** Two links cross if the first one starts above and ends below. This adds the ends one after the other, and counts the ends below each one in a tree of sums. */
function crossingsAfter(column, next) {
  const sums = new Int32Array(next.length + 1)
  let count = 0
  let total = 0
  for (const { after } of column) {
    for (const { index } of after) {
      count += total
      for (let place = index + 1; place > 0; place -= place & -place) count -= sums[place]
    }
    for (const { index } of after) for (let place = index + 1; place < sums.length; place += place & -place) sums[place]++
    total += after.length
  }
  return count
}
const countCrossings = (columns) => columns.slice(1).reduce((sum, next, index) => sum + crossingsAfter(columns[index], next), 0)
function crossingsBetween(list, others) {
  let count = 0
  for (const one of list) for (const other of others) if (one.index > other.index) count++
  return count
}
/** The crossings between the links of two neighbors in a column */
const crossingsOf = (a, b) => crossingsBetween(a.before, b.before) + crossingsBetween(a.after, b.after)

/** Exchange two neighbors as long as this gives fewer crossings. */
function exchange(columns) {
  for (let isBetter = true, turn = turnsOf('exchange', columns); isBetter && turn > 0; turn--) {
    isBetter = false
    for (const column of columns) for (let index = 1; index < column.length; index++) {
      const [a, b] = [column[index - 1], column[index]]
      if (crossingsOf(b, a) < crossingsOf(a, b)) { [column[index - 1], column[index]] = [b, a]; b.index = index - 1; a.index = index; isBetter = true }
    }
  }
}

/** @returns the columns in the best sequence that this found */
function sortColumns(columns) {
  const copy = () => columns.map((column) => [...column])
  setNumbers(columns)
  let best = { crossings: countCrossings(columns), columns: copy() }
  const turns = turnsOf('crossings', columns)
  for (let turn = 0; turn < turns && best.crossings; turn++) {
    const [side, sequence] = turn % 2 ? ['after', columns.toReversed()] : ['before', columns]
    for (const column of sequence) {
      for (const item of column) item.middle = item[side].length ? meanOf(item[side], 'index') : item.index
      column.sort((a, b) => a.middle - b.middle || a.index - b.index).forEach((item, index) => { item.index = index })
    }
    exchange(columns)
    const crossings = countCrossings(columns)
    if (crossings < best.crossings) best = { crossings, columns: copy() }
  }
  setNumbers(best.columns)
  return best
}

/** Each step near its neighbors, and long links straight */
function setHeights(columns, size) {
  const distance = (column) => (index) => column[index - 1].down + size.row + column[index].up
  const place = (column, wanted, weights) => spread(wanted, weights, distance(column)).forEach((y, index) => { column[index].y = y })
  for (const column of columns) place(column, column.map(() => 0), column.map(() => 1))
  const turns = turnsOf('heights', columns)
  for (let turn = 0; turn < turns; turn++) {
    const [side, sequence] = turn % 2 ? ['after', columns.toReversed()] : ['before', columns]
    for (const column of sequence) place(column, column.map((item) => item[side].length ? meanOf(item[side], 'y') : item.y), column.map((item) => item.isLine ? 8 : item[side].length || 0.1))
  }
}

/**
 * The places of the labels in the space after each column. A label starts in the middle of its arrow, or above a horizontal one.
 * With the direction to the bottom, "above" means at the right.
 * If labels overlap there, they move apart as little as necessary. The label of an arrow that starts higher stays higher, thus each one stays on its own arrow.
 */
function placeLabels(lines, links, { label }) {
  const places = links.map(() => null)
  const spaces = new Map()
  lines.forEach(([from, to], index) => {
    if (!links[index].lines) return
    const isAbove = from.y === to.y
    // On a curve, a high label would hide too much of it.
    const lineCount = Math.min(links[index].lines, label.most[isAbove ? 0 : 1])
    const half = lineCount * label.line / 2
    const wanted = isAbove ? from.y + label.side * (label.above + half) : (from.y + to.y) / 2
    if (!spaces.has(from.column)) spaces.set(from.column, [])
    spaces.get(from.column).push({ index, half, wanted, start: from.y, end: to.y, isAbove, lineCount })
  })
  for (const labels of spaces.values()) {
    labels.sort((a, b) => a.wanted - b.wanted || a.start - b.start || a.end - b.end || a.index - b.index)
    const middles = spread(labels.map(({ wanted }) => wanted), labels.map(({ isAbove }) => isAbove ? 8 : 1), (index) => labels[index - 1].half + label.gap + labels[index].half)
    labels.forEach(({ index, half, isAbove, lineCount }, number) => { places[index] = { middle: middles[number], half, isAbove, lines: lineCount } })
  }
  return places
}

/**
 * @param steps [{ id, hasEnd }] in the sequence of the definition. A step with "hasEnd" needs space below it.
 * @param links [{ from, to, lines }], where "lines" is the largest number of lines of the label. Without a label, it is 0.
 * @returns the places of the steps from left to right, the points of each link, the middle of its label or null, and the size of the complete picture
 */
export function placeSteps(steps, links, size = SIZE) {
  const items = new Map(steps.map(({ id, hasEnd }) => [id, { id, column: 0, up: size.height / 2, down: size.height / 2 + (hasEnd ? size.endGap + size.end : 0), before: [], after: [] }]))
  setColumns(items, links)
  const lines = links.map((link, number) => wayOf(link, number, items, size))
  const unsorted = []
  for (const item of new Set([...items.values(), ...lines.flat()])) (unsorted[item.column] ??= []).push(item)
  const { columns, crossings } = sortColumns(unsorted)
  setHeights(columns, size)
  const all = columns.flat()
  const labels = placeLabels(lines, links, size)
  const seen = labels.filter(Boolean)
  const top = Math.min(...all.map(({ y, up }) => y - up), ...seen.map(({ middle, half }) => middle - half))
  const x = (column) => column * (size.width + size.gap)
  return {
    crossings,
    places: new Map(all.filter(({ isLine }) => !isLine).map((item) => [item.id, { x: x(item.column), y: round(item.y - item.up - top) }])),
    ways: lines.map((way) => way.flatMap(({ column, y, isLine }, index) => {
      const [left, right] = [[x(column), round(y - top)], [x(column) + size.width, round(y - top)]]
      return isLine ? [left, right] : index ? [left] : [right]
    })),
    labels: labels.map((label, index) => label && { x: x(lines[index][0].column) + size.width + size.gap / 2, y: round(label.middle - top), height: round(2 * label.half), lines: label.lines, isAbove: label.isAbove }),
    width: x(columns.length - 1) + size.width,
    height: round(Math.max(...all.map(({ y, down }) => y + down), ...seen.map(({ middle, half }) => middle + half)) - top),
  }
}

/** The width for a label. A longer text gets a second and a third line. */
function widthOf(text, { letter, button, longest }) {
  const word = Math.max(0, ...text.split(' ').map(({ length }) => length))
  return Math.min(longest, button + letter * (text.length <= 16 ? text.length : Math.max(word, 16, text.length / 2 + 2)))
}
/**
 * The same calculation for the direction from top to bottom. The two axes change their roles.
 * @param links [{ from, to, label }]. Each arrow has a label, because the editor shows its button there.
 */
export function placeStepsDown(steps, links, size = DOWN) {
  const plan = placeSteps(steps, links.map((link) => ({ ...link, lines: widthOf(link.label, size.label) })), { ...size, width: size.height, height: size.width })
  return {
    crossings: plan.crossings,
    places: new Map([...plan.places].map(([id, { x, y }]) => [id, { x: y, y: x }])),
    ways: plan.ways.map((way) => way.map(([x, y]) => [y, x])),
    labels: plan.labels.map((label) => ({ x: label.y, y: label.x, width: label.height, height: size.label.height, lines: 3, isAbove: label.isAbove })),
    width: plan.height, height: plan.width,
  }
}

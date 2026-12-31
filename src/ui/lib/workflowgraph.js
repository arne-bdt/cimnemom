/**
 * Positions of the steps in the diagram of a workflow. All sizes are in rem, and nobody stores them. The same steps always give the same picture.
 * The method is the usual one for graphs with a direction: columns, few crossings, then heights near the neighbors.
 */
// [impl->dsn~ui-workflow-diagram~1]
export const SIZE = { width: 11, height: 6.75, end: 2.75, endGap: 1.5, gap: 4.75, row: 1.5, line: 1 }
const TURNS = { crossings: 12, exchange: 20, heights: 24 }

const mean = (list) => list.reduce((sum, value) => sum + value, 0) / list.length
const round = (value) => Math.round(value * 1000) / 1000

/** Least squares with a minimum distance: move the wanted places only as far as necessary. */
function spread(wanted, weights, distance) {
  let offset = 0
  const blocks = []
  wanted.forEach((value, index) => {
    if (index) offset += distance(index)
    let block = { sum: (value - offset) * weights[index], weight: weights[index], items: [[index, offset]] }
    while (blocks.length && blocks.at(-1).sum / blocks.at(-1).weight >= block.sum / block.weight) {
      const last = blocks.pop()
      block = { sum: last.sum + block.sum, weight: last.weight + block.weight, items: [...last.items, ...block.items] }
    }
    blocks.push(block)
  })
  const places = []
  for (const { sum, weight, items } of blocks) for (const [index, by] of items) places[index] = sum / weight + by
  return places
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
const countCrossings = (columns) => columns.reduce((sum, column) => {
  const ends = column.flatMap((item) => item.after.map((next) => next.index).sort((a, b) => a - b))
  return sum + ends.reduce((count, end, index) => count + ends.slice(index + 1).filter((other) => other < end).length, 0)
}, 0)
/** The crossings between the links of two neighbors in a column */
const crossingsOf = (a, b) => ['before', 'after'].reduce((sum, side) => sum + a[side].reduce((count, one) => count + b[side].filter((other) => one.index > other.index).length, 0), 0)

/** Exchange two neighbors as long as this gives fewer crossings. */
function exchange(columns) {
  for (let isBetter = true, turn = 0; isBetter && turn < TURNS.exchange; turn++) {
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
  for (let turn = 0; turn < TURNS.crossings && best.crossings; turn++) {
    const [side, sequence] = turn % 2 ? ['after', columns.toReversed()] : ['before', columns]
    for (const column of sequence) {
      const middle = new Map(column.map((item) => [item, item[side].length ? mean(item[side].map(({ index }) => index)) : item.index]))
      column.sort((a, b) => middle.get(a) - middle.get(b) || a.index - b.index).forEach((item, index) => { item.index = index })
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
  for (let turn = 0; turn < TURNS.heights; turn++) {
    const [side, sequence] = turn % 2 ? ['after', columns.toReversed()] : ['before', columns]
    for (const column of sequence) place(column, column.map((item) => item[side].length ? mean(item[side].map(({ y }) => y)) : item.y), column.map((item) => item.isLine ? 8 : item[side].length || 0.1))
  }
}

/**
 * @param steps [{ id, hasEnd }] in the sequence of the definition. A step with "hasEnd" needs space below it.
 * @param links [{ from, to }]
 * @returns the places of the steps from left to right, the points of each link, and the size of the complete picture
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
  const top = Math.min(...all.map(({ y, up }) => y - up))
  const x = (column) => column * (size.width + size.gap)
  return {
    crossings,
    places: new Map(all.filter(({ isLine }) => !isLine).map((item) => [item.id, { x: x(item.column), y: round(item.y - item.up - top) }])),
    ways: lines.map((way) => way.flatMap(({ column, y, isLine }, index) => {
      const [left, right] = [[x(column), round(y - top)], [x(column) + size.width, round(y - top)]]
      return isLine ? [left, right] : index ? [left] : [right]
    })),
    width: x(columns.length - 1) + size.width,
    height: round(Math.max(...all.map(({ y, down }) => y + down)) - top),
  }
}

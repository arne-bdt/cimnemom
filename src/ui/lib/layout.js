import { hasState } from './symbols.js'

/**
 * Calculate a diagram from the data of a grid. The same data always gives the same diagram, in each browser. Thus this file uses only
 * calculations with an exact standard (+, -, *, / and the square root), and it compares texts without the language of the computer.
 *
 * The data for the functions:
 *   structure  the result of readStructure
 *   infoOf     gives { name, symbol } for the identifier of an object
 */

/** The distance between two symbols. A symbol has the size 6, thus its connections are 3 from its center. */
const STEP = 10
const PORT = 3
/** The distance between two parallel lines. */
const TRACK = 3
/** The space for the names at the left of the busbars. */
const TITLES = 40
const SPACE = 30
/** A node with so many connections is a line, also if the data contains no busbar for it. */
const LEAST_FOR_BUSBAR = 6

const compareTexts = (a, b) => a < b ? -1 : a > b ? 1 : 0
/** "Line 2" is before "Line 10". */
export function compareNames(a, b) {
  const [one, two] = [a, b].map((text) => text.toUpperCase().match(/\d+|\D+/g) ?? [])
  for (let i = 0; i < Math.min(one.length, two.length); i++) {
    const isNumber = /^\d/.test(one[i]) && /^\d/.test(two[i])
    const [x, y] = isNumber ? [one[i], two[i]].map((digits) => digits.replace(/^0+(?=\d)/, '')) : [one[i], two[i]]
    const result = isNumber && x.length !== y.length ? x.length - y.length : compareTexts(x, y)
    if (result) return result
  }
  return one.length - two.length || compareTexts(a, b)
}

const SOURCES = new Set(['thermal', 'nuclear', 'hydro', 'wind', 'solar', 'battery', 'synchronous', 'source', 'network', 'equivalent', 'inverter', 'currentConverter', 'voltageConverter'])
const REACTIVE = new Set(['capacitor', 'reactor', 'staticVar', 'petersenCoil', 'groundImpedance', 'ground', 'arrester', 'potentialTransformer', 'currentTransformer', 'series', 'asynchronous'])
// [impl->dsn~diagram-order~1]
/** The place in the sequence: transformers, switches, loads, generation, compensation, and then lines and all others. */
export const groupOf = (symbol) => /^(transformer|phaseShifter)/.test(symbol) ? 0 : hasState(symbol) ? 1 : /load/i.test(symbol) ? 2 : SOURCES.has(symbol) ? 3 : REACTIVE.has(symbol) ? 4 : 5

const grouped = (list, keyOf) => {
  const groups = new Map()
  for (const item of list) { const key = keyOf(item); groups.has(key) ? groups.get(key).push(item) : groups.set(key, [item]) }
  return groups
}

/** Put parts that do not overlap into the same track. Each part has "from" and "to". The result is the number of the tracks. */
function setTracks(parts) {
  const ends = []
  for (const part of [...parts].sort((a, b) => Math.min(a.from, a.to) - Math.min(b.from, b.to) || Math.max(a.from, a.to) - Math.max(b.from, b.to) || compareTexts(a.key, b.key))) {
    const [left, right] = [Math.min(part.from, part.to), Math.max(part.from, part.to)]
    let track = ends.findIndex((end) => end < left)
    if (track < 0) track = ends.length
    ends[track] = right + 1
    part.track = track
  }
  return ends.length
}
/** Remove points that repeat, and points in the middle of a straight line. */
function clean(points) {
  const result = []
  for (const point of points) {
    const [before, last] = [result.at(-2), result.at(-1)]
    if (last && last[0] === point[0] && last[1] === point[1]) continue
    if (before && ((before[0] === last[0] && last[0] === point[0] && (last[1] - before[1]) * (point[1] - last[1]) > 0) || (before[1] === last[1] && last[1] === point[1] && (last[0] - before[0]) * (point[0] - last[0]) > 0))) result.pop()
    result.push(point)
  }
  return result
}

/** The order of the objects: first the group, then the name, then the identifier. */
const orderOf = (infoOf) => {
  const keys = new Map()
  const key = (id) => { if (!keys.has(id)) { const { name, symbol } = infoOf(id); keys.set(id, { group: groupOf(symbol), name }) } return keys.get(id) }
  return (a, b) => { const [one, two] = [key(a), key(b)]; return one.group - two.group || compareNames(one.name, two.name) || compareTexts(a, b) }
}

/** The voltage levels of each substation, from the highest voltage to the lowest. */
export function levelsOf(structure, infoOf) {
  const groups = grouped(structure.levels, (level) => structure.substationOf(level))
  const voltage = (level) => structure.voltagesOf(level)[0] ?? 0
  for (const levels of groups.values()) levels.sort((a, b) => voltage(b) - voltage(a) || compareNames(infoOf(a).name, infoOf(b).name) || compareTexts(a, b))
  return groups
}

// [impl->dsn~substation-diagram~1]
/**
 * The places of the equipment in one voltage level. The busbars are horizontal, and each bay is a tree below or above them.
 * A bay goes up if it contains the lower side of a transformer. The unit of the result is one column and one row.
 */
function planLevel(level, { structure, infoOf, order, equipmentIn, upper }) {
  const own = equipmentIn.get(level) ?? []
  const terminalsHere = (object) => structure.equipment.get(object).filter((terminal) => structure.levelOfNode(terminal.node) === level)
  const branches = own.filter((object) => { const terminals = structure.equipment.get(object); return terminals.length === 2 && terminals[0].node !== terminals[1].node && terminalsHere(object).length === 2 }).sort(order)
  const isBranch = new Set(branches)
  const busbars = own.filter((object) => infoOf(object).symbol === 'busbar').sort(order)
  const leaves = own.filter((object) => !isBranch.has(object) && !busbars.includes(object)).sort(order)
  const next = new Map()
  const link = (node, item) => next.has(node) ? next.get(node).push(item) : next.set(node, [item])
  for (const branch of branches) {
    const [a, b] = structure.equipment.get(branch)
    link(a.node, { branch, from: a, to: b })
    link(b.node, { branch, from: b, to: a })
  }
  // Each connected part needs a busbar. If the data contains none, the node with the most connections becomes a line.
  const buses = new Map()
  const free = []
  for (const busbar of busbars) { const node = structure.equipment.get(busbar)[0]?.node; node && !buses.has(node) ? buses.set(node, busbar) : free.push(busbar) }
  const count = new Map()
  for (const object of [...branches, ...leaves]) for (const { node } of terminalsHere(object)) if (node) count.set(node, (count.get(node) ?? 0) + 1)
  for (const node of [...count.keys()].filter((item) => count.get(item) >= LEAST_FOR_BUSBAR && !buses.has(item)).sort((a, b) => compareNames(infoOf(a).name, infoOf(b).name) || compareTexts(a, b))) buses.set(node, node)
  const parents = new Map()
  /** Find the shortest way from the busbars to all other nodes. */
  const visit = (starts) => {
    for (const start of starts) parents.set(start, null)
    const queue = [...starts]
    for (const node of queue) for (const { branch, from, to } of next.get(node) ?? []) if (!parents.has(to.node)) { parents.set(to.node, { branch, node, from, to }); queue.push(to.node) }
  }
  visit([...buses.keys()])
  for (const node of [...count.keys()].filter((item) => !parents.has(item)).sort((a, b) => count.get(b) - count.get(a) || compareNames(infoOf(a).name, infoOf(b).name) || compareTexts(a, b))) {
    if (parents.has(node)) continue
    buses.set(node, node)
    visit([node])
  }

  const inTree = new Set([...parents.values()].filter(Boolean).map((parent) => parent.branch))
  const children = new Map()
  const add = (node, child) => children.has(node) ? children.get(node).push(child) : children.set(node, [child])
  for (const [node, parent] of parents) if (parent) add(parent.node, { object: parent.branch, terminal: parent.from, below: node, other: parent.to })
  const depths = new Map()
  const depthOf = (node) => { if (!depths.has(node)) depths.set(node, parents.get(node) ? depthOf(parents.get(node).node) + 1 : 0); return depths.get(node) }
  // A branch that closes a loop hangs below the node with the larger depth, for example the second disconnector of a double busbar.
  for (const branch of branches) if (!inTree.has(branch)) {
    const [a, b] = structure.equipment.get(branch)
    const [high, low] = depthOf(a.node) <= depthOf(b.node) ? [a, b] : [b, a]
    const isShort = !buses.has(low.node) && depthOf(high.node) < depthOf(low.node)
    if (buses.has(low.node) || isShort) add(isShort ? low.node : high.node, { object: branch, terminal: high, other: low, isLoop: true, isShort })
    else add(low.node, { object: branch, terminal: low, other: high, isLoop: true })
  }
  const loose = []
  const isUsed = new Set([...leaves, ...free].flatMap((object) => terminalsHere(object).slice(0, 1).map(({ node }) => node)))
  joinChains(children, parents, isUsed)
  for (const object of [...leaves, ...free]) {
    const terminals = terminalsHere(object)
    const terminal = terminals.find(({ node }) => node)
    terminal ? add(terminal.node, { object, terminal }) : loose.push({ object, terminal: null })
  }
  // The first leaf of a tree decides its place.
  const isBefore = (a, b) => (a.isShort ?? false) - (b.isShort ?? false) || order(a.first, b.first)
  const finish = (child) => {
    child.children = (child.below ? children.get(child.below) ?? [] : []).map(finish).sort(isBefore)
    // A loop is only a detail of its bay, thus it does not decide.
    child.first = child.children.find((item) => !item.isLoop)?.first ?? child.object
    child.goesUp = upper.get(child.object)?.has(level) || child.children.some((item) => item.goesUp)
    return child
  }
  const trees = [...buses.keys()].flatMap((bus) => (children.get(bus) ?? []).map((child) => ({ ...finish(child), bus }))).sort(isBefore)
  const nodes = new Map([...buses.keys()].map((node, row) => [node, { bus: row }]))
  const places = []
  const width = { up: 0, down: 0 }
  const depth = { up: 0, down: 0 }
  const put = (child, node, row, side) => {
    const column = width[side]
    // A short loop is next to the branch that leads to its node.
    const own = child.isShort ? row - 1 : row
    for (const [i, part] of (child.chain ?? []).entries()) {
      places.push({ object: part.branch, terminal: part.from, other: part.to, column, row: i + 1, side, isBranch: true })
      nodes.set(part.node, { column, row: i + 1, side })
    }
    depth[side] = Math.max(depth[side], own)
    places.push({ object: child.object, terminal: child.terminal, other: child.other, column, row: own, side, isLoop: child.isLoop, isBranch: Boolean(child.other) })
    if (child.below) nodes.set(child.below, { column, row, side })
    if (!child.children.length) { width[side]++; return }
    if (child.children[0].isShort) width[side]++
    for (const item of child.children) put(item, child.below, row + 1, side)
  }
  for (const tree of trees) put(tree, tree.bus, 1, tree.goesUp ? 'up' : 'down')
  for (const item of loose) { places.push({ ...item, column: width.down++, row: 1, side: 'down' }); depth.down = Math.max(depth.down, 1) }
  return { level, places, nodes, buses: [...buses], columns: Math.max(width.up, width.down, 3), up: depth.up, down: depth.down, terminals: count }
}

/**
 * A bay can have two ways to the busbars, for example with two breakers. Then one way is a bay without other equipment, and a loop connects its end.
 * Draw this way next to the bay. The loop then contains the switches of the way in "chain", from the busbar to the loop.
 */
function joinChains(children, parents, isUsed) {
  const loops = [...children].flatMap(([node, list]) => list.filter((child) => child.isLoop).map((child) => ({ node, child })))
  const uses = new Map()
  for (const { node, child } of loops) { const far = child.isShort ? child.terminal.node : child.other.node; for (const item of [node, far]) uses.set(item, (uses.get(item) ?? 0) + 1) }
  for (const { node, child } of loops) {
    const far = child.isShort ? child.terminal.node : child.other.node
    const chain = []
    let at = far
    while (at !== node && parents.get(at) && !isUsed.has(at) && (uses.get(at) ?? 0) === (at === far ? 1 : 0) && (children.get(at)?.length ?? 0) === (at === far ? 0 : 1)) { chain.unshift(at); at = parents.get(at).node }
    if (!chain.length || parents.get(at)) continue
    children.set(at, children.get(at).filter((item) => item.below !== chain[0]))
    child.chain = chain.map((item) => ({ ...parents.get(item), node: item }))
    // The connection to the way is at the top of the symbol, and the connection to the bay is at its bottom.
    if (!child.isShort) [child.terminal, child.other] = [child.other, child.terminal]
  }
}

/**
 * The drawing of one substation. Its left upper corner is (0, 0).
 * The result contains "exits": the ends of the lines that leave the substation.
 */
export function drawSubstation(substation, levels, data) {
  const { structure, infoOf } = data
  const order = orderOf(infoOf)
  const objects = new Set(levels.flatMap((level) => data.equipmentIn.get(level) ?? []))
  // An object with more than one voltage level is in the highest one. The other levels only have its connection.
  const [home, upper] = [new Map(), new Map()]
  for (const object of objects) {
    const found = levels.filter((level) => structure.equipment.get(object).some((terminal) => structure.levelOfNode(terminal.node) === level) || structure.levelOf(structure.containerOf(object)) === level)
    home.set(object, found[0])
    if (found.length > 1) upper.set(object, new Set(found.slice(1)))
  }
  const plans = levels.map((level) => planLevel(level, { ...data, order, upper })).filter((plan) => plan.places.length || plan.buses.length)
  const items = [{ object: substation, points: [[0, 0]], text: infoOf(substation).name }]
  const exits = []
  const columns = Math.max(3, ...plans.map((plan) => plan.columns))
  // The bays above the busbars are half a step to the right. Thus they never meet a connection that comes down from a higher level.
  const x = (column, side) => TITLES + column * STEP + (side === 'up' ? STEP : STEP / 2)
  const right = TITLES + columns * STEP + STEP

  // The connections between the levels, and the lines that leave the substation, first need their horizontal parts.
  const links = []
  const seats = new Map(plans.flatMap((plan, i) => plan.places.map((place) => [`${place.object} ${i}`, place])))
  plans.forEach((plan, i) => {
    const mains = plan.places.filter((place) => home.get(place.object) === plan.level && !place.isBranch)
    for (const place of mains) {
      const others = plans.flatMap((other, k) => k !== i && upper.get(place.object)?.has(other.level) ? [{ k, seat: seats.get(`${place.object} ${k}`) }] : []).filter(({ seat }) => seat)
      others.forEach(({ k, seat }, n) => links.push({ key: `${place.object} ${k}`, object: place.object, terminal: seat.terminal, i, k, from: x(place.column, place.side) + (others.length > 1 ? n * 2 - (others.length - 1) : 0), to: x(seat.column, seat.side) }))
      if (data.isLine(place.object)) links.push({ key: place.object, object: place.object, terminal: place.terminal, i, k: -1, from: x(place.column, place.side), to: x(place.column, place.side), isExit: true })
    }
  })
  const last = plans.length - 1
  const lanes = links.filter((link) => (link.isExit ? link.i < last : link.k !== link.i + 1))
  lanes.sort((a, b) => compareTexts(a.key, b.key)).forEach((link, n) => { link.lane = right + (n + 1) * TRACK })
  /** The horizontal parts between the level i and the next level. */
  const channels = plans.map(() => [])
  for (const link of links) {
    if (link.lane === undefined) { if (!link.isExit) channels[link.i].push(link.start = { key: link.key, from: link.from, to: link.to }) }
    else {
      channels[link.i].push(link.start = { key: link.key, from: link.from, to: link.lane })
      if (!link.isExit) channels[link.k - 1]?.push(link.end = { key: `${link.key} end`, from: link.lane, to: link.to })
    }
  }

  let y = STEP
  const tops = []
  const channelTops = []
  plans.forEach((plan, i) => {
    tops[i] = y + plan.up * STEP + STEP / 2
    y = tops[i] + (plan.buses.length - 1) * STEP / 2 + plan.down * STEP + STEP
    channelTops[i] = y
    y += (setTracks(channels[i]) + 1) * TRACK
  })
  const bottom = y
  const trackY = (i, part) => channelTops[i] + part.track * TRACK
  /** The part of a connection that is between the levels. */
  const pathOf = (link) => [...link.isExit ? [] : [[link.from, link.fromY]], ...link.lane === undefined ? link.isExit ? [] : [[link.from, trackY(link.i, link.start)], [link.to, trackY(link.i, link.start)]]
    : [[link.from, trackY(link.i, link.start)], [link.lane, trackY(link.i, link.start)], ...link.isExit ? [] : [[link.lane, trackY(link.k - 1, link.end)], [link.to, trackY(link.k - 1, link.end)]]]]

  plans.forEach((plan, i) => {
    const busY = (row) => tops[i] + row * STEP / 2
    const lastBus = busY(Math.max(0, plan.buses.length - 1))
    /** The center of a row. The rows above the busbars count up. */
    const rowY = (row, side) => side === 'up' ? tops[i] - row * STEP : lastBus + row * STEP
    const nodeAt = (node) => { const place = plan.nodes.get(node); return !place ? null : place.bus !== undefined ? { y: busY(place.bus), isBus: true } : { x: x(place.column, place.side), y: rowY(place.row, place.side) + (place.side === 'up' ? -STEP / 2 : STEP / 2) } }
    const voltage = structure.voltagesOf(plan.level)[0]
    items.push({ object: plan.level, points: [[0, tops[i] + 1]], text: `${infoOf(plan.level).name}${voltage ? ` (${voltage} kV)` : ''}` })
    plan.buses.forEach(([, object], row) => items.push({ object, points: [[TITLES, busY(row)], [TITLES + plan.columns * STEP, busY(row)]] }))
    let turns = 0
    const wire = (terminal, start, isSide, before = []) => {
      const target = terminal?.node && nodeAt(terminal.node)
      if (!target) { if (before.length) items.push({ object: terminal.id, points: before }); return }
      const [px, py] = start
      // The connection to a node in a different bay is a little lower, thus two such connections are not on the same line.
      const isFar = !target.isBus && Math.abs(target.x - px) > STEP * 1.5
      if (isFar) {
        const height = target.y + (py < target.y ? -1 : 1) * (0.5 + turns++ % 3 * 0.5)
        const side = isSide ? [[px, py], [px, py + isSide * 1.5], [px + STEP / 2 - 1, py + isSide * 1.5], [px + STEP / 2 - 1, height]] : [[px, py], [px, height]]
        items.push({ object: terminal.id, points: clean([...before, ...side, [target.x, height], [target.x, target.y]]) })
        return
      }
      items.push({ object: terminal.id, points: clean([...before, ...isSide ? [[px, py], [px, py + isSide * 1.5], [px + STEP / 2 - 1, py + isSide * 1.5], [px + STEP / 2 - 1, target.y], ...target.isBus ? [] : [[target.x, target.y]]] : [[px, py], [px, target.y], ...target.isBus ? [] : [[target.x, target.y]]]]) })
    }
    for (const place of plan.places) {
      const [cx, cy] = [x(place.column, place.side), rowY(place.row, place.side)]
      const down = place.side === 'up' ? -1 : 1
      const start = [cx, cy - down * PORT]
      const isHome = home.get(place.object) === plan.level
      if (!isHome) {
        // Only the connection of an object in a higher level.
        const link = links.find((item) => item.object === place.object && item.k === i)
        wire(place.terminal, [cx, cy], 0, link ? [...pathOf(link), [cx, cy]] : [])
        continue
      }
      if (data.isLine(place.object) && !place.isBranch) { const link = links.find((item) => item.object === place.object && item.isExit); link.y = cy - PORT; wire(place.terminal, [cx, cy - PORT]); continue }
      items.push({ object: place.object, points: [[cx, cy]], rotation: place.side === 'up' ? 180 : 0 })
      wire(place.terminal, start)
      if (place.other) {
        const target = nodeAt(place.other.node)
        const end = [cx, cy + down * PORT]
        wire(place.other, end, target && (target.y - end[1]) * down < 0 ? down : 0)
      }
      for (const link of links) if (link.object === place.object && link.i === i && !link.isExit) link.fromY = cy + PORT - 0.5
    }
    for (const [node, place] of plan.nodes) if (place.bus === undefined && plan.terminals.get(node) > 2) { const at = nodeAt(node); items.push({ object: node, points: [[at.x, at.y]] }) }
  })
  for (const link of links) if (link.isExit) {
    const end = [link.lane ?? link.from, bottom]
    exits.push({ object: link.object, terminal: link.terminal, x: end[0], points: clean([[link.from, link.y], ...pathOf(link), end]) })
  }
  return { items, exits, width: right + (lanes.length + 1) * TRACK, height: bottom }
}

const ROUNDS = 150
// [impl->dsn~grid-diagram~1]
/**
 * Places for the substations if the data contains no positions. Connected substations pull each other, and all substations push each other.
 * The start is a square with the sequence of the neighbors, and it does not depend on chance.
 * @returns a list of [x, y] for the places 0 to count - 1
 */
export function spread(count, edges) {
  const near = Array.from({ length: count }, () => new Set())
  for (const [a, b] of edges) if (a !== b) { near[a].add(b); near[b].add(a) }
  const sequence = []
  const seen = new Set()
  const byDegree = Array.from({ length: count }, (_, i) => i).sort((a, b) => near[b].size - near[a].size || a - b)
  for (const start of byDegree) {
    if (seen.has(start)) continue
    seen.add(start)
    const queue = [start]
    for (const node of queue) for (const other of [...near[node]].sort((a, b) => a - b)) if (!seen.has(other)) { seen.add(other); queue.push(other) }
    sequence.push(...queue)
  }
  const points = new Array(count)
  // A square spiral: the neighbors in the sequence are also neighbors in the area.
  let [px, py, dx, dy] = [0, 0, 1, 0]
  let [run, done, turns] = [1, 0, 0]
  for (const node of sequence) {
    points[node] = [px, py]
    px += dx; py += dy
    if (++done === run) { done = 0; [dx, dy] = [-dy, dx]; if (++turns % 2 === 0) run++ }
  }
  const pairs = near.flatMap((others, a) => [...others].filter((b) => b > a).map((b) => [a, b]))
  const REACH = 5
  for (let round = 0; round < ROUNDS; round++) {
    const forces = points.map(() => [0, 0])
    const cells = grouped(points.map((_, i) => i), (i) => `${Math.floor(points[i][0] / REACH)} ${Math.floor(points[i][1] / REACH)}`)
    points.forEach(([ax, ay], a) => {
      const [cx, cy] = [Math.floor(ax / REACH), Math.floor(ay / REACH)]
      for (let i = -1; i <= 1; i++) for (let k = -1; k <= 1; k++) for (const b of cells.get(`${cx + i} ${cy + k}`) ?? []) {
        if (a === b) continue
        const [x, y] = [ax - points[b][0], ay - points[b][1]]
        const square = Math.max(0.01, x * x + y * y)
        if (square < REACH * REACH) { forces[a][0] += x / square; forces[a][1] += y / square }
      }
    })
    for (const [a, b] of pairs) {
      const [x, y] = [points[b][0] - points[a][0], points[b][1] - points[a][1]]
      const pull = Math.sqrt(x * x + y * y) * 0.5
      forces[a][0] += x * pull; forces[a][1] += y * pull; forces[b][0] -= x * pull; forces[b][1] -= y * pull
    }
    const most = 1.5 * (1 - round / ROUNDS) + 0.02
    points.forEach((point, i) => {
      const [x, y] = forces[i]
      const length = Math.sqrt(x * x + y * y)
      if (length) { const part = Math.min(length, most) / length; point[0] += x * part; point[1] += y * part }
    })
  }
  return points
}

/** Move each place to its own cell of a table. The result has no two places in the same cell, and no empty rows or columns. */
export function toCells(points, density = 2) {
  if (!points.length) return []
  const [left, top] = [0, 1].map((axis) => points.reduce((least, point) => Math.min(least, point[axis]), Infinity))
  const size = Math.max(...[0, 1].map((axis) => points.reduce((most, point) => Math.max(most, point[axis]), -Infinity) - [left, top][axis])) || 1
  const cells = Math.max(1, Math.ceil(Math.sqrt(points.length) * density))
  const taken = new Set()
  const placed = points.map(([x, y]) => {
    const [cx, cy] = [Math.round((x - left) / size * cells), Math.round((y - top) / size * cells)]
    for (let ring = 0; ; ring++) {
      let best = null
      for (let i = -ring; i <= ring; i++) for (let k = -ring; k <= ring; k++) {
        if (Math.max(Math.abs(i), Math.abs(k)) !== ring || taken.has(`${cx + i} ${cy + k}`)) continue
        if (!best || i * i + k * k < best[2]) best = [cx + i, cy + k, i * i + k * k]
      }
      if (best) { taken.add(`${best[0]} ${best[1]}`); return best }
    }
  })
  const [columns, rows] = [0, 1].map((axis) => new Map([...new Set(placed.map((cell) => cell[axis]))].sort((a, b) => a - b).map((value, i) => [value, i])))
  return placed.map(([column, row]) => ({ column: columns.get(column), row: rows.get(row) }))
}

/** The places of the vertices: the known positions, and for the others the mean of their neighbors or a calculated place. */
function placesOf(vertices, edges, positions, density) {
  const known = vertices.map((vertex) => positions?.get(vertex) ?? null)
  // Positions for a small part of the substations give no useful picture.
  if (known.filter(Boolean).length < Math.max(2, vertices.filter((vertex) => !vertex.startsWith('node ')).length / 2)) return toCells(spread(vertices.length, edges), density)
  const near = vertices.map(() => [])
  for (const [a, b] of edges) { near[a].push(b); near[b].push(a) }
  for (let round = 0; round < 20; round++) for (let i = 0; i < vertices.length; i++) {
    if (known[i]) continue
    const others = near[i].map((other) => known[other]).filter(Boolean)
    if (others.length) known[i] = [others.reduce((sum, point) => sum + point[0], 0) / others.length, others.reduce((sum, point) => sum + point[1], 0) / others.length]
  }
  const corner = known.filter(Boolean).reduce(([x, y], point) => [Math.min(x, point[0]), Math.max(y, point[1])], [Infinity, -Infinity])
  return toCells(known.map((point) => point ?? corner), density)
}

/**
 * The complete diagram.
 * @param options substations: the selected substations, or null for all. isDetailed: draw the equipment, and not only the substations.
 *   positions: a map from a substation to [x, y], where y becomes larger to the south
 * @returns {{ object: string, points: number[][], rotation?: number, text?: string }[]}
 */
export function drawGrid(structure, infoOf, { substations = null, isDetailed = false, positions = null }) {
  const order = orderOf(infoOf)
  const levels = levelsOf(structure, infoOf)
  const byName = (a, b) => compareNames(infoOf(a).name, infoOf(b).name) || compareTexts(a, b)
  const wanted = [...new Set(substations ?? structure.substations)].sort(byName)
  const isWanted = new Set(wanted)
  const placeOf = (terminal) => structure.substationOf(structure.nodeContainer(terminal.node)) ?? structure.substationOf(structure.containerOf(terminal.object))
  const objects = [...structure.equipment.keys()]
  // An object with two different ends connects two places: two substations, or a substation and a node outside.
  const lines = []
  for (const object of objects) {
    const terminals = structure.equipment.get(object)
    if (terminals.length !== 2) continue
    const ends = terminals.map((terminal) => placeOf(terminal) ?? (terminal.node ? `node ${terminal.node}` : null))
    if (ends[0] !== ends[1] || (isLineSymbol(infoOf(object).symbol) && ends[0])) lines.push({ object, terminals, ends })
  }
  const outside = (end) => end?.startsWith('node ')
  // From a selected substation, a line goes to its neighbor also through nodes outside. A node outside with one line only is the end of the grid.
  const shown = lines.filter(({ ends }) => ends.some((end) => isWanted.has(end) || (!substations && outside(end))) && ends.every((end) => isWanted.has(end) || outside(end) || !end || isDetailed))
  const uses = new Map()
  for (const { ends } of shown) for (const end of ends) if (outside(end)) uses.set(end, (uses.get(end) ?? 0) + 1)
  const nodes = [...uses.keys()].filter((end) => !isDetailed || uses.get(end) > 1).sort((a, b) => byName(a.slice(5), b.slice(5)))
  const vertices = [...wanted, ...nodes]
  const index = new Map(vertices.map((vertex, i) => [vertex, i]))
  shown.sort((a, b) => order(a.object, b.object))
  const edges = shown.filter(({ ends }) => ends.every((end) => index.has(end)) && ends[0] !== ends[1])
  const cells = placesOf(vertices, edges.map(({ ends }) => ends.map((end) => index.get(end))), positions, isDetailed && vertices.length < 40 ? 1.2 : 2)
  return isDetailed ? detailed() : overview()

  function overview() {
    const size = 2 * STEP
    const at = (end) => { const cell = cells[index.get(end)]; return [cell.column * size, cell.row * size] }
    const parallel = grouped(edges, ({ ends }) => [...ends].sort(compareTexts).join(' '))
    const result = vertices.map((vertex) => ({ object: outside(vertex) ? vertex.slice(5) : vertex, points: [at(vertex)] }))
    for (const group of parallel.values()) group.forEach(({ object, ends }, i) => {
      const [a, b] = ends.map(at)
      // Parallel lines have the same ends, and their middles are next to each other.
      const shift = (i - (group.length - 1) / 2) * TRACK * (compareTexts(...ends) < 0 ? 1 : -1)
      const [x, y] = [b[0] - a[0], b[1] - a[1]]
      const length = Math.sqrt(x * x + y * y)
      const round = (value) => Math.round(value * 10) / 10
      const bend = (part) => [round(a[0] + x * part - y / length * shift), round(a[1] + y * part + x / length * shift)]
      result.push({ object, points: shift ? [a, bend(0.25), bend(0.75), b] : [a, b] })
    })
    return result
  }

  function detailed() {
    const equipmentIn = new Map()
    for (const object of objects) {
      const found = new Set(structure.equipment.get(object).map((terminal) => structure.levelOfNode(terminal.node)).filter(Boolean))
      if (!found.size) { const level = structure.levelOf(structure.containerOf(object)); if (level) found.add(level) }
      for (const level of found) equipmentIn.has(level) ? equipmentIn.get(level).push(object) : equipmentIn.set(level, [object])
    }
    const isLine = (object) => leaving.has(object)
    const leaving = new Set(lines.filter(({ ends }) => ends[0] !== ends[1]).map(({ object }) => object))
    const boxes = vertices.map((vertex) => outside(vertex) ? { items: [{ object: vertex.slice(5), points: [[0, 0]] }], exits: [], width: 2, height: 2, isNode: true }
      : drawSubstation(vertex, levels.get(vertex) ?? [], { structure, infoOf, equipmentIn, isLine }))
    // The routes go through the space below the rows and at the left of the columns.
    const [columns, rows] = ['column', 'row'].map((axis) => cells.reduce((most, cell) => Math.max(most, cell[axis] + 1), 0))
    const [below, beside] = [rows, columns + 1].map((length) => Array.from({ length }, () => []))
    const routes = []
    const ends = boxes.map(() => new Map())
    boxes.forEach((box, i) => box.exits.forEach((exit) => ends[i].set(exit.object, exit)))
    for (const { object, ends: [one, two] } of edges) {
      const [a, b] = [index.get(one), index.get(two)]
      if ((!ends[a].has(object) && !boxes[a].isNode) || (!ends[b].has(object) && !boxes[b].isNode)) continue
      const [from, to] = [cells[a], cells[b]]
      const route = { object, a, b, first: { key: object, from: from.column, to: to.column } }
      if (from.row === to.row) below[from.row].push(route.first)
      else {
        const gap = to.column > from.column ? from.column + 1 : from.column
        route.side = { key: object, from: from.row, to: to.row }
        route.gap = gap
        route.first.to = gap
        route.second = { key: `${object} end`, from: gap, to: to.column }
        below[from.row].push(route.first); beside[gap].push(route.side); below[to.row].push(route.second)
      }
      routes.push(route)
    }
    // Columns are not exact enough to share a track, because two lines can end in the same column. Thus the part ends one column later.
    const heights = below.map((parts) => (setTracks(parts) + 2) * TRACK)
    const widths = beside.map((parts) => (setTracks(parts) + 1) * TRACK)
    const most = (axis, size, length) => { const result = new Array(length).fill(0); boxes.forEach((box, i) => { result[cells[i][axis]] = Math.max(result[cells[i][axis]], box[size]) }); return result }
    const [columnWidths, rowHeights] = [most('column', 'width', columns), most('row', 'height', rows)]
    const lefts = []
    const gaps = []
    let x = 0
    for (let i = 0; i <= columns; i++) { gaps[i] = x; x += widths[i] + SPACE; lefts[i] = x; x += columnWidths[i] ?? 0 }
    const tops = []
    let y = 0
    for (let i = 0; i < rows; i++) { tops[i] = y; y += rowHeights[i] + heights[i] + SPACE }
    const result = []
    const origin = (i) => [lefts[cells[i].column], tops[cells[i].row] + (boxes[i].isNode ? rowHeights[cells[i].row] : 0)]
    boxes.forEach((box, i) => { const [ox, oy] = origin(i); for (const item of box.items) result.push({ ...item, points: item.points.map(([px, py]) => [px + ox, py + oy]) }) })
    const pathOf = (i, object) => { const [ox, oy] = origin(i); return boxes[i].isNode ? [[ox, oy]] : ends[i].get(object).points.map(([px, py]) => [px + ox, py + oy]) }
    const trackY = (row, part) => tops[row] + rowHeights[row] + (part.track + 1) * TRACK
    const drawn = new Set()
    for (const route of routes) {
      const [start, end] = [pathOf(route.a, route.object), pathOf(route.b, route.object)]
      const y1 = trackY(cells[route.a].row, route.first)
      const middle = route.side ? (() => { const gx = gaps[route.gap] + (route.side.track + 1) * TRACK; const y2 = trackY(cells[route.b].row, route.second); return [[start.at(-1)[0], y1], [gx, y1], [gx, y2], [end.at(-1)[0], y2]] })()
        : [[start.at(-1)[0], y1], [end.at(-1)[0], y1]]
      result.push({ object: route.object, points: clean([...start, ...middle, ...end.toReversed()]) })
      drawn.add(route.object)
    }
    // The other end is not in this diagram.
    boxes.forEach((box, i) => box.exits.forEach((exit) => { if (!drawn.has(exit.object)) result.push({ object: exit.object, points: pathOf(i, exit.object) }) }))
    return result
  }
}
const isLineSymbol = (symbol) => symbol === 'line' || symbol === 'circle'

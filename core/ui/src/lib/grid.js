/** The small drawing of a grid: its substations, the lines between them, and the switches at the ends of each line. It needs only some properties. */

export const PROPERTIES = ['Terminal.ConductingEquipment', 'Terminal.ConnectivityNode', 'ConnectivityNode.ConnectivityNodeContainer', 'Bay.VoltageLevel', 'VoltageLevel.Substation',
  'Switch.normalOpen', 'Switch.open', 'Equipment.inService', 'ACDCTerminal.connected', 'IdentifiedObject.name']

/**
 * @param substations the objects of the class Substation
 * @param values      for each property, the objects and their value
 * @returns places: { id, name, isSubstation }. lines: { id, name, isOut, ends: [{ place, isOpen, switch }, ..] }
 */
export function readGrid(substations, values) {
  const of = (property) => values[property] ?? {}
  const name = (id) => of('IdentifiedObject.name')[id] ?? ''
  const isSwitch = (id) => id in of('Switch.normalOpen') || id in of('Switch.open')
  const known = new Set(substations.map(({ id }) => id))
  const equipment = new Map()
  const nodes = new Map()
  for (const [terminal, object] of Object.entries(of('Terminal.ConductingEquipment'))) {
    const node = of('Terminal.ConnectivityNode')[terminal]
    if (!node) continue
    equipment.set(object, [...equipment.get(object) ?? [], { terminal, node }])
    nodes.set(node, [...nodes.get(node) ?? [], object])
  }
  const isOut = (id) => of('Equipment.inService')[id] === 'false' || equipment.get(id).some(({ terminal }) => of('ACDCTerminal.connected')[terminal] === 'false')
  const isOpen = (id) => of('Switch.open')[id] === 'true' || isOut(id)

  /** The substation of a node. A node outside of all substations is a place of its own, for example where three lines meet. */
  function placeOf(node) {
    const container = of('ConnectivityNode.ConnectivityNodeContainer')[node]
    const level = of('Bay.VoltageLevel')[container] ?? container
    const found = of('VoltageLevel.Substation')[level] ?? container
    return known.has(found) ? found : node
  }

  /** Go from the end of a line through the switches, until different equipment is there. */
  function endOf(line, node) {
    const switches = []
    const seen = new Set([node])
    let isConnected = false
    for (const next of seen) {
      for (const object of nodes.get(next)) {
        if (object === line || switches.includes(object)) continue
        if (!isSwitch(object)) { isConnected = true; continue }
        switches.push(object)
        if (!isOpen(object)) equipment.get(object).forEach((end) => seen.add(end.node))
      }
    }
    const open = isConnected ? undefined : switches.find(isOpen)
    const shown = open ?? switches[0]
    return { place: placeOf(node), isOpen: Boolean(open), switch: shown ? { id: shown, name: name(shown) } : null }
  }

  const lines = [...equipment].filter(([id, ends]) => !isSwitch(id) && ends.some(({ node }) => placeOf(node) !== placeOf(ends[0].node))).map(([id, ends]) => {
    const other = ends.find(({ node }) => placeOf(node) !== placeOf(ends[0].node))
    return { id, name: name(id), isOut: isOut(id), ends: [endOf(id, ends[0].node), endOf(id, other.node)] }
  })
  const points = new Set(lines.flatMap(({ ends }) => ends.map(({ place }) => place)).filter((place) => !known.has(place)))
  return { places: [...substations.map(({ id, name: own }) => ({ id, name: own ?? '', isSubstation: true })), ...[...points].map((id) => ({ id, name: '', isSubstation: false }))], lines }
}

export const isInterrupted = (line) => line.isOut || line.ends.some(({ isOpen }) => isOpen)

/**
 * Positions between 0 and 1, so that the distance of two places follows the number of lines between them.
 * The same grid always gives the same drawing, and the state of a switch has no effect.
 */
export function layout({ places, lines }, rounds = 150) {
  const index = new Map(places.map(({ id }, i) => [id, i]))
  const neighbours = places.map(() => new Set())
  for (const { ends: [one, other] } of lines) {
    neighbours[index.get(one.place)].add(index.get(other.place))
    neighbours[index.get(other.place)].add(index.get(one.place))
  }
  const distances = places.map((_, start) => {
    const found = new Map([[start, 0]])
    for (const [place, distance] of found) for (const next of neighbours[place]) if (!found.has(next)) found.set(next, distance + 1)
    return places.map((_, i) => found.get(i) ?? Math.sqrt(places.length) + 1)
  })
  let points = places.map((_, i) => { const angle = 2 * Math.PI * i / places.length - Math.PI / 2; return [Math.cos(angle), Math.sin(angle)] })
  for (let round = 0; round < rounds; round++) {
    points = points.map(([x, y], i) => {
      let [sumX, sumY, sum] = [0, 0, 0]
      points.forEach(([otherX, otherY], j) => {
        if (i === j) return
        const wanted = distances[i][j]
        const present = Math.hypot(x - otherX, y - otherY) || 1e-6
        const weight = 1 / wanted ** 2
        sumX += weight * (otherX + (x - otherX) * wanted / present)
        sumY += weight * (otherY + (y - otherY) * wanted / present)
        sum += weight
      })
      return sum ? [sumX / sum, sumY / sum] : [x, y]
    })
  }
  const range = (axis) => { const all = points.map((point) => point[axis]); return [Math.min(...all), Math.max(...all) - Math.min(...all)] }
  let axes = [0, 1]
  // A screen is wide, so the longer side is horizontal.
  if (range(1)[1] > range(0)[1] * 1.2) axes = [1, 0]
  const [[left, width], [top, height]] = axes.map(range)
  const scale = (value, start, size) => size < 1e-3 ? 0.5 : (value - start) / size
  return new Map(places.map(({ id }, i) => [id, { x: scale(points[i][axes[0]], left, width), y: scale(points[i][axes[1]], top, height) }]))
}

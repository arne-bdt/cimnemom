/** The connectivity nodes at the 135 kV level of Storfors. The busbars are first, thus they always have the lowest numbers. */
export const NODES = ['AT131_A130_STORF', 'AT131_C130_STORF', '$BUS_477', '$BUS_476', '$BUS_155', '$BUS_479', '$BUS_478', '$BUS_157', '$BUS_481', '$BUS_480', '$BUS_89', '$BUS_825']
const [A130, C130] = NODES

/** The switches at this level, one feeder after the other. `nodes` contains the nodes at the two sides. */
export const SWITCHES = [
  ['AL7-F1', false, A130, '$BUS_477', false], ['AL7-S', true, '$BUS_477', '$BUS_476', false],
  ['AL7-A-F', false, '$BUS_476', '$BUS_155', false], ['AL7-C130-F', false, '$BUS_155', C130, true],
  ['AL8-F1', false, A130, '$BUS_479', false], ['AL8-S', true, '$BUS_479', '$BUS_478', false],
  ['AL8-A-F', false, '$BUS_478', '$BUS_157', false], ['AL8-C130-F', false, '$BUS_157', C130, true],
  ['G1-A-F', false, A130, '$BUS_481', false], ['G1-S', true, '$BUS_481', '$BUS_480', false],
  ['G1-F1', false, '$BUS_480', '$BUS_89', false], ['G1-C130-F', false, '$BUS_89', C130, true],
  ['AC130-A-F', false, A130, '$BUS_825', false], ['AC130-S', true, '$BUS_825', C130, true],
].map(([name, breaker, from, to, open]) => ({ name: `AT131_${name}`, breaker, nodes: [from, to], open }))

/** A closed switch joins its two nodes. The result contains the number of the bus for each node, from 1. */
// [impl->dsn~book-bus-finder~1]
export function busesOf(nodes, switches) {
  const groups = new Map(nodes.map((node) => [node, [node]]))
  for (const { nodes: [from, to], open } of switches) {
    if (open || groups.get(from) === groups.get(to)) continue
    const joined = [...groups.get(from), ...groups.get(to)]
    for (const node of joined) groups.set(node, joined)
  }
  const buses = [...new Set(groups.values())]
  return new Map(nodes.map((node) => [node, buses.indexOf(groups.get(node)) + 1]))
}

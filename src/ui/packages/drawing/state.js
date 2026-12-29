import { inGraphs, iri, names, namespaces } from '@cimnemom/cim'
import { FLOW_LIMITS, limitsOf, loadingOf, number, readFacts, readLimits, readState, valuesQuery } from './electric.js'

/**
 * The loadings, the voltages and the losses of all equipment at one time. The queries give small tables, and this file joins them. This is
 * quicker than a join in the store. A program can keep the tables of the equipment, because they are usually the same for all times.
 */

// [impl->dsn~ui-state~1]
const LIMIT_CLASSES = [...FLOW_LIMITS, 'VoltageLimit']
const EQUIPMENT = [...LIMIT_CLASSES.flatMap((name) => [`${name}.normalValue`, `${name}.value`]), 'OperationalLimit.OperationalLimitSet', 'OperationalLimit.OperationalLimitType', 'OperationalLimitSet.Terminal', 'OperationalLimitSet.Equipment',
  'OperationalLimitType.isInfiniteDuration', 'OperationalLimitType.kind', 'OperationalLimitType.limitType', 'VoltageLevel.lowVoltageLimit', 'VoltageLevel.highVoltageLimit', 'VoltageLevel.BaseVoltage', 'Bay.VoltageLevel', 'BaseVoltage.nominalVoltage',
  'ACLineSegment.x', 'SeriesCompensator.x', 'PowerTransformerEnd.PowerTransformer']

/** The limits, the voltage levels, and which objects have losses. The columns are graph, subject, property and value. */
export const equipmentQuery = (classes, graphs) => valuesQuery(classes, graphs, EQUIPMENT)
const pairs = (source, graphs, pattern) => `SELECT ?a ?b WHERE { ${inGraphs(graphs, pattern(names(source.namespace)))} }`
/** Each terminal with its equipment. */
export const terminalsQuery = (source) => pairs(source, source.graphs, (cim) => `?a ${cim('Terminal.ConductingEquipment')} ?b`)
/** Each terminal with its topological node, and each node with its container. */
export const nodesQuery = (source) => pairs(source, source.graphs, (cim) => `?a ${cim('Terminal.TopologicalNode')} ?b`)
export const containersQuery = (source) => pairs(source, source.graphs, (cim) => `?a ${cim('TopologicalNode.ConnectivityNodeContainer')} ?b`)
/** The terminals at a node of a boundary. This node does not belong to the voltage level of the grid. */
export const borderQuery = ({ namespace, graphs }, boundaries) => `SELECT ?a WHERE {
  { SELECT ?node WHERE { ${inGraphs(boundaries, `?node ${names(namespace)('ConnectivityNode.ConnectivityNodeContainer')} ?container`)} } }
  ${inGraphs(graphs, `?a ${names(namespace)('Terminal.ConnectivityNode')} ?node`)}
}`
/** Only with more than one SV, the last column contains the graph. */
const graphColumn = (files) => files.length > 1 ? ' ?graph' : ''
export const flowsQuery = ({ namespace }, files) => {
  const cim = names(namespace)
  return `SELECT ?t ?p ?q${graphColumn(files)} WHERE { ${inGraphs(files, `?s ${cim('SvPowerFlow.Terminal')} ?t ; ${cim('SvPowerFlow.p')} ?p ; ${cim('SvPowerFlow.q')} ?q`)} }`
}
export const voltagesQuery = ({ namespace }, files) => {
  const cim = names(namespace)
  return `SELECT ?n ?v${graphColumn(files)} WHERE { ${inGraphs(files, `?s ${cim('SvVoltage.TopologicalNode')} ?n ; ${cim('SvVoltage.v')} ?v`)} }`
}
/** The limits whose operating value is different from the normal value. Usually there are only some, although SSH repeats all values. FILTER NOT EXISTS was 8 times slower than MINUS here. */
export const changedLimitsQuery = (classes, graphs) => `SELECT ?s ?p ?o WHERE { ${namespaces(classes).flatMap((namespace) => LIMIT_CLASSES.map((name) => {
  const [value, normal] = ['value', 'normalValue'].map((property) => iri(`${namespace}${name}.${property}`))
  return `{ ${inGraphs(graphs, `?s ${value} ?o`)} MINUS { GRAPH ?other { ?s ${normal} ?o } } BIND(${value} AS ?p) }`
})).join(' UNION ')} }`

const group = (rows) => {
  const found = new Map()
  for (const [key, value] of rows) found.has(key) ? found.get(key).push(value) : found.set(key, [value])
  return found
}
/** The part of the data that is usually the same for all times. All parameters are rows of texts. */
export function readEquipment({ facts, terminals, border }) {
  const of = readFacts(facts.map(([, ...fact]) => fact))
  // Without its type, nobody knows if a limit is permanent.
  const unknown = FLOW_LIMITS.flatMap((name) => limitsOf(of, name).filter(({ isKnown }) => !isKnown).map(({ place }) => place))
  return { of, limits: readLimits(of), unknown, terminalsOf: group(terminals.map(([terminal, object]) => [object, terminal])), objectOf: new Map(terminals), border: new Set(border.map(([terminal]) => terminal)),
    branches: new Set([...of('ACLineSegment.x').keys(), ...of('SeriesCompensator.x').keys(), ...of('PowerTransformerEnd.PowerTransformer').values()]) }
}
/** The strictest limits of each voltage level in kV. A single limit belongs to a terminal, and its node belongs to a level. The list "lost" contains the places without a level or without a type. */
function voltageLimits(of, terminalsOf, levelsOf) {
  const [low, high, lost] = [new Map(), new Map(), []]
  const add = (map, choose, level, value) => map.set(level, map.has(level) ? choose(map.get(level), value) : value)
  for (const [property, map, choose] of [['VoltageLevel.lowVoltageLimit', low, Math.max], ['VoltageLevel.highVoltageLimit', high, Math.min]]) {
    for (const [level, text] of of(property)) if (number(text) > 0) add(map, choose, level, number(text))
  }
  for (const { value, place, type } of limitsOf(of, 'VoltageLimit')) {
    const [isLow, isHigh] = [/\.lowVoltage$/i, /\.highVoltage$/i].map((pattern) => pattern.test(type))
    const levels = new Set((terminalsOf.get(place) ?? [place]).flatMap(levelsOf))
    if (!isLow && !isHigh || !levels.size) lost.push(place)
    else for (const level of levels) isLow ? add(low, Math.max, level, value) : add(high, Math.min, level, value)
  }
  return { low, high, lost }
}
/**
 * @param equipment the result of readEquipment
 * @param tables    { flows, voltages, nodes, containers, changed }, each with rows of texts
 * @param order     the graphs of the SV, the newest one first
 * @returns
 *   loadings    for each object with a flow and a permanent limit: { object, percent, value, limit, unit }
 *   voltages    for each voltage level: { object, nominal, low, high, lowest, highest } in kV
 *   losses      in MW, or null if no line, transformer or series compensator has a flow at each end
 *   withoutFlow the number of lines, transformers and series compensators that have an end without a flow. They are not in the losses.
 *   hasFlows    false if the results contain only voltages, or only the flows of loads and generators. This is usual in CGMES 2.4.15.
 *   limited     the number of objects with a permanent limit or with a limit of the voltage
 *   notCompared how many of them have a limit without a value in the results. Then nobody knows if this limit is violated.
 *   atBorder    how many of these are lines without a voltage at the border. A module does not always supply it.
 */
export function evaluate(equipment, { flows, voltages, nodes, containers, changed }, order = []) {
  const { terminalsOf, objectOf, border, branches } = equipment
  const now = changed.length ? readFacts(changed) : null
  const of = now ? (name) => now(name).size ? new Map([...equipment.of(name), ...now(name)]) : equipment.of(name) : equipment.of
  const limits = now ? readLimits(of) : equipment.limits
  const state = readState(flows, voltages, order)
  const nodesOf = group(nodes)
  const [loadings, limited] = [[], new Set()]
  // The value tells that only the voltage at the border is absent.
  const notCompared = new Map()
  const miss = (object, atBorder = false) => { limited.add(object); notCompared.set(object, atBorder && notCompared.get(object) !== false) }
  // An end that is out of service has the flow zero. Then no voltage is necessary.
  const isCompared = (kind, id) => { const flow = state.flowOf.get(id); return Boolean(flow) && (kind !== 'CurrentLimit' || (!flow.p && !flow.q) || state.voltageOfTerminal(id, nodesOf.get(id) ?? [])?.v > 0) }
  for (const [kind, places] of limits) for (const place of places.keys()) {
    const [object, ends] = objectOf.has(place) ? [objectOf.get(place), [place]] : [place, terminalsOf.get(place) ?? []]
    limited.add(object)
    const without = ends.filter((id) => !isCompared(kind, id))
    if (!ends.length || without.length) miss(object, ends.length > 0 && without.every((id) => border.has(id) && state.flowOf.has(id)))
  }
  for (const object of limited) {
    const ends = (terminalsOf.get(object) ?? []).flatMap((id) => state.flowOf.has(id) ? [{ id, ...state.flowOf.get(id), v: state.voltageOfTerminal(id, nodesOf.get(id) ?? [])?.v }] : [])
    const loading = loadingOf(object, ends, limits)
    if (loading) loadings.push({ object, ...loading })
  }
  let [losses, withoutFlow] = [0, 0]
  for (const object of branches) {
    const own = (terminalsOf.get(object) ?? []).map((id) => state.flowOf.get(id))
    if (!own.length || own.some((flow) => !flow)) withoutFlow++
    else losses += own.reduce((sum, { p }) => sum + p, 0)
  }
  // A node can be in a bay of the voltage level.
  const containerOf = new Map(containers.map(([node, container]) => [node, of('Bay.VoltageLevel').get(container) ?? container]))
  const { low, high, lost } = voltageLimits(of, terminalsOf, (terminal) => (nodesOf.get(terminal) ?? []).map((node) => containerOf.get(node)).filter(Boolean))
  const borderNodes = new Set([...border].flatMap((terminal) => nodesOf.get(terminal) ?? []))
  const levelOf = (node) => { const level = containerOf.get(node); return !borderNodes.has(node) && of('VoltageLevel.BaseVoltage').has(level) ? level : undefined }
  // An old topology can stay in the context. Its nodes do not count if a newer SV contains a different node for the same terminal.
  const replaced = new Set()
  const withNodes = new Set()
  for (const own of nodesOf.values()) {
    const newest = state.voltageOfNodes(own)
    for (const node of own) {
      if (newest && state.voltageOfNode(node) && state.voltageOfNode(node).graph !== newest.graph) replaced.add(node)
      const level = levelOf(node)
      withNodes.add(level)
      if (!newest && (low.has(level) || high.has(level))) miss(level)
    }
  }
  for (const level of new Set([...low.keys(), ...high.keys()])) {
    limited.add(level)
    if (!withNodes.has(level)) miss(level)
  }
  for (const place of [...lost, ...equipment.unknown]) miss(objectOf.get(place) ?? place)
  const levels = new Map()
  for (const node of state.nodes.keys()) {
    const [level, { v }] = [levelOf(node), state.voltageOfNode(node)]
    // A node without a supply has the voltage zero.
    if (!(v > 0) || !level || replaced.has(node)) continue
    const entry = levels.get(level) ?? { object: level, nominal: number(of('BaseVoltage.nominalVoltage').get(of('VoltageLevel.BaseVoltage').get(level))), low: low.get(level), high: high.get(level), lowest: v, highest: v }
    levels.set(level, { ...entry, lowest: Math.min(entry.lowest, v), highest: Math.max(entry.highest, v) })
  }
  const hasFlows = withoutFlow < branches.size
  return { loadings, voltages: [...levels.values()], losses: hasFlows ? losses : null, withoutFlow, hasFlows, limited: limited.size, notCompared: notCompared.size,
    atBorder: [...notCompared.values()].filter(Boolean).length }
}

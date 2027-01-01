import { inGraphs, iri, localName, namesOf, namespaces } from '@cimnemom/cim'
import contract from './contract.json' with { type: 'json' }

/** What the drawings must know about the grid: voltages, flows and limits. The functions do not use the document. */

/** The contract is the only list of the properties. */
const propertiesOf = (functions) => namesOf(contract, functions).filter((name) => name.includes('.'))
const STRUCTURE = propertiesOf(['structure', 'levels', 'supply'])
const RESULTS = propertiesOf(['flow', 'loading', 'voltage'])

/** All values of some properties. The properties of one group are in different profiles, thus the browser joins them. */
export const valuesQuery = (classes, graphs, names) => {
  const known = namespaces(classes)
  return `SELECT ?graph ?s ?p ?o WHERE { VALUES ?p { ${known.flatMap((namespace) => names.map((name) => iri(namespace + name))).join(' ')} } ${inGraphs(graphs, '?s ?p ?o')} }`
}
export const structureQuery = (classes, graphs) => valuesQuery(classes, graphs, STRUCTURE)
export const resultsQuery = (classes, graphs) => valuesQuery(classes, graphs, RESULTS)

/** A map from the property to a map from the subject to the value. Two profiles can repeat a statement. A fact is [subject, property, value]. */
export function readFacts(facts) {
  const values = new Map()
  for (const [subject, property, value] of facts) {
    const name = localName(property)
    if (!values.has(name)) values.set(name, new Map())
    if (!values.get(name).has(subject)) values.get(name).set(subject, value)
  }
  const none = new Map()
  return (name) => values.get(name) ?? none
}
const read = (rows) => readFacts(rows.map((row) => [row.s.value, row.p.value, row.o.value]))
export const number = (text) => { const value = text === undefined || !`${text}`.trim() ? NaN : Number(text); return Number.isFinite(value) ? value : undefined }
const isTrue = (text) => text === 'true' || text === '1'
/** Turn a map around: the value gives the list of the subjects. */
function reverse(map) {
  const found = new Map()
  for (const [subject, value] of map) found.has(value) ? found.get(value).push(subject) : found.set(value, [subject])
  return found
}

/** The voltage levels, the terminals and the details of the equipment. */
export function readStructure(rows) {
  const of = read(rows)
  const voltageOf = (base) => number(of('BaseVoltage.nominalVoltage').get(base))
  const levelOf = (container) => of('VoltageLevel.BaseVoltage').has(container) || of('VoltageLevel.Substation').has(container) ? container : of('Bay.VoltageLevel').get(container)
  const nodeContainer = (node) => of('ConnectivityNode.ConnectivityNodeContainer').get(node) ?? of('TopologicalNode.ConnectivityNodeContainer').get(node) ?? of('DCNode.DCEquipmentContainer').get(node)
  const substationOf = (container) => of('VoltageLevel.Substation').get(levelOf(container)) ?? of('DCConverterUnit.Substation').get(container)
  // After a new power flow, an old topology of a different authority can stay. Then a terminal has more than one node.
  const topologicals = new Map()
  for (const row of rows) if (localName(row.p.value) === 'Terminal.TopologicalNode') topologicals.set(row.s.value, [...new Set([...topologicals.get(row.s.value) ?? [], row.o.value])])
  const terminals = new Map()
  const equipment = new Map()
  for (const [id, object] of [...of('Terminal.ConductingEquipment'), ...of('DCTerminal.DCConductingEquipment'), ...of('ACDCConverterDCTerminal.DCConductingEquipment')]) {
    const connectivity = of('Terminal.ConnectivityNode').get(id)
    const terminal = { id, object, number: number(of('ACDCTerminal.sequenceNumber').get(id)) ?? 1, isConnected: of('ACDCTerminal.connected').get(id) !== 'false',
      node: connectivity ?? of('Terminal.TopologicalNode').get(id) ?? of('DCBaseTerminal.DCNode').get(id), topological: of('Terminal.TopologicalNode').get(id) ?? of('ConnectivityNode.TopologicalNode').get(connectivity), topologicals: topologicals.get(id) ?? [of('ConnectivityNode.TopologicalNode').get(connectivity)].filter(Boolean) }
    terminals.set(id, terminal)
    equipment.has(object) ? equipment.get(object).push(terminal) : equipment.set(object, [terminal])
  }
  for (const list of equipment.values()) list.sort((a, b) => a.number - b.number || (a.id < b.id ? -1 : 1))
  const ends = new Map()
  const shifting = new Set(of('PhaseTapChanger.TransformerEnd').values())
  for (const [end, transformer] of of('PowerTransformerEnd.PowerTransformer')) {
    if (!ends.has(transformer)) ends.set(transformer, [])
    ends.get(transformer).push({ end, number: number(of('TransformerEnd.endNumber').get(end)) ?? 9, voltage: voltageOf(of('TransformerEnd.BaseVoltage').get(end)), terminal: of('TransformerEnd.Terminal').get(end), isShifting: shifting.has(end) })
  }
  for (const list of ends.values()) list.sort((a, b) => a.number - b.number || (a.end < b.end ? -1 : 1))
  const units = reverse(of('PowerElectronicsUnit.PowerElectronicsConnection'))
  const points = reverse(of('NonlinearShuntCompensatorPoint.NonlinearShuntCompensator'))
  const nodeVoltage = (node) => voltageOf(of('VoltageLevel.BaseVoltage').get(levelOf(nodeContainer(node)))) ?? voltageOf(of('TopologicalNode.BaseVoltage').get(node)) ?? voltageOf(of('TopologicalNode.BaseVoltage').get(of('ConnectivityNode.TopologicalNode').get(node)))
  /** The nominal voltages of an object in kV. Only a transformer has more than one. */
  function voltagesOf(object) {
    if (ends.has(object)) return ends.get(object).map((end) => end.voltage)
    const own = voltageOf(of('ConductingEquipment.BaseVoltage').get(object)) ?? voltageOf(of('VoltageLevel.BaseVoltage').get(levelOf(of('Equipment.EquipmentContainer').get(object)))) ?? voltageOf(of('VoltageLevel.BaseVoltage').get(object))
    if (own !== undefined) return [own]
    if (terminals.has(object)) {
      const terminal = terminals.get(object)
      const winding = ends.get(terminal.object)?.find((end) => end.terminal === object)
      const voltage = winding?.voltage ?? nodeVoltage(terminal.node) ?? (ends.has(terminal.object) ? undefined : voltagesOf(terminal.object)[0])
      return voltage === undefined ? [] : [voltage]
    }
    const voltage = nodeVoltage(object) ?? nodeVoltage(equipment.get(object)?.[0]?.node)
    return voltage === undefined ? [] : [voltage]
  }
  const detailOf = (object) => ({ windings: ends.get(object)?.length, isPhaseShifter: ends.get(object)?.some((end) => end.isShifting), unitId: of('RotatingMachine.GeneratingUnit').get(object) ?? units.get(object)?.[0],
    b: number(of('LinearShuntCompensator.bPerSection').get(object)) ?? number(of('EquivalentShunt.b').get(object)) ?? points.get(object)?.map((point) => number(of('NonlinearShuntCompensatorPoint.b').get(point))).find(Boolean) })
  const states = new Map([...of('Switch.normalOpen'), ...of('Switch.open')].map(([object, value]) => [object, isTrue(value)]))
  const nodes = new Set([...terminals.values()].map((terminal) => terminal.node).filter(Boolean))
  const topologicalOf = (node) => of('ConnectivityNode.TopologicalNode').get(node) ?? node
  const levels = [...new Set([...of('VoltageLevel.BaseVoltage').keys(), ...of('VoltageLevel.Substation').keys()])]
  const containerOf = (object) => of('Equipment.EquipmentContainer').get(object)
  // A node in a container without a voltage level, for example in a substation, belongs to the level of its equipment.
  const known = new Map()
  for (const terminal of terminals.values()) {
    if (!terminal.node || known.get(terminal.node)) continue
    known.set(terminal.node, levelOf(nodeContainer(terminal.node)) ?? levelOf(containerOf(terminal.object)))
  }
  return { terminals, equipment, ends, states, nodes, topologicalOf, levels, levelOfNode: (node) => known.get(node), substations: [...new Set([...of('VoltageLevel.Substation').values(), ...of('DCConverterUnit.Substation').values()])], voltagesOf, detailOf, substationOf, levelOf, nodeContainer, containerOf,
    // Lists of base voltages frequently contain values that the grid does not use.
    voltages: [...new Set([...of('VoltageLevel.BaseVoltage').values(), ...of('ConductingEquipment.BaseVoltage').values(), ...of('TransformerEnd.BaseVoltage').values(), ...of('TopologicalNode.BaseVoltage').values()].map(voltageOf).filter((value) => value > 0))].sort((a, b) => b - a) }
}

const ROOT3 = Math.sqrt(3)
/**
 * The power at the two ends of a line from the voltages at its ends, in MW and Mvar. The model is the usual pi circuit of ACLineSegment.
 * @param from { v, angle } in kV and degrees
 */
export function lineFlow(from, to, { r, x, b = 0, g = 0 }) {
  const square = r * r + x * x
  if (!square) return null
  const [ys, bs] = [r / square, -x / square]
  const end = (one, two) => {
    const angle = (one.angle - two.angle) * Math.PI / 180
    const [cos, sin] = [Math.cos(angle), Math.sin(angle)]
    return { p: one.v * one.v * (ys + g / 2) - one.v * two.v * (ys * cos + bs * sin), q: -one.v * one.v * (bs + b / 2) - one.v * two.v * (ys * sin - bs * cos) }
  }
  return [end(from, to), end(to, from)]
}

// [impl->dsn~ui-results~4]
/**
 * The flow and the voltage at each terminal. A context can contain more than one SV with the same terminal, for example after a new power flow.
 * Then only the newest SV of this terminal applies, and its voltage comes from the same SV.
 * @param flows    rows of [terminal, p, q, graph]
 * @param voltages rows of [node, v, graph, angle]
 * @param order    the graphs of the SV, the newest one first
 */
export function readState(flows, voltages, order = []) {
  const ranks = new Map(order.map((graph, i) => [graph, i]))
  const isNewer = (graph, other) => (ranks.get(graph) ?? order.length) < (ranks.get(other) ?? order.length)
  const flowOf = new Map()
  for (const [terminal, active, reactive, graph] of flows) {
    const [p, known] = [number(active), flowOf.get(terminal)]
    if (p !== undefined && (!known || isNewer(graph, known.graph))) flowOf.set(terminal, { p, q: number(reactive) ?? 0, graph })
  }
  const atNode = new Map()
  for (const [node, value, graph, angle] of voltages) {
    const v = number(value)
    if (v === undefined) continue
    if (!atNode.has(node)) atNode.set(node, [])
    atNode.get(node).push({ v, angle: number(angle), graph })
  }
  const newest = (list) => list.reduce((a, b) => !a || isNewer(b.graph, a.graph) ? b : a, undefined)
  const voltageOf = (nodes, graph) => newest(nodes.flatMap((node) => atNode.get(node) ?? []).filter((item) => graph === undefined || item.graph === graph))
  return { flowOf, nodes: atNode, voltageOfNode: (node) => voltageOf([node]), voltageOfNodes: (nodes) => voltageOf(nodes), voltageOfTerminal: (terminal, nodes) => voltageOf(nodes, flowOf.get(terminal)?.graph) }
}

const UNITS = { CurrentLimit: 'A', ApparentPowerLimit: 'MVA', ActivePowerLimit: 'MW' }
export const FLOW_LIMITS = Object.keys(UNITS)
const kindOfType = (of, type) => of('OperationalLimitType.kind').get(type) ?? of('OperationalLimitType.limitType').get(type) ?? ''
/** The limits of one class: { id, value, type, place }. The operating value has priority over the normal value. */
export function limitsOf(of, kind) {
  const values = new Map([...of(`${kind}.normalValue`), ...of(`${kind}.value`)])
  return [...values].flatMap(([id, text]) => {
    const [value, set, type] = [number(text), of('OperationalLimit.OperationalLimitSet').get(id), of('OperationalLimit.OperationalLimitType').get(id)]
    const place = of('OperationalLimitSet.Terminal').get(set) ?? of('OperationalLimitSet.Equipment').get(set)
    return value > 0 && place ? [{ id, value, place, type: kindOfType(of, type), isKnown: of('OperationalLimitType.isInfiniteDuration').has(type) || kindOfType(of, type) !== '', isPermanent: isTrue(of('OperationalLimitType.isInfiniteDuration').get(type)) || /\.patl$/i.test(kindOfType(of, type)) }] : []
  })
}
/** The lowest permanent limit of each terminal or equipment, for each class. More than one set can exist, for example for the seasons. */
export const readLimits = (of) => new Map(FLOW_LIMITS.map((kind) => {
  const found = new Map()
  for (const { value, place, isPermanent } of limitsOf(of, kind)) {
    if (!isPermanent) continue
    if (!found.has(place)) found.set(place, { value, count: 0 })
    const entry = found.get(place)
    entry.value = Math.min(entry.value, value)
    entry.count++
  }
  return [kind, found]
}))
/**
 * The highest loading of an object. This is the only definition of the loading.
 * @param ends the ends with a flow: { id, p, q, v, isNominal }. Without a voltage, a limit for the current gives no loading.
 */
export function loadingOf(object, ends, limits) {
  let loading = null
  for (const { id, p, q, v, isNominal = false } of ends) {
    const power = Math.hypot(p, q)
    const values = { CurrentLimit: v > 0 ? power * 1000 / (ROOT3 * v) : NaN, ApparentPowerLimit: power, ActivePowerLimit: Math.abs(p) }
    for (const [kind, places] of limits) {
      const limit = places.get(id) ?? places.get(object)
      const percent = limit ? values[kind] / limit.value * 100 : NaN
      if (Number.isFinite(percent) && (!loading || percent > loading.percent)) loading = { percent, value: values[kind], limit: limit.value, unit: UNITS[kind], count: limit.count, isNominal: isNominal && kind === 'CurrentLimit' }
    }
  }
  return loading
}

/**
 * The results of a power flow for each object, and the loading. The function never makes a value if a part of the data is absent.
 * @param order the graphs of the SV, the newest one first. It is only necessary if there is more than one.
 */
export function readResults(rows, structure, order = []) {
  const of = read(rows)
  const [flowRows, voltageRows] = [[], []]
  // Each SV has its own objects, thus the function does not mix them.
  for (const [graph, own] of Map.groupBy(rows.filter((row) => localName(row.p.value).startsWith('Sv')), (row) => row.graph?.value)) {
    const sv = read(own)
    for (const [id, terminal] of sv('SvPowerFlow.Terminal')) flowRows.push([terminal, sv('SvPowerFlow.p').get(id), sv('SvPowerFlow.q').get(id), graph])
    for (const [id, node] of sv('SvVoltage.TopologicalNode')) voltageRows.push([node, sv('SvVoltage.v').get(id), graph, sv('SvVoltage.angle').get(id)])
  }
  const state = readState(flowRows, voltageRows, order)
  const flows = state.flowOf
  const voltageAtEnd = (terminal) => state.voltageOfTerminal(terminal.id, terminal.topologicals)
  const limits = readLimits(of)
  const perUnitOf = (terminal, object = terminal.object) => {
    const v = voltageAtEnd(terminal)?.v
    const nominal = structure.voltagesOf(terminal.id)[0] ?? structure.voltagesOf(object)[0]
    return v > 0 && nominal > 0 ? v / nominal : undefined
  }
  const neighbors = new Map()
  for (const terminal of structure.terminals.values()) if (terminal.node) neighbors.set(terminal.node, [...neighbors.get(terminal.node) ?? [], terminal])
  /** The flow into a line, if the flows of all other equipment at its node are known. The sum at a node is always zero. */
  const balanceAt = (terminal) => {
    const others = (neighbors.get(terminal.node) ?? []).filter((other) => other !== terminal).map((other) => flows.get(other.id))
    return others.length && others.every(Boolean) ? others.reduce((sum, flow) => ({ p: sum.p - flow.p, q: sum.q - flow.q }), { p: 0, q: 0 }) : undefined
  }
  const results = new Map()
  for (const [object, terminals] of structure.equipment) {
    let own = terminals.map((terminal) => flows.get(terminal.id))
    let origin = ''
    if (terminals.length === 2 && own.every((flow) => !flow)) {
      const [r, x, b, g] = ['r', 'x', 'bch', 'gch'].map((name) => number(of(`ACLineSegment.${name}`).get(object)))
      const [from, to] = terminals.map(voltageAtEnd)
      const balance = x === undefined ? [] : terminals.map(balanceAt)
      // A line can be out of operation behind an open switch, and its two ends still have voltages. Only the flows show this.
      if (balance.some(Boolean)) { own = balance; origin = 'calculated from the flows next to it' }
      else if (r !== undefined && x !== undefined && from?.angle !== undefined && to?.angle !== undefined && terminals.every((terminal) => terminal.isConnected)) {
        const flow = lineFlow(from, to, { r, x, b, g })
        if (flow) { own = flow; origin = 'calculated from the voltages' }
      }
    }
    const loading = loadingOf(object, terminals.flatMap((terminal, i) => {
      if (!own[i]) return []
      const measured = voltageAtEnd(terminal)?.v
      return [{ id: terminal.id, p: own[i].p, q: own[i].q, v: measured > 0 ? measured : structure.voltagesOf(terminal.id)[0], isNominal: !(measured > 0) }]
    }), limits)
    const perUnit = terminals.map((terminal) => perUnitOf(terminal)).filter((value) => value !== undefined)
    // At a transformer, the value with the largest distance from 1 is important.
    const voltage = perUnit.sort((a, b) => Math.abs(b - 1) - Math.abs(a - 1))[0]
    if (own.some(Boolean) || voltage !== undefined) results.set(object, { flows: own, origin, loading, voltage, kilovolts: terminals.map((terminal) => voltageAtEnd(terminal)?.v) })
  }
  /** The voltage at a terminal or a node. */
  const voltageAt = (id) => {
    const terminal = structure.terminals.get(id)
    if (terminal) return perUnitOf(terminal)
    const nominal = structure.voltagesOf(id)[0]
    const v = state.voltageOfNode(structure.topologicalOf(id))?.v
    return v > 0 && nominal > 0 ? v / nominal : undefined
  }
  return { results, voltageAt, hasFlows: flows.size > 0 || [...results.values()].some((item) => item.origin), hasVoltages: state.nodes.size > 0, hasLimits: [...limits.values()].some((places) => places.size > 0) }
}

// [impl->dsn~ui-supply~1]
/**
 * The parts of the grid that are connected through closed switches. A part without a source of energy has no supply.
 * @param isSource tells for an object if it can supply energy
 */
export function readSupply(structure, isSource) {
  const parents = new Map()
  const find = (node) => {
    let root = node
    while (parents.has(root) && parents.get(root) !== root) root = parents.get(root)
    while (parents.has(node) && parents.get(node) !== root) { const next = parents.get(node); parents.set(node, root); node = next }
    return root
  }
  const usable = (terminals) => terminals.filter((terminal) => terminal.node && terminal.isConnected).map((terminal) => terminal.node)
  for (const [object, terminals] of structure.equipment) {
    if (structure.states.get(object)) continue
    const [first, ...others] = usable(terminals)
    for (const other of others) { const [a, b] = [find(first), find(other)]; if (a !== b) parents.set(b, a) }
  }
  const supplied = new Set()
  for (const [object, terminals] of structure.equipment) if (isSource(object)) for (const node of usable(terminals)) supplied.add(find(node))
  const hasSupply = (id) => {
    if (structure.equipment.has(id)) { const nodes = usable(structure.equipment.get(id)); return nodes.length ? nodes.some((node) => supplied.has(find(node))) : false }
    const terminal = structure.terminals.get(id)
    return terminal ? terminal.isConnected && supplied.has(find(terminal.node)) : structure.nodes.has(id) ? supplied.has(find(id)) : undefined
  }
  return { hasSupply, count: supplied.size }
}

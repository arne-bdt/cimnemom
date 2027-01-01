import { describe, expect, it } from 'vitest'
import * as electric from '@cimnemom/drawing'
import * as paint from '@cimnemom/drawing'
import { readClasses } from '@cimnemom/cim'
import * as symbols from '../../src/ui/packages/drawing/symbols.js'

const CIM = 'http://iec.ch/TC57/CIM100#'
const uri = (value) => ({ type: 'uri', value })
const literal = (value) => ({ type: 'literal', value: `${value}` })
const mark = (name, parent) => ({ graph: uri('cgmes:schema:EQ'), class: uri(CIM + name), concrete: literal(true), described: literal(false), ...parent ? { parent: uri(CIM + parent) } : {} })
/** Statements in a short form: [subject, property, value]. */
const rows = (...facts) => facts.map(([s, p, o]) => ({ s: uri(s), p: uri(CIM + p), o: literal(o) }))

/** Two substations with a line of 380 kV, and a transformer to 110 kV. The base voltage of 380 kV exists two times. */
const GRID = [
  ['base1', 'BaseVoltage.nominalVoltage', 380], ['base2', 'BaseVoltage.nominalVoltage', '380.0'], ['base3', 'BaseVoltage.nominalVoltage', 110],
  ['level1', 'VoltageLevel.BaseVoltage', 'base1'], ['level2', 'VoltageLevel.BaseVoltage', 'base2'], ['level3', 'VoltageLevel.BaseVoltage', 'base3'],
  ['level1', 'VoltageLevel.Substation', 'one'], ['level2', 'VoltageLevel.Substation', 'two'], ['level3', 'VoltageLevel.Substation', 'two'], ['bay', 'Bay.VoltageLevel', 'level3'],
  ['line', 'ConductingEquipment.BaseVoltage', 'base1'], ['breaker', 'Equipment.EquipmentContainer', 'bay'], ['source', 'Equipment.EquipmentContainer', 'level1'], ['load', 'Equipment.EquipmentContainer', 'level3'],
  ['w1', 'PowerTransformerEnd.PowerTransformer', 'trafo'], ['w2', 'PowerTransformerEnd.PowerTransformer', 'trafo'], ['w1', 'TransformerEnd.endNumber', 1], ['w2', 'TransformerEnd.endNumber', 2],
  ['w1', 'TransformerEnd.BaseVoltage', 'base2'], ['w2', 'TransformerEnd.BaseVoltage', 'base3'], ['w1', 'TransformerEnd.Terminal', 'x1'], ['w2', 'TransformerEnd.Terminal', 'x2'],
  ...[['s1', 'source', 'a', 1], ['l1', 'line', 'a', 1], ['l2', 'line', 'b', 2], ['x1', 'trafo', 'b', 1], ['x2', 'trafo', 'c', 2], ['b1', 'breaker', 'c', 1], ['b2', 'breaker', 'd', 2], ['o1', 'load', 'd', 1]]
    .flatMap(([id, object, node, number]) => [[id, 'Terminal.ConductingEquipment', object], [id, 'Terminal.ConnectivityNode', node], [id, 'ACDCTerminal.sequenceNumber', number], [node, 'ConnectivityNode.TopologicalNode', `t${node}`]]),
  ['a', 'ConnectivityNode.ConnectivityNodeContainer', 'level1'], ['b', 'ConnectivityNode.ConnectivityNodeContainer', 'level2'], ['c', 'ConnectivityNode.ConnectivityNodeContainer', 'level3'], ['d', 'ConnectivityNode.ConnectivityNodeContainer', 'level3'],
]
const structure = (...more) => electric.readStructure(rows(...GRID, ...more))
const LIMIT = [['set', 'OperationalLimitSet.Terminal', 'l1'], ['limit', 'OperationalLimit.OperationalLimitSet', 'set'], ['limit', 'OperationalLimit.OperationalLimitType', 'patl'], ['limit', 'CurrentLimit.normalValue', 1000], ['patl', 'OperationalLimitType.isInfiniteDuration', 'true'],
  ['short', 'OperationalLimit.OperationalLimitSet', 'set'], ['short', 'OperationalLimit.OperationalLimitType', 'tatl'], ['short', 'CurrentLimit.normalValue', 10], ['tatl', 'OperationalLimitType.isInfiniteDuration', 'false']]
const voltage = (node, v, angle) => [[`v-${node}`, 'SvVoltage.TopologicalNode', node], [`v-${node}`, 'SvVoltage.v', v], [`v-${node}`, 'SvVoltage.angle', angle]]
const flow = (terminal, p, q) => [[`f-${terminal}`, 'SvPowerFlow.Terminal', terminal], [`f-${terminal}`, 'SvPowerFlow.p', p], [`f-${terminal}`, 'SvPowerFlow.q', q]]

// [utest->dsn~ui-symbols~1]
describe('a symbol', () => {
  const classes = readClasses([mark('Breaker', 'ProtectedSwitch'), mark('ProtectedSwitch', 'Switch'), mark('Switch', 'Breaker'), mark('ConformLoad', 'EnergyConsumer'), mark('LinearShuntCompensator', 'ShuntCompensator'), mark('SynchronousMachine', 'RotatingMachine'), mark('Other')])
  const of = (name, detail) => symbols.symbolFor(classes, CIM + name, detail)
  it('comes from the class or a superclass, also if they contain a circle', () => {
    expect([of('Breaker'), of('ProtectedSwitch'), of('ConformLoad'), of('Other'), symbols.symbolOf(classes, 'unknown')]).toEqual(['breaker', 'switch', 'load', 'circle', 'circle'])
  })
  it('follows the windings, the generating unit and the susceptance', () => {
    expect([of('PowerTransformer', { windings: 2 }), of('PowerTransformer', { windings: 3 }), of('PowerTransformer', { windings: 2, isPhaseShifter: true })]).toEqual(['transformer2', 'transformer3', 'phaseShifter'])
    expect([of('SynchronousMachine', { unit: `${CIM}WindGeneratingUnit` }), of('SynchronousMachine', { unit: `${CIM}Other` }), of('SynchronousMachine')]).toEqual(['wind', 'synchronous', 'synchronous'])
    expect([of('LinearShuntCompensator', { b: 0.1 }), of('LinearShuntCompensator', { b: -0.1 }), of('LinearShuntCompensator')]).toEqual(['capacitor', 'reactor', 'capacitor'])
  })
  it('is different for an open switch, and fits into its area', () => {
    for (const symbol of Object.keys(symbols.SYMBOLS)) {
      const [closed, open] = [false, true].map((isOpen) => JSON.stringify(symbols.partsOf(symbol, isOpen)))
      expect(closed !== open, symbol).toBe(symbols.hasState(symbol))
      for (const { d } of symbols.partsOf(symbol, false)) for (const number of d.match(/-?\d*\.?\d+/g)) expect(Math.abs(Number(number)), symbol).toBeLessThanOrEqual(1)
    }
  })
})

// [utest->dsn~ui-voltage-colors~1]
describe('the color of a voltage', () => {
  it('depends on the value, and not on the object', () => {
    const grid = structure()
    expect(grid.voltages).toEqual([380, 110])
    expect([grid.voltagesOf('line'), grid.voltagesOf('l2'), grid.voltagesOf('b'), grid.voltagesOf('breaker'), grid.voltagesOf('trafo'), grid.voltagesOf('x2'), grid.voltagesOf('unknown')]).toEqual([[380], [380], [380], [110], [380, 110], [110], []])
  })
  it('stays equal if the grid has fewer voltages, and similar voltages get a shade', () => {
    const all = paint.voltageColors([380, 220, 110, 20])
    expect([...all.values()]).toEqual(['v2', 'v4', 'v6', 'v8'])
    expect(paint.voltageColors([110, 20]).get(110)).toBe(all.get(110))
    expect([...paint.voltageColors([380, 400, 380])]).toEqual([[400, 'v2'], [380, 'v2 s1']])
    expect(paint.voltageColors([20, 17, 15.75, 11, 10.5]).get(10.5)).toBe('v8 s3')
  })
  it('is on the correct side of a transformer', () => {
    const grid = structure()
    const drawing = (rotation) => paint.turnWindings([{ id: 't', object: 'trafo', symbol: 'transformer2', points: [[0, 0]], rotation, voltages: [380, 110], tones: ['v2', 'v6'] }, { id: 'l', object: 'line', points: [[0, -10], [90, -10]] }, { id: 'b', object: 'breaker', points: [[0, 10]] }], grid)[0].tones
    expect([drawing(0), drawing(180)]).toEqual([['v2', 'v6'], ['v6', 'v2']])
  })
})

// [utest->dsn~ui-results~4]
describe('the results of a power flow', () => {
  it('give the loading for the lowest permanent limit', () => {
    const { results } = electric.readResults(rows(...LIMIT, ...flow('l1', 300, 40), ...flow('l2', -298, -30), ...voltage('ta', 400, 0), ...voltage('tb', 398, -2)), structure())
    const { loading, origin, voltage: perUnit } = results.get('line')
    expect(loading.percent).toBeCloseTo(Math.hypot(300, 40) * 1000 / (Math.sqrt(3) * 400) / 10, 6)
    expect([loading.limit, loading.unit, origin]).toEqual([1000, 'A', ''])
    expect(perUnit).toBeCloseTo(400 / 380, 6)
    expect(paint.showLoading(loading)).toBe('44 %: 437 A of 1,000 A, permanent limit (PATL)')
  })
  it('never make a loading without a limit or without a flow', () => {
    expect(electric.readResults(rows(...flow('l1', 300, 40)), structure()).results.get('line').loading).toBeNull()
    const empty = electric.readResults(rows(...LIMIT), structure())
    expect([empty.results.size, empty.hasFlows, empty.hasVoltages]).toEqual([0, false, false])
    expect(electric.readResults(rows(...LIMIT.filter(([s]) => s !== 'patl'), ...flow('l1', 300, 40)), structure()).results.get('line').loading).toBeNull()
  })
  it('use a limit for the active power too', () => {
    const active = [['power', 'OperationalLimit.OperationalLimitSet', 'set'], ['power', 'OperationalLimit.OperationalLimitType', 'patl'], ['power', 'ActivePowerLimit.normalValue', 250], ['power', 'ActivePowerLimit.value', 200]]
    const { loading } = electric.readResults(rows(...LIMIT, ...active, ...flow('l1', -300, 40), ...voltage('ta', 400, 0)), structure()).results.get('line')
    expect(loading).toMatchObject({ percent: 150, value: 300, limit: 200, unit: 'MW' })
  })
  it('come from the newest SV of each terminal, with its own voltage', () => {
    const inGraph = (graph, ...facts) => rows(...facts).map((row) => ({ ...row, graph: uri(graph) }))
    // The two files have different flows and voltages, but the same identifiers.
    const [old, next] = [inGraph('old', ...flow('l1', 900, 0), ...voltage('ta', 100, 0), ...flow('l2', -500, 0), ...voltage('tb', 400, 0)), inGraph('next', ...flow('l1', 300, 40), ...voltage('ta', 400, 0))]
    for (const list of [[...old, ...next], [...next, ...old]]) {
      const { results, voltageAt } = electric.readResults([...rows(...LIMIT), ...list], structure(), ['next', 'old'])
      expect(results.get('line').flows.map(({ p }) => p)).toEqual([300, -500])
      expect(results.get('line').loading.percent).toBeCloseTo(43.68, 1)
      expect(voltageAt('a')).toBeCloseTo(400 / 380, 6)
    }
  })
  it('find the node of the same SV if a terminal has two nodes', () => {
    const grid = structure(['l1', 'Terminal.TopologicalNode', 'older'], ['l1', 'Terminal.TopologicalNode', 'ta'])
    expect(electric.readResults(rows(...LIMIT, ...flow('l1', 300, 40), ...voltage('ta', 400, 0)), grid).results.get('line').loading).toMatchObject({ isNominal: false })
  })
  it('supply the flow of a line from the voltages', () => {
    const { results, voltageAt } = electric.readResults(rows(...voltage('ta', 380, 0), ...voltage('tb', 380, -5), ['line', 'ACLineSegment.r', 0], ['line', 'ACLineSegment.x', 20]), structure())
    const { flows, origin } = results.get('line')
    expect(origin).toBe('calculated from the voltages')
    expect(flows[0].p).toBeCloseTo(380 * 380 / 20 * Math.sin(5 * Math.PI / 180), 6)
    expect(flows[1].p).toBeCloseTo(-flows[0].p, 6)
    expect([voltageAt('a'), voltageAt('d')]).toEqual([1, undefined])
  })
  it('supply the flow of a line from the flows next to it, before the voltages', () => {
    const voltages = [...voltage('ta', 295, 25), ...voltage('tb', 188, -47), ['line', 'ACLineSegment.r', 1], ['line', 'ACLineSegment.x', 15]]
    const line = (...more) => electric.readResults(rows(...LIMIT, ...voltages, ...more), structure()).results.get('line')
    expect(line().loading.percent).toBeGreaterThan(500)
    // The switch at one end has no flow. Thus the line is out of operation.
    expect(line(...flow('s1', 0, 0))).toMatchObject({ origin: 'calculated from the flows next to it', loading: { percent: 0 } })
    expect(line(...flow('s1', -300, -40)).flows).toEqual([{ p: 300, q: 40 }, undefined])
  })
  it('contain the losses and the charging power of a line', () => {
    const [from, to] = electric.lineFlow({ v: 380, angle: 0 }, { v: 380, angle: 0 }, { r: 2, x: 20, b: 1e-4 })
    expect(from.p).toBeCloseTo(0, 9)
    expect(from.q + to.q).toBeCloseTo(-380 * 380 * 1e-4, 6)
    const loaded = electric.lineFlow({ v: 380, angle: 0 }, { v: 380, angle: -5 }, { r: 2, x: 20 })
    expect(loaded[0].p + loaded[1].p).toBeGreaterThan(0)
    expect(electric.lineFlow({ v: 1, angle: 0 }, { v: 1, angle: 0 }, { r: 0, x: 0 })).toBeNull()
  })
  it('have a color for each value', () => {
    expect([0, 49.9, 50, 80, 100, 100.1, 250].map(paint.loadColor)).toEqual(['load1', 'load1', 'load2', 'load3', 'load3', 'load4', 'load4'])
    expect([0.5, 0.9, 0.97, 1, 1.02, 1.05, 1.2].map(paint.deviationColor)).toEqual(['low3', 'low2', 'low1', 'normal', 'high1', 'high2', 'high3'])
  })
  it('are in a list with the worst values first', () => {
    const item = (object, percent) => ({ id: object, object, name: object, symbol: 'line', loading: percent ? { percent } : null })
    expect(paint.highest([item('a', 50), item('b', 90), item('b', 90), item('c')], 'loading').map(({ object }) => object)).toEqual(['b', 'a'])
    expect(paint.highest([item('a', 50)], '')).toEqual([])
  })
})

// [utest->dsn~ui-results~4]
describe('the parts of a drawing', () => {
  const colors = new Map([[380, 'v2'], [110, 'v6']])
  const item = (object, symbol, more) => ({ id: object, object, symbol, points: [[0, 0]], ...more })
  const results = { results: new Map([['line', { loading: { percent: 85, value: 850, limit: 1000, unit: 'A', count: 2, isNominal: true }, flows: [{ p: -120.04, q: 3 }, { p: 121, q: -2 }], origin: 'calculated from the voltages' }], ['load', { flows: [null], voltage: 0.93 }]]),
    voltageAt: (object) => object === 'breaker' ? 1.06 : undefined }
  const supply = { hasSupply: (object) => object !== 'breaker' }
  const all = [item('line', 'line'), item('trafo', 'transformer2'), item('breaker', 'breaker', { isOpen: true }), item('load', 'load'), item(undefined, 'text')]
  const draw = (mode, more = {}) => paint.paint(all, { mode, colors, structure: structure(), results, supply, ...more })
  const show = (mode, more) => draw(mode, more).map(({ tones, value }) => [tones.join(' '), value])
  it('have the color of the mode, and its value', () => {
    expect(show('')).toEqual([['v2', ''], ['v2 v6', ''], ['v6', ''], ['v6', ''], ['plain', '']])
    expect(show('', { needsFlow: true })[0]).toEqual(['v2', '120.0 MW'])
    expect(show('loading')).toEqual([['load3', '85 %'], ['plain', ''], ['plain', ''], ['plain', ''], ['plain', '']])
    expect(show('voltage')).toEqual([['plain', ''], ['plain', ''], ['high2', '1.060'], ['low2', '0.930'], ['plain', '']])
    expect(show('supply').map(([tones]) => tones)).toEqual(['v2', 'v2 v6', 'dead', 'v6', 'plain'])
  })
  it('have a text that names the state, the origin and the limit', () => {
    const [line, trafo, breaker, load, title] = draw('').map(({ lines }) => lines)
    expect(line).toEqual(['380 kV', '120.0 MW, 3.0 Mvar (calculated from the voltages)', '85 %: 850 A of 1,000 A, permanent limit (PATL), the lowest of 2, calculated with the nominal voltage'])
    expect(trafo).toEqual(['380 kV / 110 kV'])
    expect(breaker).toEqual(['110 kV', 'open', '116.6 kV, 1.060 of the nominal voltage', 'no supply'])
    expect(load).toEqual(['110 kV', '102.3 kV, 0.930 of the nominal voltage'])
    expect(title).toEqual([])
  })
  it('are also visible without results', () => {
    for (const mode of ['', 'loading', 'voltage', 'supply']) expect(draw(mode, { results: null, supply: null }).every(({ tones, value }) => tones.length && tones[0] !== 'dead' && value === '')).toBe(true)
  })
  it('have the symbol, the name and the state of the object', () => {
    const classes = readClasses([mark('Breaker')])
    const found = new Map([['breaker', { type: `${CIM}Breaker`, name: 'B1' }], ['line', { type: `${CIM}ACLineSegment`, name: 'L1' }]])
    const items = [item('breaker', ''), item('line', '', { points: [[0, 0], [1, 1]] }), item('unknown', ''), item('breaker', '', { text: 'My title' })]
    const described = paint.describe(items, found, classes, structure(['breaker', 'Switch.open', 'true']))
    expect(described.map(({ symbol, name, isOpen }) => [symbol, name, isOpen])).toEqual([['breaker', 'B1', true], ['line', 'L1', false], ['dot', '', false], ['text', 'My title', true]])
  })
})

// [utest->dsn~ui-flow~1]
describe('the direction of a power flow', () => {
  const drawing = (power, points = [[0, 0], [100, 0]]) => [{ id: 'l', object: 'line', points, flow: [{ p: power, q: 0 }, { p: -power, q: 0 }] }, { id: 's', object: 'source', points: [[-5, 0]] }, { id: 't', object: 'trafo', points: [[105, 0]] }]
  it('goes from the terminal with a positive power to the other terminal', () => {
    const angle = (...parameters) => paint.arrows(drawing(...parameters), structure()).map((arrow) => arrow.angle % 360)
    expect([angle(100), angle(-100), angle(100, [[100, 0], [0, 0]])]).toEqual([[0], [180], [0]])
  })
  it('is not visible without a flow or without a neighbour', () => {
    expect(paint.arrows(drawing(0), structure())).toEqual([])
    expect(paint.arrows(drawing(100).slice(0, 1), structure())).toEqual([])
  })
})

// [utest->dsn~ui-voltage-map~1]
describe('the picture of the voltages', () => {
  it('has a color near a value and nothing at other places', () => {
    const { width, height, bytes } = paint.heat([{ x: 10, y: 50, value: 1.1 }, { x: 90, y: 50, value: 0.9 }], { x: 0, y: 0, width: 100, height: 100 })
    const at = (x, y) => [...bytes.slice((Math.floor(y / 100 * height) * width + Math.floor(x / 100 * width)) * 4).slice(0, 4)]
    const [high, low, empty] = [at(10, 50), at(90, 50), at(50, 5)]
    expect(high[0] > high[2] && low[2] > low[0]).toBe(true)
    expect(empty[3]).toBe(0)
  })
})

// [utest->dsn~ui-supply~1]
describe('the supply', () => {
  const supply = (...more) => { const { hasSupply } = electric.readSupply(structure(...more), (object) => object === 'source'); return ['line', 'load', 'd', 'unknown'].map(hasSupply) }
  it('ends at an open switch or an open terminal', () => {
    expect(supply()).toEqual([true, true, true, undefined])
    expect(supply(['breaker', 'Switch.open', 'true'])).toEqual([true, false, false, undefined])
    expect(supply(['l2', 'ACDCTerminal.connected', 'false'])).toEqual([true, false, false, undefined])
  })
  it('prefers the state from SSH to the normal state', () => {
    expect(supply(['breaker', 'Switch.open', 'false'], ['breaker', 'Switch.normalOpen', 'true'])).toEqual([true, true, true, undefined])
    expect(structure(['breaker', 'Switch.normalOpen', 'true']).states.get('breaker')).toBe(true)
  })
})

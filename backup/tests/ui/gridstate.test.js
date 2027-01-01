import { describe, expect, it } from 'vitest'
import { evaluate, flowsQuery, readEquipment, voltagesQuery } from '@cimnemom/drawing'
import { readClasses } from '@cimnemom/cim'
import { readTable } from '../../src/ui/lib/api.js'
import * as grid from '../../src/ui/lib/gridstate.js'
import { fileOf, resultModels } from '../../src/ui/lib/view.js'

const CIM = 'http://iec.ch/TC57/CIM100#'
/** A line between two levels of 380 kV, a transformer to 110 kV, and a second line without a flow. */
const LIMITS = [['patl', 'OperationalLimitType.isInfiniteDuration', 'true'], ['tatl', 'OperationalLimitType.isInfiniteDuration', 'false'], ['up', 'OperationalLimitType.kind', `${CIM}LimitKind.highVoltage`], ['down', 'OperationalLimitType.limitType', `${CIM}LimitTypeKind.lowVoltage`],
  ...[['i1', 'l1', 'CurrentLimit', 1000, 'patl'], ['i2', 'l1', 'CurrentLimit', 10, 'tatl'], ['s1', 'x1', 'ApparentPowerLimit', 200, 'patl'], ['v1', 'l2', 'VoltageLimit', 410, 'up'], ['v2', 'l2', 'VoltageLimit', 370, 'down']]
    .flatMap(([id, terminal, name, value, type]) => [[id, `${name}.normalValue`, value], [id, 'OperationalLimit.OperationalLimitType', type], [id, 'OperationalLimit.OperationalLimitSet', `set-${id}`], [`set-${id}`, 'OperationalLimitSet.Terminal', terminal]])]
const FACTS = [...LIMITS, ['line', 'ACLineSegment.x', 20], ['dead', 'ACLineSegment.x', 20], ['w1', 'PowerTransformerEnd.PowerTransformer', 'trafo'], ['w2', 'PowerTransformerEnd.PowerTransformer', 'trafo'],
  ['b380', 'BaseVoltage.nominalVoltage', 380], ['b110', 'BaseVoltage.nominalVoltage', 110], ['one', 'VoltageLevel.BaseVoltage', 'b380'], ['two', 'VoltageLevel.BaseVoltage', 'b380'], ['low', 'VoltageLevel.BaseVoltage', 'b110'], ['low', 'VoltageLevel.highVoltageLimit', 123], ['low', 'VoltageLevel.lowVoltageLimit', 100]]
const TERMINALS = [['l1', 'line'], ['l2', 'line'], ['x1', 'trafo'], ['x2', 'trafo'], ['d1', 'dead'], ['d2', 'dead'], ['load1', 'load'], ['edge', 'tie']]
const NODES = [['l1', 'n1'], ['l2', 'n2'], ['x1', 'n2'], ['x2', 'n3'], ['d1', 'n1'], ['d2', 'n2'], ['edge', 'border']]
const text = (rows) => rows.map((row) => row.map(String))
const facts = (rows) => text(rows).map(([s, p, o]) => ['cgmes:model:EQ', s, CIM + p, o])
const equipment = (more = []) => readEquipment({ facts: facts([...FACTS, ...more]), terminals: TERMINALS, border: [['edge']] })
const TABLES = { flows: text([['l1', 300, 40], ['l2', -298, -30], ['x1', 250, 0], ['x2', -249.5, 3], ['load1', 249.5, 0]]), voltages: text([['n1', 400], ['n2', 412], ['n3', 95], ['border', 999], ['dark', 0]]),
  nodes: NODES, containers: [['n1', 'one'], ['n2', 'two'], ['n3', 'low'], ['border', 'one'], ['dark', 'one']], changed: [] }
const state = (change = {}, more = []) => evaluate(equipment(more), { ...TABLES, ...change })

// [utest->dsn~ui-results-data~1]
describe('the state of the grid', () => {
  it('contains the loading of each object with a flow and a permanent limit', () => {
    const { loadings } = state()
    expect(loadings.map(({ object, unit }) => [object, unit])).toEqual([['line', 'A'], ['trafo', 'MVA']])
    expect(loadings[0].percent).toBeCloseTo(Math.hypot(300, 40) * 1000 / (Math.sqrt(3) * 400) / 10, 6)
    expect(loadings[1].percent).toBe(125)
  })
  it('uses the operating value of a limit', () => {
    const changed = text([['s1', `${CIM}ApparentPowerLimit.value`, 500], ['v1', `${CIM}VoltageLimit.value`, 420]])
    const found = state({ changed })
    expect(found.loadings.map(({ limit }) => limit)).toEqual([1000, 500])
    expect(found.voltages.find(({ object }) => object === 'two').high).toBe(420)
  })
  it('never makes a loading without a voltage or a flow', () => {
    expect(state({ voltages: [['n1', '0']] }).loadings.map(({ object }) => object)).toEqual(['trafo'])
    expect(state({ flows: [] })).toMatchObject({ loadings: [], losses: null, hasFlows: false })
  })
  it('counts the losses only where each end has a flow', () => {
    const { losses, withoutFlow } = state()
    expect(losses).toBeCloseTo(2.5, 9)
    expect(withoutFlow).toBe(1)
    const half = state({ flows: TABLES.flows.filter(([terminal]) => terminal !== 'l2') })
    expect([half.losses, half.withoutFlow]).toEqual([0.5, 2])
  })
  it('contains the voltages of each level with the strictest limits, without the border and without zero', () => {
    const { voltages } = state({}, [['two', 'VoltageLevel.highVoltageLimit', 420]])
    expect(voltages).toEqual([{ object: 'one', nominal: 380, lowest: 400, highest: 400 }, { object: 'two', nominal: 380, low: 370, high: 410, lowest: 412, highest: 412 }, { object: 'low', nominal: 110, low: 100, high: 123, lowest: 95, highest: 95 }])
  })
  it('finds the voltage level of a node in a bay', () => {
    const bay = state({ containers: TABLES.containers.map(([node, level]) => [node, node === 'n3' ? 'bay' : level]) }, [['bay', 'Bay.VoltageLevel', 'low']])
    expect(bay).toEqual(state())
  })
  it('uses only the newest SV of a terminal', () => {
    const flows = [...TABLES.flows.map((row) => [...row, 'old']), ['l1', '600', '0', 'new']]
    const voltages = [...TABLES.voltages.map((row) => [...row, 'old']), ['n1', '380', 'new']]
    const { loadings } = evaluate(equipment(), { ...TABLES, flows, voltages }, ['new', 'old'])
    expect(loadings[0].percent).toBeCloseTo(600 * 1000 / (Math.sqrt(3) * 380) / 10, 6)
  })
  it('does not mix the voltages of an old and a new topology', () => {
    const flows = TABLES.flows.map((row) => [...row, 'new'])
    const nodes = [...NODES, ['l1', 'before1'], ['x2', 'before3']]
    const containers = [...TABLES.containers, ['before1', 'one'], ['before3', 'low']]
    const voltages = [...TABLES.voltages.map((row) => [...row, 'new']), ['before1', '430', 'old'], ['before3', '125', 'old']]
    const found = (more) => evaluate(equipment(), { ...TABLES, flows, nodes, containers, voltages: more }, ['new', 'old'])
    expect(found(voltages).voltages.map(({ object, lowest, highest }) => [object, lowest, highest])).toEqual([['one', 400, 400], ['two', 412, 412], ['low', 95, 95]])
    // The old topology is there, but its results are not.
    expect(found(voltages.filter(([, , graph]) => graph === 'new')).notCompared.size).toBe(0)
  })
  it('counts each object with a limit that the results do not reach', () => {
    const without = (table, ...keys) => ({ [table]: TABLES[table].filter(([key]) => !keys.includes(key)) })
    const counts = (...parts) => { const { limited, notCompared } = state(...parts); return [notCompared.size, limited.size] }
    // The line, the transformer and the levels "two" and "low"
    expect(counts()).toEqual([0, 4])
    expect(counts(without('flows', 'l1'))).toEqual([1, 4])
    // Without the voltage, nobody knows the current of the line. The power of the transformer needs no voltage.
    expect(counts(without('voltages', 'n1'))).toEqual([1, 4])
    expect(counts(without('voltages', 'n2'))).toEqual([1, 4])
    // An end out of service: the flow is zero, and no voltage is necessary.
    expect(counts({ ...without('voltages', 'n1'), flows: [['l1', '0', '0']] })).toEqual([1, 4])
    expect(counts({ flows: [['l1', '0', '0'], ['x1', '0', '0']], voltages: [['n1', '0'], ['n2', '0'], ['n3', '0']] })).toEqual([0, 4])
    // The level without a node, and the limit whose terminal has no level
    expect(counts(without('containers', 'n3'))).toEqual([1, 4])
    expect(counts({ nodes: [] })).toEqual([2, 3])
  })
  it('is the same with only the necessary terminals', () => {
    // The load has no limit and no losses, but its node is the only one of a level. The node "dark" has no terminal at all.
    const more = [['far', 'VoltageLevel.BaseVoltage', 'b110'], ['alone', 'VoltageLevel.BaseVoltage', 'b110']]
    const complete = { nodes: [...NODES, ['load1', 'n4']], voltages: text([...TABLES.voltages, ['n4', 108], ['n5', 107]]), containers: [...TABLES.containers, ['n4', 'far'], ['n5', 'alone']] }
    const isNeeded = ([terminal]) => terminal !== 'load1'
    const small = { ...complete, nodes: complete.nodes.filter(isNeeded), flows: TABLES.flows.filter(isNeeded), usedNodes: [...new Set(complete.nodes.map(([, node]) => node))].map((node) => [node]) }
    const all = state(complete, more)
    expect(all.voltages.map(({ object }) => object)).toContain('far')
    expect(state(small, more)).toEqual(all)
  })
  it('needs all nodes with a terminal to find a level without a voltage', () => {
    // The load has no limit, but the results have no voltage at its node. Thus nobody knows if the limits of this level are satisfied.
    const complete = { nodes: [...NODES, ['load1', 'n4']], containers: [...TABLES.containers, ['n4', 'low']] }
    const isNeeded = ([terminal]) => terminal !== 'load1'
    const small = { ...complete, nodes: complete.nodes.filter(isNeeded), usedNodes: [...new Set(complete.nodes.map(([, node]) => node))].map((node) => [node]) }
    expect([...state(complete).notCompared]).toEqual(['low'])
    expect(state(small)).toEqual(state(complete))
    expect(state({ ...small, usedNodes: [] }).notCompared.size).toBe(0)
  })
  it('tells if only the voltage at the border is absent', () => {
    const limit = [['z', 'CurrentLimit.normalValue', 5], ['z', 'OperationalLimit.OperationalLimitSet', 'zs'], ['z', 'OperationalLimit.OperationalLimitType', 'patl'], ['zs', 'OperationalLimitSet.Terminal', 'edge']]
    const flows = [...TABLES.flows, ['edge', '1', '0']]
    const voltages = TABLES.voltages.filter(([node]) => node !== 'border')
    const counts = (change) => { const { limited, notCompared, atBorder } = state(change, limit); return [limited.size, notCompared.size, atBorder] }
    expect([{ flows, voltages }, { voltages }, { flows }].map(counts)).toEqual([[5, 1, 1], [5, 1, 0], [5, 0, 0]])
  })
  it('counts a limit whose type is not known, and a limit of an equipment', () => {
    const limit = (type, place) => [['z', 'CurrentLimit.normalValue', 5], ['z', 'OperationalLimit.OperationalLimitSet', 'zs'], ['z', 'OperationalLimit.OperationalLimitType', type], ['zs', 'OperationalLimitSet.Equipment', place]]
    const counts = (more, change) => { const { limited, notCompared } = state(change, more); return [notCompared.size, limited.size] }
    expect(counts(limit('hidden', 'dead'))).toEqual([1, 5])
    expect(counts(limit('patl', 'dead'))).toEqual([1, 5])
    expect(counts(limit('tatl', 'dead'))).toEqual([0, 4])
    expect(counts(limit('patl', 'dead'), { flows: [...TABLES.flows, ['d1', '1', '0'], ['d2', '-1', '0']] })).toEqual([0, 5])
  })
  it('has no losses if only the loads and the generators have a flow', () => {
    expect(state({ flows: TABLES.flows.filter(([terminal]) => terminal === 'load1') })).toMatchObject({ losses: null, hasFlows: false, loadings: [] })
  })
  it('needs the graph in a query only with more than one SV', () => {
    const source = { namespace: CIM, graphs: [] }
    for (const query of [flowsQuery, voltagesQuery]) expect([['a:b:c:d'], ['a:b:c:d', 'a:b:c:e']].map((files) => /SELECT[^{]*\?graph/.test(query(source, files)))).toEqual([false, true])
  })
})

// [utest->dsn~ui-results-data~1]
describe('the times in a text', () => {
  it('are short', () => {
    expect([[], [''], ['2030-01-01T00:00:00Z'], ['2030-01-01T00:00:00Z', '2030-01-01T01:00:00Z'], ['c', 'b', '2030-01-01T00:00:00Z']].map((times) => grid.timesText(times).replace(/^2030\S* \S+/, 'T'))).toEqual(['', '', 'T', 'T and 1 more time', 'T and 2 more times'])
  })
})

const uri = (value) => ({ value })
const classes = readClasses([['EQ', 'OperationalLimitSet'], ['EQ', 'Terminal'], ['TP', 'TopologicalNode'], ['SV', 'SvPowerFlow'], ['SV', 'SvVoltage']].map(([profile, name]) => ({ graph: uri(`cgmes:schema:${profile}`), class: uri(CIM + name), concrete: uri('true'), described: uri('false') })))
const item = (profile, revision = '1', change = {}) => ({ graph: `cgmes:model:${profile}`, data: `cgmes:model:${profile}:a:${change.time ?? 't'}`, revision, outdated: false, ...change })
/** A service that counts the queries. */
function service(models, leftOut = [], limited = false, signal = undefined, missing = []) {
  const asked = []
  let failures = 0
  const table = async (sparql) => { asked.push(sparql); if (failures-- > 0) throw new Error('No answer'); return [] }
  const open = async (_, { scenarioTime }) => { const report = { models: models(scenarioTime), leftOut, limited, missing }; return { report, classes, graphs: [...new Set(report.models.map(({ graph }) => graph))], table, tableOfFiles: table } }
  return { asked, fail: (value) => { failures = value }, read: grid.makeReader({ entries: [] }, { mas: [], scenarioTime: '' }, signal, open) }
}

// [utest->dsn~ui-results-data~1]
describe('the reader of the times', () => {
  it('reads the complete topology if a terminal has an old and a new node', async () => {
    // The old node of the load has no limited terminal. Only the complete table shows that a newer node replaces it.
    const nodes = [...NODES, ['l1', 'before1'], ['load1', 'n4'], ['load1', 'before4']]
    const isNeeded = ([terminal]) => terminal !== 'load1'
    const containers = [...TABLES.containers, ['before1', 'one'], ['n4', 'low'], ['before4', 'low']]
    const flows = TABLES.flows.map((row) => [...row, 'cgmes:file:SV:a:y'])
    const voltages = [...text([...TABLES.voltages, ['n4', 96]]).map((row) => [...row, 'cgmes:file:SV:a:y']), ['before1', '430', 'cgmes:file:SV:a:x'], ['before4', '125', 'cgmes:file:SV:a:x']]
    const asked = []
    const answer = (sparql) => {
      asked.push(sparql)
      if (sparql.includes('SvPowerFlow.p')) return flows
      if (sparql.includes('SvVoltage.v')) return voltages
      if (sparql.includes('FILTER(?b != ?c)')) return [['l1']]
      if (sparql.includes('ConnectivityNodeContainer') && sparql.includes('TopologicalNode')) return containers
      if (/SELECT DISTINCT \?b/.test(sparql)) return [...new Set(nodes.map(([, node]) => node))].map((node) => [node])
      if (sparql.includes('Terminal.TopologicalNode')) return sparql.includes('OperationalLimitSet') ? nodes.filter(isNeeded) : nodes
      if (sparql.includes('BaseVoltage.nominalVoltage')) return facts(FACTS)
      if (sparql.includes('Terminal.ConductingEquipment')) return TERMINALS
      return []
    }
    const models = [item('EQ'), item('TP', '1', { time: 'x' }), item('TP', '2', { time: 'y' }), item('SV', '1', { time: 'x' }), item('SV', '2', { time: 'y' })]
    const graphs = ['cgmes:model:EQ', 'cgmes:model:TP', 'cgmes:model:SV']
    const open = async () => ({ report: { models, leftOut: [] }, classes, graphs, table: async (sparql) => answer(sparql), tableOfFiles: async (sparql) => answer(sparql) })
    const found = await grid.makeReader({ entries: [] }, { mas: [] }, undefined, open)('t1')
    const expected = evaluate(readEquipment({ facts: facts(FACTS), terminals: TERMINALS, border: [] }), { flows, voltages, nodes, containers, changed: [] }, ['cgmes:file:SV:a:y', 'cgmes:file:SV:a:x'])
    expect(found.voltages).toEqual(expected.voltages)
    expect(found.voltages.find(({ object }) => object === 'low')).toMatchObject({ lowest: 95, highest: 96 })
    expect(found).toMatchObject({ loadings: expected.loadings, notCompared: expected.notCompared })
  })
  it('stops after a change of the selection', async () => {
    const stop = new AbortController()
    const { asked, read } = service(() => [item('EQ'), item('SV')], [], false, stop.signal)
    const reading = read('t1')
    stop.abort()
    await expect(reading).rejects.toThrow()
    expect(asked.length).toBeGreaterThan(0)
  })
  it('tells if the equipment is not in the context, and which model is missing', async () => {
    const without = service(() => [item('SSH'), item('TP'), item('SV')], [], false, undefined, [{ model: 'urn:uuid:eq', neededBy: 'cgmes:model:SSH:a:t' }])
    expect(await without.read('t1')).toMatchObject({ problem: '', hasEquipment: false, missing: ['urn:uuid:eq'] })
    expect(await service(() => [item('EQ'), item('SV')]).read('t1')).toMatchObject({ hasEquipment: true, missing: [] })
  })
  it('tells that a result is absent or outdated, and asks nothing more', async () => {
    const absent = service(() => [item('EQ')])
    expect(await absent.read('t1')).toEqual({ time: 't1', problem: 'There are no results of a power flow (SV).' })
    expect(absent.asked).toEqual([])
    expect((await service(() => [item('EQ')], [{ data: 'cgmes:model:SV:a:t', reason: 'It uses an old SSH.' }]).read('t1')).problem).toBe('The results of the power flow (SV) are not in this context: It uses an old SSH.')
    expect((await service(() => [item('EQ'), item('SV', '1', { outdated: true })]).read('t1')).problem).toBe('The results of the power flow (SV) are not up to date.')
  })
  it('does not tell a user more than the service permits', async () => {
    const { read } = service(() => [item('EQ')], [], true)
    expect((await read('t1')).problem).toBe('There are no results of a power flow (SV) that you can read and that are up to date.')
    expect((await service(() => [item('EQ'), item('SV')], [], true).read('t1')).isPartial).toBe(true)
  })
  it('asks again after an error', async () => {
    const { read, fail } = service((time) => [item('EQ'), item('TP'), item('SV', time)])
    fail(Infinity)
    await expect(read('t1')).rejects.toThrow('No answer')
    // Only one query fails. The second try reads the time.
    fail(1)
    expect((await read('t1')).problem).toBe('')
    fail(0)
    expect((await read('t2')).problem).toBe('')
  })
  it('names the authorities of the results', async () => {
    expect((await service(() => [item('EQ'), item('SV', '1', { mas: 'a' }), item('SV', '2', { mas: 'b', time: 'x' }), item('SV', '3', { mas: 'c', time: 'y', outdated: true })]).read('t1')).sources).toEqual(['b', 'a'])
  })
  it('reads the limits only one time, also if the other profiles change', async () => {
    const { asked, read } = service((time) => [item('EQ'), item('SSH', time), item('TP', 'static'), item('SV', time)])
    await read('t1')
    const first = asked.length
    await read('t2')
    // The flows, the voltages and the changed limits. The topology is the same for the two times.
    expect([first, asked.length - first]).toEqual([8, 3])
    expect(asked.filter((sparql) => sparql.includes('BaseVoltage.nominalVoltage'))).toHaveLength(1)
  })
  it('reads the limits again if the equipment is different', async () => {
    const { asked, read } = service((time) => [item('EQ', time), item('SV', time)])
    await read('t1')
    await read('t2')
    expect(asked.filter((sparql) => sparql.includes('BaseVoltage.nominalVoltage'))).toHaveLength(2)
  })
  it('sorts more than one SV, and names their files', () => {
    const models = [item('SV', '01a', { time: 'x' }), item('SV', '01c', { time: 'y' }), item('SV', '01b', { time: 'z' }), item('EQ')]
    expect(resultModels({ report: { models }, classes, graphs: ['cgmes:model:SV', 'cgmes:model:EQ'] }).map(fileOf)).toEqual(['cgmes:file:SV:a:y', 'cgmes:file:SV:a:z', 'cgmes:file:SV:a:x'])
    expect(['cgmes:boundary:EQ:b', 'cgmes:common:EQ:c'].map((data) => fileOf({ data }))).toEqual(['cgmes:boundary-file:EQ:b', 'cgmes:common-file:EQ:c'])
  })
})

// [utest->dsn~ui-results-data~1]
describe('a table of the service', () => {
  it('is a list of texts', () => {
    expect(readTable('a,b\r\nurn:1,2.5\r\nurn:2,\r\n')).toEqual([['urn:1', '2.5'], ['urn:2', '']])
    expect(readTable('a\n')).toEqual([])
    expect(readTable('a,b\r\n"x,""y""",1\r\n,2\r\n')).toEqual([['x,"y"', '1'], ['', '2']])
  })
})

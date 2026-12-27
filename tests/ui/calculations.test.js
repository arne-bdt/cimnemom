import { afterEach, describe, expect, it, vi } from 'vitest'
import * as calculations from '../../src/ui/lib/calculations.js'

const module = { name: 'a', available: true, parameters: [
  { name: 'limits', title: 'Reactive limits', group: 'Control', type: 'BOOLEAN', initial: 'true', values: null, advanced: false },
  { name: 'steps', title: 'Iterations', group: 'Solver', type: 'INTEGER', initial: '15', values: null, advanced: true },
  { name: 'part', title: 'Part', group: 'Control', type: 'TEXT', initial: 'MAIN_PART', values: ['MAIN_PART', 'ALL'], advanced: false }] }
afterEach(() => vi.unstubAllGlobals())

// [utest->dsn~ui-calculation~6]
describe('the calculations', () => {
  it('use an available module', () => {
    const absent = { name: 'b', available: false }
    expect(calculations.chosenModule([absent, module], { module: 'b' })).toBe(module)
    expect(calculations.chosenModule([module, { ...module, name: 'c' }], { module: 'c' }).name).toBe('c')
    expect(calculations.chosenModule([absent], {})).toBeNull()
  })
  it('keep only the changed parameters', () => {
    const setting = { module: 'a', parameters: { a: { steps: '20', old: 'x' }, b: { y: '1' } } }
    const values = calculations.valuesOf(module, setting)
    expect(values).toEqual({ limits: 'true', steps: '20', part: 'MAIN_PART' })
    expect(calculations.changedValues(module, values)).toEqual({ steps: '20' })
    expect(calculations.withValues(setting, module, { ...values, steps: '15' })).toEqual({ module: 'a', parameters: { a: {}, b: { y: '1' } } })
  })
  it('find parameters and problems', () => {
    expect(calculations.groupsOf(module.parameters).map(([name, items]) => [name, items.length])).toEqual([['Control', 2], ['Solver', 1]])
    expect(calculations.groupsOf(module.parameters, 'solver iter').map(([name]) => name)).toEqual(['Solver'])
    const problem = (type, value, values) => calculations.problemOfValue({ type, initial: '1', values }, value) !== ''
    expect([problem('INTEGER', '1.5'), problem('INTEGER', ''), problem('NUMBER', '1e-4'), problem('NUMBER', 'x'), problem('LIST', 'BE,XX', ['BE']), problem('LIST', '', ['BE'])]).toEqual([true, true, false, true, true, false])
    expect(['MAIN_CONNECTED', 'NONE', 'BE', 'ControlArea'].map(calculations.valueText)).toEqual(['Main connected', 'None', 'BE', 'ControlArea'])
  })
  it('tell each status until the end', async () => {
    const run = (status, result) => [{ id: '2', status, result }]
    const answers = [{ id: '1', status: 'CALCULATING', change: 2, runs: run('CALCULATING') }, { id: '1', status: 'DONE', change: 5, runs: run('DONE', { milliseconds: { load: 1234 } }) }]
    vi.stubGlobal('fetch', vi.fn(async () => new Response(JSON.stringify(answers.shift()))))
    const told = []
    const last = await calculations.follow('/d', { id: '1', status: 'WAITING', change: 0, runs: run('WAITING') }, (state) => told.push(calculations.statusText(state)))
    expect(told).toEqual(['calculates', 'complete'])
    expect(fetch.mock.calls.map(([path]) => path)).toEqual(['/d/calculations/1?after=0', '/d/calculations/1?after=2'])
    expect(calculations.stepsOf(last.runs[0])).toEqual([['Read the grid', '1.23 s']])
  })
  it('offer one time, a day, or all times', () => {
    const grid = (scenarioTime, mas) => ({ kind: 'grid', data: { scenarioTime, mas } })
    const entries = [grid('2026-01-01T10:30:00Z', 'a'), grid('2026-01-01T11:30:00Z', 'a'), grid('2026-01-02T10:30:00Z', 'a'), grid('2026-01-03T10:30:00Z', 'b')]
    const selection = { mas: ['a'], scenarioTime: '' }
    expect(calculations.timeChoices(selection, entries).map(({ times }) => times.length)).toEqual([0, 2, 3])
    expect(calculations.timeChoices({ ...selection, mas: ['b'] }, entries)).toEqual([])
  })
  it('show the progress and the values of many times', () => {
    const runs = [{ status: 'DONE', result: { values: [{ name: 'Status', value: 'Converged' }, { name: 'Balance', value: '-3.1', unit: 'MW' }] } }, { status: 'FAILED' }, { status: 'WAITING' }]
    expect(calculations.progressOf({ runs })).toEqual({ all: 3, done: 2, failed: 1, text: '2 of 3 times complete, 1 without a result' })
    expect(calculations.valuesOfRuns(runs).different).toEqual([{ name: 'Status', unit: undefined, isNumber: false }, { name: 'Balance', unit: 'MW', isNumber: true }])
    const other = { status: 'DONE', result: { values: [{ name: 'Status', value: 'Converged' }, { name: 'Balance', value: '7', unit: 'MW' }] } }
    const { same, different } = calculations.valuesOfRuns([...runs, other])
    expect([same.map(({ value }) => value), different.map(({ name }) => name)]).toEqual([['Converged'], ['Balance']])
    expect(runs.map((run) => calculations.valueOfRun(run, 'Balance'))).toEqual(['-3.1', '', ''])
  })
  it('show each violated limit one time with its worst time', () => {
    const problem = (object, kind, percent) => ({ object, name: object, kind, percent, value: percent, limit: 100, unit: 'A', permittedSeconds: 60 })
    const run = (scenarioTime, violations, converged = true) => ({ scenarioTime, result: { converged, values: [], violations } })
    const found = calculations.limitsOfRuns([run('t1', [problem('a', 'OVERLOAD', 105), problem('v', 'LOW_VOLTAGE', 60)]), run('t2', [problem('b', 'OVERLOAD', 107), problem('a', 'OVERLOAD', 120)]), run('t3', null, false), { status: 'WAITING' }])
    expect(found.map(({ name, percent, time, times }) => [name, percent, time, times])).toEqual([['a', 120, 't2', 2], ['b', 107, 't2', 1], ['v', 60, 't1', 1]])
    expect([{ kind: 'OVERLOAD' }, { kind: 'SHORT_CIRCUIT' }].map(calculations.problemText)).toEqual(['Overload', 'Short circuit'])
    // No problem is different from "not examined".
    expect([calculations.limitsOfRuns([run('t1', [])]), calculations.limitsOfRuns([run('t1', undefined)])]).toEqual([[], null])
    expect(calculations.isShort([run('t1', Array(calculations.LARGEST).fill(problem('a', 'OVERLOAD', 105)))])).toBe(true)
  })
  it('show only the parameters of the selected function', () => {
    const both = { ...module, parameters: [...module.parameters, { name: 'kinds', type: 'LIST', initial: 'LINE', values: ['LINE'], function: 'OUTAGES' }] }
    const names = (name) => calculations.forFunction(both, name).parameters.map((item) => item.name)
    expect([names('POWER_FLOW').includes('kinds'), names('OUTAGES').includes('kinds'), names('OUTAGES').includes('steps')]).toEqual([false, true, true])
    expect(['OUTAGES', 'SHORT_CIRCUIT'].map(calculations.functionText)).toEqual(['Outages (N-1)', 'Short circuit'])
  })
  it('show each outage one time, and the most serious ones first', () => {
    const outage = (object, change) => ({ object, name: object, kind: 'LINE', status: 'SOLVED', lostLoad: 0, count: 0, violations: [], ...change })
    const overload = (percent) => ({ count: 2, violations: [{ object: 'x', kind: 'OVERLOAD', percent }] })
    const run = (scenarioTime, outages) => ({ scenarioTime, result: { converged: true, outages } })
    const found = calculations.outagesOfRuns([run('t1', [outage('a', overload(110)), outage('b', { lostLoad: 5 })]), run('t2', [outage('a', overload(130)), outage('c', { status: 'NO_SOLUTION' })]), { status: 'WAITING' }])
    expect(found.map(({ name, time, times }) => [name, time, times])).toEqual([['c', 't2', 1], ['a', 't2', 2], ['b', 't1', 1]])
    expect(found.map(calculations.outageProblem)).toEqual(['No solution', '2 violated limits', 'Load without a supply'])
    // No problem is different from "not examined".
    expect([calculations.outagesOfRuns([run('t1', [])]), calculations.outagesOfRuns([run('t1', undefined)])]).toEqual([[], null])
  })
  it('show the smallest capacity of each place', () => {
    const place = (name, capacity, change) => ({ object: 'level', name, capacity, limit: null, reason: 'LARGEST_POWER', ...change })
    const run = (scenarioTime, capacities) => ({ scenarioTime, result: { converged: true, capacities } })
    const found = calculations.capacitiesOfRuns([run('t1', [place('bus 1', 20), place('bus 2', 5, { limit: { kind: 'OVERLOAD' }, reason: 'VIOLATED_BEFORE' })]), run('t2', [place('bus 1', 10, { reason: 'NO_RESERVE' }), place('bus 2', 7), place('bus 3', 500)]), { status: 'WAITING' }])
    expect(found.map(({ name, capacity, time }) => [name, capacity, time])).toEqual([['bus 2', 5, 't1'], ['bus 1', 10, 't2'], ['bus 3', 500, 't2']])
    expect(found.map(calculations.capacityReason)).toEqual(['Overload, also without the connection', 'The generators have no more reserve', 'The largest examined power'])
    expect(calculations.capacitiesOfRuns([run('t1', undefined)])).toBe(null)
    expect(['POWER_FLOW', 'CAPACITY', undefined].map((name) => calculations.isReport({ request: { function: name } }))).toEqual([false, true, false])
  })
  it('tell that a report is not complete', () => {
    const run = (number, capacities) => ({ result: { values: [{ name: 'Examined places', value: String(number) }], capacities } })
    expect([[run(2, [{}, {}])], [run(3, [{}, {}])], [run(3, undefined)]].map(calculations.hasMorePlaces)).toEqual([false, true, false])
    // The list of the service has no reports.
    const calculation = (name, status, runs) => ({ request: { function: name }, status, runs })
    expect([calculation('CAPACITY', 'DONE', [run(3, null)]), calculation('CAPACITY', 'DONE', [run(0, [])]), calculation('CAPACITY', 'CALCULATING', [run(3, null)]), calculation('POWER_FLOW', 'DONE', [run(3, null)])].map(calculations.needsReport))
      .toEqual([true, false, false, false])
  })
  it('do not use a choice that the grid does not contain any more', () => {
    expect([calculations.authorityOf('b', ['a', 'b']), calculations.authorityOf('b', ['a']), calculations.authorityOf('c', ['a', 'b'])]).toEqual(['b', '', ''])
  })
  it('send the selected data', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => new Response('{}')))
    await calculations.startCalculation('/d', { at: 'branch=work', mas: ['http://x'], scenarioTime: '2026-01-01T00:30:00Z' }, [], { module: 'a', parameters: { steps: '3' }, authority: '', incomplete: false })
    const [path, { body }] = fetch.mock.calls[0]
    expect(path).toBe('/d/calculations?branch=work&mas=http%3A%2F%2Fx&scenarioTime=2026-01-01T00%3A30%3A00Z')
    expect(JSON.parse(body)).toEqual({ module: 'a', parameters: { steps: '3' }, incomplete: false })
    await calculations.startCalculation('/d', { at: '', mas: [], scenarioTime: '2026-01-01T00:30:00Z' }, [], { module: 'a', parameters: {}, times: ['x', 'y'], incomplete: false })
    expect(fetch.mock.calls[1][0]).not.toContain('scenarioTime')
    expect(JSON.parse(fetch.mock.calls[1][1].body).scenarioTimes).toEqual(['x', 'y'])
    const target = (from) => calculations.targetOf({ from }, [{ branch: 'temporary-1' }])
    // The result of a different calculation disappears. Thus it cannot get a result.
    expect(['main', '01234567-89ab-7def-8123-456789abcdef', 'temporary-1', 'temporary-2'].map(target)).toEqual(['main', null, 'temporary-1', null])
  })
})

it('a result has a previous result with the same authorities and the same time', () => {
  const item = (id, created, scenarioTime, status = 'DONE', authorities = ['a']) => ({ id, created, branch: `temporary-${id}`, request: { authorities }, runs: [{ status, scenarioTime }] })
  const list = [item('5', '05', 't1'), item('4', '04', 't2'), item('3', '03', 't1', 'FAILED'), item('2', '02', 't1'), item('1', '01', 't1'), item('0', '03', 't1', 'DONE', ['b'])]
  expect(calculations.previousResult(list, list[0], list[0].runs[0]).id).toBe('2')
  expect(calculations.previousResult(list, list[4], list[4].runs[0])).toBe(undefined)
})

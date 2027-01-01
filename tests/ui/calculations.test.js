import { afterEach, describe, expect, it, vi } from 'vitest'
import * as calculations from '../../src/ui/lib/calculations.js'

const module = { name: 'a', available: true, parameters: [
  { name: 'limits', title: 'Reactive limits', group: 'Control', type: 'BOOLEAN', initial: 'true', values: null, advanced: false },
  { name: 'steps', title: 'Iterations', group: 'Solver', type: 'INTEGER', initial: '15', values: null, advanced: true },
  { name: 'part', title: 'Part', group: 'Control', type: 'TEXT', initial: 'MAIN_PART', values: ['MAIN_PART', 'ALL'], advanced: false }] }
afterEach(() => vi.unstubAllGlobals())

// [utest->dsn~ui-calculation~15]
describe('the calculations', () => {
  it('use an available module', () => {
    const absent = { name: 'b', available: false }
    expect(calculations.chosenModule([absent, module], { module: 'b' })).toBe(module)
    expect(calculations.chosenModule([module, { ...module, name: 'c' }], { module: 'c' }).name).toBe('c')
    expect(calculations.chosenModule([absent], {})).toBeNull()
  })
  // [utest->dsn~workflow-checks~1]
  it('do not show the function of a workflow', async () => {
    const [both, check, absent] = [{ name: 'a', functions: ['CHECK', 'POWER_FLOW'] }, { name: 'b', functions: ['CHECK'] }, { name: 'c', available: false }]
    vi.stubGlobal('fetch', vi.fn(async () => new Response(JSON.stringify([both, check, absent]))))
    expect(await calculations.readModules()).toEqual([{ name: 'a', functions: ['POWER_FLOW'] }, absent])
  })
  // [utest->dsn~ui-calculation~15]
  it('tell what the bar shows differently from a result', () => {
    const item = { from: 'main', commit: 'c1', request: { authorities: ['b', 'a'], scenarioTimes: ['2030-01-01T00:00:00Z', '2030-01-01T01:00:00Z'] } }
    const bar = { at: '', mas: ['a', 'b'], scenarioTime: '2030-01-01T01:00:00.000Z' }
    const different = (selection, data = { commit: 'c2' }, change = {}) => calculations.differentInputs({ ...item, ...change }, { ...bar, ...selection }, data)
    expect([different({}), different({ at: 'branch=main' }), different({ scenarioTime: '' }), different({ at: 'commit=c1' }, { commit: 'c1' })]).toEqual([[], [], [], []])
    expect(different({ at: 'branch=plan', mas: [], scenarioTime: '2030-01-01T02:00:00Z' })).toEqual(['version', 'selection of authorities', 'scenario time'])
    expect(different({}, undefined, { from: 'plan' })).toEqual(['version'])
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
    expect(calculations.timeChoices(selection, { entries }).map(({ times }) => times.length)).toEqual([0, 2, 3])
    expect(calculations.timeChoices({ ...selection, mas: ['b'] }, { entries })).toEqual([])
  })
  it('use the times of the data, and not the ones of earlier results', () => {
    const grid = (scenarioTime, result = false) => ({ kind: 'grid', result, data: { scenarioTime, mas: 'a' } })
    const result = grid('2026-01-01T00:00:00Z', true)
    expect(calculations.timesOf({ mas: [] }, [result, grid(null), grid('2026-01-01T10:30:00Z')])).toEqual(['2026-01-01T10:30:00Z'])
    expect(calculations.timesOf({ mas: [] }, [result])).toEqual(['2026-01-01T00:00:00Z'])
  })
  // [utest->dsn~substitutes~1]
  it('come from the user if no data of the study has a time', () => {
    const grid = (scenarioTime, result = false) => ({ kind: 'grid', result, data: { scenarioTime, mas: 'a' } })
    const [study, copy] = [{ start: '2026-01-01T00:00:00Z' }, [grid(null), grid('2026-01-01T00:00:00Z', true)]]
    expect(calculations.needsTime({ mas: [] }, { study, entries: copy })).toBe(true)
    expect(calculations.needsTime({ mas: ['b'] }, { study, entries: [...copy, grid('2026-01-01T10:30:00Z')] })).toBe(true)
    expect(calculations.needsTime({ mas: [] }, { study, entries: [...copy, grid('2026-01-01T10:30:00Z')] })).toBe(false)
    expect(calculations.needsTime({ mas: [] }, { study: null, entries: copy })).toBe(false)
    expect(calculations.reasonsAgainstStart({ hasWrongTime: true })).toBe('Select a time in the period of the study.')
  })
  it('show the progress and the values of many times', () => {
    const runs = [{ status: 'DONE', result: { values: [{ name: 'Status', value: 'Converged' }, { name: 'Balance', value: '-3.1', unit: 'MW' }] } }, { status: 'FAILED' }, { status: 'WAITING' }]
    expect(calculations.progressOf({ runs })).toEqual({ all: 3, done: 2, failed: 1, text: '2 of 3 times complete, 1 without a result' })
    expect(calculations.progressOf({ runs: [runs[0], { status: 'STOPPED' }] }).text).toBe('1 of 2 times complete')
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
  })
  // [utest->dsn~capability-limits~1]
  it('tell that a list of violated limits is not complete', () => {
    const run = (length, count, name = 'Violated limits') => ({ result: { converged: true, values: count === undefined ? [] : [{ name, value: `${count}` }], violations: Array(length).fill({}) } })
    expect([run(50, 50), run(50, 51), run(50, 51, 'Violated limits without an outage'), run(1), run(0), { status: 'WAITING' }].map(calculations.isShortList)).toEqual([false, true, true, true, false, false])
    expect(calculations.shortText([run(2, 2)], 'x.max-violations')).toBe('')
    expect(calculations.shortText([run(50, 51)], 'x.max-violations')).toBe('The list contains only the 50 largest problems. An administrator can increase the setting x.max-violations.')
    expect(calculations.shortText([run(1, 2)], '')).toBe('The list contains only the largest problem.')
    expect(calculations.shortText([run(2, 2), run(7, 9)], '')).toBe('For each time, the list contains only the 7 largest problems.')
  })
  it('find the setting of the module that calculated', () => {
    const modules = [{ name: 'old' }, { name: 'a', limits: [{ setting: 'powsybl.max-outages', value: 5 }] }]
    const setting = (name, limit) => calculations.settingOf(modules, { request: { module: name } }, limit)
    expect([setting('a', 'max-outages'), setting('a', 'outages'), setting('old', 'max-outages'), setting('absent', 'max-outages')]).toEqual(['powsybl.max-outages', '', '', ''])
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
    const run = (number, capacities, leftOut) => ({ status: 'DONE', result: { values: [{ name: 'Examined places', value: String(number) }], capacities, leftOut } })
    expect([[run(2, [{}, {}])], [run(3, undefined)], [run(3, null, 1)], []].map(calculations.absentPlaces)).toEqual([[], [], [], []])
    const [ofModule, ...others] = calculations.absentPlaces([run(5, [{}, {}])])
    expect(ofModule).toMatch(/^3 places with the most capacity are absent, because the module .* nominal voltages .* powsybl\.places\.$/)
    expect(others).toEqual([])
    // The two reasons need different advice.
    const two = calculations.absentPlaces([run(5, [{}, {}], 2), run(2, [{}, {}])])
    expect(two[0]).toMatch(/^For a time, up to 1 place with the most capacity is absent, because the module/)
    expect(two[1]).toMatch(/^For a time, up to 2 places with the most capacity are absent, because the service .* fewer times together\. .* nmm\.calculation-entries\.$/)
    // A place can have less capacity at the time when it is absent.
    const warning = 'a place can have less capacity than the table shows'
    expect(two.filter((text) => text.includes(warning))).toHaveLength(2)
    expect(ofModule).not.toContain(warning)
    const outages = (number, count, leftOut) => ({ result: { values: [{ name: 'Outages with a problem', value: String(number) }], outages: Array.from({ length: count }, () => ({})), leftOut } })
    expect(calculations.absentOutages([outages(2, 2)])).toEqual([])
    expect(calculations.absentOutages([outages(120, 100)])).toEqual(['20 less serious outages are absent, because the module sends only the most serious ones.'])
    expect(calculations.absentOutages([outages(120, 100)], 'powsybl.max-outages')[0]).toMatch(/ An administrator can increase the setting powsybl\.max-outages\.$/)
    expect(calculations.absentOutages([outages(100, 10, 90)])).toEqual(['90 less serious outages are absent, because the service keeps a limited number of entries. An administrator can increase the setting nmm.calculation-entries.'])
    expect(calculations.absentOutages([outages(100, 10, 90), outages(1, 1)])[0]).toContain('an outage can be worse, or occur at more times, than the table shows')
    // The list of the service has no reports.
    const calculation = (name, status, runs) => ({ request: { function: name }, status, runs })
    expect([calculation('CAPACITY', 'DONE', [run(3, null)]), calculation('CAPACITY', 'DONE', [run(0, [])]), calculation('CAPACITY', 'CALCULATING', [run(3, null)]), calculation('POWER_FLOW', 'DONE', [run(3, null)]),
      calculation('CAPACITY', 'STOPPED', [run(3, null), { status: 'STOPPED' }]), calculation('CAPACITY', 'STOPPED', [{ status: 'STOPPED' }])].map(calculations.needsReport)).toEqual([true, false, false, false, true, false])
  })
  it('do not use a choice that the grid does not contain any more', () => {
    expect([calculations.authorityOf('b', ['a', 'b']), calculations.authorityOf('b', ['a']), calculations.authorityOf('c', ['a', 'b'])]).toEqual(['b', '', ''])
  })
  it('propose the authority of the last calculation, or of the only result', () => {
    const [before, result] = [{ request: { authority: 'a' } }, (mas) => ({ data: `cgmes:model:SV:${mas}`, mas })]
    const propose = (...parameters) => calculations.authorityOf('', ['a', 'b'], ...parameters)
    expect([propose([{ request: {} }, before], [result('b')]), propose([], [result('b')]), propose([], [result('a'), result('b')]), propose([{ request: { authority: 'gone' } }], []), calculations.authorityOf('b', ['a', 'b'], [before])]).toEqual(['a', 'b', '', '', 'b'])
  })
  it('tell why a calculation cannot start', () => {
    expect(calculations.reasonsAgainstStart({ needsOwner: true, hasProblem: true })).toBe('Select the authority of the result. Correct the parameters.')
    expect(calculations.reasonsAgainstStart({ hasProblem: false, needsOwner: false, needsPermission: false })).toBe('')
  })
  it('show the key figures first, with the worst time', () => {
    const run = (scenarioTime, values) => ({ scenarioTime, result: { values: Object.entries(values).map(([name, value]) => ({ name, value: String(value), ...name === 'Highest loading' ? { unit: '%' } : {} })) } })
    const figures = (name, ...runs) => calculations.figuresOf({ request: { function: name }, runs })
    const values = { 'Violated limits': 0, 'Highest loading': 80, Iterations: 3, 'Generators that do not reach their voltage': 2 }
    expect(figures(undefined, run('t1', values)).map(({ name, value, isBad, time }) => [name, value, isBad, time])).toEqual([['Violated limits', '0', false, null], ['Highest loading', '80', false, null], ['Generators that do not reach their voltage', '2', true, null]])
    expect(figures('POWER_FLOW', run('t1', values), run('t2', { 'Highest loading': 120 }), { scenarioTime: 't3' })[1]).toMatchObject({ value: '120', unit: '%', time: 't2', isBad: true })
    expect(figures('OUTAGES', run('t1', { 'Examined outages': 9, 'Outages with a problem': 4 }))).toMatchObject([{ value: '4', all: '9', isBad: true }])
    expect(calculations.detailsOf(run('t1', values).result.values, figures(undefined, run('t1', values))).map(({ name }) => name)).toEqual(['Iterations'])
  })
  it('show which part is complete', () => {
    expect(calculations.partOf({ runs: [{ problem: '63 of 182 outages' }] })).toEqual({ done: 63, all: 182, text: '63 of 182 outages' })
    expect([calculations.partOf({ runs: [{ problem: null }] }), calculations.partOf({ runs: [{ problem: 'Reads the grid' }] })]).toEqual([null, null])
    expect(calculations.partOf({ runs: [{ status: 'DONE' }, { status: 'WAITING' }] })).toMatchObject({ done: 1, all: 2 })
  })
  it('open a drawing with the colors of the problem', () => {
    expect([{ kind: 'LOW_VOLTAGE' }, { kind: 'OVERLOAD' }, undefined].map(calculations.modeFor)).toEqual(['voltage', 'loading', 'loading'])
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

it('a comparison finds a result that ended while the user looked at a different calculation', async () => {
  const item = (id, status) => ({ id, created: id, status, branch: `temporary-${id}`, request: { authorities: [] }, runs: [{ status, scenarioTime: 't1' }] })
  const [old, shown] = [item('1', 'WAITING'), item('2', 'DONE')]
  // The page knows only the old status.
  expect(calculations.previousResult([shown, old], shown, shown.runs[0])).toBe(undefined)
  vi.stubGlobal('fetch', vi.fn(async () => new Response(JSON.stringify([shown, item('1', 'DONE')]))))
  expect((await calculations.readPrevious('/d', shown, shown.runs[0])).branch).toBe('temporary-1')
  expect(fetch.mock.calls[0][0]).toBe('/d/calculations')
})

it('a hidden window does not ask for news', async () => {
  const listeners = new Set()
  const page = { hidden: true, addEventListener: (_, call) => listeners.add(call), removeEventListener: (_, call) => listeners.delete(call) }
  vi.stubGlobal('document', page)
  vi.stubGlobal('fetch', vi.fn(async () => new Response(JSON.stringify({ id: '1', status: 'DONE', change: 1, runs: [] }))))
  const following = calculations.follow('/d', { id: '1', status: 'WAITING', change: 0, runs: [] }, () => {})
  await new Promise((next) => setTimeout(next, 20))
  expect(fetch).not.toHaveBeenCalled()
  page.hidden = false
  for (const call of listeners) call()
  expect((await following).status).toBe('DONE')
  expect(listeners.size).toBe(0)
})

// [utest->dsn~ui-calculation-overview~1]
describe('the overview of the calculations', () => {
  const times = (change) => ({ all: 1, waiting: 0, active: 0, done: 0, failed: 0, stopped: 0, first: null, last: null, ...change })
  const item = (id, status, change) => ({ id, function: 'POWER_FLOW', status, created: '2026-01-01T09:30:00Z', authorities: [], times: times(), progress: null, problem: null, ...change })
  const text = (...parts) => { const one = item('1', ...parts); return calculations.stateOf(one) + calculations.detailOf(one) }
  it('tells the status in words', () => {
    const many = (change) => ({ times: times({ all: 1000, ...change }) })
    expect([text('WAITING', many()), text('LOADING'), text('CALCULATING'), text('CALCULATING', { progress: '3 of 9 outages' }), text('CALCULATING', many({ done: 311, failed: 1 }))])
      .toEqual(['waiting', 'running, reads the grid', 'running', 'running, 3 of 9 outages', 'running, 312 of 1000 times'])
    expect([text('DONE'), text('DONE', many({ done: 997, failed: 3 })), text('FAILED', { problem: 'No solution.' }), text('STOPPED'), text('STOPPED', many({ done: 12, stopped: 988 }))])
      .toEqual(['successful', 'successful, 3 of 1000 times failed', 'failed: No solution.', 'stopped', 'stopped after 12 of 1000 times'])
  })
  it('counts the calculations of each status', () => {
    const list = [item('1', 'WAITING'), item('2', 'STORING'), item('3', 'LOADING'), item('4', 'STOPPED')]
    expect(calculations.stateChoices(list).map(([, name]) => name)).toEqual(['All (4)', 'Waiting (1)', 'Running (2)', 'Successful (0)', 'Failed (0)', 'Stopped (1)'])
  })
  it('tells only the calculations that ended', () => {
    const before = [item('1', 'WAITING'), item('2', 'CALCULATING'), item('3', 'DONE')]
    expect(calculations.endsOf(before, [item('1', 'CALCULATING'), item('2', 'STOPPED'), item('3', 'DONE'), item('4', 'DONE')])).toMatch(/^Power flow of 2026-01-01 .*: stopped\.$/)
    expect(calculations.endsOf(before, before)).toBe('')
  })
  it('shows the duration and the data', () => {
    expect([400, 59_600, 3_725_000].map(calculations.durationText)).toEqual(['0:00:00', '0:01:00', '1:02:05'])
    expect(calculations.dataText(item('1', 'DONE'))).toBe('all authorities')
    expect(calculations.dataText(item('1', 'DONE', { times: times({ all: 2, first: '2026-01-01T00:30:00Z', last: '2026-01-01T01:30:00Z' }) }))).toBe('all authorities, 2 times, 2026-01-01')
    expect(calculations.dataText(item('1', 'DONE', { times: times({ all: 96, first: '2026-01-01T12:00:00Z', last: '2026-01-04T12:00:00Z' }) }))).toBe('all authorities, 96 times, 2026-01-01 to 2026-01-04')
    expect(calculations.titleOf('CAPACITY', '2026-01-01T09:30:00Z')).toMatch(/^Capacity for connections of 2026-01-01 /)
  })
})

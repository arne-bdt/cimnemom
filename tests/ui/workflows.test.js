import { readFileSync } from 'node:fs'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { readSelection, writeSelection } from '../../src/ui/lib/model.js'
import * as workflows from '../../src/ui/lib/workflows.js'

afterEach(() => vi.unstubAllGlobals())
const example = (name) => { const text = readFileSync(new URL(`../../src/ui/examples/${name}.json`, import.meta.url), 'utf8'); return { name, definition: JSON.parse(text), text } }
const [master, scenario] = [example('check-master-data'), example('prepare-scenario')]
const answer = (status, body) => vi.fn(async () => new Response(JSON.stringify(body), { status }))

// [utest->dsn~ui-workflows~1]
describe('the workflows of a dataset', () => {
  const broken = { name: 'broken', definition: 'no JSON', problems: [{ step: null, text: 'The text is not JSON.' }] }
  const all = [master, scenario, broken]
  it('are only those for its type', () => {
    expect(workflows.splitWorkflows({ type: 'MASTER_DATA', workflows: all })).toEqual({ own: [master], others: [scenario, broken] })
    expect(workflows.splitWorkflows({ type: 'SCENARIO', workflows: all }).own).toEqual([scenario])
  })
  it('tell why they cannot start', () => {
    expect(workflows.reasonAgainstStart(master, 'MASTER_DATA')).toBe('')
    expect(workflows.reasonAgainstStart(scenario, 'SCENARIO')).toBe('')
    expect(workflows.reasonAgainstStart(scenario, 'MASTER_DATA')).toBe('This workflow is for scenarios.')
    expect(workflows.reasonAgainstStart(master, 'SCENARIO')).toBe('This workflow is for master data.')
    expect(workflows.reasonAgainstStart(broken, 'SCENARIO')).toBe('The definition has errors.')
    const onlyNew = { name: 'x', definition: { appliesTo: 'SCENARIO', triggers: [{ type: 'NEW_SCENARIO' }] } }
    expect(workflows.reasonAgainstStart(onlyNew, 'SCENARIO')).toContain('together with a new scenario')
    expect([workflows.startText(onlyNew), workflows.startText(scenario)]).toEqual(['with a new scenario', 'by a user, with a new scenario'])
  })
  // [utest->dsn~ui-workflow-rights~1]
  it('tell which permissions are missing', async () => {
    const access = { definition: 'abc', isApproved: true, permissions: [], hasMore: false, missing: [] }
    const reason = (change) => workflows.reasonAgainstStart({ ...master, access: { ...access, ...change } }, 'MASTER_DATA')
    expect(reason({})).toBe('')
    expect(reason({ isApproved: false })).toBe('An administrator must approve this version of the definition first.')
    expect(reason({ isApproved: false, missing: [{ text: 'x', isNecessary: true }] })).toBe('The workflow does not have all necessary permissions. An administrator can add them.')
    // Only some grids need this permission.
    expect(reason({ missing: [{ step: 'flow', text: 'x', isNecessary: false }] })).toBe('')
    expect([workflows.missingFor(master), workflows.missingFor({ access: { missing: ['x'] } })]).toEqual([[], ['x']])
    const fetch = vi.fn(async () => new Response(null, { status: 204 }))
    vi.stubGlobal('fetch', fetch)
    await workflows.approveWorkflow('/demo', { ...master, access })
    expect(fetch.mock.calls[0][0]).toBe('/demo/workflows/check-master-data/approval')
    expect(fetch.mock.calls[0][1]).toMatchObject({ method: 'PUT', body: '{"definition":"abc"}' })
  })
  it('show their steps in words', () => {
    const steps = workflows.stepsOf(scenario)
    expect(steps.map(({ task }) => workflows.taskText(task))).toEqual(['Copy of the data', 'Validation', 'Power flow (powsybl)'])
    expect(steps.map((step) => workflows.afterText(step, steps))).toEqual(['', 'Copy the master data', 'Rules for the power flow'])
    expect(workflows.afterText({ after: [{ step: 'rules', on: ['failed'] }, { step: 'copy', on: ['done', 'failed'] }, { step: 'x' }] }, steps)).toBe('Rules for the power flow (only if it fails), Copy the master data (also if it fails), x')
    expect(workflows.settingsOf(steps[2], workflows.inputsOf(scenario))).toEqual([['Authority of the result', 'input "Authority of the result"'], ['Attempts', '2']])
    expect(workflows.settingsOf({ parameters: { ruleSet: 'profiles', limit: 3 }, authorities: ['http://a.example/x', 'http://b.example'], require: 'ONE' }, [])).toEqual([['Rule set', 'profiles'], ['Authorities', 'a.example/x, b.example'], ['limit', '3'], ['Necessary results', 'one scenario time']])
  })
  it('never break the page with an incorrect definition', () => {
    for (const definition of ['text', null, {}, [], { title: 5, steps: 'x', inputs: 3, triggers: {} }, { steps: [null, 1] }]) {
      const item = { name: 'n', definition, problems: [{}] }
      expect([workflows.titleOf(item), workflows.stepsOf(item), workflows.inputsOf(item), workflows.startText(item)]).toEqual(['n', [], [], ''])
      expect(workflows.stepText('rules', definition)).toBe('Step rules')
    }
  })
  it('come from the supplied examples', () => {
    expect(workflows.TYPES.MASTER_DATA.example).toBe(master.text)
    expect(workflows.TYPES.SCENARIO.example).toBe(scenario.text)
  })
})

// [utest->dsn~ui-workflows~1]
describe('a file with a definition', () => {
  it('gives a problem if it is not JSON', () => {
    const { problems, definition } = workflows.readDefinition('{ "format": 1,')
    expect([definition, problems.length, problems[0].step]).toEqual([null, 1, null])
    expect(problems[0].text).toMatch(/^The file does not contain JSON\./)
  })
  it('goes to the service also with an incorrect name, because the service then tells all problems', () => {
    expect(workflows.readDefinition(master.text).name).toBe('check-master-data')
    for (const text of ['{"name":"../x"}', '{"name":"My name"}', '{"name":5}', '[]', 'null', '7']) expect(workflows.readDefinition(text)).toMatchObject({ name: 'without-a-name', problems: [] })
  })
  it('shows the problems of the service with the title of the step', async () => {
    const problems = [{ step: 'powerflow', text: 'A' }, { step: 'number 2', text: 'B' }, { text: 'C' }]
    vi.stubGlobal('fetch', answer(400, { code: 'invalid', detail: 'All', problems }))
    expect(await workflows.saveWorkflow('/d', scenario)).toEqual(problems)
    expect(fetch.mock.calls[0][0]).toBe('/d/workflows/prepare-scenario')
    expect(problems.map(({ step }) => workflows.stepText(step, scenario.definition))).toEqual(['Power flow (powerflow)', 'Step number 2', 'Complete definition'])
    vi.stubGlobal('fetch', answer(403, { code: 'forbidden', detail: 'No right' }))
    await expect(workflows.saveWorkflow('/d', scenario)).rejects.toThrow('No right')
    vi.stubGlobal('fetch', answer(200, { id: '1' }))
    expect(await workflows.saveWorkflow('/d', scenario)).toEqual([])
  })
})

// [utest->dsn~ui-workflows~1]
describe('the start of a workflow', () => {
  const item = { name: 'n', definition: { inputs: [{ name: 'limit', title: 'Limit', type: 'NUMBER', default: 0.001 }, { name: 'isFast', type: 'BOOLEAN' }, { name: 'grids', type: 'AUTHORITIES' }, { name: 'owner', title: 'Owner', type: 'TEXT' }, { name: 'note', type: 'TEXT' }], steps: [{ id: 'a', resultAuthority: { input: 'owner' } }] } }
  it('proposes the defaults and the only authority', () => {
    expect(workflows.firstValues(item, ['a'])).toEqual({ limit: '0.001', isFast: false, grids: [], owner: 'a', note: '' })
    expect(workflows.firstValues(item, ['a', 'b']).owner).toBe('')
  })
  it('takes the inputs of a run that the user wants to correct, one time', () => {
    workflows.proposeInputs({ dataset: 'd', workflow: 'n', inputs: { limit: 2, isFast: true, grids: ['x'], owner: 'wrong' } })
    const { dataset, workflow, inputs } = workflows.takeProposal()
    expect([dataset, workflow, workflows.takeProposal()]).toEqual(['d', 'n', null])
    expect(workflows.firstValues(item, ['a'], inputs)).toEqual({ limit: '2', isFast: true, grids: ['x'], owner: 'wrong', note: '' })
    // The definition can have different types now.
    expect(workflows.firstValues(item, ['a'], { limit: ['x'], isFast: 'yes', grids: 'x', owner: false, note: 7, other: 1 })).toEqual({ limit: '0.001', isFast: false, grids: [], owner: 'a', note: '7' })
  })
  it('names what is missing and sends the correct types', () => {
    const values = { limit: '', isFast: false, grids: [], owner: ' ', note: 'x' }
    expect(workflows.missingInputs(item, values)).toBe('Missing: Limit, grids, Owner.')
    expect(workflows.missingInputs(item, { ...values, limit: '1e-3', grids: ['a'], owner: 'a' })).toBe('')
    expect(workflows.inputValues(item, { limit: ' 2.5 ', isFast: true, grids: ['a'], owner: ' a ', note: 'x' })).toEqual({ limit: 2.5, isFast: true, grids: ['a'], owner: 'a', note: 'x' })
    expect([workflows.problemOfInput({ type: 'NUMBER' }, '1,5'), workflows.problemOfInput({ type: 'NUMBER' }, 'Infinity')].every(Boolean)).toBe(true)
  })
  it('sends the same key only if the service gave no answer', async () => {
    const [keys, sent] = [workflows.makeKeys(), []]
    let result = () => { throw Object.assign(new Error('away'), { code: 'no_answer' }) }
    const send = (request) => workflows.sendOnce(keys, request, async (body) => { sent.push(body.key); return result() })
    await expect(send({ workflow: 'a' })).rejects.toThrow('away')
    await expect(send({ workflow: 'b' })).rejects.toThrow('away')
    await expect(send({ workflow: 'b' })).rejects.toThrow('away')
    result = () => ({ id: '1' })
    expect(await send({ workflow: 'b' })).toEqual({ id: '1' })
    await send({ workflow: 'b' })
    result = () => { throw Object.assign(new Error('wrong'), { code: 'invalid' }) }
    await expect(send({ workflow: 'c' })).rejects.toThrow('wrong')
    await expect(send({ workflow: 'c' })).rejects.toThrow('wrong')
    const [a, b, c, d, e, f, g] = sent
    expect([b === c, c === d]).toEqual([true, true])
    expect(new Set([a, b, e, f, g]).size).toBe(5)
  })
})

// [utest->dsn~ui-scenario-workflow~1]
it('a new scenario offers only correct workflows with this trigger', () => {
  expect(workflows.forNewScenario({ workflows: [master, scenario, { ...scenario, problems: [{ text: 'x' }] }] })).toEqual([scenario])
})

// [utest->dsn~ui-workflow-runs~1]
describe('the runs', () => {
  const run = (id, status, more) => ({ id, title: 'T', workflow: 't', status, dataset: 'd', source: 'd', branch: 'main', person: 'mona', current: [], created: '2026-01-01T00:00:00Z', steps: [], ...more })
  const session = { user: 'mona', rights: ['READ', 'EDIT'] }
  it('show the own open runs first', () => {
    const list = [run('1', 'DONE'), run('2', 'RUNNING', { person: 'max' }), run('3', 'FAILED'), run('4', 'QUEUED'), run('5', 'RUNNING')]
    expect(workflows.sortRuns(list, session).map(({ id }) => id)).toEqual(['4', '5', '2', '1', '3'])
  })
  it('permit a cancel to the person and to an administrator', () => {
    const may = (item, rights, user = 'mona') => workflows.mayCancel(item, { user, rights })
    expect([may(run('1', 'RUNNING'), ['EDIT']), may(run('1', 'QUEUED'), ['EDIT'], 'max'), may(run('1', 'QUEUED'), ['CONFIGURE'], 'ada'), may(run('1', 'DONE'), ['EDIT', 'CONFIGURE']), may(run('1', 'RUNNING'), ['READ'])]).toEqual([true, false, true, false, false])
    // Without a login, the service leaves out the person.
    expect(may(run('1', 'RUNNING', { person: undefined }), ['EDIT'], null)).toBe(true)
    // A different person continued the run.
    const continued = run('1', 'RUNNING', { person: 'max', starter: 'mona' })
    expect([may(continued, ['EDIT']), may(continued, ['EDIT'], 'max'), may(continued, ['EDIT'], 'ben')]).toEqual([true, true, false])
  })
  it('tell the reason of their status', () => {
    expect(workflows.causeOf(run('1', 'FAILED', { reason: 'Rules: wrong' }))).toBe('Rules: wrong')
    expect(workflows.causeOf(run('1', 'QUEUED', { branch: 'b' }))).toBe('A different run operates on the branch b.')
    expect(workflows.causeOf(run('1', 'RUNNING', { current: ['A', 'B'] }))).toBe('A, B')
    expect(workflows.causeOf(run('1', 'DONE'))).toBe('')
    for (const status of ['QUEUED', 'RUNNING', 'DONE', 'FAILED', 'STOPPED', 'WAITING', 'READY', 'SKIPPED']) expect(workflows.statusOf(status).symbol).not.toBe('')
    expect(new Set(Object.values(workflows.RUN_STATUS).map(([symbol]) => symbol)).size).toBe(5)
  })
  it('have a place, a person and a duration', () => {
    expect([workflows.placeText(run('1', 'DONE')), workflows.placeText(run('1', 'DONE', { branch: 'b' }))]).toEqual(['d', 'd, branch b'])
    expect([workflows.starterText(run('1', 'DONE')), workflows.starterText(run('1', 'DONE', { person: undefined, source: 'm' }))]).toEqual(['mona', 'with a new scenario from m'])
    expect([workflows.starterText(run('1', 'DONE', { person: 'max', starter: 'mona', source: 'm' })), workflows.starterText(run('1', 'DONE', { starter: 'mona' }))]).toEqual(['mona, continued by max, with a new scenario from m', 'mona'])
    expect(workflows.durationOf({ started: '2026-01-01T00:00:00Z', ended: '2026-01-01T01:01:20Z' }, '')).toBe('1:01:20')
    expect(workflows.durationOf({ started: '2026-01-01T00:00:00Z' }, '2026-01-01T00:00:05Z')).toBe('0:00:05')
    // The clock of the browser can be late.
    expect(workflows.durationOf({ started: '2026-01-01T00:00:10Z' }, '2026-01-01T00:00:05Z')).toBe('0:00:00')
    expect(workflows.durationOf({}, '2026-01-01T00:00:05Z')).toBe('')
  })
  it('tell a screen reader which ones ended', () => {
    expect(workflows.endsOf([run('1', 'RUNNING'), run('2', 'RUNNING'), run('3', 'DONE')], [run('1', 'DONE'), run('2', 'RUNNING'), run('3', 'DONE'), run('4', 'DONE')])).toBe('T, d: successful.')
  })
  it('show the titles of their inputs', () => {
    expect(workflows.inputTexts({ inputs: { a: 'http://x.example/n', b: [1, true] }, inputTitles: { a: 'Authority of the result' } })).toEqual([{ name: 'a', title: 'Authority of the result', text: 'x.example/n' }, { name: 'b', title: 'b', text: '1, true' }])
    // Only the person who started the run sees them.
    expect(workflows.inputTexts({})).toEqual([])
  })
  it('send only the selected filters', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => new Response('[]')))
    await workflows.readRuns({ dataset: 'a b', status: '' })
    expect(fetch.mock.calls[0][0]).toBe('/runs?dataset=a+b&limit=100')
  })
  it('have an address', () => {
    expect(readSelection(writeSelection({ ...readSelection(''), view: 'run', run: 'r1' }))).toMatchObject({ view: 'run', run: 'r1' })
  })
})

// [utest->dsn~ui-workflow-runs~1]
describe('the steps of a run', () => {
  const step = (id, status, after = [], more = {}) => ({ id, title: id.toUpperCase(), task: 'service/VALIDATE', status, after, attempt: 1, failures: 0, interruptions: 0, ...more })
  const names = (steps, from) => workflows.stepsAgain({ steps }, from).map(({ id }) => id)
  it('that are complete stay after "Continue"', () => {
    expect(names([step('a', 'DONE'), step('b', 'FAILED', ['a']), step('c', 'STOPPED', ['b'])])).toEqual(['b', 'c'])
    // The step c operated because b failed. The engine keeps the two.
    expect(names([step('a', 'DONE'), step('b', 'FAILED', ['a']), step('c', 'DONE', ['b']), step('d', 'FAILED', ['a'])])).toEqual(['d'])
  })
  it('after a selected step start again, also through other steps', () => {
    const steps = [step('a', 'DONE'), step('b', 'DONE', ['a']), step('c', 'DONE', ['b']), step('d', 'DONE', ['a'])]
    expect(names(steps, 'b')).toEqual(['b', 'c'])
    expect(names(steps, 'a')).toEqual(['a', 'b', 'c', 'd'])
  })
  it('can start again only after the end, and never the copy', () => {
    const [ended, open] = [{ status: 'DONE', started: 'x' }, { status: 'RUNNING', started: 'x' }]
    expect([workflows.mayRepeat(ended, step('a', 'DONE')), workflows.mayRepeat(open, step('a', 'DONE')), workflows.mayRepeat(ended, step('a', 'FAILED')), workflows.mayRepeat(ended, { ...step('a', 'DONE'), task: 'service/COPY' })]).toEqual([true, false, false, false])
    expect([workflows.mayContinue({ status: 'FAILED', started: 'x' }), workflows.mayContinue({ status: 'STOPPED' }), workflows.mayContinue(ended)]).toEqual([true, false, false])
  })
  it('keep the page asking while the server closes an old attempt', () => {
    expect(workflows.isChanging({ status: 'STOPPED', steps: [step('a', 'STOPPED', [], { progress: 'The server ends an attempt' })] })).toBe(true)
    expect(workflows.isChanging({ status: 'STOPPED', steps: [step('a', 'STOPPED')] })).toBe(false)
  })
  it('tell their numbers', () => {
    expect(workflows.resultText({ validations: 2, violations: 0, warnings: 1284, infos: 0 })).toBe('2 validations, 0 violations, 1,284 warnings')
    expect(workflows.resultText({ times: 672, calculated: 671, violatedLimits: 1, highestLoading: 126.72 })).toBe('671 of 672 scenario times with a result, 1 violated limit, highest loading 126.7 %')
    expect(workflows.resultText({ limited: true })).toBe('examined only the data that the workflow can read')
    expect(workflows.resultText(undefined)).toBe('')
    expect([workflows.attemptText(step('a', 'DONE')), workflows.attemptText({ attempt: 0 }), workflows.attemptText({ attempt: 3, failures: 1, interruptions: 2 })]).toEqual(['1', '', '1 failure, 2 interruptions'])
  })
  it('have a history with the names of the definition', () => {
    const steps = [step('a', 'DONE')]
    expect([{ type: 'STEP_STARTED', step: 'a' }, { type: 'STEP_DONE', step: 'a', statusName: 'Data copied' }, { type: 'RUN_CONTINUED', step: 'a' }, { type: 'RUN_CONTINUED' }, { type: 'RUN_DONE', statusName: 'Complete' }, { type: 'STEP_NOT_COMPLETE', step: 'a' }, { type: 'NEW_TYPE' }].map((entry) => workflows.entryText(entry, steps)))
      .toEqual(['A: started', 'A: Data copied', 'Continued from the step A', 'Continued', 'Complete', 'A: some actions after the commit are missing', 'NEW_TYPE'])
    expect(workflows.endName({ status: 'DONE', history: [{ type: 'RUN_FAILED', statusName: 'Bad' }, { type: 'RUN_DONE', statusName: 'Good' }] })).toBe('Good')
    expect(workflows.endName({ status: 'RUNNING', history: [{ type: 'RUN_FAILED', statusName: 'Bad' }] })).toBe('')
  })
})

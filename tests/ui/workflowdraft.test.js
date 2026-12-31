import { readFileSync } from 'node:fs'
import { afterEach, describe, expect, it, vi } from 'vitest'
import * as draft from '../../src/ui/lib/workflowdraft.js'
import { graphOf } from '../../src/ui/lib/workflowdiagram.js'
import { DOWN, placeStepsDown } from '../../src/ui/lib/workflowgraph.js'

afterEach(() => vi.unstubAllGlobals())
const basic = JSON.parse(readFileSync(new URL('../../src/nmm/resources/workflows/basic-study.json', import.meta.url), 'utf8'))
const step = (definition, id) => draft.viewOf(definition).find((item) => item.id === id)
const own = (definition, id) => step(definition, id).own
/** The conditions of all steps, for example { b: ['a'], c: ['b:failed'] } */
const ways = (definition) => Object.fromEntries(definition.steps.map(({ id, after }) => [id, (after ?? []).map((item) => item.on ? `${item.step}:${item.on.join('+')}` : item.step)]))
const chain = (...ids) => ({ name: 'w', title: 'W', appliesTo: 'STUDY', triggers: [{ type: 'MANUAL' }], steps: ids.map((id, index) => ({ id, title: id.toUpperCase(), task: 'service/VALIDATE', ...index && { after: [{ step: ids[index - 1] }] } })) })
const calculation = ['authorities', 'resultAuthority', 'require', 'parameters', 'status']
const options = { attempts: 1, pause: 'PT10S', timeLimit: 'PT1H', runTimeLimit: 'PT24H', tasks: [{ name: 'service/COPY', types: ['STUDY'], members: ['status'] }, { name: 'service/VALIDATE', types: ['MASTER_DATA', 'STUDY'], members: ['authorities', 'parameters', 'status'] },
  { name: 'MODULE/POWER_FLOW', types: ['STUDY'], members: calculation }, { name: 'MODULE/OUTAGES', types: ['STUDY'], members: calculation }, { name: 'MODULE/CHECK', types: ['STUDY'], members: ['authorities', 'parameters', 'answers'] }] }
const parameters = [{ name: 'tolerance', title: 'Tolerance', type: 'NUMBER', initial: '0.001' }, { name: 'isFast', title: 'Fast', type: 'BOOLEAN', initial: 'false' }, { name: 'depth', title: 'Depth', type: 'INTEGER', initial: '1', function: 'OUTAGES' }, { name: 'mode', title: 'Mode', type: 'TEXT', initial: 'A' }]
const modules = [{ name: 'cgmes', available: true, title: 'Version of CGMES', functions: ['CHECK'], parameters: [] }, { name: 'powsybl', available: true, title: 'PowSyBl', functions: ['POWER_FLOW', 'OUTAGES'], parameters }, { name: 'silent', available: false, functions: null }, { name: 'sparlectra', available: true, title: 'Sparlectra', functions: ['POWER_FLOW'], parameters: [] }]
const facts = { titles: [], ruleSets: [{ name: 'other' }, { name: 'profiles' }], workflows: [{ name: 'basic-study', definition: basic }] }

// [utest->dsn~ui-workflow-editor~1]
describe('the names of a draft', () => {
  it('come from the text, and each one occurs one time', () => {
    expect(draft.freeName('Übersicht der Größe (N-1)', [])).toBe('ubersicht-der-grosse-n-1')
    expect(draft.freeName('Power flow', ['power-flow', 'power-flow-2'])).toBe('power-flow-3')
    expect([draft.freeName('2030 plan', []), draft.freeName('123', []), draft.freeName('电网', [], 'workflow')]).toEqual(['plan', 'step', 'workflow'])
    const long = draft.freeName('a'.repeat(60), ['a'.repeat(40)])
    expect([long.length, long.endsWith('-2')]).toEqual([40, true])
  })
  it('of a new workflow and of a copy are free', () => {
    expect(draft.newWorkflow('STUDY', ['new-workflow'])).toEqual({ format: 1, name: 'new-workflow-2', title: 'New workflow', appliesTo: 'STUDY', triggers: [{ type: 'MANUAL' }], steps: [] })
    const copy = draft.copyOf({ ...basic, own: 1 }, ['basic-study'])
    expect(copy).toEqual({ ...basic, own: 1, name: 'copy-of-basic-steps-for-a-study', title: 'Copy of Basic steps for a study' })
  })
})

// [utest->dsn~ui-workflow-editor~1]
describe('the steps of a draft', () => {
  it('never break the page with an incorrect definition', () => {
    for (const steps of [undefined, null, 'x', {}, [null, 1, 'x', []]]) expect(draft.viewOf({ steps })).toEqual([])
    const steps = [{}, null, { id: 5, title: 7, task: {}, after: 'x', answers: {} }, { id: 'a', after: [null, 'x', { step: 3 }, { step: 'b' }], answers: [null, {}, { name: 'yes' }] }, { id: 'a', title: 'Again' }, { id: 'number 5' }]
    const view = draft.viewOf({ steps })
    // The service uses the same number in its problems.
    expect(view.map(({ id }) => id)).toEqual(['number 1', 'number 3', 'a', 'number 5', 'number 6'])
    expect(view[2]).toMatchObject({ title: 'Step 4 without a title', after: [{ step: 'b' }], answers: [{ name: '', title: 'Answer without a title', remark: false }, { name: 'yes', title: 'yes', remark: false }] })
    const graph = graphOf(draft.forDiagram(view))
    expect([graph.steps.length, graph.links]).toEqual([5, []])
    expect(draft.rowsOf(view)).toHaveLength(5)
  })
  it('have no loop and no double arrow in the diagram', () => {
    const loop = { steps: [{ id: 'a', after: [{ step: 'c' }, { step: 'a' }] }, { id: 'b', after: [{ step: 'a' }, { step: 'a', on: ['failed'] }] }, { id: 'c', after: [{ step: 'b' }, { step: 'none' }] }] }
    const { links, steps } = graphOf(draft.forDiagram(draft.viewOf(loop)))
    expect(links.map(({ id }) => id)).toEqual(['c>a', 'a>b'])
    expect(placeStepsDown(steps, links).places.size).toBe(3)
  })
  it('keep each member that the form does not know, after each change', () => {
    const strange = { ...basic, comment: { a: [1] }, steps: basic.steps.map((item) => ({ ...item, note: `x ${item.id}`, ...item.after && { after: item.after.map((entry) => ({ ...entry, why: 'y' })) } })) }
    const before = JSON.stringify(strange)
    let next = draft.changeStep(strange, 'rules', { title: 'New', attempts: 3 })
    next = draft.renameStep(next, 'rules', 'examination')
    next = draft.changeCondition(next, 'cgmes', 0, { on: ['failed'] })
    next = draft.setParameters(next, step(next, 'powerflow'), draft.parametersOf(next, step(next, 'powerflow'), modules[1]), { tolerance: '0.5', isFast: 'true', mode: 'A' })
    next = draft.addStep(next, { after: 'copy', before: '' }, { title: 'More', task: 'service/VALIDATE' }).definition
    expect(next.comment).toEqual({ a: [1] })
    expect(next.steps.filter(({ id }) => id !== 'more').map(({ note }) => note)).toEqual(basic.steps.map(({ id }) => `x ${id}`))
    expect(own(next, 'cgmes').after).toEqual([{ step: 'examination', on: ['failed'], why: 'y' }])
    expect(own(next, 'powerflow').parameters).toEqual({ tolerance: 0.5, isFast: true })
    // A change makes a new object. Otherwise "Undo" would show the new values.
    expect(JSON.stringify(strange)).toBe(before)
  })
})

// [utest->dsn~ui-workflow-editor~1]
describe('the connections between steps', () => {
  const item = (on) => ({ step: 'solution', ...on && { on } })
  const check = step(basic, 'solution')
  it('show the answers of a check, also an unknown one', () => {
    const chosen = (on) => draft.choicesOf(item(on), check).filter(({ isChosen }) => isChosen).map(({ name }) => name)
    expect([chosen(), chosen(['missing']), chosen(['done', 'failed'])]).toEqual([['complete', 'missing', 'unknown'], ['missing'], ['complete', 'missing', 'unknown', 'failed']])
    expect(draft.choicesOf(item(['old']), check).find(({ name }) => name === 'old')).toEqual({ name: 'old', title: 'old (not an answer of this step)', isChosen: true })
  })
  it('get the selected answers', () => {
    expect(draft.onAfter(item(), check, 'complete', false)).toEqual(['missing', 'unknown'])
    expect(draft.onAfter(item(['missing', 'unknown']), check, 'complete', true)).toBeUndefined()
    expect(draft.onAfter(item(['missing']), check, 'failed', true)).toEqual(['missing', 'failed'])
    expect(draft.onAfter(item(), check, 'failed', true)).toEqual(['done', 'failed'])
    // The service tells that this needs a value.
    expect(draft.onAfter(item(['missing']), check, 'missing', false)).toEqual([])
    expect(draft.onAfter(item(['old', 'missing']), check, 'old', false)).toEqual(['missing'])
  })
  it('have three choices without a check', () => {
    const rules = step(basic, 'rules')
    expect(draft.STARTS.map(([name]) => draft.startOf({ on: draft.onFor(name) }))).toEqual(['done', 'both', 'failed'])
    expect([draft.isPlain({}, rules), draft.isPlain({ on: ['done', 'failed'] }, rules), draft.isPlain({ on: ['x'] }, rules), draft.isPlain({ on: [] }, rules), draft.isPlain({}, check)]).toEqual([true, true, false, false, false])
    expect(draft.choicesOf({ on: ['x', 'failed'] }, rules).map(({ name, isChosen }) => [name, isChosen])).toEqual([['done', false], ['x', true], ['failed', true]])
    expect(draft.onAfter({ on: [] }, rules, 'done', true)).toBeUndefined()
  })
  it('exist one time, and no step waits for itself', () => {
    const steps = draft.viewOf(chain('a', 'b', 'c'))
    expect([draft.reasonAgainstWay(steps, 'a', 'c'), draft.reasonAgainstWay(steps, 'a', 'b'), draft.reasonAgainstWay(steps, 'c', 'a'), draft.reasonAgainstWay(steps, 'b', 'b')])
      .toEqual(['', 'This connection exists.', 'The step would wait for itself.', 'The step would wait for itself.'])
    const joined = draft.addCondition(chain('a', 'b', 'c'), 'c', 'a')
    expect(ways(joined).c).toEqual(['b', 'a'])
    expect(ways(draft.removeCondition(joined, 'c', 0)).c).toEqual(['a'])
    expect(own(draft.removeCondition(chain('a', 'b'), 'b', 0), 'b')).not.toHaveProperty('after')
  })
  it('follow a new name of a step or of an answer', () => {
    expect(ways(draft.renameStep(basic, 'cgmes', 'version'))).toMatchObject({ version: ['rules:done+failed'], solution: ['version:cgmes-3.0+cgmes-2.4.15'] })
    expect(ways(draft.changeAnswer(basic, 'solution', 1, { name: 'absent' })).powerflow).toEqual(['solution:absent'])
    expect(own(draft.changeAnswer(basic, 'solution', 0, { remark: true }), 'solution').answers[0]).toEqual({ name: 'complete', title: 'Each scenario time has a result', remark: true })
    const more = draft.addAnswer(basic, 'solution')
    expect(own(more, 'solution').answers.at(-1)).toEqual({ name: 'answer', title: 'New answer' })
    expect(draft.removeAnswer(more, 'solution', 'answer')).toEqual(basic)
    // A step without an identifier has no conditions that name it.
    expect(draft.renameStep({ steps: [{ title: 'x' }] }, 'number 1', 'a').steps).toEqual([{ title: 'x', id: 'a' }])
  })
})

// [utest->dsn~ui-workflow-editor~1]
describe('a new step', () => {
  const keys = (definition, selected) => draft.placesFor(draft.viewOf(definition), selected).map(({ after, before }) => [after, before])
  it('goes to the end, after the selected step, or between two steps', () => {
    expect(keys(chain(), '')).toEqual([['', '']])
    expect(keys(chain('a', 'b', 'c'), '')).toEqual([['c', '']])
    expect(keys(chain('a', 'b', 'c'), 'a')).toEqual([['a', 'b'], ['a', ''], ['c', '']])
    expect(keys(chain('a', 'b', 'c'), 'c')).toEqual([['c', '']])
    expect(draft.placesFor(draft.viewOf(chain('a', 'b')), 'a').map(({ text }) => text)).toEqual(['between "A" and "B"', 'after "A", at the same time as the next step', 'at the end'])
    // In a loop, each step has a next one.
    expect(keys({ steps: [{ id: 'a', after: [{ step: 'b' }] }, { id: 'b', after: [{ step: 'a' }] }] }, '')).toEqual([['b', '']])
  })
  const add = (definition, after, before) => draft.addStep(definition, { after, before }, { title: 'New', task: 'x/CHECK' })
  it('takes the condition of the arrow', () => {
    const { definition, id } = add(basic, 'solution', 'powerflow')
    expect(id).toBe('new')
    expect(ways(definition)).toMatchObject({ new: ['solution:missing'], powerflow: ['new'] })
    expect(definition.steps.map((item) => item.id)).toEqual(['copy', 'rules', 'cgmes', 'solution', 'new', 'powerflow'])
    expect(ways(add(chain('a', 'b'), 'a', '').definition)).toEqual({ a: [], new: ['a'], b: ['a'] })
    expect(add({}, '', '').definition.steps).toEqual([{ id: 'new', title: 'New', task: 'x/CHECK' }])
  })
  it('is complete if this is possible', () => {
    const tasks = draft.tasksFor(options, modules, 'STUDY')
    expect(tasks.map(({ task, text }) => [task, text])).toEqual([['service/COPY', 'Copy of the data'], ['service/VALIDATE', 'Validation'], ['powsybl/POWER_FLOW', 'Power flow (powsybl)'], ['sparlectra/POWER_FLOW', 'Power flow (sparlectra)'],
      ['powsybl/OUTAGES', 'Outages (N-1) (powsybl)'], ['cgmes/CHECK', 'Check: Version of CGMES (cgmes)']])
    expect(draft.tasksFor(options, modules, 'MASTER_DATA').map(({ task }) => task)).toEqual(['service/VALIDATE'])
    // Without a correct type, all tasks are possible.
    expect(draft.tasksFor(options, modules, 'x')).toHaveLength(6)
    expect(draft.buttonsFor(tasks).map(({ task }) => task)).toEqual(['service/VALIDATE', 'powsybl/POWER_FLOW', 'powsybl/OUTAGES', 'cgmes/CHECK'])
    expect(draft.silentModules(modules)).toEqual(['silent'])
    expect(draft.stepFor(tasks[1], { ...facts, titles: ['Validation', 'Validation 2'] })).toEqual({ title: 'Validation 3', task: 'service/VALIDATE', parameters: { ruleSet: 'profiles' } })
    expect(draft.stepFor(tasks[1], { ...facts, ruleSets: [] })).toEqual({ title: 'Validation', task: 'service/VALIDATE' })
    // The names of the answers come from a workflow with the same check.
    expect(draft.stepFor(tasks[5], facts).answers).toEqual(basic.steps[2].answers)
    expect(draft.stepFor({ task: 'own/CHECK', name: 'Check' }, facts)).toEqual({ title: 'Check', task: 'own/CHECK' })
  })
})

// [utest->dsn~ui-workflow-editor~1]
describe('the deletion of a step', () => {
  it('connects the steps around it', () => {
    expect(ways(draft.removeStep(chain('a', 'b', 'c'), 'b'))).toEqual({ a: [], c: ['a'] })
    expect(ways(draft.removeStep(basic, 'cgmes'))).toEqual({ copy: [], rules: ['copy'], solution: ['rules:done+failed'], powerflow: ['solution:missing'] })
    expect(draft.removeStep(chain('a', 'b'), 'a').steps[0]).not.toHaveProperty('after')
    const joined = draft.addCondition(chain('a', 'b', 'c'), 'c', 'a')
    expect(ways(draft.removeStep(joined, 'b')).c).toEqual(['a'])
  })
  it('removes a question that only this step used, and no other one', () => {
    expect(draft.removeStep(basic, 'powerflow')).not.toHaveProperty('inputs')
    const more = { ...basic, inputs: [...basic.inputs, { name: 'unused' }] }
    expect(draft.removeStep(more, 'powerflow').inputs).toEqual([{ name: 'unused' }])
    expect(draft.removeStep(more, 'rules').inputs).toEqual(more.inputs)
  })
})

// [utest->dsn~ui-workflow-editor~1]
describe('the start with a new study', () => {
  it('and the copy come and go together', () => {
    const plain = { ...chain('a', 'b'), steps: [...chain('a', 'b').steps, null] }
    const next = draft.setNewStudy(plain, true)
    expect(next.triggers).toEqual([{ type: 'MANUAL' }, { type: 'NEW_STUDY' }])
    expect(next.steps[0]).toEqual({ id: 'copy', title: 'Copy the master data', task: 'service/COPY' })
    expect(next.steps.slice(1, 3).map(({ after }) => after)).toEqual([[{ step: 'copy' }], [{ step: 'a' }]])
    expect(draft.setNewStudy(next, true)).toBe(next)
    expect(draft.setNewStudy(next, false)).toEqual(plain)
    expect(draft.removeStep(next, 'copy').triggers).toEqual([{ type: 'MANUAL' }])
    expect(draft.hasTrigger(draft.setTrigger(next, 'MANUAL', false), 'MANUAL')).toBe(false)
  })
})

// [utest->dsn~ui-workflow-editor~1]
describe('the values of a step', () => {
  it('can be a question at the start, and steps share it', () => {
    const two = { steps: [{ id: 'a', task: 'powsybl/POWER_FLOW' }, { id: 'b', task: 'powsybl/OUTAGES' }] }
    const first = draft.askAtStart(two, 'a', 'resultAuthority')
    expect(first.inputs).toEqual([{ name: 'authority', title: 'Authority of the result', type: 'TEXT' }])
    const second = draft.askAtStart(first, 'b', 'resultAuthority')
    expect([second.inputs.length, own(second, 'b').resultAuthority]).toEqual([1, { input: 'authority' }])
    expect(draft.inputOf(second, own(second, 'b').resultAuthority).title).toBe('Authority of the result')
    // The question stays while one step uses it.
    const third = draft.setValue(second, 'a', { resultAuthority: 'http://a' })
    expect(third.inputs).toHaveLength(1)
    expect(draft.setValue(third, 'b', { resultAuthority: undefined })).toEqual({ steps: [{ id: 'a', task: 'powsybl/POWER_FLOW', resultAuthority: 'http://a' }, { id: 'b', task: 'powsybl/OUTAGES' }] })
    expect(draft.askAtStart({ ...two, inputs: [{ name: 'authorities' }] }, 'a', 'authorities').inputs[1]).toEqual({ name: 'authorities-2', title: 'Authorities', type: 'AUTHORITIES' })
    expect(draft.renameQuestion(first, 'authority', 'Who?').inputs[0].title).toBe('Who?')
    expect([draft.inputOf({}, { input: 'x' }), draft.inputOf({}, 'x'), draft.inputOf({}, { input: 'x', y: 1 })]).toEqual([{ name: 'x' }, null, null])
  })
  it('contain only the parameters that are different from the usual ones', () => {
    const definition = { inputs: [{ name: 't', title: 'Mode?' }], steps: [{ id: 'a', task: 'powsybl/POWER_FLOW', parameters: { tolerance: 0.5, mode: { input: 't' }, old: 3 } }] }
    const found = draft.parametersOf(definition, step(definition, 'a'), modules[1])
    expect(found.form.parameters.map(({ name }) => name)).toEqual(['tolerance', 'isFast'])
    expect([found.values.tolerance, found.values.isFast]).toEqual(['0.5', 'false'])
    expect(found.others).toEqual([{ name: 'mode', title: 'Mode', input: { name: 't', title: 'Mode?' }, text: '{"input":"t"}' }, { name: 'old', title: 'old', input: null, text: '3' }])
    const set = (values) => own(draft.setParameters(definition, step(definition, 'a'), found, { ...found.values, ...values }), 'a').parameters
    expect(set({ tolerance: '0.001' })).toEqual({ mode: { input: 't' }, old: 3 })
    expect(set({ isFast: 'true' })).toEqual({ tolerance: 0.5, mode: { input: 't' }, old: 3, isFast: true })
    expect(draft.removeParameter(definition, step(definition, 'a'), 'mode')).not.toHaveProperty('inputs')
    // Without an answer of the module, all values stay visible.
    const silent = draft.parametersOf(definition, step(definition, 'a'), undefined)
    expect([silent.form, silent.others.length]).toEqual([undefined, 3])
    // A number in a different form would change the text that the module gets.
    expect(['1', '1.0', '1e-7', 'x', ''].map((text) => draft.parameterFor({ type: 'NUMBER' }, text))).toEqual([1, '1.0', 1e-7, 'x', ''])
  })
  it('stay with a different module, and change with a different task', () => {
    const to = (id, task) => own(draft.changeTask(basic, step(basic, id), task, { options, workflows: facts.workflows, tasks: draft.tasksFor(options, modules, 'STUDY') }), id)
    expect(to('powerflow', 'sparlectra/POWER_FLOW')).toEqual({ ...basic.steps[4], task: 'sparlectra/POWER_FLOW' })
    // The title was the usual one of the task, thus it changes with the task. An own title stays.
    expect([to('powerflow', 'powsybl/OUTAGES').title, to('powerflow', 'cgmes/CHECK').title, to('rules', 'cgmes/CHECK').title]).toEqual(['Outages (N-1)', 'Version of CGMES', 'Rules of the profiles'])
    const check = to('powerflow', 'cgmes/CHECK')
    expect([check.answers, check.require, check.status, check.resultAuthority, check.attempts]).toEqual([basic.steps[2].answers, undefined, undefined, undefined, 2])
    expect(to('cgmes', 'service/VALIDATE')).not.toHaveProperty('answers')
    expect(draft.changeTask(basic, step(basic, 'powerflow'), 'cgmes/CHECK', { options, workflows: [], tasks: [] })).not.toHaveProperty('inputs')
  })
  it('are in the form if the task uses them or the definition contains them', () => {
    const uses = (task, member, more) => draft.usesMember(options, { task, own: { ...more } }, member)
    expect([uses('service/VALIDATE', 'require'), uses('x/POWER_FLOW', 'require'), uses('x/CHECK', 'require', { require: 'ONE' }), uses('strange', 'require'), uses('service/COPY', 'status')]).toEqual([false, true, true, false, true])
  })
})

// [utest->dsn~ui-workflow-editor~1]
describe('a time', () => {
  it.each([['PT1M', '1 min'], ['PT6H', '6 h'], ['PT2H30M', '2 h 30 min'], ['P1DT1S', '1 d 1 s'], ['PT0.5S', '0.5 s'], ['PT0S', '0 s'], ['soon', 'soon'], [undefined, ''], [5, '5'], ['P', 'P']])('%s is "%s"', (value, text) => expect(draft.durationText(value)).toBe(text))
  it.each([['1 min', 'PT1M'], [' 2h 30 minutes ', 'PT2H30M'], ['90 s', 'PT90S'], ['1 d', 'P1D'], ['1,5 h', 'PT90M'], ['0.5 s', 'PT0.5S'], ['0.01 min', 'PT0.6S'], ['1 day 2 hours', 'P1DT2H'], ['', undefined], ['5', '5'], ['1 mi', '1 mi'], ['PT5M', 'PT5M']])('"%s" is %s', (text, value) => expect(draft.durationOf(text)).toBe(value))
  it('without a correct form is a problem', () => {
    expect(['PT1M', undefined, '5', 'P', 'PT', 5].map(draft.isDuration)).toEqual([true, true, false, false, false, false])
  })
})

// [utest->dsn~ui-workflow-editor~1]
describe('the text and the history of a draft', () => {
  it('tells why a text is no definition', () => {
    expect(draft.readText('{"a":1}')).toEqual({ definition: { a: 1 }, problem: '' })
    for (const text of ['[]', 'null', '5']) expect(draft.readText(text).problem).toContain('must be a JSON object')
    expect(draft.readText('{"a":').problem).toMatch(/^The text is not JSON\./)
    expect(draft.readText(draft.jsonOf(basic)).definition).toEqual(basic)
  })
  it('goes back and forward, and the letters of one field are one step', () => {
    const put = (history, title, group) => draft.record(history, { definition: { title }, text: null }, group)
    let history = draft.newHistory({ title: '' })
    expect(draft.undo(history).now).toBe(history.now)
    for (const title of ['a', 'ab', 'abc']) history = put(history, title, 'title')
    history = put(history, 'x', '')
    expect(put(history, 'x')).toBe(history)
    history = draft.undo(history)
    expect(history.now.definition.title).toBe('abc')
    // After "Undo", a new letter is a new step.
    expect(draft.undo(put(history, 'abcd', 'title')).now.definition.title).toBe('abc')
    history = draft.undo(history)
    expect([history.now.definition.title, history.past.length]).toEqual(['', 0])
    history = draft.redo(draft.redo(draft.redo(history)))
    expect([history.now.definition.title, history.future.length]).toEqual(['x', 0])
    expect(put(draft.undo(history), 'y').future).toEqual([])
  })
})

// [utest->dsn~ui-workflow-editor~1]
describe('the service', () => {
  const answer = (status, body, commit) => new Response(JSON.stringify(body), { status, headers: commit ? { ETag: `"${commit}"` } : {} })
  /** @param lists the answers to each request for the definitions, and "puts" the answers to each save */
  function serve(lists, puts) {
    const sent = []
    vi.stubGlobal('fetch', vi.fn(async (path, { method = 'GET', headers, body } = {}) => {
      if (method === 'GET') return answer(200, { commit: `c${lists.length}`, workflows: lists.length > 1 ? lists.shift() : lists[0] })
      sent.push({ path, expected: headers['If-Match'], body: JSON.parse(body) })
      return puts.shift()
    }))
    return sent
  }
  const [old, mine, other] = [chain('a'), chain('a', 'b'), chain('a', 'c')]
  const item = (definition, isSupplied) => ({ name: 'w', definition, ...isSupplied && { isSupplied } })
  const stamp = draft.stampOf(item(old))
  it('saves only on the version that the user saw', async () => {
    const sent = serve([[item(old)]], [answer(201, { id: 'x' })])
    expect(await draft.saveDraft('/d', 'w', mine, stamp, 'me')).toEqual({})
    expect(sent).toEqual([{ path: '/d/workflows/w', expected: '"c1"', body: mine }])
  })
  it('tries again after a commit that does not concern the workflow', async () => {
    const sent = serve([[item(old)]], [answer(412, { code: 'precondition_failed' }), answer(201, { id: 'x' })])
    expect(await draft.saveDraft('/d', 'w', mine, stamp)).toEqual({})
    expect(sent).toHaveLength(2)
    serve([[item(old)]], Array.from({ length: 5 }, () => answer(412, { code: 'precondition_failed' })))
    await expect(draft.saveDraft('/d', 'w', mine, stamp)).rejects.toMatchObject({ code: 'precondition_failed' })
  })
  it('does not replace the change of a different person', async () => {
    const sent = serve([[item(old)], [item(other)]], [answer(412, { code: 'precondition_failed' })])
    expect(await draft.saveDraft('/d', 'w', mine, stamp)).toEqual({ conflict: item(other) })
    expect(sent).toHaveLength(1)
    serve([[]], [])
    expect(await draft.saveDraft('/d', 'w', mine, stamp)).toEqual({ conflict: { name: 'w', isDeleted: true } })
    // A new name that somebody used at the same time, and the own version of a supplied workflow
    expect((await (serve([[item(other)]], []), draft.saveDraft('/d', 'w', mine, ''))).conflict).toEqual(item(other))
    expect((await (serve([[item(old)]], []), draft.saveDraft('/d', 'w', mine, draft.stampOf(item(old, true))))).conflict).toEqual(item(old))
  })
  it('sees a save whose answer did not arrive', async () => {
    const sent = serve([[item(mine)]], [])
    expect(await draft.saveDraft('/d', 'w', mine, stamp)).toEqual({})
    expect(sent).toEqual([])
  })
  it('tells the problems without a save', async () => {
    const problems = [{ step: 'a', text: 'A' }, { step: 'number 2', text: 'B' }, { step: null, text: 'C' }]
    serve([[item(old)]], [answer(400, { problems })])
    expect(await draft.saveDraft('/d', 'w', mine, stamp)).toEqual({ problems })
    const sent = serve([], [answer(200, { problems }), answer(200, { problems: [] }), answer(200, { problems: [] })])
    expect(await draft.examine('/d', '', mine)).toEqual(problems)
    await draft.examine('/d', 'stored', mine)
    await draft.examine('/d', '', {})
    expect(sent.map(({ path }) => path)).toEqual(['/d/workflows/w/examination', '/d/workflows/stored/examination', '/d/workflows/without-a-name/examination'])
    expect([...draft.problemsBy(problems, draft.viewOf(mine))]).toEqual([['a', [problems[0]]], ['', problems.slice(1)]])
  })
  it('names the values as the form does', () => {
    expect(draft.textForForm('The member timeLimit must be a duration such as PT30M, with a maximum of PT24H. An administrator can increase the setting nmm.engine.longest-time.'))
      .toBe('The value "time limit" must be a duration such as 30 min, with a maximum of 24 h. An administrator can increase the setting nmm.engine.longest-time.')
    expect(draft.textForForm('The parameter ruleSet must be a text.')).toBe('The value "rule set" must be a text.')
    for (const text of ['The member "script" is not known.', 'The parameter tolerance has no value.', 'The step COPY and P1 stay.']) expect(draft.textForForm(text)).toBe(text)
  })
  it('supplies the tasks', async () => {
    vi.stubGlobal('fetch', vi.fn(async (path) => answer(200, path)))
    expect(await draft.readOptions('/d')).toEqual({ options: '/d/workflows/options', modules: '/modules' })
  })
})

// [utest->dsn~ui-workflow-editor~1]
describe('the diagram from top to bottom', () => {
  const place = (definition) => { const graph = graphOf(draft.forDiagram(draft.viewOf(definition))); return { graph, ...placeStepsDown(graph.steps, graph.links) } }
  it('has the supplied workflow in one column', () => {
    const { places, width, height, ways: lines, labels } = place(basic)
    expect([...places].map(([id, { x }]) => [id, x])).toEqual(['copy', 'rules', 'cgmes', 'solution', 'powerflow'].map((id) => [id, 0]))
    expect([...places.values()].map(({ y }) => y)).toEqual([0, 1, 2, 3, 4].map((row) => row * (DOWN.height + DOWN.gap)))
    expect([width >= DOWN.width + DOWN.endGap + DOWN.end, height]).toEqual([true, 5 * DOWN.height + 4 * DOWN.gap])
    // The labels are at the right of their straight arrows.
    lines.forEach(([[x]], index) => expect(labels[index].x - labels[index].width / 2).toBeGreaterThan(x))
  })
  it('has no overlap with parallel steps and long conditions', () => {
    const steps = Array.from({ length: 30 }, (_, index) => ({ id: `s${index}`, title: `Step ${index}`, task: 'service/VALIDATE', ...index && { after: [...new Set([Math.floor((index - 1) / 3), Math.floor(index / 5)])].filter((before) => before < index).map((before) => ({ step: `s${before}`, on: ['done', 'failed'] })) } }))
    const { places, labels } = place({ steps })
    const overlaps = (list) => list.filter((one, index) => list.some((other, number) => number > index && one.x < other.right - .001 && other.x < one.right - .001 && one.y < other.bottom && other.y < one.bottom))
    expect(overlaps([...places.values()].map(({ x, y }) => ({ x, y, right: x + DOWN.width, bottom: y + DOWN.height })))).toEqual([])
    expect(overlaps(labels.map(({ x, y, width, height }) => ({ x: x - width / 2, right: x + width / 2, y: y - height / 2, bottom: y + height / 2 })))).toEqual([])
  })
})

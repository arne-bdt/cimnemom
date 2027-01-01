import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import * as diagram from '../../src/ui/lib/workflowdiagram.js'
import { placeSteps, SIZE } from '../../src/ui/lib/workflowgraph.js'
import { showTime } from '../../src/ui/lib/model.js'
import * as workflows from '../../src/ui/lib/workflows.js'

const definition = JSON.parse(readFileSync(new URL('../../src/nmm/resources/workflows/basic-study.json', import.meta.url), 'utf8')).steps
const NAMES = { complete: 'Each scenario time has a result', missing: 'Results are missing or old' }
/** The steps as a run contains them: the service supplies the conditions with the titles of the answers. */
const run = (states) => definition.map(({ id, title, task, after, answers }) => ({
  id, title, task, status: 'WAITING', attempt: 0, failures: 0, ...answers && { answers: answers.map((answer) => answer.title) },
  conditions: workflows.conditionsOf({ after }, definition), ...states[id],
}))
const done = (statusName, more) => ({ status: 'DONE', attempt: 1, statusName, ...more })
const before = { copy: done('The study has its data'), rules: { status: 'FAILED', attempt: 1, statusName: 'The data has errors', result: { violations: 3 } }, cgmes: done('CGMES 3.0') }
const running = run({ ...before, solution: done(NAMES.missing), powerflow: { status: 'RUNNING', attempt: 1, count: { done: 14, total: 24 }, progress: 'Calculation of 24 scenario times' } })

const place = (steps) => { const graph = diagram.graphOf(steps); return { graph, ...placeSteps(graph.steps, graph.links) } }
const chain = (count) => Array.from({ length: count }, (_, index) => ({ id: `s${index}`, title: `Step ${index}`, task: 'service/VALIDATE', after: index ? [{ step: `s${index - 1}` }] : [] }))
/** A definition with branches that join again, and with links over many columns */
function mixed(count, seed) {
  const next = () => (seed = seed * 16807 % 2147483647) / 2147483647
  return Array.from({ length: count }, (_, index) => ({ id: `s${index}`, title: `Step ${index}`, task: 'service/VALIDATE',
    after: index ? [...new Set(Array.from({ length: 1 + Math.floor(next() * 2.4) }, () => `s${Math.max(0, index - 1 - Math.floor(next() * 6))}`))].map((step) => ({ step })) : [],
    ...next() < .2 && { answers: [{ name: 'yes', title: 'Yes' }, { name: 'no', title: 'No' }] } }))
}

// [utest->dsn~ui-workflow-diagram~1]
describe('the places of the steps', () => {
  it('are from left to right in one line for the supplied workflow', () => {
    const { places, width, height, ways } = place(definition)
    expect([...places.keys()]).toEqual(['copy', 'rules', 'cgmes', 'solution', 'powerflow'])
    expect(new Set([...places.values()].map(({ y }) => y)).size).toBe(1)
    expect(width).toBe(5 * SIZE.width + 4 * SIZE.gap)
    // The label with the largest number of lines needs a small space above the boxes.
    expect(height).toBeCloseTo(SIZE.height / 2 + SIZE.endGap + SIZE.end + SIZE.label.above + 4 * SIZE.label.line)
    expect(ways.every((way) => way.length === 2 && way[0][1] === way[1][1])).toBe(true)
  })
  it('are the same for a definition, its runs and each status', () => {
    expect(diagram.graphOf(running)).toEqual(diagram.graphOf(definition))
    expect(place(running).places).toEqual(place(definition).places)
    expect(diagram.graphOf(run({}))).toEqual(diagram.graphOf(running))
  })
  it.each([1, 2, 3, 4, 5, 6, 7, 8])('have no overlap, and no arrow crosses a box (%i)', (seed) => {
    const steps = mixed(50, seed)
    const { graph, places, ways, width, height } = place(steps)
    expect(places.size).toBe(50)
    const boxes = graph.steps.map(({ id, hasEnd }) => { const { x, y } = places.get(id); return { id, x, y, right: x + SIZE.width, bottom: y + SIZE.height + (hasEnd ? SIZE.endGap + SIZE.end : 0) } })
    for (const box of boxes) {
      expect(box.x >= 0 && box.y >= 0 && box.right <= width && box.bottom <= height + .001).toBe(true)
      expect(boxes.filter((other) => other !== box && other.x < box.right && box.x < other.right && other.y < box.bottom && box.y < other.bottom)).toEqual([])
    }
    graph.links.forEach(({ from, to }, index) => {
      expect(places.get(from).x).toBeLessThan(places.get(to).x)
      for (const [[x, y], [right, end]] of ways[index].slice(1).map((point, number) => [ways[index][number], point])) if (y === end && right - x === SIZE.width) {
        expect(boxes.filter((box) => box.x === x && box.y < y && y < box.bottom)).toEqual([])
      }
    })
    expect(place(steps)).toEqual(place(steps))
  })
  it('are ready quickly for the largest workflows', () => {
    const start = performance.now()
    for (const steps of [chain(50), mixed(50, 9)]) place(steps)
    expect(performance.now() - start).toBeLessThan(2000)
    // The service permits a condition for each step before. This is 1225 conditions, with 20,000 places between the columns.
    const all = Array.from({ length: 50 }, (_, index) => ({ id: `s${index}`, title: `Step ${index}`, task: 'service/VALIDATE', after: Array.from({ length: index }, (__, before) => ({ step: `s${before}`, on: ['done', 'failed'] })) }))
    const again = performance.now()
    const { places, graph } = place(all)
    // Before the limit for the turns, this needed more than 5 seconds.
    expect(performance.now() - again).toBeLessThan(2000)
    expect([places.size, graph.links.length]).toEqual([50, 1225])
    expect(place(chain(50)).width).toBe(50 * SIZE.width + 49 * SIZE.gap)
    expect(place([{ id: 'a', title: 'A', task: 'x/Y', after: [{ step: 'absent' }] }]).places.size).toBe(1)
  })
  const rectangles = ({ graph, labels, ways }) => labels.flatMap((label, index) => label ? [{ ...label, id: graph.links[index].id, top: label.y - label.height / 2, bottom: label.y + label.height / 2, line: ways[index].slice(0, 2).map(([, y]) => y).sort((a, b) => a - b) }] : [])
  const overlaps = (list) => list.flatMap((one, index) => list.slice(index + 1).filter((other) => other.x === one.x && other.top < one.bottom && one.top < other.bottom).map((other) => `${one.id} ${other.id}`))
  it('give each label its own space where arrows cross', () => {
    const check = (id, ...titles) => ({ id, title: id, task: 'cgmes/CHECK', answers: titles.map((title, index) => ({ name: `${index}`, title })) })
    const after = (step, on) => ({ step, on: [`${on}`] })
    const steps = [check('a', 'Boundary complete', 'Boundary missing'), check('b', 'All times', 'Times missing'),
      { id: 'p', title: 'P', task: 'service/VALIDATE', after: [after('a', 0), after('b', 0)] }, { id: 'q', title: 'Q', task: 'service/VALIDATE', after: [after('a', 1), after('b', 1)] }]
    const list = rectangles(place(steps))
    expect(list).toHaveLength(4)
    expect(overlaps(list)).toEqual([])
    // Each label stays on its own arrow, on the side of its start.
    const [down, up] = ['a>q', 'b>p'].map((id) => list.find((label) => label.id === id))
    expect(down.y).toBeLessThan(up.y)
    for (const { y, line: [top, bottom] } of [down, up]) expect(top < y && y < bottom).toBe(true)
  })
  it.each([1, 2, 3, 4, 5, 6])('never put a label on a different one, and all labels are in the picture (%i)', (seed) => {
    const answers = [{ name: 'yes', title: 'The study has all data' }, { name: 'no', title: 'Something else is there' }]
    const steps = mixed(40, seed).map((step, index) => ({ ...step, answers, after: step.after.map(({ step: before }) => ({ step: before, on: index % 3 ? ['yes'] : ['no', 'failed'] })) }))
    const result = place(steps)
    const list = rectangles(result)
    expect(list.length).toBe(result.graph.links.length)
    expect(overlaps(list)).toEqual([])
    for (const { top, bottom } of list) expect(top >= -.001 && bottom <= result.height + .001).toBe(true)
  })
  it('put branches above each other, and the join between them', () => {
    const steps = [{ id: 'a' }, { id: 'b', after: [{ step: 'a' }] }, { id: 'c', after: [{ step: 'a' }] }, { id: 'd', after: [{ step: 'b' }, { step: 'c' }] }].map((step) => ({ title: step.id, task: 'service/VALIDATE', ...step }))
    const { places } = place(steps)
    expect(places.get('b').x).toBe(places.get('c').x)
    expect(places.get('b').y).toBeLessThan(places.get('c').y)
    expect(places.get('d').y).toBeCloseTo((places.get('b').y + places.get('c').y) / 2)
  })
})

// [utest->dsn~ui-workflow-diagram~1]
describe('the diagram of a workflow', () => {
  it('has a space for each text that a label can show', () => {
    expect(['', 'CGMES 3.0', 'also with errors', 'Boundary missing', 'Something', 'an-extremely-long-word', 'a b c d e'].map(diagram.linesOf)).toEqual([0, 1, 2, 2, 1, 3, 1])
    const [link] = diagram.graphOf([{ id: 'a', title: 'A', task: 'x/Y' }, { id: 'b', title: 'B', task: 'x/Y', after: [{ step: 'a', on: ['done', 'failed'] }] }]).links
    // "after a failure" can replace "also with errors".
    expect(link.lines).toBe(2)
  })
  it('shows each condition at its arrow, and the answers that end the workflow', () => {
    const { links, steps } = diagram.graphOf(definition)
    expect(links.map(({ id, label }) => [id, label])).toEqual([['copy>rules', ''], ['rules>cgmes', 'also with errors'], ['cgmes>solution', 'CGMES 3.0 or CGMES 2.4.15'], ['solution>powerflow', NAMES.missing]])
    expect(steps.map(({ ends }) => ends.length)).toEqual([0, 0, 1, 2, 0])
    // No step waits for this check. Thus its answers are not special ends.
    expect(diagram.graphOf(definition.slice(0, 3)).steps[2].hasEnd).toBe(false)
    const only = (on) => diagram.graphOf([definition[2], { id: 'x', title: 'X', task: 'a/B', after: [{ step: 'cgmes', on }] }])
    expect(only(['failed']).links[0].label).toBe('only if it fails')
    expect(only(['cgmes-3.0', 'failed']).links[0].label).toBe('CGMES 3.0, or a failure')
    // "done" contains each answer.
    expect(only(['done']).steps[0].ends).toEqual([])
  })
  it('shows the way of a run with the answers that it got', () => {
    expect([...diagram.takenOf(running)]).toEqual([['copy>rules', ''], ['rules>cgmes', 'after a failure'], ['cgmes>solution', 'CGMES 3.0'], ['solution>powerflow', NAMES.missing]])
    // The arrow tells what occurred, and not what the condition permits.
    expect(diagram.takenOf(run({ ...before, rules: done('The data agrees with the rules') })).get('rules>cgmes')).toBe('')
    const check = { id: 'c', title: 'C', task: 'cgmes/CHECK', answers: ['Yes', 'No'], conditions: [], attempt: 1 }
    const next = (on, answers) => ({ id: 'n', title: 'N', task: 'x/Y', status: 'DONE', attempt: 1, conditions: [{ step: 'c', on, answers }] })
    const label = (state, on, answers) => diagram.takenOf([{ ...check, ...state }, next(on, answers)]).get('c>n')
    expect(label({ status: 'FAILED' }, ['failed'], ['Yes'])).toBe('after a failure')
    expect(label({ status: 'DONE', statusName: 'Yes' }, ['failed'], ['Yes'])).toBe('Yes')
    expect(label({ status: 'DONE', statusName: 'No' }, ['done'], [])).toBe('No')
    const complete = run({ ...before, solution: done(NAMES.complete), powerflow: { status: 'SKIPPED' } })
    expect(diagram.takenOf(complete).has('solution>powerflow')).toBe(false)
    expect(diagram.statesOf(complete).get('solution').end).toBe(NAMES.complete)
    expect(diagram.statesOf(running).get('solution').end).toBe('')
    expect(diagram.takenOf(run({})).size).toBe(0)
    // A cancel stops also the steps that did not start.
    const stopped = (attempt) => diagram.takenOf(run({ copy: done('x'), rules: { status: 'STOPPED', attempt } })).size
    expect([stopped(0), stopped(1)]).toEqual([0, 1])
  })
  it('tells the status with a symbol and a text', () => {
    const states = diagram.statesOf(running)
    expect(states.get('copy')).toMatchObject({ symbol: '✔', text: 'The study has its data', status: 'successful', kind: 'good', share: null })
    // The run continues after this failure. The box must not look like the end.
    expect(states.get('rules')).toMatchObject({ symbol: '⚠', text: '3 violations', status: 'failed, but the run continues', kind: 'outdated' })
    expect(states.get('powerflow')).toMatchObject({ symbol: '●', text: '14 of 24 times', status: 'running', isRunning: true, share: 14 / 24 })
    const now = '2026-12-31T11:12:51Z'
    const text = (step) => diagram.boxText({ task: 'powsybl/POWER_FLOW', failures: 0, ...step }, [], now)
    expect(text({ status: 'RUNNING', failures: 1 })).toBe('running, after 1 failure')
    expect(text({ status: 'RUNNING', failures: 2, count: { done: 0, total: 1 } })).toBe('0 of 1 time, after 2 failures')
    expect(text({ status: 'READY', failures: 1 })).toBe('starts soon, after 1 failure')
    // A pause can be hours long. "Starts soon" is then not correct.
    const due = (time, more) => text({ status: 'READY', attempt: 2, failures: 1, due: time, ...more })
    expect(due('2026-12-31T13:12:51Z')).toBe(`next attempt ${showTime('2026-12-31T13:12:51Z').slice(11, 16)}, after 1 failure`)
    expect(due('2027-01-02T11:12:51Z')).toBe(`next attempt ${showTime('2027-01-02T11:12:51Z').slice(0, 16)}, after 1 failure`)
    expect(due('2026-12-31T13:12:51Z', { attempt: 0, failures: 0 })).toMatch(/^starts at \d\d:12$/)
    expect(due('2026-12-31T11:13:01Z')).toBe('starts soon, after 1 failure')
    // A screen reader gets the name of the status only if the text does not already tell it.
    const spoken = (step) => diagram.statesOf([{ id: 'a', task: 'x/Y', ...step }], now).get('a').status
    expect([spoken({ status: 'READY', failures: 1 }), spoken({ status: 'RUNNING', failures: 1 }), spoken({ status: 'SKIPPED' }), spoken({ status: 'DONE', statusName: 'CGMES 3.0' })]).toEqual(['', '', '', 'successful'])
    expect(text({ status: 'RUNNING', task: 'service/VALIDATE', count: { done: 1, total: 3 } })).toBe('1 of 3 validations')
    expect(text({ status: 'FAILED', statusName: 'Power flow failed' })).toBe('Power flow failed')
    expect(text({ status: 'SKIPPED' })).toBe('not necessary')
  })
  it('keeps the last failure of a run red', () => {
    const failed = run({ copy: done('x'), rules: { status: 'DONE', attempt: 1 }, cgmes: { status: 'FAILED', attempt: 1 } })
    expect(workflows.statusOfStep(failed[2], failed)).toBe('FAILED')
    expect(diagram.firstToSee(failed)).toBe('cgmes')
  })
  it('starts at the present step', () => {
    expect(diagram.firstToSee(running)).toBe('powerflow')
    expect(diagram.firstToSee(run({ copy: { status: 'READY' } }))).toBe('copy')
    expect(diagram.firstToSee(run({ copy: { status: 'STOPPED', attempt: 1 }, rules: { status: 'STOPPED', attempt: 0 } }))).toBe('copy')
    expect(diagram.firstToSee(run({ copy: done('x') }))).toBe('')
    // A repetition keeps the numbers of the old attempts. The user stopped it at the first step, and not at the last one.
    const stopped = { status: 'STOPPED', attempt: 2 }
    const again = run({ copy: done('x'), rules: stopped, cgmes: stopped, solution: stopped, powerflow: stopped })
    expect(diagram.firstToSee(again)).toBe('rules')
    expect([...diagram.takenOf(again).keys()]).toEqual(['copy>rules'])
    // The last step also waited for a step that is complete. The run was not there now.
    const joined = again.map((step) => step.id === 'powerflow' ? { ...step, conditions: [...step.conditions, { step: 'copy', on: ['done'], answers: [] }] } : step)
    expect([...diagram.takenOf(joined).keys()]).toEqual(['copy>rules'])
  })
  it('shows the complete picture only if a person can read it', () => {
    const space = { width: 1000, height: 500 }
    expect(diagram.wholeZoom({ width: 500, height: 100 }, space)).toBe(1)
    expect(diagram.wholeZoom({ width: 2000, height: 2500 }, space)).toBe(.2)
    expect([diagram.firstZoom(.9), diagram.firstZoom(.2)]).toEqual([.9, 1])
  })
})

// [utest->dsn~ui-workflow-runs~4]
// [utest->dsn~ui-workflows~3]
describe('the table below the diagram', () => {
  it('contains the same conditions and ends', () => {
    expect(running.map((step) => workflows.afterText(step, running))).toEqual(definition.map((step) => workflows.afterText(step, definition)))
    expect(workflows.endText(definition[3], definition)).toMatch(/^The workflow ends after these answers: Each scenario time has a result \/ A result/)
    expect(workflows.endText(definition[2], definition)).toMatch(/^The workflow ends after this answer: Something else/)
    expect([workflows.endText(definition[0], definition), workflows.endText(definition[4], definition)]).toEqual(['', ''])
    expect(workflows.countText(running[4])).toBe('14 of 24 times')
    expect(workflows.countText(running[0])).toBe('')
  })
})

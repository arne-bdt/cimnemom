import { afterEach, expect, test, vi } from 'vitest'
import * as access from '../../src/ui/lib/access.js'
import * as projects from '../../src/ui/lib/projects.js'
import { projectsOf } from '../../src/ui/lib/start.js'

const session = (rights) => access.setSession({ login: true, user: 'anna', name: 'Anna', roles: [], rights, grants: [], protectedBranches: ['main'] })
afterEach(() => { access.setSession(null); vi.unstubAllGlobals() })
const project = (more) => ({ id: 'a', branch: 'project-a', title: 'A', target: '2030-01-01', parent: 'main', needs: [], status: 'PLANNED', closed: false, ...more })
const view = (more, rest) => ({ project: project(more), ...rest })

// [utest->dsn~ui-projects~6]
test('a cell shows the most important result', () => {
  const counts = { PARENT: { WARNING: 1, INFO: 5 }, PROJECTS: { CONFLICT: 2 } }
  expect(projects.cellOf(counts, 'PARENT')).toEqual({ style: 'outdated', sign: '▲', text: '1 warning' })
  expect(projects.cellOf(counts, 'DATES')).toEqual({ style: 'good', sign: '✓', text: 'OK' })
  expect(projects.cellOf(counts).text).toBe('2 conflicts')
  expect(projects.cellOf(undefined).text).toBe('OK')
})

test('a result is complete after the service examined all open projects', () => {
  expect([{}, { isOld: true }, { isWaiting: true }, { isOld: true, problem: 'x' }, undefined].map((checks) => projects.isIncomplete({ checks }))).toEqual([false, true, true, false, false])
  vi.useFakeTimers()
  const action = vi.fn()
  expect(projects.again([{ checks: {} }], action)()).toBe(undefined)
  const stop = projects.again([{ checks: { isOld: true } }], action)()
  vi.advanceTimersByTime(3000)
  expect(action).toHaveBeenCalledTimes(1)
  stop()
  vi.useRealTimers()
})

test('the time line has groups, years and relations', () => {
  const views = [view({ id: 'b', branch: 'project-b', title: 'B', target: '2031-01-01', group: 'Wind', needs: ['c'] }), view({ id: 'c', target: '2032-07-01' }), view({ id: 'd', target: '2030-01-01', group: 'Wind', parent: 'project-b' })]
  const line = projects.timeLine(views, '2029-01-01')
  expect(line.rows.map((row) => row.heading ?? row.project.id)).toEqual(['Wind', 'd', 'b', 'Without a group', 'c'])
  expect(line.ticks.map(({ year }) => year)).toEqual([2029, 2030, 2031, 2032])
  expect(line.today).toBe(0)
  expect(line.rows[1].x).toBeCloseTo(25, 0)
  // Both relations go to a project with an earlier date.
  expect(line.links.map(({ from, to, isLate }) => [from.row, to.row, isLate])).toEqual([[2, 1, true], [4, 2, true]])
  expect(projects.timeLine([view()], '2029-01-01').rows).toHaveLength(1)
  expect(projects.timeLine([view({ target: '2065-01-01' })], '2029-01-01').ticks.length).toBeLessThanOrEqual(10)
  expect(projects.timeLine([], '2029-06-01').rows).toEqual([])
})

test('the steps depend on the status and the rights', () => {
  const texts = (more, rest) => projects.stepsOf(view(more, rest)).map((step) => step.status)
  session(['READ', 'EDIT'])
  expect(texts()).toEqual(['CANCELLED'])
  session(['READ', 'EDIT', 'APPROVE'])
  expect(texts()).toEqual(['AGREED', 'CANCELLED'])
  expect(texts({ status: 'AGREED' })).toEqual(['PLANNED', 'CANCELLED'])
  expect(texts({ status: 'AGREED' }, { isChangedAfterAgreement: true })).toEqual(['AGREED', 'PLANNED', 'CANCELLED'])
  expect(texts({ status: 'CANCELLED' })).toEqual(['PLANNED'])
  expect(texts({ status: 'IN_OPERATION' })).toEqual([])
  expect(texts({ status: 'CANCELLED', closed: true })).toEqual([])
  session(['READ'])
  expect(texts()).toEqual([])
})

test('only conflicts with the parent need a decision', () => {
  const finding = (more) => ({ kind: 'VALUE', check: 'PARENT', severity: 'CONFLICT', graph: 'g', subject: 's', predicate: 'p', ...more })
  const decisions = projects.decisionsOf([finding(), finding({ check: 'PROJECTS' }), finding({ severity: 'WARNING' }), finding({ kind: 'GRAPH', subject: undefined, predicate: undefined })])
  expect(projects.choicesOf(decisions, { 'g s p': 'PROJECT', 'g  ': 'PARENT' })).toEqual([{ graph: 'g', subject: 's', predicate: 'p', use: 'PROJECT' }, { graph: 'g', subject: undefined, predicate: undefined, use: 'PARENT' }])
  expect(projects.objectsOf([finding(), finding({ predicate: 'q' }), finding({ with: 'x' })]).map(({ findings }) => findings.length)).toEqual([2, 1])
})

test('a form sends only the changed members', () => {
  const old = project({ description: 'text', needs: ['x'] })
  expect(projects.stepFrom({ ...projects.formOf(old), title: ' New ', description: '' }, old)).toEqual({ title: 'New', description: '' })
  expect(projects.stepFrom({ ...projects.formOf(old), needs: [] }, old)).toEqual({ needs: [] })
  expect(projects.stepFrom({ ...projects.formOf(), title: 'New', target: '2030-01-01', branch: 'plan' })).toEqual({ branch: 'plan', title: 'New', target: '2030-01-01', parent: 'main' })
  expect(projects.stepFrom({ ...projects.formOf(), title: 'New', target: '2030-01-01' })).toEqual({ title: 'New', target: '2030-01-01', parent: 'main' })
  expect(projects.problemOf(projects.formOf())).not.toBe('')
  expect(projects.problemOf(projects.formOf(old))).toBe('')
})

test('the history is a text', () => {
  expect(projects.entryText({ status: 'PLANNED' }, 0)).toBe('made the project')
  expect(projects.entryText({ status: 'AGREED', values: { target: '2030-01-01', type: '' } }, 1)).toBe('set the status "agreed", set the target date to "2030-01-01", cleared the type')
  expect(projects.entryText({ comment: 'x' }, 1)).toBe('wrote a comment')
})

test('the requests use the address of the project', async () => {
  const fetch = vi.fn(async () => new Response('[]'))
  vi.stubGlobal('fetch', fetch)
  await projects.readProjects('/grid', { object: 'urn:uuid:1' })
  await projects.updateProject('/grid', 'a', [], { author: 'Anna' })
  expect(fetch.mock.calls.map(([path]) => path)).toEqual(['/grid/projects?object=urn%3Auuid%3A1', '/grid/projects/a/update'])
  expect(fetch.mock.calls[1][1].body).toBe('{"choices":[]}')
})

test('the browser remembers the names of the calculated grids', () => {
  const values = new Map()
  const storage = { getItem: (key) => values.get(key) ?? null, setItem: (key, value) => values.set(key, value) }
  projects.rememberGrid('temporary-1', 'grid of 2030', undefined, storage)
  expect([projects.gridName('temporary-1', storage), projects.gridName('x', storage)]).toEqual([{ name: 'grid of 2030', view: 'projects' }, null])
})

// [utest->dsn~ui-start~6]
test('the start page shows the projects that need work', () => {
  const list = [view({ id: 'a', target: '2031-01-01' }, { checks: { counts: { PARENT: { CONFLICT: 1 } } } }), view({ id: 'b' }, { checks: { counts: { DATES: { WARNING: 1 } } } }),
    view({ id: 'c' }, { checks: { counts: { PROJECTS: { INFO: 1 } } } }), view({ id: 'd', status: 'CANCELLED' }, { checks: { counts: { DATES: { WARNING: 1 } } } })]
  expect(projectsOf(list).map(({ project }) => project.id)).toEqual(['b', 'a'])
})

test('the results of the rules tell their state', () => {
  const cell = (status, counts) => projects.cellOf(counts, 'RULES', { status }).text
  expect(['OFF', 'WAITING', 'DONE', 'LEFT_OUT', 'INCOMPLETE'].map((status) => cell(status))).toEqual(['off', 'waits', 'OK', 'not in the grid', 'not complete'])
  expect(cell('DONE', { RULES: { WARNING: 2 } })).toBe('2 warnings')
  expect(projects.textOf({ kind: 'RULE', message: 'The name is bad.', rules: 'Names' })).toBe('The name is bad. (Names)')
  expect(projects.rulesText({ status: 'DONE', date: '2030-01-01', isOld: true })).toMatch(/2030-01-01.*newer data/)
  expect([{ status: 'OFF', isOld: true }, { status: 'DONE', isOld: true }, { status: 'DONE', isOld: false }].map((rules) => projects.isRuling({ checks: { rules } }))).toEqual([false, true, false])
})

test('tells who decides about a conflict between two projects, and what is possible', () => {
  const project = (id, target, more) => ({ id, title: id, branch: `b-${id}`, parent: 'main', needs: [], status: 'PLANNED', author: `author of ${id}`, target, ...more })
  const [early, late] = [project('early', '2030-01-01', { responsible: 'Mona' }), project('late', '2031-01-01')]
  expect(projects.solutionOf(late, early)).toMatchObject({ owners: ['author of late', 'Mona'], first: early, isPossible: true })
  // The parent is always the project that is ready first, and there is no circle.
  expect(projects.solutionOf(early, late).isPossible).toBe(false)
  expect(projects.solutionOf(late, { ...early, needs: ['late'] }).isPossible).toBe(false)
  expect(projects.solutionOf(late, { ...early, parent: 'b-late' }).isPossible).toBe(false)
  // The future grid prefers an agreed project.
  expect(projects.solutionOf(early, { ...late, status: 'AGREED' }).first.id).toBe('late')
  expect(projects.solutionOf(late, undefined)).toBe(null)
})

// [utest->dsn~ui-later-date~3]
test('a later date names its projects, and what is not in its grid', () => {
  const views = [view({ id: 'b', title: 'Beta', target: '2031-01-01' }), view({ id: 'a', title: 'Alpha', target: '2031-01-01', status: 'AGREED' }), view({ id: 'c', title: 'Old', target: '2020-01-01' }), view({ id: 'd', title: 'Gone', target: '2030-01-01', status: 'CANCELLED' })]
  expect(projects.datesOf(views, '2027-01-01')).toEqual([{ date: '2027-01-02', titles: ['Old'], late: 1 }, { date: '2031-01-01', titles: ['Alpha', 'Beta'], late: 0 }])
  expect([projects.lateText(0), projects.lateText(1), projects.lateText(2)]).toEqual(['', '1 project is late', '2 projects are late'])
  // The day of the user, and not the day of UTC.
  expect(projects.TODAY(new Date(2027, 0, 2, 0, 5))).toBe('2027-01-02')
  expect(projects.TODAY(new Date(2027, 0, 2, 23, 55))).toBe('2027-01-02')
  const content = projects.contentOf({ projects: ['b'], leftOut: [{ project: 'a', reason: 'CONFLICT' }, { project: 'x', reason: 'NEEDS_OTHER', needs: 'a' }] }, views, '2031-01-01')
  expect(content).toMatchObject({ planned: 1, leftOut: [{ isConflict: true }, { isConflict: false, text: 'it needs “Alpha”, which is not in the grid' }] })
  // The page names the projects that only agreed projects leave out.
  expect(content.open.map(({ id }) => id)).toEqual(['c'])
})

// @vitest-environment happy-dom
import { flushSync } from 'svelte'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as access from '../../../src/ui/lib/access.js'
import App from '../../../src/ui/App.svelte'
import { forNewStudy, handOver, takeFiles, toUtc } from '../../../src/ui/lib/studies.js'
import Studies from '../../../src/ui/pages/Studies.svelte'
import MissingInputs from '../../../src/ui/parts/MissingInputs.svelte'
import { button as buttonOf, close, json, open, press, rows, serve, show } from './page.svelte.js'

/** Master data at a later date, a new study from it, and what a study misses. */

const session = { login: false, user: null, rights: ['READ', 'EDIT', 'APPROVE', 'CONFIGURE'], roles: [], grants: [], protectedBranches: [], internalProfiles: [], content: 'TEST', type: 'MASTER_DATA', isCopy: false, isCreator: false }
const text = () => document.body.textContent.replace(/\s+/g, ' ')
const model = { kind: 'grid', applies: {}, missing: [], notes: [], exchanged: [], data: { data: 'cgmes:model:EQ:north', graph: 'cgmes:model:EQ', profile: 'EQ', mas: 'http://north', scenarioTime: null, uses: [] } }
const project = (id, title, target, status) => ({ project: { id, title, target, status, branch: id, parent: 'main', needs: [] }, checks: { counts: {} }, findings: [] })
const projects = [project('p1', 'Wind park', '2030-06-30', 'PLANNED'), project('p2', 'New line', '2029-01-01', 'AGREED')]
const grid = { branch: 'temporary-7', commit: 'c7', projects: ['p2'], leftOut: [{ project: 'p1', reason: 'CONFLICT', needs: null, findings: [] }] }
const service = ({ type = 'MASTER_DATA', list = projects, calculated = () => json(grid), more = () => undefined } = {}) => serve((line) => more(line) ?? (line.startsWith('GET /datasets') ? json(['grid']) : line.startsWith('GET /session') ? json({ ...session, type })
  : line === 'POST /grid/projects/grid' ? calculated() : line.startsWith('GET /grid/projects') ? json(list) : line.startsWith('GET /grid/models') ? json([model], { headers: { ETag: '"c1"' } })
    : line.startsWith('GET /grid/version/refs') ? json([{ type: 'branch', name: 'main' }]) : line.includes('/workflows') ? json({ workflows: [] }) : /\/sparql|query/.test(line) ? rows([]) : line.includes('/rule-sets/results') || /gates/.test(line) ? json({ gates: [] }) : undefined))
beforeEach(() => { vi.stubGlobal('EventSource', class { addEventListener() {} close() {} }); localStorage.clear(); sessionStorage.clear(); access.setSession(session) })
afterEach(() => { close(); vi.unstubAllGlobals(); access.setSession(null) })

// [utest->dsn~ui-later-date~3]
describe('the later date of master data', () => {
  const lines = (requests, start) => requests.filter(({ line }) => line.startsWith(start))
  it('shows the calculated grid, and tells what is not in it', async () => {
    const requests = service()
    open(App, '/?dataset=grid&view=objects&date=2031-01-01')
    await vi.waitFor(() => expect(text()).toContain('Future grid'))
    expect(text()).toMatch(/1 project\s*✖ 1 project not in it: conflict/)
    expect(text()).toContain('Read only')
    expect(location.search).toContain('date=2031-01-01')
    expect(location.search).not.toContain('temporary')
    expect(lines(requests, 'GET /grid/models').map(({ line }) => line)).toEqual([expect.stringContaining('branch=temporary-7')])
    expect(requests.filter(({ line }) => line.includes('temporary-grid'))).toEqual([])
    // A different page uses the same grid. It only asks if the grid is still the same.
    const link = [...document.querySelectorAll('nav a')].find((item) => item.textContent.trim() === 'Start')
    link.click()
    await vi.waitFor(() => expect(location.search).not.toContain('view=objects'))
    expect(location.search).toContain('date=2031-01-01')
    await vi.waitFor(() => expect(text()).toContain('Future grid'))
    for (const { body } of lines(requests, 'POST /grid/projects/grid')) expect(JSON.parse(body)).toEqual({ date: '2031-01-01', planned: true })
    expect(lines(requests, 'GET /grid/models')).toHaveLength(1)
  })
  it('tells that somebody changed the grid, and shows the new one', async () => {
    let branch = 'temporary-7'
    const requests = service({ calculated: () => json({ ...grid, branch }) })
    open(App, '/?dataset=grid&view=objects&date=2031-01-01')
    await vi.waitFor(() => expect(text()).toContain('Future grid'))
    branch = 'temporary-8'
    ;[...document.querySelectorAll('nav a')].find((item) => item.textContent.trim() === 'Diagrams').click()
    await vi.waitFor(() => expect(text()).toContain('Somebody changed this future grid.'))
    await press('Reload')
    await vi.waitFor(() => expect(lines(requests, 'GET /grid/models').at(-1).line).toContain('temporary-8'))
    await vi.waitFor(() => expect(text()).not.toContain('Somebody changed'))
  })
  it('stays in the address of a page without later dates, and this page tells that it shows today', async () => {
    const requests = service()
    open(App, '/?dataset=grid&view=files&date=2031-01-01')
    await vi.waitFor(() => expect(text()).toContain('▲ Grid of today, not of 2031-01-01'))
    expect(lines(requests, 'POST /grid/projects/grid')).toEqual([])
    const data = [...document.querySelectorAll('nav a')].find((item) => item.textContent.trim() === 'Data')
    expect(data.getAttribute('href')).toContain('date=2031-01-01')
    data.click()
    await vi.waitFor(() => expect(text()).toContain('Future grid'))
  })
  it('names an incomplete project, and a list of projects that did not load', async () => {
    service({ calculated: () => json({ ...grid, leftOut: [{ project: 'p1', reason: 'NEEDS_OTHER', needs: 'p9', findings: [] }] }) })
    open(App, '/?dataset=grid&view=objects&date=2031-01-01')
    await vi.waitFor(() => expect(text()).toContain('✖ 1 project not in it: incomplete'))
    service({ more: (line) => line.startsWith('GET /grid/projects') ? json({ detail: 'x' }, { status: 503 }) : undefined })
    open(App, '/?dataset=grid&view=objects')
    const date = () => [...document.querySelectorAll('.bar button')].find((item) => item.getAttribute('aria-expanded') && /Today/.test(item.textContent))
    await vi.waitFor(() => expect(date()).toBeTruthy())
    date().click()
    await vi.waitFor(() => expect(text()).toContain('✖ The dates of the projects did not load.'))
  })
  it('offers no change of the grid', async () => {
    const commit = { id: 'c6', message: 'New values', author: 'anna', time: '2026-01-01T00:00:00Z', parents: ['c5'], graphs: ['cgmes:model:EQ:north'], additions: 1, deletions: 0 }
    for (const view of ['history', 'commit&commit=c6', 'commit&commit=c6&mode=undo', 'objects', 'structure', 'overview']) {
      service({ more: (line) => line.includes('/version/history') ? json([commit]) : line.includes('/version/commits/c6/changes') ? new Response('') : line.includes('/version/commits/c6') ? json(commit) : line.includes('/version/contains') ? json({ contains: true }) : line.includes('/version/reverts') ? json([]) : undefined })
      open(App, `/?dataset=grid&view=${view}&date=2031-01-01`)
      await vi.waitFor(() => expect(text()).toContain('Future grid'))
      if (/history|commit/.test(view)) await vi.waitFor(() => expect(text()).toContain('New values'))
      if (view.includes('undo')) await vi.waitFor(() => expect(text()).toContain('This is a calculated grid. Open the project to change it.'))
      await vi.waitFor(() => expect(document.querySelector('main .bx--inline-loading')).toBe(null))
      const offers = [...document.querySelectorAll('main :is(a, button)')].filter((item) => /^(Undo|Edit|Add|Delete|Save)\b/.test(item.textContent.trim()))
      expect(offers.map((item) => `${view}: ${item.textContent}`)).toEqual([])
    }
  })
  it('compares the grid with today', async () => {
    const requests = service({ more: (line) => line.includes('/calculations') ? json([]) : /\/differences/.test(line) ? json({ groups: [], graphs: [] }) : undefined })
    open(App, '/?dataset=grid&view=differences&date=2031-01-01')
    await vi.waitFor(() => expect(requests.some(({ line }) => /differences/.test(line))).toBe(true))
    expect(text()).not.toContain('These are the same data')
    await vi.waitFor(() => expect(text()).toContain('uture grid 2031-01-01'))
  })
  it('offers the dates of the projects with their titles', async () => {
    service()
    open(App, '/?dataset=grid&view=objects')
    await vi.waitFor(() => expect(document.querySelector('#date-value')?.textContent).toBe('Today'))
    document.querySelector('#date-value').click()
    flushSync()
    expect([...document.querySelectorAll('#dates li')].map((item) => item.textContent.trim())).toEqual(['Today', '2029-01-01 New line', '2030-06-30 Wind park'])
  })
  it('is a quiet text without projects, and absent in a study', async () => {
    service({ list: [] })
    open(App, '/?dataset=grid&view=objects')
    await vi.waitFor(() => expect(document.querySelector('.bar span.dates')?.textContent).toBe('Today'))
    const requests = service({ type: 'STUDY' })
    open(App, '/?dataset=grid&view=objects&date=2031-01-01')
    await vi.waitFor(() => expect(location.search).not.toContain('date'))
    expect(document.querySelector('.dates')).toBe(null)
    expect(lines(requests, 'POST /grid/projects/grid')).toEqual([])
  })
  it('leads back to today if the grid does not load', async () => {
    service({ calculated: () => json({ code: 'invalid', detail: 'Too many.' }, { status: 400 }) })
    open(App, '/?dataset=grid&view=objects&date=2031-01-01')
    await vi.waitFor(() => expect(text()).toContain('The grid of 2031-01-01 did not load'))
    const link = [...document.querySelectorAll('a')].find((item) => item.textContent === 'Show the grid of today')
    expect(link.getAttribute('href')).toBe('?dataset=grid&view=objects')
  })
})

const linkOf = (name) => [...document.querySelectorAll('a')].find((item) => item.textContent.trim() === name)

// [utest->dsn~ui-needs-study~1]
// [utest->dsn~ui-state~3]
describe('a page that needs a study', () => {
  it('leads from master data to a study, and reads nothing', async () => {
    for (const [view, title] of [['results', 'Results'], ['calculation', 'Calculations']]) {
      const requests = service()
      open(App, `/?dataset=grid&view=${view}`)
      await vi.waitFor(() => expect(text()).toContain('A power flow needs a study.'))
      expect(document.querySelector('h1').textContent).toBe(title)
      expect(buttonOf('Make a study …')).toBeTruthy()
      expect(document.querySelector('main table')).toBe(null)
      expect(requests.filter(({ line }) => /sparql|solution|calculations|context\?/.test(line))).toEqual([])
    }
  })
  it('has no button without the right', async () => {
    serve((line) => line.startsWith('GET /datasets') ? json(['grid']) : line.startsWith('GET /session') ? json({ ...session, rights: ['READ'] }) : line.startsWith('GET /grid/models') ? json([model], { headers: { ETag: '"c1"' } })
      : line.startsWith('GET /grid/version/refs') ? json([{ type: 'branch', name: 'main' }]) : undefined)
    open(App, '/?dataset=grid&view=results')
    await vi.waitFor(() => expect(linkOf('Show the studies')).toBeTruthy())
    expect(buttonOf('Make a study …')).toBeUndefined()
  })
})

// [utest->dsn~ui-context-bar~6]
it('the bar of a study has a link to its master data, if the user can see it', async () => {
  for (const source of ['grid', 'secret']) {
    serve((line) => line.startsWith('GET /datasets') ? json(['grid', 'hours']) : line.startsWith('GET /session') ? json({ ...session, type: 'STUDY', content: 'STUDY' }) : line === 'GET /hours/study' ? json({ name: 'hours', source, start: '2026-01-01T00:00:00Z', end: '2026-01-02T00:00:00Z' })
      : line.startsWith('GET /hours/models') ? json([model], { headers: { ETag: '"c1"' } }) : line.startsWith('GET /hours/version/refs') ? json([{ type: 'branch', name: 'main' }]) : /sparql/.test(line) ? rows([]) : undefined)
    open(App, '/?dataset=hours&view=settings')
    await vi.waitFor(() => expect(document.querySelector('.bar .content')?.textContent).toBe('Study'))
    expect(document.querySelector('.bar .origin a')?.getAttribute('href')).toBe(source === 'grid' ? '?dataset=grid&view=start' : undefined)
  }
})

// [utest->dsn~ui-studies~4]
describe('the dialogue for a new study', () => {
  const data = { dataset: 'grid', base: '/grid', datasets: ['grid', 'hours'], commit: 'c1', session, entries: [model], projects, refs: [{ type: 'branch', name: 'main' }, { type: 'branch', name: 'p1' }] }
  const studies = (more = () => undefined) => serve((line, body) => more(line, body) ?? (line === 'GET /hours/study' ? json({ name: 'hours', source: 'grid', sourceCommit: 'c0', start: '2026-01-01T00:00:00Z', end: '2026-01-02T00:00:00Z', mas: [], projects: [] })
    : line.endsWith('/study') ? json({ code: 'not_found', detail: 'x' }, { status: 404 }) : line.startsWith('GET /session') ? json(session) : line.includes('/workflows') ? json({ workflows: [] }) : line === 'POST /grid/projects/grid' ? json(grid) : json({})))
  // [utest->dsn~ui-studies~4]
  it('does not lose the focus, and the list of the grid opens with the keyboard', async () => {
    studies()
    show(Studies, { search: '?view=studies&dataset=grid&date=2031-01-01', data })
    await press('New study …')
    await vi.waitFor(() => expect(document.querySelector('[aria-controls=study-projects]')).toBeTruthy())
    // The dialogue of Carbon does not know the element "details". Thus the key Tab would leave the dialogue.
    expect(document.querySelector('[role=dialog] summary')).toBe(null)
    const opener = document.querySelector('[aria-controls=study-projects]')
    expect(opener.getAttribute('aria-expanded')).toBe('false')
    opener.click()
    flushSync()
    expect(opener.getAttribute('aria-expanded')).toBe('true')
    expect(document.querySelector('#study-projects').textContent).toContain('Wind park')
    await press('Cancel')
    await vi.waitFor(() => expect(document.activeElement.textContent.trim()).toBe('New study …'))
  })
  it('keeps the files if the service cannot make the study', async () => {
    studies((line) => line.startsWith('POST /grid/studies') ? json({ detail: 'The store is full.' }, { status: 409 }) : undefined)
    const file = new File(['<rdf/>'], 'hours.zip')
    handOver(forNewStudy('grid'), [file], { firstTime: toUtc('2026-03-01T09:30'), lastTime: toUtc('2026-03-02T10:30') })
    show(Studies, { search: '?view=studies&dataset=grid&mode=new', data })
    await press('Make the study')
    await vi.waitFor(() => expect(text()).toContain('It uses hours.zip again.'))
    await press('New study …')
    await vi.waitFor(() => expect(document.querySelector('[role=dialog]')?.textContent).toContain('hours.zip'))
  })
  it('shows the grid and the times of each study', async () => {
    studies((line) => line === 'GET /hours/study' ? json({ name: 'hours', source: 'grid', sourceCommit: 'c0', start: '2026-01-01T00:00:00Z', end: '2026-01-02T00:00:00Z', mas: [], projects: [], times: 7, timedData: { study: 'typical', commit: 'x' }, grid: { date: '2030-06-30', leftOut: ['Wind park'] } }) : undefined)
    show(Studies, { search: '?view=studies&dataset=grid', data })
    await vi.waitFor(() => expect(document.querySelector('tbody tr')).toBeTruthy())
    const cells = [...document.querySelector('tbody tr').cells].map((cell) => cell.textContent.replace(/\s+/g, ' ').trim())
    expect(cells[2]).toContain('grid, grid of 2030-06-30 ▲ without 1 project')
    expect(cells[3]).toBe('7 times from typical')
  })
  const field = (label) => { const item = [...document.querySelectorAll('[role=dialog] label')].find((one) => one.firstChild.textContent === label); return item?.querySelector('select') }
  const select = (label, value) => { const item = field(label); item.value = value; item.dispatchEvent(new Event('change', { bubbles: true })); flushSync() }
  const sent = (requests) => requests.filter(({ line }) => line.startsWith('POST /grid/studies')).map(({ line, body }) => [line, JSON.parse(body)])
  it('makes a study of today for tomorrow without an input', async () => {
    const requests = studies()
    show(Studies, { search: '?view=studies&dataset=grid', data })
    await press('New study …')
    await press('Make the study')
    await vi.waitFor(() => expect(sent(requests)).toHaveLength(1))
    const [[line, body]] = sent(requests)
    expect(line).toBe('POST /grid/studies?branch=main')
    expect(Object.keys(body)).toEqual(['name', 'start', 'end'])
    expect(Date.parse(body.start)).toBeGreaterThan(Date.now())
    await vi.waitFor(() => expect(text()).toContain(`Open the study ${body.name}`))
  })
  it('uses the projects of a later date and the period of the study with the data', async () => {
    const requests = studies()
    show(Studies, { search: '?view=studies&dataset=grid&date=2031-01-01', data })
    await press('New study …')
    await vi.waitFor(() => expect(document.querySelector('[role=dialog]').textContent).toContain('1 project not in it'))
    select('Data with times', 'study')
    await vi.waitFor(() => expect(field('Study with the data')).toBeTruthy())
    expect(document.querySelector('[role=dialog]').textContent).toContain('Select the study with the data.')
    select('Study with the data', 'hours')
    await press('Make the study')
    await vi.waitFor(() => expect(sent(requests)).toHaveLength(1))
    expect(sent(requests)[0]).toEqual(['POST /grid/studies', expect.objectContaining({ grid: { date: '2031-01-01', planned: true, projects: ['p2'] }, name: 'study-2026-01-01-grid-2031-01-01', timedData: { study: 'hours' }, start: '2026-01-01T00:00:00Z', end: '2026-01-02T00:00:00Z' })])
  })
  it('offers only the studies of this master data, and their period replaces an edited one', async () => {
    studies((line) => line === 'GET /other/study' ? json({ name: 'other', source: 'elsewhere', sourceCommit: 'c0', start: '2026-01-01T00:00:00Z', end: '2026-01-02T00:00:00Z', mas: [], projects: [] }) : undefined)
    show(Studies, { search: '?view=studies&dataset=grid', data: { ...data, datasets: ['grid', 'hours', 'other'] } })
    await press('New study …')
    const start = document.querySelector('#period-start')
    start.value = '2040-01-01T00:00'
    start.dispatchEvent(new Event('change', { bubbles: true }))
    flushSync()
    select('Data with times', 'study')
    await vi.waitFor(() => expect(field('Study with the data')).toBeTruthy())
    expect([...field('Study with the data').options].map((item) => item.value).filter(Boolean)).toEqual(['hours'])
    select('Study with the data', 'hours')
    await vi.waitFor(() => expect(toUtc(document.querySelector('#period-start').value)).toBe('2026-01-01T00:00:00Z'))
  })
  // [utest->dsn~ui-needs-study~1]
  // [utest->dsn~master-data-wrong-files~6]
  it('opens from a different page, with the files of this page', async () => {
    const requests = studies((line) => line.startsWith('POST /grid/studies') ? json({ name: 'new' }, { status: 201 }) : undefined)
    const file = new File(['<rdf/>'], 'hours.zip')
    handOver(forNewStudy('grid'), [file], { kind: 'common', firstTime: toUtc('2026-03-01T09:30'), lastTime: toUtc('2026-03-02T10:30') })
    const page = show(Studies, { search: '?view=studies&dataset=grid&mode=new', data })
    await vi.waitFor(() => expect(document.querySelector('[role=dialog]')?.textContent).toContain('hours.zip'))
    expect(page.props.navigate).toHaveBeenCalledWith({ mode: '' }, true)
    await press('Make the study')
    await vi.waitFor(() => expect(sent(requests)).toHaveLength(1))
    expect(sent(requests)[0][1]).toMatchObject({ start: toUtc('2026-03-01T00:00'), end: toUtc('2026-03-03T00:00') })
    await vi.waitFor(() => expect(takeFiles(sent(requests)[0][1].name)).toMatchObject({ kind: 'common', files: [file] }))
  })
  it('stays closed in a study', async () => {
    studies()
    const page = show(Studies, { search: '?view=studies&dataset=hours&mode=new', data: { ...data, dataset: 'hours', base: '/hours', session: { ...session, type: 'STUDY' } } })
    expect(page.props.navigate).toHaveBeenCalledWith({ mode: '' }, true)
    expect(document.querySelector('[role=dialog]')).toBe(null)
  })
  it('is not in a study. A link leads to its master data.', async () => {
    studies()
    show(Studies, { search: '?view=studies&dataset=hours', data: { ...data, dataset: 'hours', base: '/hours', session: { ...session, type: 'STUDY' } } })
    await vi.waitFor(() => expect([...document.querySelectorAll('a')].find((item) => item.textContent === 'New study from grid')?.getAttribute('href')).toBe('?dataset=grid&view=studies'))
    expect(text()).not.toContain('New study …')
  })
})

// [utest->dsn~ui-missing-inputs~3]
describe('the missing data of a study', () => {
  const data = { dataset: 'own', base: '/own', commit: 'c1', session: { ...session, type: 'STUDY' }, entries: [model], refs: [] }
  const report = (more) => ({ commit: 'c1', scenarioTime: '2026-01-01T00:30:00Z', isComplete: true, profiles: [], models: [], outdated: [], substitutes: [], withoutValues: [], limited: false, ...more })
  const open = (answer) => { serve((line) => line.startsWith('GET /own/study/missing') ? json(answer) : rows([])); show(MissingInputs, { search: '?dataset=own&scenarioTime=2026-01-01T00:30:00Z', data }) }
  it('is one line if nothing is missing', async () => {
    open(report())
    await vi.waitFor(() => expect(text()).toContain('✓ Ready for a calculation'))
    expect(document.querySelector('details')).toBe(null)
  })
  // [utest->dsn~substitutes~1]
  it('tells that values of the master data apply, and the study is ready', async () => {
    open(report({ substitutes: [{ data: 'cgmes:model:SSH:north', mas: 'http://north', profile: 'SSH' }] }))
    await vi.waitFor(() => expect(text()).toMatch(/▲ 2026-01-01 \d\d:30 uses values from the master data: SSH of north/))
    expect(text()).toContain('✓ Ready for a calculation')
  })
  it('names older data in the line, and does not call it missing', async () => {
    open(report({ outdated: [{ data: 'cgmes:model:EQ:north', uses: [] }] }))
    await vi.waitFor(() => expect(text()).toMatch(/✓ Ready for a calculation\s*▲ 1 model older, but usable/))
  })
  it('is a sentence, and then a list with links', async () => {
    open(report({ isComplete: false, limited: true, profiles: [{ mas: 'http://north', profile: 'SSH' }], models: [{ model: 'urn:uuid:1', neededBy: 'urn:uuid:2' }] }))
    await vi.waitFor(() => expect(text()).toMatch(/Missing for a calculation: SSH of north, 1 model/))
    expect(text()).toContain('You cannot read all data')
    document.querySelector('details').open = true
    document.querySelector('details').dispatchEvent(new Event('toggle'))
    flushSync()
    const link = [...document.querySelectorAll('a')].find((item) => item.textContent === 'Import files')
    expect(link.getAttribute('href')).toContain('view=files')
  })
})

// @vitest-environment happy-dom
import { flushSync } from 'svelte'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as access from '../../../src/ui/lib/access.js'
import { imports } from '../../../src/ui/lib/imports.svelte.js'
import { forBranch, forNewProject, forNewStudy, handOver, takeFiles, toUtc } from '../../../src/ui/lib/studies.js'
import Files from '../../../src/ui/pages/Files.svelte'
import Projects from '../../../src/ui/pages/Projects.svelte'
import { button, close, enter, gate, json, press, serve, show } from './page.svelte.js'

const session = { login: false, user: null, rights: ['READ', 'EDIT', 'CONFIGURE'], roles: [], grants: [], protectedBranches: [], internalProfiles: [], parallelImports: 1, type: 'MASTER_DATA' }
const data = { dataset: 'grid', datasets: ['grid'], base: '/grid', commit: 'c0', session, entries: [], refs: [{ type: 'branch', name: 'main', loaded: true }], schema: async () => new Map() }
const text = () => document.body.textContent.replace(/\s+/g, ' ')
const old = { file: 'old.xml', model: 'urn:uuid:1', scenarioTime: '2026-01-01T00:00:00Z' }

/** @param answer the answer to each import */
const service = (answer) => serve((line) => line.startsWith('POST /grid/cimxml') ? answer(line) : /\/schemas/.test(line) ? json([{ name: 'EQ' }]) : undefined)
const importsOf = (requests) => requests.map(({ line }) => line).filter((line) => line.startsWith('POST /grid/cimxml'))
const parametersOf = (line) => new URLSearchParams(line.split('?')[1])
async function choose(...names) {
  await vi.waitFor(() => expect(document.querySelector('input[type=file]').disabled).toBe(false))
  const field = document.querySelector('input[type=file]')
  Object.defineProperty(field, 'files', { configurable: true, value: names.map((name) => new File(['<rdf/>'], name)) })
  field.dispatchEvent(new Event('change', { bubbles: true }))
  flushSync()
}

beforeEach(() => { localStorage.clear(); access.setSession(session); imports.files = [] })
afterEach(() => { close(); vi.unstubAllGlobals(); access.setSession(null); imports.files = [] })

// [utest->dsn~master-data-later-file~3]
describe('a file for a later date', () => {
  const inDays = (days) => new Date(Date.now() + days * 86_400_000).toISOString()
  const rejectLate = (time) => (line) => parametersOf(line).has('later') ? json({ detail: 'too early', code: 'later_time', problems: [{ file: 'late.xml', message: 'too early', scenarioTime: time }], problemCount: 1 }, { status: 409 }) : json({ id: 'c1', message: 'done' }, { status: 201 })
  it('needs a decision of the user', async () => {
    const requests = service(rejectLate(inDays(2)))
    const page = show(Files, { search: '?view=files&at=branch%3Dmain', data })
    await choose('late.xml', 'next.xml')
    await vi.waitFor(() => expect(button('Import the files now')).toBeTruthy())
    expect(importsOf(requests)).toHaveLength(1)
    // One explanation is sufficient. Master data has no times, thus the project is the usual answer.
    expect(text()).toContain('Select below what to do.')
    expect(text()).not.toContain('Correct the problem')
    expect(document.querySelectorAll('.bx--inline-notification, [role=alert]')).toHaveLength(0)
    expect(button('Import the files into a project').dataset.kind).toBe('primary')
    expect(button('Import the files now').dataset.kind).toBe('tertiary')
    await press('Import the files into a project')
    expect(page.props.navigate).toHaveBeenCalledWith(expect.objectContaining({ view: 'projects', mode: 'new' }))
    // The page for the new project gets the files.
    expect(takeFiles(forNewProject('grid')).files.map(({ name }) => name)).toEqual(['late.xml', 'next.xml'])
    await press('Import the files now')
    await vi.waitFor(() => expect(importsOf(requests)).toHaveLength(3))
    expect(importsOf(requests).slice(1).every((line) => !parametersOf(line).has('later'))).toBe(true)
    await vi.waitFor(() => expect(button('Import the files now')).toBeUndefined())
  })
  it('goes to an open project, and this is the usual answer also for tomorrow', async () => {
    const requests = service(rejectLate(inDays(1)))
    const projects = [{ project: { id: 'p', title: 'Wind park', target: '2031-01-01', status: 'PLANNED', branch: 'wind' } }]
    const known = { ...data, projects, refs: [...data.refs, { type: 'branch', name: 'wind', loaded: true }] }
    const page = show(Files, { search: '?view=files&at=branch%3Dmain', data: known })
    await choose('late.xml')
    await vi.waitFor(() => expect(button('Import the file into a project')?.dataset.kind).toBe('primary'))
    expect(button('Import the file now').dataset.kind).toBe('tertiary')
    const list = [...document.querySelectorAll('.wrong select')].at(-1)
    list.value = 'wind'
    list.dispatchEvent(new Event('change', { bubbles: true }))
    await new Promise((next) => setTimeout(next))
    await press('Import the file into a project')
    expect(page.props.navigate).toHaveBeenCalledWith(expect.objectContaining({ view: 'files', at: 'branch=wind' }))
    show(Files, { search: '?view=files&at=branch%3Dwind', data: known })
    await vi.waitFor(() => expect(importsOf(requests)).toHaveLength(2))
    expect(parametersOf(importsOf(requests)[1]).get('branch')).toBe('wind')
  })
  it('is imported after the user made the new project', async () => {
    serve((line) => line === 'POST /grid/projects' ? json({ id: 'p', branch: 'wind' }, { status: 201 }) : undefined)
    handOver(forNewProject('grid'), [new File(['<rdf/>'], 'late.xml')], { kind: 'grid' })
    const page = show(Projects, { search: '?view=projects&mode=new', data })
    await vi.waitFor(() => expect(text()).toContain('The import of late.xml starts after you make the project.'))
    enter([...document.querySelectorAll('label')].find((item) => item.textContent.trim() === 'Title').querySelector('input'), 'Wind park')
    enter(document.querySelector('form input[type=date]'), '2031-01-01')
    document.querySelector('form.context').dispatchEvent(new Event('submit', { cancelable: true }))
    await vi.waitFor(() => expect(page.props.navigate).toHaveBeenCalledWith(expect.objectContaining({ view: 'files', at: 'branch=wind' })))
    expect(takeFiles(forBranch('grid', 'wind'))).toMatchObject({ kind: 'grid', files: [{ name: 'late.xml' }] })
  })
  it('gives no question in other datasets', async () => {
    const requests = service(() => json({ id: 'c1', message: 'done' }, { status: 201 }))
    show(Files, { search: '?view=files&at=branch%3Dmain', data: { ...data, session: { ...session, type: 'STUDY' } } })
    await choose('late.xml')
    await vi.waitFor(() => expect(importsOf(requests)).toHaveLength(1))
    expect(parametersOf(importsOf(requests)[0]).has('later')).toBe(false)
  })
})

// [utest->dsn~master-data-wrong-files~5]
describe('a file with operating data', () => {
  const profiles = [{ profile: 'EQ', type: 'structural', files: 1, firstTime: null, lastTime: null }, { profile: 'SSH', type: 'market-time-unit', files: 2, firstTime: '2026-03-01T10:30:00Z', lastTime: '2026-03-01T12:30:00Z' }]
  const refuse = (list) => json({ detail: 'wrong', code: 'wrong_type', problems: [{ file: 'ssh.xml', message: 'wrong' }], problemCount: 1, profiles: list }, { status: 400 })
  it('can stay out of the import', async () => {
    const requests = service((line) => !parametersOf(line).has('omit') ? refuse(profiles)
      : json({ id: 'c1', message: 'done', omitted: [{ file: 'ssh.xml', model: 'urn:uuid:2', profile: 'SSH', type: 'market-time-unit', scenarioTime: '2026-03-01T10:30:00Z' }] }, { status: 201 }))
    const page = show(Files, { search: '?view=files&at=branch%3Dmain', data })
    await choose('grid.zip')
    await vi.waitFor(() => expect(text()).toMatch(/Structural\s*EQ\s*Only for a study\s*SSH/))
    expect(text()).toContain('Nothing is imported.')
    // One explanation is sufficient.
    expect(document.querySelectorAll('.bx--inline-notification')).toHaveLength(0)
    await press('Import into a study')
    expect(page.props.navigate).toHaveBeenCalledWith(expect.objectContaining({ view: 'studies', mode: 'new' }))
    expect(takeFiles(forNewStudy('grid'))).toMatchObject({ kind: '', firstTime: '2026-03-01T10:30:00Z', lastTime: '2026-03-01T12:30:00Z', files: [{ name: 'grid.zip' }] })
    await press('Import only the structural part')
    await vi.waitFor(() => expect(text()).toContain('Not imported from grid.zip'))
    expect(parametersOf(importsOf(requests)[1]).get('omit')).toBe('operating')
    expect(parametersOf(importsOf(requests)[1]).get('later')).toBe('reject')
    expect(button('Import only the structural part')).toBeUndefined()
    // The file is still necessary, and the next step is a button.
    expect(text()).toContain('Keep grid.zip: 1 file is not imported.')
    expect(text()).not.toContain('market-time-unit')
    await press('Import this file into a study')
    expect(takeFiles(forNewStudy('grid'))).toMatchObject({ firstTime: '2026-03-01T10:30:00Z', files: [{ name: 'grid.zip' }] })
  })
  // The server examines some files at the same time. Thus the answer of the last file can come first.
  it('takes all selected files into the study, in each sequence of the answers', async () => {
    const own = (profile, type, time) => [{ profile, type, files: 1, firstTime: time, lastTime: time }]
    const answers = { 'eq.xml': () => json({ id: 'c1', message: 'done' }, { status: 201 }), 'ssh.xml': () => refuse(own('SSH', 'market-time-unit', '2026-03-01T10:30:00Z')), 'tp.xml': () => refuse(own('TP', 'market-time-unit', '2026-03-01T12:30:00Z')) }
    const waits = { 'ssh.xml': gate(), 'tp.xml': gate() }
    serve(async (line, body) => { if (/\/schemas/.test(line)) return json([{ name: 'EQ' }]); if (!line.startsWith('POST /grid/cimxml')) return undefined; await waits[body.name]?.wait; return answers[body.name]() })
    show(Files, { search: '?view=files&at=branch%3Dmain', data: { ...data, session: { ...session, parallelImports: 3 } } })
    await choose('eq.xml', 'ssh.xml', 'tp.xml')
    await vi.waitFor(() => expect(fetch.mock.calls.filter(([path]) => path.startsWith('/grid/cimxml?'))).toHaveLength(3))
    waits['tp.xml'].open()
    await new Promise((next) => setTimeout(next, 20))
    waits['ssh.xml'].open()
    await vi.waitFor(() => expect(text()).toContain('▲ Only eq.xml is imported.'))
    expect(text()).not.toContain('Nothing is imported.')
    expect(text()).toMatch(/Only for a study\s*SSH, TP/)
    await press('Import into a study')
    expect(takeFiles(forNewStudy('grid'))).toMatchObject({ firstTime: '2026-03-01T10:30:00Z', lastTime: '2026-03-01T12:30:00Z', files: [{ name: 'eq.xml' }, { name: 'ssh.xml' }, { name: 'tp.xml' }] })
  })
  it('keeps the way into the master data for a structural file that comes later', async () => {
    const soon = new Date(Date.now() + 86_400_000).toISOString()
    for (const [answer, name] of [[json({ detail: 'x', code: 'import_before' }, { status: 409 }), 'Import only the structural part'], [json({ detail: 'x', code: 'later_time', problems: [{ file: 'eq.xml', message: 'x', scenarioTime: soon }], problemCount: 1 }, { status: 409 }), 'Import the structural part now']]) {
      const sent = []
      serve((line, body) => { if (/\/schemas/.test(line)) return json([{ name: 'EQ' }]); if (!line.startsWith('POST /grid/cimxml?')) return undefined; sent.push([body.name, parametersOf(line).get('omit')]); return sent.length > 2 ? json({ id: 'c1', message: 'done' }, { status: 201 }) : body.name === 'eq.xml' ? answer : refuse([profiles[1]]) })
      show(Files, { search: '?view=files&at=branch%3Dmain', data: { ...data, session: { ...session, parallelImports: 3 } } })
      await choose('ssh.xml', 'eq.xml')
      await vi.waitFor(() => expect(button(name)).toBeTruthy())
      expect(text()).not.toMatch(/Structural\s*none/)
      expect(text()).not.toContain('Correct this problem first')
      await press(name)
      await vi.waitFor(() => expect(sent.slice(2)).toEqual([['ssh.xml', 'operating'], ['eq.xml', 'operating']]))
      close()
    }
  })
  it('asks one time about a structural part for a later date', async () => {
    const requests = service((line) => parametersOf(line).has('omit') ? json({ id: 'c1', message: 'done' }, { status: 201 }) : refuse([{ ...profiles[0], firstTime: '2090-01-01T00:00:00Z', lastTime: '2090-01-01T00:00:00Z' }, profiles[1]]))
    show(Files, { search: '?view=files&at=branch%3Dmain', data })
    await choose('grid.zip')
    await vi.waitFor(() => expect(text()).toContain('Master data applies immediately.'))
    expect(button('Import only the structural part')).toBeUndefined()
    await press('Import the structural part now')
    await vi.waitFor(() => expect(importsOf(requests)).toHaveLength(2))
    expect([parametersOf(importsOf(requests)[1]).get('omit'), parametersOf(importsOf(requests)[1]).has('later')]).toEqual(['operating', false])
  })
  // [utest->dsn~study-outside-files~1]
  it('tells the times outside of the period of a study', async () => {
    const outside = ['01', '01', '02'].map((hour) => ({ file: 'x.xml', model: 'urn:uuid:2', scenarioTime: `2026-05-01T${hour}:30:00Z` }))
    service(() => json({ id: 'c1', message: 'done', outside }, { status: 201 }))
    show(Files, { search: '?view=files&at=branch%3Dmain', data: { ...data, session: { ...session, type: 'STUDY' }, study: { start: '2026-03-01T00:00:00Z', end: '2026-03-02T00:00:00Z' } } })
    await choose('x.zip')
    await vi.waitFor(() => expect(text()).toContain('▲ 2 times are outside of the period of this study'))
    expect([...document.querySelectorAll('a')].find((item) => item.textContent === 'Show the models').getAttribute('href')).toContain('view=overview')
  })
  it('goes directly into a study of this master data', async () => {
    const study = (name, source, day) => json({ name, source, start: `2026-03-0${day}T00:00:00Z`, end: `2026-03-0${day + 1}T00:00:00Z` })
    const requests = serve((line) => line.startsWith('POST /grid/cimxml') ? refuse(profiles) : /\/schemas/.test(line) ? json([{ name: 'EQ' }]) : line === 'GET /good/study' ? study('good', 'grid', 1) : line === 'GET /late/study' ? study('late', 'grid', 2)
      : line === 'GET /far/study' ? study('far', 'other', 1) : line === 'GET /broken/study' ? json({ detail: 'x' }, { status: 404 }) : undefined)
    const page = show(Files, { search: '?view=files&at=branch%3Dmain', data: { ...data, datasets: ['grid', 'good', 'late', 'far', 'broken'] } })
    await choose('ssh.xml')
    const list = () => document.querySelector('.wrong select')
    await vi.waitFor(() => expect([...list().options].map((item) => item.value)).toEqual(['', 'late', 'good']))
    const select = (name) => { list().value = name; list().dispatchEvent(new Event('change', { bubbles: true })); flushSync() }
    select('late')
    await vi.waitFor(() => expect(text()).toContain('These files are outside of the period of late.'))
    select('good')
    await vi.waitFor(() => expect(text()).not.toContain('outside of the period'))
    await press('Import into a study')
    expect(page.props.navigate).toHaveBeenCalledWith(expect.objectContaining({ view: 'files', dataset: 'good', at: '' }))
    expect(importsOf(requests)).toHaveLength(1)
    expect(takeFiles('good').files.map(({ name }) => name)).toEqual(['ssh.xml'])
  })
  it('starts to import in the study without a second selection', async () => {
    const requests = service(() => json({ id: 'c1', message: 'done' }, { status: 201 }))
    handOver('grid', [new File(['<rdf/>'], 'common.xml')], { kind: 'common' })
    show(Files, { search: '?view=files&at=branch%3Dmain', data: { ...data, session: { ...session, type: 'STUDY' } } })
    await vi.waitFor(() => expect(importsOf(requests)).toHaveLength(1))
    expect(parametersOf(importsOf(requests)[0]).get('kind')).toBe('common')
    expect(text()).toContain('An import changes only this study, and not the master data.')
  })
  it('is an error without a structural file or without a schema', async () => {
    let list = profiles.slice(1)
    service(() => refuse(list))
    show(Files, { search: '?view=files&at=branch%3Dmain', data })
    await choose('ssh.xml')
    await vi.waitFor(() => expect(button('Import into a study')).toBeTruthy())
    expect(text()).toMatch(/Structural\s*none/)
    expect(button('Import only the structural part')).toBeUndefined()
    await press('Cancel')
    expect(button('Import into a study')).toBeUndefined()
    list = [profiles[0], { profile: 'XX', files: 1 }]
    await choose('ssh.xml')
    await vi.waitFor(() => expect(text()).toMatch(/Without a type\s*XX/))
    expect(text()).toContain('Add the schema')
    expect(button('Import only the structural part')).toBeUndefined()
  })
})

// [utest->dsn~master-data-sequence~3]
describe('a file that is not the newest version', () => {
  it('can become the newest one', async () => {
    const requests = service((line) => parametersOf(line).has('newest') ? json({ id: 'c1', message: 'done' }, { status: 201 }) : json({ notNewest: [old] }))
    show(Files, { search: '?view=files&at=branch%3Dmain', data })
    await choose('old.xml')
    await vi.waitFor(() => expect(text()).toContain('Not the newest version in old.xml'))
    await press('Use as the newest version: old.xml')
    await vi.waitFor(() => expect(importsOf(requests)).toHaveLength(2))
    expect(parametersOf(importsOf(requests)[1]).getAll('newest')).toEqual(['urn:uuid:1'])
    await vi.waitFor(() => expect(text()).not.toContain('Not the newest version'))
  })
  // [utest->dsn~ui-files~4]
  it('is in a short list, and a button shows all', async () => {
    service(() => json({ notNewest: Array.from({ length: 12 }, (_, i) => ({ ...old, file: `old-${i}.xml`, model: `urn:uuid:${i}` })) }))
    show(Files, { search: '?view=files&at=branch%3Dmain', data })
    await choose('old.zip')
    await vi.waitFor(() => expect(text()).toContain('12 files are only in the history.'))
    expect(text()).not.toContain('old-10.xml')
    await press('Show all 12')
    expect(text()).toContain('old-11.xml')
  })
})

// [utest->dsn~ui-export~7]
describe('the scenario time of an export', () => {
  it('goes to the server in UTC', async () => {
    const requests = service(() => undefined)
    show(Files, { search: '?view=files&at=branch%3Dmain', data: { ...data, entries: [{ kind: 'grid', data: { data: 'g', graph: 'g', profile: 'EQ', mas: 'http://north', uses: [] }, missing: [], notes: [], applies: {}, exchanged: [] }] } })
    const field = document.querySelector('#header-time')
    field.value = '2031-05-01T12:30'
    field.dispatchEvent(new Event('input', { bubbles: true }))
    await press('Export')
    await vi.waitFor(() => expect(requests.some(({ line }) => line.startsWith('GET /grid/cimxml?'))).toBe(true))
    expect(parametersOf(requests.find(({ line }) => line.startsWith('GET /grid/cimxml?')).line).get('scenarioTime')).toBe(toUtc('2031-05-01T12:30'))
  })
  it('is a closed choice in master data, and absent in a study', async () => {
    service(() => undefined)
    show(Files, { search: '?view=files&at=branch%3Dmain', data: { ...data, entries: [{ kind: 'grid', data: { data: 'g', graph: 'g', profile: 'EQ', mas: 'http://north', scenarioTime: null, uses: [] }, missing: [], exchanged: [], applies: {} }] } })
    await vi.waitFor(() => expect(text()).toContain('Scenario time in the files: automatic'))
    expect(document.querySelector('.header-time').open).toBe(false)
    enter(document.querySelector('#header-time'), '2026-03-01T10:30')
    expect(document.querySelector('.header-time summary').textContent).toContain('2026-03-01')
    show(Files, { search: '?view=files&at=branch%3Dmain', data: { ...data, session: { ...session, type: 'STUDY' } } })
    expect(document.querySelector('.header-time')).toBe(null)
  })
})

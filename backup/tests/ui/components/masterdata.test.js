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
const schemas = [{ name: 'EQ', versions: ['http://eq'] }]
const choices = { timeZone: 'UTC', profiles: { EQ: { title: 'Equipment', inMasterData: true, appliesTo: 'whole-study' }, SSH: { title: 'Hypothesis', inMasterData: false, appliesTo: 'exact' }, XX: { title: 'New', inMasterData: null, appliesTo: null } } }
const service = (answer) => serve((line) => line.startsWith('POST /grid/cimxml') ? answer(line) : /\/schemas/.test(line) ? json(schemas) : line.startsWith('GET /grid/profile-choices') ? json(choices) : undefined)
const importsOf = (requests) => requests.map(({ line }) => line).filter((line) => line.startsWith('POST /grid/cimxml'))
const parametersOf = (line) => new URLSearchParams(line.split('?')[1])
/** @param names the names of the files, or complete files */
async function choose(...names) {
  await vi.waitFor(() => expect(document.querySelector('input[type=file]').disabled).toBe(false))
  const field = document.querySelector('input[type=file]')
  Object.defineProperty(field, 'files', { configurable: true, value: names.map((name) => typeof name === 'string' ? new File(['<rdf/>'], name) : name) })
  field.dispatchEvent(new Event('change', { bubbles: true }))
  flushSync()
}

beforeEach(() => { localStorage.clear(); access.setSession(session); imports.files = [] })
afterEach(() => { close(); vi.unstubAllGlobals(); access.setSession(null); imports.files = [] })

// [utest->dsn~master-data-later-file~4]
describe('a file for a later date', () => {
  const inDays = (days) => new Date(Date.now() + days * 86_400_000).toISOString()
  const rejectLate = (time) => (line) => parametersOf(line).has('later') ? json({ detail: 'too early', code: 'later_time', problems: [{ file: 'late.xml', message: 'too early', scenarioTime: time }], problemCount: 1 }, { status: 409 }) : json({ id: 'c1', message: 'done' }, { status: 201 })
  it('needs a decision of the user', async () => {
    const requests = service(rejectLate(inDays(2)))
    const page = show(Files, { search: '?view=files&at=branch%3Dmain', data })
    await choose('late.xml', 'next.xml')
    await vi.waitFor(() => expect(button('No, this is already the grid of today')).toBeTruthy())
    expect(importsOf(requests)).toHaveLength(1)
    // One explanation is sufficient. Master data has no times, thus the project is the usual answer.
    expect(text()).toContain('Select below what to do.')
    expect(text()).not.toContain('Correct the problem')
    expect(document.querySelectorAll('.bx--inline-notification, [role=alert]')).toHaveLength(0)
    expect(button('Yes, import into a project').dataset.kind).toBe('primary')
    expect(button('No, this is already the grid of today').dataset.kind).toBe('tertiary')
    await press('Yes, import into a project')
    expect(page.props.navigate).toHaveBeenCalledWith(expect.objectContaining({ view: 'projects', mode: 'new' }))
    // The page for the new project gets the files.
    const given = takeFiles(forNewProject('grid'))
    expect(given.files.map(({ name }) => name)).toEqual(['late.xml', 'next.xml'])
    expect(given.target).toMatch(/^20\d\d-\d\d-\d\d$/)
    expect(text()).toContain('Do these files contain a planned change?')
    await press('No, this is already the grid of today')
    await vi.waitFor(() => expect(importsOf(requests)).toHaveLength(3))
    expect(importsOf(requests).slice(1).every((line) => !parametersOf(line).has('later'))).toBe(true)
    await vi.waitFor(() => expect(button('No, this is already the grid of today')).toBeUndefined())
  })
  it('goes to an open project, and this is the usual answer also for tomorrow', async () => {
    const requests = service(rejectLate(inDays(1)))
    const projects = [{ project: { id: 'p', title: 'Wind park', target: '2031-01-01', status: 'PLANNED', branch: 'wind' } }]
    const known = { ...data, projects, refs: [...data.refs, { type: 'branch', name: 'wind', loaded: true }] }
    const page = show(Files, { search: '?view=files&at=branch%3Dmain', data: known })
    await choose('late.xml')
    await vi.waitFor(() => expect(button('Yes, import into a project')?.dataset.kind).toBe('primary'))
    expect(button('No, this is already the grid of today').dataset.kind).toBe('tertiary')
    const list = [...document.querySelectorAll('.wrong select')].at(-1)
    list.value = 'wind'
    list.dispatchEvent(new Event('change', { bubbles: true }))
    await new Promise((next) => setTimeout(next))
    await press('Yes, import into a project')
    expect(page.props.navigate).toHaveBeenCalledWith(expect.objectContaining({ view: 'files', at: 'branch=wind' }))
    show(Files, { search: '?view=files&at=branch%3Dwind', data: known })
    await vi.waitFor(() => expect(importsOf(requests)).toHaveLength(2))
    expect(parametersOf(importsOf(requests)[1]).get('branch')).toBe('wind')
  })
  it('is imported after the user made the new project', async () => {
    serve((line) => line === 'POST /grid/projects' ? json({ id: 'p', branch: 'wind' }, { status: 201 }) : undefined)
    handOver(forNewProject('grid'), [new File(['<rdf/>'], 'late.xml')], { kind: 'grid', target: '2031-01-01' })
    const page = show(Projects, { search: '?view=projects&mode=new', data })
    await vi.waitFor(() => expect(text()).toContain('The import of late.xml starts after you make the project.'))
    enter([...document.querySelectorAll('label')].find((item) => item.textContent.trim() === 'Title').querySelector('input'), 'Wind park')
    expect(document.querySelector('form input[type=date]').value).toBe('2031-01-01')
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

// [utest->dsn~master-data-wrong-files~6]
describe('a file that is not for the master data', () => {
  const profiles = [{ profile: 'EQ', inMasterData: true, files: 1, firstTime: null, lastTime: null }, { profile: 'SSH', inMasterData: false, files: 2, firstTime: '2026-03-01T10:30:00Z', lastTime: '2026-03-01T12:30:00Z' }]
  const refuse = (list) => json({ detail: 'wrong', code: 'wrong_profile', problems: [{ file: 'ssh.xml', message: 'wrong' }], problemCount: 1, profiles: list }, { status: 400 })
  it('can stay out of the import', async () => {
    const requests = service((line) => !parametersOf(line).has('omit') ? refuse(profiles)
      : json({ id: 'c1', message: 'done', omitted: [{ file: 'ssh.xml', model: 'urn:uuid:2', profile: 'SSH', scenarioTime: '2026-03-01T10:30:00Z' }] }, { status: 201 }))
    const page = show(Files, { search: '?view=files&at=branch%3Dmain', data })
    await choose('grid.zip')
    await vi.waitFor(() => expect(text()).toContain('SSH is not in the master data of this dataset. Import it into a study, or permit it in the master data.'))
    expect(text()).toContain('Nothing is imported.')
    // One explanation is sufficient.
    expect(document.querySelectorAll('.bx--inline-notification')).toHaveLength(0)
    await press('Import into a study')
    expect(page.props.navigate).toHaveBeenCalledWith(expect.objectContaining({ view: 'studies', mode: 'new' }))
    expect(takeFiles(forNewStudy('grid'))).toMatchObject({ kind: '', firstTime: '2026-03-01T10:30:00Z', lastTime: '2026-03-01T12:30:00Z', files: [{ name: 'grid.zip' }] })
    await press('Import only the files for the master data (EQ)')
    await vi.waitFor(() => expect(text()).toContain('Not imported from grid.zip'))
    expect(parametersOf(importsOf(requests)[1]).get('omit')).toBe('only-in-studies')
    expect(parametersOf(importsOf(requests)[1]).get('later')).toBe('reject')
    expect(button('Import only the files for the master data (EQ)')).toBeUndefined()
    // The file is still necessary, and the next step is a button.
    expect(text()).toContain('Keep grid.zip: 1 file is not imported.')
    await press('Import this file into a study')
    expect(takeFiles(forNewStudy('grid'))).toMatchObject({ firstTime: '2026-03-01T10:30:00Z', files: [{ name: 'grid.zip' }] })
  })
  // The server examines some files at the same time. Thus the answer of the last file can come first.
  it('takes all selected files into the study, in each sequence of the answers', async () => {
    const own = (profile, time) => [{ profile, inMasterData: false, files: 1, firstTime: time, lastTime: time }]
    const answers = { 'eq.xml': () => json({ id: 'c1', message: 'done' }, { status: 201 }), 'ssh.xml': () => refuse(own('SSH', '2026-03-01T10:30:00Z')), 'tp.xml': () => refuse(own('TP', '2026-03-01T12:30:00Z')) }
    const waits = { 'ssh.xml': gate(), 'tp.xml': gate() }
    serve(async (line, body) => { if (/\/schemas/.test(line)) return json(schemas); if (!line.startsWith('POST /grid/cimxml')) return undefined; await waits[body.name]?.wait; return answers[body.name]() })
    show(Files, { search: '?view=files&at=branch%3Dmain', data: { ...data, session: { ...session, parallelImports: 3 } } })
    await choose('eq.xml', 'ssh.xml', 'tp.xml')
    await vi.waitFor(() => expect(fetch.mock.calls.filter(([path]) => path.startsWith('/grid/cimxml?'))).toHaveLength(3))
    waits['tp.xml'].open()
    await new Promise((next) => setTimeout(next, 20))
    waits['ssh.xml'].open()
    await vi.waitFor(() => expect(text()).toContain('▲ Only eq.xml is imported.'))
    expect(text()).not.toContain('Nothing is imported.')
    expect(text()).toContain('SSH, TP are not in the master data')
    await press('Import into a study')
    expect(takeFiles(forNewStudy('grid'))).toMatchObject({ firstTime: '2026-03-01T10:30:00Z', lastTime: '2026-03-01T12:30:00Z', files: [{ name: 'eq.xml' }, { name: 'ssh.xml' }, { name: 'tp.xml' }] })
  })
  it('keeps the way into the master data for a file that comes later', async () => {
    const soon = new Date(Date.now() + 86_400_000).toISOString()
    for (const [answer, name] of [[json({ detail: 'x', code: 'import_before' }, { status: 409 }), 'Import only the files for the master data'], [json({ detail: 'x', code: 'later_time', problems: [{ file: 'eq.xml', message: 'x', scenarioTime: soon }], problemCount: 1 }, { status: 409 }), 'No, this is already the grid of today']]) {
      const sent = []
      serve((line, body) => { if (/\/schemas/.test(line)) return json(schemas); if (!line.startsWith('POST /grid/cimxml?')) return undefined; sent.push([body.name, parametersOf(line).get('omit')]); return sent.length > 2 ? json({ id: 'c1', message: 'done' }, { status: 201 }) : body.name === 'eq.xml' ? answer : refuse([profiles[1]]) })
      show(Files, { search: '?view=files&at=branch%3Dmain', data: { ...data, session: { ...session, parallelImports: 3 } } })
      await choose('ssh.xml', 'eq.xml')
      await vi.waitFor(() => expect(button(name)).toBeTruthy())
      expect(text()).not.toContain('Correct this problem first')
      await press(name)
      await vi.waitFor(() => expect(sent.slice(2)).toEqual([['ssh.xml', 'only-in-studies'], ['eq.xml', 'only-in-studies']]))
      close()
    }
  })
  it('asks one time about the files of the master data for a later date', async () => {
    const requests = service((line) => parametersOf(line).has('omit') ? json({ id: 'c1', message: 'done' }, { status: 201 }) : refuse([{ ...profiles[0], firstTime: '2090-01-01T00:00:00Z', lastTime: '2090-01-01T00:00:00Z' }, profiles[1]]))
    show(Files, { search: '?view=files&at=branch%3Dmain', data })
    await choose('grid.zip')
    await vi.waitFor(() => expect(text()).toContain('Master data has no times, thus it applies immediately.'))
    expect(button('Import only the files for the master data (EQ)')).toBeUndefined()
    await press('No, this is already the grid of today')
    await vi.waitFor(() => expect(importsOf(requests)).toHaveLength(2))
    expect([parametersOf(importsOf(requests)[1]).get('omit'), parametersOf(importsOf(requests)[1]).has('later')]).toEqual(['only-in-studies', false])
  })
  // [utest->dsn~study-outside-files~2]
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
    const requests = serve((line) => line.startsWith('POST /grid/cimxml') ? refuse(profiles) : /\/schemas/.test(line) ? json(schemas) : line === 'GET /good/study' ? study('good', 'grid', 1) : line === 'GET /late/study' ? study('late', 'grid', 2)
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
  it('has no part for the master data without such a file', async () => {
    service(() => refuse(profiles.slice(1)))
    show(Files, { search: '?view=files&at=branch%3Dmain', data })
    await choose('ssh.xml')
    await vi.waitFor(() => expect(button('Import into a study')).toBeTruthy())
    expect(text()).not.toContain('Import only the files')
    await press('Cancel')
    expect(button('Import into a study')).toBeUndefined()
  })
  // [utest->dsn~profile-choices~1]
  it('waits for the decision of an administrator, and the import continues with the same file', async () => {
    let isDecided = false
    const requests = serve((line) => line.startsWith('POST /grid/cimxml') ? isDecided ? json({ id: 'c1', message: 'done' }, { status: 201 }) : refuse([profiles[0], { profile: 'XX', files: 1 }])
      : line.startsWith('PATCH /grid/profile-choices') ? (isDecided = true, json({ id: 'c0', message: 'x' }, { status: 201 })) : /\/schemas/.test(line) ? json(schemas) : line.startsWith('GET /grid/profile-choices') ? json(choices) : undefined)
    show(Files, { search: '?view=files&at=branch%3Dmain', data })
    await choose('new.zip')
    await vi.waitFor(() => expect(text()).toContain('Nobody decided if XX is in the master data. Decide it here, and the import continues.'))
    expect(text()).not.toContain('Import only the files')
    await vi.waitFor(() => expect(button('Save and import')?.disabled).toBe(true))
    expect([...document.querySelectorAll('.wrong tbody th')]).toHaveLength(1)
    const select = (label, value) => { const item = [...document.querySelectorAll('select')].find((one) => one.labels[0]?.textContent.trim().startsWith(label)); item.value = value; item.dispatchEvent(new Event('change', { bubbles: true })); flushSync() }
    select('XX in the master data', 'true')
    select('One file of XX applies to', 'daily')
    await vi.waitFor(() => expect(button('Save and import').disabled).toBe(false))
    await press('Save and import')
    await vi.waitFor(() => expect(importsOf(requests)).toHaveLength(2))
    expect(JSON.parse(requests.find(({ line }) => line.startsWith('PATCH')).body)).toEqual({ profiles: { XX: { inMasterData: true, appliesTo: 'daily' } } })
    await vi.waitFor(() => expect(text()).not.toContain('Nobody decided'))
  })
  it('tells a user without the right whom to ask', async () => {
    access.setSession({ ...session, rights: ['READ', 'EDIT'] })
    service(() => refuse([profiles[1], { profile: 'XX', files: 1 }]))
    show(Files, { search: '?view=files&at=branch%3Dmain', data })
    await choose('new.zip')
    await vi.waitFor(() => expect(text()).toContain('Nobody decided if XX is in the master data. Ask a model administrator.'))
    expect(text()).toContain('or ask a model administrator to permit it.')
    expect(button('Save and import')).toBeUndefined()
  })
  it('of a profile without a decision applies exactly to its time in a study', async () => {
    service(() => json({ id: 'c1', message: 'done', undecided: ['XX'] }, { status: 201 }))
    show(Files, { search: '?view=files&at=branch%3Dmain', data: { ...data, session: { ...session, type: 'STUDY' } } })
    await choose('new.xml')
    await vi.waitFor(() => expect(text()).toContain('▲ Nobody decided what one file of XX applies to. The data applies exactly to its time. Decide it'))
  })
})

// [utest->dsn~master-data-many-times~1]
describe('files for some times of one profile', () => {
  const file = (name, time, profile = 'http://eq') => new File([`<rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns:md="urn:md#"><md:FullModel rdf:about="urn:uuid:${name}"><md:Model.scenarioTime>${time}</md:Model.scenarioTime>`
    + `<md:Model.profile>${profile}</md:Model.profile><md:Model.modelingAuthoritySet>http://north</md:Model.modelingAuthoritySet></md:FullModel></rdf:RDF>`], `${name}.xml`)
  const times = ['2026-01-01T10:00:00Z', '2026-01-01T11:00:00Z']
  it('give one question before the import', async () => {
    const requests = service(() => json({ id: 'c1', message: 'done' }, { status: 201 }))
    show(Files, { search: '?view=files&at=branch%3Dmain', data })
    await choose(file('a', times[0]), file('b', times[1]))
    await vi.waitFor(() => expect(text()).toContain('▲ Only the newest version becomes valid.'))
    expect(text()).toContain('EQ of north: 2 times')
    expect(importsOf(requests)).toEqual([])
    await press('Import the files')
    await vi.waitFor(() => expect(importsOf(requests)).toHaveLength(2))
    expect(text()).not.toContain('Only the newest version')
  })
  it('give no question if the data has times, or if the user stops', async () => {
    const requests = service(() => json({ id: 'c1', message: 'done' }, { status: 201 }))
    show(Files, { search: '?view=files&at=branch%3Dmain', data })
    await choose(file('a', times[0]), file('b', times[1]))
    await vi.waitFor(() => expect(button('Import the files')).toBeTruthy())
    await press('Cancel')
    expect(importsOf(requests)).toEqual([])
    service(() => json({ id: 'c1', message: 'done' }, { status: 201 }))
    show(Files, { search: '?view=files&at=branch%3Dmain', data: { ...data, session: { ...session, type: 'STUDY' } } })
    schemas.push({ name: 'SSH', versions: ['http://ssh'] })
    await choose(file('a', times[0], 'http://ssh'), file('b', times[1], 'http://ssh'))
    await vi.waitFor(() => expect(text()).toContain('a.xml'))
    await vi.waitFor(() => expect(document.querySelectorAll('tbody th')).toHaveLength(2))
    expect(button('Import the files')).toBeUndefined()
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

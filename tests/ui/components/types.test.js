// @vitest-environment happy-dom
import { flushSync } from 'svelte'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as access from '../../../src/ui/lib/access.js'
import { incompleteRows, possibleFor, profileRows } from '../../../src/ui/lib/datasets.js'
import { otherText } from '../../../src/ui/lib/places.js'
import Datasets from '../../../src/ui/pages/Datasets.svelte'
import Projects from '../../../src/ui/pages/Projects.svelte'
import Studies from '../../../src/ui/pages/Studies.svelte'
import { button, close, json, press, serve, show } from './page.svelte.js'

const session = { login: false, user: null, rights: ['READ', 'EDIT', 'CONFIGURE'], roles: [], grants: [], protectedBranches: [], internalProfiles: [], content: 'TEST', type: 'MASTER_DATA' }
const data = { dataset: 'grid', datasets: ['grid'], base: '/grid', commit: 'c0', session, entries: [], refs: [{ type: 'branch', name: 'main', loaded: true }], schema: async () => new Map() }
const choice = (inMasterData, appliesTo, more) => ({ title: `Title of ${appliesTo}`, inMasterData, appliesTo, isIndependent: false, isOnlyForBoundaries: false, ...more })
const profiles = { EQ: choice(true, 'whole-study'), EQBD: choice(true, 'exact', { isOnlyForBoundaries: true }), SSH: choice(false, 'hourly'), TP: choice(null, null), TSM: choice(null, 'whole-study', { isIndependent: true }) }
const service = () => serve((line) => line.includes('/profile-choices') ? line.startsWith('PATCH') ? json({ id: 'commit-1', message: 'x' }) : json({ timeZone: 'UTC', profiles })
  : /\/schemas/.test(line) ? json(Object.keys(profiles).map((name) => ({ name, versions: [] }))) : undefined)
const text = () => document.body.textContent.replace(/\s+/g, ' ')

beforeEach(() => { localStorage.clear(); access.setSession(session) })
afterEach(() => { close(); vi.unstubAllGlobals(); access.setSession(null) })

// [utest->dsn~ui-dataset-types~2]
describe('the type of a dataset', () => {
  it('is a selection of the user, without a default', async () => {
    const requests = service()
    show(Datasets, { search: '?view=datasets', data: { ...data, dataset: '', refs: [], session: { ...session, content: null, type: null } } })
    const name = [...document.querySelectorAll('input')].find((input) => input.closest('form'))
    name.value = 'new'
    name.dispatchEvent(new Event('input', { bubbles: true }))
    flushSync()
    expect([...document.querySelectorAll('input[type=radio]')].map(({ value, checked }) => [value, checked])).toEqual([['MASTER_DATA', false], ['STUDY', false]])
    expect(text()).toContain('Select a type.')
    expect(button('New dataset').disabled).toBe(true)
    document.querySelector('input[type=radio][value=STUDY]').click()
    flushSync()
    expect(button('New dataset').disabled).toBe(false)
    expect(text()).toContain('To copy the data of a dataset for a period, use the page Studies.')
    name.form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await vi.waitFor(() => expect(requests.map(({ line }) => line)).toContain('PUT /datasets/new?type=STUDY'))
  })
  it('is visible on the page, and only master data can be official', () => {
    service()
    show(Datasets, { search: '?view=datasets&dataset=grid', data })
    expect(text()).toContain('Master data. The common data of all studies')
    expect(text()).toContain('Official data')
    show(Datasets, { search: '?view=datasets&dataset=grid', data: { ...data, session: { ...session, content: 'STUDY', type: 'STUDY' } } })
    expect(text()).toContain('Study. Data with times. It is never official. The type cannot change.')
    expect(text()).not.toContain('Mark as')
  })
  it('permits no projects in a study', async () => {
    serve(() => json([]))
    show(Projects, { search: '?view=projects&dataset=grid', data })
    await vi.waitFor(() => expect(button('New project')).toBeDefined())
    show(Projects, { search: '?view=projects&dataset=grid', data: { ...data, session: { ...session, content: 'STUDY', type: 'STUDY' } } })
    await vi.waitFor(() => expect(text()).toContain('A study has no projects.'))
    expect(button('New project')).toBeUndefined()
  })
  it('shows a study without a copy in the list', async () => {
    serve((line) => line.endsWith('/study') ? json({ code: 'not_found', detail: 'x' }, { status: 404 }) : line.includes('/session?dataset=') ? json({ ...session, type: line.includes('own') ? 'STUDY' : 'MASTER_DATA' }) : line.includes('/workflows') ? json({ workflows: [] }) : json([]))
    show(Studies, { search: '?view=studies&dataset=grid', data: { ...data, datasets: ['grid', 'own'] } })
    await vi.waitFor(() => expect(text()).toContain('no copy of master data'))
    expect([...document.querySelectorAll('tbody tr')].map((row) => row.cells[0].textContent)).toEqual(['own'])
    expect(text()).toContain('Master data (1)')
  })
  it('shows a failed copy, and a deletion only to a user who can do it', async () => {
    access.setSession({ ...session, rights: ['READ', 'EDIT'] })
    serve((line) => line.endsWith('/study') ? json({ code: 'not_found', detail: 'x' }, { status: 404 }) : line.includes('/session?dataset=') ? json({ ...session, type: 'STUDY', isCopy: !line.includes('empty'), isCreator: line.includes('mine') })
      : line.includes('/workflows') ? json({ workflows: [] }) : json([]))
    show(Studies, { search: '?view=studies&dataset=empty', data: { ...data, dataset: 'empty', datasets: ['empty', 'mine', 'other'] } })
    await vi.waitFor(() => expect(text()).toContain('copy not complete'))
    const rows = [...document.querySelectorAll('tbody tr')].map((row) => [row.cells[2].textContent.trim(), row.cells[4].textContent.includes('Delete')])
    expect(rows).toEqual([['no copy of master data', false], ['copy not complete', true], ['copy not complete', false]])
  })
})

// [utest->dsn~ui-profile-choices~1]
describe('the decisions about the profiles', () => {
  const field = (label) => document.querySelector(`select[aria-label="${label}"]`) ?? [...document.querySelectorAll('select')].find((item) => item.labels[0]?.textContent.trim().startsWith(label))
  const select = (label, value) => { const item = field(label); item.value = value; item.dispatchEvent(new Event('change', { bubbles: true })); flushSync() }
  const namesIn = () => [...document.querySelector('table[aria-label=Profiles], [aria-label=Profiles] table').querySelectorAll('tbody th')].map((cell) => cell.textContent.replace(/^▲Not decided: /, '').trim())
  it('show the open ones first, and save only the changed rows', async () => {
    const requests = service()
    show(Datasets, { search: '?view=datasets&dataset=grid', data })
    await vi.waitFor(() => expect(text()).toContain('▲ 2 profiles are not decided. The master data refuses their files.'))
    expect(namesIn()).toEqual(['TP', 'TSM', 'EQ', 'EQBD', 'SSH'])
    expect(text()).toContain('Title of hourly')
    expect(button('Save the profiles').disabled).toBe(true)
    select('TP in the master data', 'false')
    await vi.waitFor(() => expect(text()).toContain('Make both decisions for TP.'))
    expect(button('Save the profiles').disabled).toBe(true)
    select('One file of TP applies to', 'hourly')
    await vi.waitFor(() => expect(text()).not.toContain('Make both decisions'))
    select('SSH in the master data', 'true')
    // The row keeps its place while the user decides.
    expect(namesIn()[0]).toBe('TP')
    await vi.waitFor(() => { flushSync(); expect(button('Save the profiles').disabled).toBe(false) })
    await press('Save the profiles')
    await vi.waitFor(() => expect(JSON.parse(requests.find(({ line }) => line.startsWith('PATCH /grid/profile-choices')).body)).toEqual({ profiles: { TP: { inMasterData: false, appliesTo: 'hourly' }, SSH: { inMasterData: true } } }))
  })
  it('have only the second part in a study', async () => {
    service()
    show(Datasets, { search: '?view=datasets&dataset=grid', data: { ...data, session: { ...session, content: 'STUDY', type: 'STUDY' } } })
    await vi.waitFor(() => expect(text()).toContain('▲ 1 profile is not decided. Each of their files applies exactly to its time.'))
    expect(text()).not.toContain('In the master data')
    expect(field('One file of EQ applies to').value).toBe('whole-study')
  })
  it('are a text for a user without the right', async () => {
    access.setSession({ ...session, rights: ['READ', 'EDIT'] })
    service()
    show(Datasets, { search: '?view=datasets&dataset=grid', data })
    await vi.waitFor(() => expect(text()).toContain('no, only in studies'))
    expect(field('SSH in the master data')).toBeUndefined()
    expect(button('Save the profiles')).toBeUndefined()
  })
  it('have only the possible values', () => {
    expect(Object.keys(possibleFor(profiles.TSM))).toEqual(['whole-study'])
    expect(possibleFor(profiles.EQBD)).toEqual({ 'whole-study': 'the whole study', exact: 'its time and all later times' })
    const rows = profileRows({ profiles }, { TP: { appliesTo: 'daily' } }, false, ['TP', 'EQ'])
    expect(rows.map(({ name, isDecided, appliesTo }) => [name, isDecided, appliesTo])).toEqual([['TP', false, 'daily'], ['EQ', true, 'whole-study']])
    expect([incompleteRows(rows, false), incompleteRows(rows, true)]).toEqual([['TP'], []])
    expect(otherText('cgmes:profile-choices')).toBe('Profiles')
  })
})

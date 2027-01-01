// @vitest-environment happy-dom
import { flushSync } from 'svelte'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as access from '../../../src/ui/lib/access.js'
import { PROFILE_TYPES, typeRows } from '../../../src/ui/lib/datasets.js'
import { otherText } from '../../../src/ui/lib/places.js'
import Datasets from '../../../src/ui/pages/Datasets.svelte'
import Projects from '../../../src/ui/pages/Projects.svelte'
import Studies from '../../../src/ui/pages/Studies.svelte'
import { button, close, json, press, serve, show } from './page.svelte.js'

const session = { login: false, user: null, rights: ['READ', 'EDIT', 'CONFIGURE'], roles: [], grants: [], protectedBranches: [], internalProfiles: [], content: 'TEST', type: 'MASTER_DATA' }
const data = { dataset: 'grid', datasets: ['grid'], base: '/grid', commit: 'c0', session, entries: [], refs: [{ type: 'branch', name: 'main', loaded: true }], schema: async () => new Map() }
const profiles = { EQ: { type: 'structural', proposal: 'structural', reason: 'No sign.', isFixed: false }, EQBD: { type: 'structural', proposal: 'structural', reason: 'Boundaries.', isFixed: true },
  SSH: { type: 'market-time-unit', proposal: 'market-time-unit', reason: 'Most.', isFixed: false }, TP: { type: 'structural', proposal: 'market-time-unit', reason: 'Most.', isFixed: false } }
const service = () => serve((line) => line.includes('/profile-types') ? line.startsWith('PUT') ? json({ id: 'commit-1', message: 'x' }) : json({ profiles })
  : line.includes('/time-resolutions') ? json({ timeZone: 'UTC', profiles: {} }) : /\/schemas/.test(line) ? json(Object.keys(profiles).map((name) => ({ name }))) : undefined)
const text = () => document.body.textContent.replace(/\s+/g, ' ')

beforeEach(() => { localStorage.clear(); access.setSession(session) })
afterEach(() => { close(); vi.unstubAllGlobals(); access.setSession(null) })

// [utest->dsn~ui-dataset-types~1]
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
    expect(text()).toContain('Master data. The structure of the grid')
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

// [utest->dsn~ui-dataset-types~1]
describe('the types of the profiles', () => {
  it('apply without a confirmation, and an administrator can change them', async () => {
    const requests = service()
    show(Datasets, { search: '?view=datasets&dataset=grid', data })
    await vi.waitFor(() => expect(text()).toContain('Selected here. The proposal is: Market Time Unit. Most.'))
    expect(button('Save the types').disabled).toBe(true)
    const select = [...document.querySelectorAll('select')].find((item) => item.labels[0]?.textContent.includes('Type of SSH'))
    select.value = 'schedule'
    select.dispatchEvent(new Event('change', { bubbles: true }))
    await vi.waitFor(() => { flushSync(); expect(button('Save the types').disabled).toBe(false) })
    await press('Save the types')
    await vi.waitFor(() => expect(JSON.parse(requests.find(({ line }) => line.startsWith('PUT /grid/profile-types')).body)).toEqual({ profiles: { EQ: 'structural', EQBD: 'structural', SSH: 'schedule', TP: 'structural' } }))
  })
  it('keep the selection of the user', () => {
    expect(typeRows({ profiles }, { SSH: 'schedule' }).map(({ name, type }) => [name, type])).toEqual([['EQ', 'structural'], ['EQBD', 'structural'], ['SSH', 'schedule'], ['TP', 'structural']])
    // A graph that somebody damaged can have no type.
    expect(typeRows({ profiles: { EQ: { ...profiles.EQ, type: null } } })[0].type).toBe('structural')
    expect(Object.keys(PROFILE_TYPES)).toEqual(['structural', 'schedule', 'market-time-unit'])
    expect(otherText('cgmes:profile-types')).toBe('Types of the profiles')
  })
})

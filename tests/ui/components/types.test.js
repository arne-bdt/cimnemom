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

const session = { login: false, user: null, rights: ['READ', 'EDIT', 'CONFIGURE'], roles: [], grants: [], protectedBranches: [], internalProfiles: [], content: 'TEST', datasetTypes: ['STUDY'], type: null }
const data = { dataset: 'grid', datasets: ['grid'], base: '/grid', commit: 'c0', session, entries: [], refs: [{ type: 'branch', name: 'main', loaded: true }], schema: async () => new Map() }
const proposals = { EQ: { type: 'structural', reason: 'No sign.', isFixed: false }, EQBD: { type: 'structural', reason: 'Boundaries.', isFixed: true }, SSH: { type: 'market-time-unit', reason: 'Most.', isFixed: false } }
const service = (state) => serve((line) => line.includes('/datasets/grid/type') ? line.startsWith('PUT') ? new Response(null, { status: 204 }) : json(state)
  : line.includes('/profile-types') ? line.startsWith('PUT') ? json({ id: 'commit-1', message: 'x' }) : json({ profiles: { EQ: 'structural' }, proposals })
    : line.includes('/time-resolutions') ? json({ timeZone: 'UTC', profiles: {} }) : /\/schemas/.test(line) ? json(Object.keys(proposals).map((name) => ({ name }))) : undefined)
const text = () => document.body.textContent.replace(/\s+/g, ' ')

beforeEach(() => { localStorage.clear(); access.setSession(session) })
afterEach(() => { close(); vi.unstubAllGlobals(); access.setSession(null) })

// [utest->dsn~ui-types~2]
describe('the type of a dataset', () => {
  it('is only a study for a new dataset, until master data can have no times', async () => {
    const requests = service({ problems: {} })
    show(Datasets, { search: '?view=datasets', data: { ...data, dataset: '', refs: [] } })
    const make = async (value) => {
      const name = [...document.querySelectorAll('input')].find((input) => input.closest('form'))
      name.value = value
      name.dispatchEvent(new Event('input', { bubbles: true }))
      flushSync()
      name.form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
      await vi.waitFor(() => expect(requests.some(({ line }) => line.startsWith(`PUT /datasets/${value}`))).toBe(true))
    }
    expect([...document.querySelectorAll('input[type=radio]')].map(({ value, checked }) => [value, checked])).toEqual([['NONE', true], ['STUDY', false]])
    expect(text()).not.toContain('Master data')
    await make('old')
    expect(text()).not.toContain('To copy the data of a dataset')
    await vi.waitFor(() => { document.querySelector('input[type=radio][value=STUDY]').click(); flushSync(); expect(text()).toContain('To copy the data of a dataset for a period, use the page Studies.') })
    await make('week')
    expect(requests.map(({ line }) => line).filter((line) => line.startsWith('PUT'))).toEqual(['PUT /datasets/old', 'PUT /datasets/week?type=STUDY'])
  })
  it('is a selection of the user if the service gives all types', async () => {
    const requests = service({ problems: {} })
    show(Datasets, { search: '?view=datasets', data: { ...data, dataset: '', refs: [], session: { ...session, datasetTypes: ['MASTER_DATA', 'STUDY'] } } })
    const name = [...document.querySelectorAll('input')].find((input) => input.closest('form'))
    name.value = 'new'
    name.dispatchEvent(new Event('input', { bubbles: true }))
    flushSync()
    expect(text()).toContain('Select a type.')
    expect(button('Make a dataset').disabled).toBe(true)
    document.querySelector('input[type=radio][value=STUDY]').click()
    flushSync()
    expect(button('Make a dataset').disabled).toBe(false)
    name.form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await vi.waitFor(() => expect(requests.map(({ line }) => line)).toContain('PUT /datasets/new?type=STUDY'))
  })
  it('of an old dataset is a proposal until an administrator confirms it', async () => {
    const requests = service({ proposal: 'STUDY', reason: 'It has times.', problems: { MASTER_DATA: 'It has times.' } })
    const page = show(Datasets, { search: '?view=datasets&dataset=grid', data })
    await vi.waitFor(() => expect(text()).toContain('Proposal: study. It has times.'))
    expect(button('Confirm: master data …')).toBeUndefined()
    await press('Confirm: study …')
    expect(requests.some(({ line }) => line.startsWith('PUT'))).toBe(false)
    expect(text()).toContain('A study has no protected branches and no new projects.')
    await press('Confirm the type')
    await vi.waitFor(() => expect(requests.find(({ line }) => line === 'PUT /datasets/grid/type')?.body).toBe('"STUDY"'))
    await vi.waitFor(() => expect(page.props.reload).toHaveBeenCalled())
  })
  it('can change while the dataset is empty', async () => {
    const requests = service({ type: 'STUDY', problems: {} })
    show(Datasets, { search: '?view=datasets&dataset=grid', data: { ...data, session: { ...session, content: 'STUDY', type: 'STUDY' } } })
    await vi.waitFor(() => expect(button('Change to master data …')).toBeDefined())
    expect(button('Change to a study …')).toBeUndefined()
    await press('Change to master data …')
    await press('Change the type')
    await vi.waitFor(() => expect(requests.find(({ line }) => line === 'PUT /datasets/grid/type')?.body).toBe('"MASTER_DATA"'))
  })
  it('tells what to do if it cannot change', async () => {
    service({ type: 'STUDY', reason: 'Delete the dataset.', problems: { MASTER_DATA: 'Not yet.' } })
    show(Datasets, { search: '?view=datasets&dataset=grid', data: { ...data, session: { ...session, content: 'STUDY', type: 'STUDY' } } })
    await vi.waitFor(() => expect(text()).toContain('Study. Data with times. It is never official. Delete the dataset.'))
    expect(text()).not.toContain('No proposal')
    expect(button('Change to master data …')).toBeUndefined()
  })
  it('has no proposal if none fits', async () => {
    service({ reason: 'It has projects.', problems: { MASTER_DATA: 'x' } })
    show(Datasets, { search: '?view=datasets&dataset=grid', data })
    await vi.waitFor(() => expect(text()).toContain('No proposal. It has projects.'))
  })
  it('is visible for a user who cannot select it', () => {
    access.setSession({ ...session, rights: ['READ'] })
    const requests = service({})
    show(Datasets, { search: '?view=datasets&dataset=grid', data })
    expect(text()).toContain('This dataset has no type.')
    show(Datasets, { search: '?view=datasets&dataset=grid', data: { ...data, session: { ...session, type: 'MASTER_DATA' } } })
    expect(text()).toContain('Master data. The structure of the grid')
    expect(requests.some(({ line }) => line.includes('/type'))).toBe(false)
  })
  it('permits no new projects in a study', async () => {
    serve(() => json([]))
    show(Projects, { search: '?view=projects&dataset=grid', data })
    await vi.waitFor(() => expect(button('New project')).toBeDefined())
    show(Projects, { search: '?view=projects&dataset=grid', data: { ...data, session: { ...session, content: 'STUDY', type: 'STUDY' } } })
    await vi.waitFor(() => expect(text()).toContain('A study gets no new projects.'))
    expect(button('New project')).toBeUndefined()
  })
  it('shows a study without a copy in the list', async () => {
    serve((line) => line.endsWith('/study') ? json({ code: 'not_found', detail: 'x' }, { status: 404 }) : line.includes('/session?dataset=') ? json({ ...session, type: line.includes('own') ? 'STUDY' : null }) : line.includes('/workflows') ? json({ workflows: [] }) : json([]))
    show(Studies, { search: '?view=studies&dataset=grid', data: { ...data, datasets: ['grid', 'own'] } })
    await vi.waitFor(() => expect(text()).toContain('no copy of master data'))
    expect(text()).toContain('not a study')
  })
  it('shows a failed copy, and a deletion only to a user who can do it', async () => {
    access.setSession({ ...session, rights: ['READ', 'EDIT'] })
    serve((line) => line.endsWith('/study') ? json({ code: 'not_found', detail: 'x' }, { status: 404 }) : line.includes('/session?dataset=') ? json({ ...session, type: 'STUDY', isCopy: !line.includes('empty'), isCreator: line.includes('mine') })
      : line.includes('/workflows') ? json({ workflows: [] }) : json([]))
    show(Studies, { search: '?view=studies&dataset=empty', data: { ...data, dataset: 'empty', datasets: ['empty', 'mine', 'other'] } })
    await vi.waitFor(() => expect(text()).toContain('copy not complete'))
    const rows = [...document.querySelectorAll('tbody tr')].map((row) => [row.cells[1].textContent.trim(), row.cells[4].textContent.includes('Delete')])
    expect(rows).toEqual([['no copy of master data', false], ['copy not complete', true], ['copy not complete', false]])
  })
})

// [utest->dsn~ui-types~2]
describe('the types of the profiles', () => {
  it('are proposals until an administrator confirms them', async () => {
    const requests = service({ problems: {} })
    show(Datasets, { search: '?view=datasets&dataset=grid', data: { ...data, session: { ...session, type: 'MASTER_DATA' } } })
    await vi.waitFor(() => expect(text()).toContain('Proposal: Most.'))
    await press('Confirm the types')
    await vi.waitFor(() => expect(JSON.parse(requests.find(({ line }) => line.startsWith('PUT /grid/profile-types')).body)).toEqual({ profiles: { EQ: 'structural', EQBD: 'structural', SSH: 'market-time-unit' } }))
  })
  it('wait for the type of the dataset', async () => {
    service({ problems: {} })
    show(Datasets, { search: '?view=datasets&dataset=grid', data })
    await vi.waitFor(() => expect(text()).toContain('Select the type of the dataset first.'))
    // The selection is above this table.
    const headings = [...document.querySelectorAll('h2')].map((heading) => heading.textContent)
    expect(headings.indexOf('Type of the dataset')).toBeLessThan(headings.indexOf('Types of the profiles'))
    expect(document.getElementById(document.querySelector('.reason a').hash.slice(1)).textContent).toContain('Type of the dataset')
    expect(button('Confirm the types')).toBeUndefined()
  })
  it('keep the selection of the user', () => {
    const rows = typeRows({ profiles: { EQ: 'structural' }, proposals }, { SSH: 'schedule' })
    expect(rows.map(({ name, type, isConfirmed }) => [name, type, isConfirmed])).toEqual([['EQ', 'structural', true], ['EQBD', 'structural', false], ['SSH', 'schedule', false]])
    expect(Object.keys(PROFILE_TYPES)).toEqual(['structural', 'schedule', 'market-time-unit'])
    expect(otherText('cgmes:profile-types')).toBe('Types of the profiles')
  })
})

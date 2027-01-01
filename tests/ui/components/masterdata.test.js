// @vitest-environment happy-dom
import { flushSync } from 'svelte'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as access from '../../../src/ui/lib/access.js'
import { imports } from '../../../src/ui/lib/imports.svelte.js'
import Files from '../../../src/ui/pages/Files.svelte'
import { button, close, json, press, serve, show } from './page.svelte.js'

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

// [utest->dsn~master-data-later-file~1]
describe('a file for a later date', () => {
  const rejectLate = (line) => parametersOf(line).has('later') ? json({ detail: 'too early', code: 'later_time', problems: [{ file: 'late.xml', message: 'too early' }], problemCount: 1 }, { status: 409 }) : json({ id: 'c1', message: 'done' }, { status: 201 })
  it('needs a decision of the user', async () => {
    const requests = service(rejectLate)
    const page = show(Files, { search: '?view=files&at=branch%3Dmain', data })
    await choose('late.xml', 'next.xml')
    await vi.waitFor(() => expect(button('Import now')).toBeTruthy())
    expect(importsOf(requests)).toHaveLength(1)
    await press('Import into a project')
    expect(page.props.navigate).toHaveBeenCalledWith(expect.objectContaining({ view: 'projects' }))
    await press('Import now')
    await vi.waitFor(() => expect(importsOf(requests)).toHaveLength(3))
    expect(importsOf(requests).slice(1).every((line) => !parametersOf(line).has('later'))).toBe(true)
    await vi.waitFor(() => expect(button('Import now')).toBeUndefined())
  })
  it('gives no question in other datasets', async () => {
    const requests = service(() => json({ id: 'c1', message: 'done' }, { status: 201 }))
    show(Files, { search: '?view=files&at=branch%3Dmain', data: { ...data, session: { ...session, type: 'STUDY' } } })
    await choose('late.xml')
    await vi.waitFor(() => expect(importsOf(requests)).toHaveLength(1))
    expect(parametersOf(importsOf(requests)[0]).has('later')).toBe(false)
  })
})

// [utest->dsn~master-data-wrong-files~2]
describe('a file with operating data', () => {
  const profiles = [{ profile: 'EQ', type: 'structural', files: 1 }, { profile: 'SSH', type: 'market-time-unit', files: 2 }]
  const refuse = (list) => json({ detail: 'wrong', code: 'wrong_type', problems: [{ file: 'ssh.xml', message: 'wrong' }], problemCount: 1, profiles: list }, { status: 400 })
  it('can stay out of the import', async () => {
    const requests = service((line) => !parametersOf(line).has('omit') ? refuse(profiles)
      : json({ id: 'c1', message: 'done', omitted: [{ file: 'ssh.xml', model: 'urn:uuid:2', profile: 'SSH', type: 'market-time-unit' }] }, { status: 201 }))
    const page = show(Files, { search: '?view=files&at=branch%3Dmain', data })
    await choose('grid.zip')
    await vi.waitFor(() => expect(text()).toContain('Not structural: SSH (market-time-unit)'))
    expect(text()).toContain('Structural: EQ')
    await press('Import into a study')
    expect(page.props.navigate).toHaveBeenCalledWith(expect.objectContaining({ view: 'studies' }))
    await press('Import only the structural part')
    await vi.waitFor(() => expect(text()).toContain('Not imported from grid.zip'))
    expect(parametersOf(importsOf(requests)[1]).get('omit')).toBe('operating')
    expect(parametersOf(importsOf(requests)[1]).get('later')).toBe('reject')
    expect(button('Import only the structural part')).toBeUndefined()
  })
  it('is an error without a structural file or without a schema', async () => {
    let list = profiles.slice(1)
    service(() => refuse(list))
    show(Files, { search: '?view=files&at=branch%3Dmain', data })
    await choose('ssh.xml')
    await vi.waitFor(() => expect(button('Import into a study')).toBeTruthy())
    expect(text()).toContain('Structural: none')
    expect(button('Import only the structural part')).toBeUndefined()
    await press('Cancel')
    expect(button('Import into a study')).toBeUndefined()
    list = [profiles[0], { profile: 'XX', files: 1 }]
    await choose('ssh.xml')
    await vi.waitFor(() => expect(text()).toContain('XX (no type)'))
    expect(text()).toContain('Add the schema')
    expect(button('Import only the structural part')).toBeUndefined()
  })
})

// [utest->dsn~master-data-sequence~2]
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
})

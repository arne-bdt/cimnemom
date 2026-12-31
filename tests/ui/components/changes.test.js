// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as access from '../../../src/ui/lib/access.js'
import { readEdits, rememberEdit } from '../../../src/ui/lib/session.js'
import Changes from '../../../src/ui/pages/Changes.svelte'
import { close, gate, json, press, serve, show } from './page.svelte.js'

const session = { login: false, user: null, rights: ['READ', 'EDIT', 'APPROVE'], roles: [], grants: [], protectedBranches: [], internalProfiles: [], content: null }
const data = { dataset: 'grid', base: '/grid', commit: 'c0', session, entries: [], refs: [{ type: 'branch', name: 'main' }, { type: 'branch', name: 'plan' }], schema: async () => new Map() }
const [A, B] = ['temporary-a', 'temporary-b']
const searchOf = (branch, into) => `?dataset=grid&view=changes&at=branch%3D${branch}&into=${into}`
const patch = 'A <urn:uuid:1> <http://iec.ch/TC57/CIM100#IdentifiedObject.name> "new" <cgmes:model:EQ:a:1> .\n'
const patchOf = (text) => new Response(text, { headers: { ETag: '"mine"', 'SPARQL-VC-Bases': 'base' } })

/** The answers of a service with one changed object in each edit */
const usual = (line) => /\/version\/changes/.test(line) ? patchOf(patch)
  : /\/context\?/.test(line) ? json({ commit: 'mine', models: [], leftOut: [], missing: [] })
    : /\/gates/.test(line) ? json({ gates: [], isLimited: false }) : /\/sparql/.test(line) ? json({ results: { bindings: [] } }) : undefined

beforeEach(() => {
  localStorage.clear()
  access.setSession(session)
  rememberEdit({ dataset: 'grid', branch: A, into: 'main' })
  rememberEdit({ dataset: 'grid', branch: B, into: 'plan' })
})
afterEach(() => { close(); vi.unstubAllGlobals(); access.setSession(null) })
const deletions = (requests) => requests.filter(({ line }) => line.startsWith('DELETE')).map(({ line }) => line)

// [utest->dsn~ui-changes~4]
describe('an edit that the user saves', () => {
  it('is the only one that disappears, also if the user opens a different edit at the same time', async () => {
    const merge = gate()
    const requests = serve(async (line, body) => {
      if (!line.startsWith('POST /grid/version/merge')) return line.startsWith('DELETE') ? new Response(null, { status: 204 }) : usual(line)
      await merge.wait
      return json({ commit: { id: `saved ${JSON.parse(body).from}` } })
    })
    const page = show(Changes, { search: searchOf(A, 'main'), data })
    await press('Save into main')
    await vi.waitFor(() => expect(requests.some(({ line }) => line.includes('/version/merge'))).toBe(true))
    page.change({ search: searchOf(B, 'plan') })
    merge.open()
    await vi.waitFor(() => expect(deletions(requests)).toHaveLength(1))
    expect(deletions(requests)).toEqual([`DELETE /grid/version/branches/${A}`])
    await vi.waitFor(() => expect(readEdits().map(({ branch }) => branch)).toEqual([B]))
    // The user already does something else.
    expect(page.props.navigate).not.toHaveBeenCalled()
    await vi.waitFor(() => expect(page.props.reload).toHaveBeenCalled())
  })
  it('is also the one that the page saves, if the user opens a different edit during the search for remaining values', async () => {
    const search = gate()
    const requests = serve(async (line) => {
      if (/GET \/grid\/version\/branches\//.test(line)) await search.wait
      return /GET \/grid\/version\/branches\//.test(line) ? json({ commit: 'base' }) : line.includes('/merge') ? json({ commit: { id: 'saved' } }) : line.startsWith('DELETE') ? new Response(null, { status: 204 }) : usual(line)
    })
    // Only a study has such values.
    const page = show(Changes, { search: searchOf(A, 'main'), data: { ...data, session: { ...session, content: 'STUDY' } } })
    await press('Save into main')
    page.change({ search: searchOf(B, 'plan') })
    search.open()
    await vi.waitFor(() => expect(requests.some(({ line }) => line.includes('/merge'))).toBe(true))
    expect(JSON.parse(requests.find(({ line }) => line.includes('/merge')).body)).toEqual({ into: 'main', from: A })
  })
  it('opens the new commit if the user stays on the page', async () => {
    serve(async (line) => line.includes('/merge') ? json({ commit: { id: 'saved' } }) : line.startsWith('DELETE') ? new Response(null, { status: 204 }) : usual(line))
    const page = show(Changes, { search: searchOf(A, 'main'), data })
    await press('Save into main')
    await vi.waitFor(() => expect(page.props.navigate).toHaveBeenCalledWith(expect.objectContaining({ view: 'commit', commit: 'saved', at: 'branch=main', into: '' })))
  })
})

// [utest->dsn~ui-result-first~1]
describe('the sequence of the page', () => {
  it('shows the changed objects before the buttons, and a conflict before both with the focus', async () => {
    serve(async (line) => line.includes('/merge') ? json({ code: 'merge_conflict', detail: 'conflict', conflicts: [{ graph: 'cgmes:model:EQ:a:1', subject: 'urn:uuid:1', predicate: 'http://iec.ch/TC57/CIM100#IdentifiedObject.name' }] }, { status: 409 }) : usual(line))
    show(Changes, { search: searchOf(A, 'main'), data })
    const button = (text) => [...document.querySelectorAll('button')].find((item) => item.textContent.trim() === text)
    const isBefore = (first, second) => Boolean(first.compareDocumentPosition(second) & Node.DOCUMENT_POSITION_FOLLOWING)
    await vi.waitFor(() => expect(button('Save into main')).toBeTruthy())
    await vi.waitFor(() => expect(document.querySelector('table')).not.toBeNull())
    expect(isBefore(document.querySelector('table'), button('Save into main'))).toBe(true)
    expect(isBefore(button('Save into main'), button('Discard …'))).toBe(true)
    await press('Save into main')
    const heading = () => [...document.querySelectorAll('h2, h3')].find((item) => item.textContent.includes('Conflicts'))
    await vi.waitFor(() => expect(heading()).toBeTruthy())
    expect(isBefore(heading(), document.querySelector('.save-changes'))).toBe(true)
    await vi.waitFor(() => expect(document.activeElement.contains(heading())).toBe(true))
    expect(document.activeElement).not.toBe(document.body)
  })
})

// [utest->dsn~ui-conflicts~3]
describe('the solution of a conflict', () => {
  const NAME = '<urn:uuid:1> <http://iec.ch/TC57/CIM100#IdentifiedObject.name>'
  const changeTo = (value) => patchOf(`D ${NAME} "old" <cgmes:model:EQ:a:1> .\nA ${NAME} "${value}" <cgmes:model:EQ:a:1> .\n`)
  /** A service with one value. Each branch has the last value that a request gave it. */
  function service(failAt) {
    const values = { main: 'theirs', [A]: 'mine' }
    const isMerged = new Set()
    let [writes, isDown] = [0, false]
    const requests = serve(async (line, body) => {
      if (/^(POST|DELETE)/.test(line) && !/sparql|\/moves/.test(line)) {
        // The first request is the save that finds the conflict.
        if (writes++ === failAt) isDown = true
        if (isDown) return new TypeError('no network')
      }
      if (line.startsWith('POST /grid/version/branches')) {
        values['temporary-copy'] = values[A]
        return json({ name: 'temporary-copy' })
      }
      if (line.startsWith('DELETE')) return new Response(null, { status: 204 })
      if (line.startsWith('POST /grid/update')) {
        const branch = /branch=([\w-]+)/.exec(line)[1]
        values[branch] = /INSERT DATA.*?"(\w+)"/s.exec(body)[1]
        return json({ id: 'next' })
      }
      if (line.startsWith('POST /grid/version/merge')) {
        const { into, from } = JSON.parse(body)
        if (from === 'temporary-copy') values[into] = values[from]
        else if (into === 'main') return json({ code: 'merge_conflict', detail: 'conflict', conflicts: [{ graph: 'cgmes:model:EQ:a:1', subject: 'urn:uuid:1', predicate: 'http://iec.ch/TC57/CIM100#IdentifiedObject.name' }] }, { status: 409 })
        else isMerged.add(into)
        return json({ commit: { id: 'merged' } })
      }
      if (/\/version\/changes\?branch=main/.test(line)) return changeTo('theirs')
      if (/\/version\/changes/.test(line)) return changeTo('mine')
      return usual(line)
    })
    return { requests, values, up: () => { isDown = false } }
  }
  async function answerConflict() {
    await press('Save into main')
    await vi.waitFor(() => expect(document.querySelector('input[value=mine]')).not.toBeNull())
    document.querySelector('input[value=mine]').click()
    await press('Use the selected values')
  }

  it('gives the edit the selected values', async () => {
    const { values } = service(-1)
    const page = show(Changes, { search: searchOf(A, 'main'), data })
    await answerConflict()
    await vi.waitFor(() => expect(page.props.reload).toHaveBeenCalled())
    expect(values[A]).toBe('mine')
    expect(document.body.textContent).not.toContain('Conflicts')
  })
  it.each([1, 2, 3, 4, 5])('never changes the values of the user if request %i fails', async (failAt) => {
    const { values, up } = service(failAt)
    const page = show(Changes, { search: searchOf(A, 'main'), data })
    await answerConflict()
    await vi.waitFor(() => expect(document.body.textContent).toContain('Not successful'))
    expect(values[A]).toBe('mine')
    // The answers are still there, thus a second try is sufficient.
    up()
    await press('Use the selected values')
    await vi.waitFor(() => expect(page.props.reload).toHaveBeenCalled())
    expect(values[A]).toBe('mine')
  })
})

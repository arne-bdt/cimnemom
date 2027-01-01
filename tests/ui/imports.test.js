import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

// Here, a rune is a usual value. The file states.test.js tells why.
vi.stubGlobal('$state', Object.assign((value) => value, { raw: (value) => value }))
const { Imports } = await import('../../src/ui/lib/imports.svelte.js')
const { change, importFile, ServiceError } = await import('../../src/ui/lib/api.js')
const { importPath, inSequence } = await import('../../src/ui/lib/files.js')
const saving = await import('../../src/ui/lib/saving.js')

/** Each request for a state waits until the test answers it. */
let requests
const answerJson = (body, status = 200) => new Response(JSON.stringify(body), { status })
beforeEach(() => {
  requests = []
  vi.stubGlobal('fetch', vi.fn((path) => new Promise((resolve, reject) => { requests.push({ path, answer: (body, status) => resolve(answerJson(body, status)), fail: () => reject(new TypeError('no network')) }) })))
})
afterEach(() => { vi.useRealTimers(); vi.unstubAllGlobals(); vi.stubGlobal('$state', Object.assign((value) => value, { raw: (value) => value })) })
const settle = () => new Promise((resolve) => setTimeout(resolve, 0))
const readable = (id) => async () => ({ commit: { id, message: id }, isSaved: false })
const statesOf = (imports) => imports.files.map(({ name, state }) => `${name} ${state}`)

// [utest->dsn~ui-import-saving~3]
describe('the answer to an import', () => {
  it('tells if the data is saved, or only readable', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValueOnce(answerJson({ id: 'c1' }, 202)).mockResolvedValueOnce(answerJson({ id: 'c2' }, 201)).mockResolvedValueOnce(new Response(null, { status: 204 })).mockResolvedValueOnce(answerJson({ id: 'c3' }, 201)))
    const path = importPath('/g', 'main', 'grid', true)
    expect(path).toBe('/g/cimxml?branch=main&kind=grid&save=background')
    expect([await importFile(path, {}), await importFile(path, {}), await importFile(path, {})]).toEqual([
      { commit: { id: 'c1' }, isSaved: false }, { commit: { id: 'c2' }, isSaved: true }, { commit: null, isSaved: true }])
    expect(await change('/g')).toEqual({ id: 'c3' })
  })
  // [utest->dsn~master-data-sequence~3]
  // [utest->dsn~master-data-later-file~4]
  it('tells which files of master data are not the newest version', async () => {
    const notNewest = [{ file: 'a.xml', model: 'urn:uuid:1', scenarioTime: '2026-01-01T00:00:00Z' }]
    vi.stubGlobal('fetch', vi.fn().mockResolvedValueOnce(answerJson({ notNewest })).mockResolvedValueOnce(answerJson({ id: 'c1', notNewest }, 201)))
    expect(await importFile('/g')).toEqual({ commit: null, isSaved: true, notNewest })
    expect(await importFile('/g')).toMatchObject({ commit: { id: 'c1' }, notNewest })
    expect(importPath('/g', 'main', '', false, { newest: ['urn:uuid:1', 'urn:uuid:2'] })).toBe('/g/cimxml?branch=main&newest=urn%3Auuid%3A1&newest=urn%3Auuid%3A2')
    expect(importPath('/g', 'main', '', true, { rejectsLater: true })).toBe('/g/cimxml?branch=main&save=background&later=reject')
    const imports = new Imports()
    await imports.run('/g', 'main', [['a', async () => ({ commit: null, isSaved: true, notNewest }), 'the file']])
    expect(imports.files[0]).toMatchObject({ state: 'UNCHANGED', notNewest, source: 'the file' })
  })
  it('names the incorrect files', async () => {
    const problems = [{ file: 'a.xml', message: 'wrong' }]
    vi.stubGlobal('fetch', vi.fn().mockResolvedValueOnce(answerJson({ detail: 'no', problems, problemCount: 200 }, 400)).mockResolvedValueOnce(answerJson({ detail: 'no' }, 400)))
    await expect(importFile('/g')).rejects.toMatchObject({ problems, problemCount: 200 })
    await expect(importFile('/g')).rejects.toMatchObject({ problems: [], problemCount: 0 })
  })
})

// [utest->dsn~ui-import-saving~3]
describe('the files of an import', () => {
  it('go one after the other, and the next one does not wait for the save', async () => {
    const imports = new Imports()
    let end
    const run = imports.run('/g', 'main', [['a', () => new Promise((resolve) => { end = resolve })], ['b', readable('c2')], ['c', async () => ({ commit: null, isSaved: true })], ['d', async () => ({ commit: { id: 'c4' }, isSaved: true })]])
    expect(statesOf(imports)).toEqual(['a READING', 'b WAITING', 'c WAITING', 'd WAITING'])
    expect(imports.isSending).toBe(true)
    end({ commit: { id: 'c1' }, isSaved: false })
    await run
    expect(statesOf(imports)).toEqual(['a READABLE', 'b READABLE', 'c UNCHANGED', 'd SAVED'])
    expect([imports.isSending, imports.count]).toEqual([false, 1])
    // One request at a time, with the oldest commit first.
    expect(requests.map(({ path }) => path)).toEqual(['/g/version/commits/c1/saving?wait=10'])
    requests[0].answer({ state: 'SAVING', problem: 'The database is away.' })
    await settle()
    expect(imports.files[0]).toMatchObject({ state: 'READABLE', problem: 'The database is away.' })
    requests[1].answer({ state: 'SAVED' })
    await settle()
    expect(statesOf(imports).slice(0, 2)).toEqual(['a SAVED', 'b READABLE'])
    expect(imports.files[0].problem).toBeUndefined()
    requests[2].answer({ state: 'SAVED' })
    await settle()
    expect(imports.files[1].state).toBe('SAVED')
    expect([imports.count, imports.lost, requests.length]).toEqual([2, 0, 3])
  })
  // [utest->dsn~ui-parallel-imports~1]
  it('can go at the same time, and each one names the file before it', async () => {
    const imports = new Imports()
    const sent = []
    const file = (name) => [name, (position) => new Promise((resolve, reject) => { sent.push({ name, position, resolve, reject }) })]
    const run = imports.run('/g', 'main', ['a', 'b', 'c', 'd'].map(file), 3)
    expect(statesOf(imports)).toEqual(['a READING', 'b READING', 'c READING', 'd WAITING'])
    expect(sent[0].position.after).toBeUndefined()
    expect(sent[0].position.request).toMatch(/^[\da-f]{8}-[\da-f]{4}-4[\da-f]{3}-[89ab][\da-f]{3}-[\da-f]{12}$/)
    expect(sent[1].position.after).toBe(sent[0].position.request)
    expect(inSequence('/g/cimxml?branch=main', sent[0].position)).toBe(`/g/cimxml?branch=main&request=${sent[0].position.request}`)
    expect(inSequence('/g/cimxml?branch=main', { request: '1', after: '2' })).toBe('/g/cimxml?branch=main&request=1&after=2')
    // The answers can arrive in a different sequence.
    sent[1].resolve({ commit: { id: 'c2' }, isSaved: true })
    await settle()
    expect(statesOf(imports)).toEqual(['a READING', 'b SAVED', 'c READING', 'd READING'])
    expect(sent[3].position.after).toBe(sent[2].position.request)
    for (const { resolve } of sent) resolve({ commit: null, isSaved: true })
    await run
    expect(statesOf(imports)).toEqual(['a UNCHANGED', 'b SAVED', 'c UNCHANGED', 'd UNCHANGED'])
    expect(new Set(sent.map(({ position }) => position.request)).size).toBe(4)
  })
  // [utest->dsn~ui-parallel-imports~1]
  it('show only the first problem, also if the server rejects the files after it', async () => {
    const imports = new Imports()
    const sent = {}
    const file = (name) => [name, () => new Promise((resolve, reject) => { sent[name] = { resolve, reject } })]
    const run = imports.run('/g', 'main', ['a', 'b', 'c', 'd', 'e'].map(file), 4)
    sent.d.reject(new ServiceError('The import before this one failed.', 'import_before'))
    // The connection of a large file can break before its answer.
    sent.c.reject(new ServiceError('The service does not answer.', 'no_answer'))
    sent.a.resolve({ commit: null, isSaved: true })
    await settle()
    expect(statesOf(imports)).toEqual(['a UNCHANGED', 'b READING', 'c READING', 'd SKIPPED', 'e READING'])
    sent.b.reject(new ServiceError('wrong', 'invalid'))
    sent.e.reject(new ServiceError('The import before this one failed.', 'import_before'))
    await run
    expect(statesOf(imports)).toEqual(['a UNCHANGED', 'b ERROR', 'c SKIPPED', 'd SKIPPED', 'e SKIPPED'])
  })
  it('show why the server rejects a file if the file before it had no problem, for example after a restart', async () => {
    const imports = new Imports()
    const last = vi.fn()
    const unknown = async () => { throw new ServiceError('The server does not know the import before this one.', 'import_before') }
    await imports.run('/g', 'main', [['a', async () => ({ commit: null, isSaved: true })], ['b', unknown], ['c', unknown], ['d', last]], 2)
    expect(statesOf(imports)).toEqual(['a UNCHANGED', 'b ERROR', 'c SKIPPED', 'd SKIPPED'])
    expect(imports.files[1].error.message).toContain('does not know')
    expect(last).not.toHaveBeenCalled()
  })
  it('stop after an error', async () => {
    const imports = new Imports()
    const last = vi.fn()
    await imports.run('/g', 'main', [['a', async () => { throw new ServiceError('wrong', 'invalid', [], [], null, 400) }], ['b', last]])
    expect(statesOf(imports)).toEqual(['a ERROR', 'b SKIPPED'])
    expect(imports.files[0].error.message).toBe('wrong')
    expect(last).not.toHaveBeenCalled()
    // The next import replaces them.
    await imports.run('/g', 'main', [['b', async () => ({ commit: null, isSaved: true })]])
    expect(statesOf(imports)).toEqual(['b UNCHANGED'])
  })
  it('stop if the server loses an earlier one, and the lost file stays visible until the user sends it again', async () => {
    const imports = new Imports()
    let end
    const last = vi.fn()
    const run = imports.run('/g', 'main', [['a', readable('c1')], ['b', () => new Promise((resolve) => { end = resolve })], ['c', last]])
    await settle()
    requests[0].answer({ state: 'FAILED', problem: 'The import is lost.' })
    await settle()
    expect([imports.files[0].problem, imports.lost]).toEqual(['The import is lost.', 1])
    end({ commit: { id: 'c2' }, isSaved: false })
    await run
    expect(statesOf(imports)).toEqual(['a FAILED', 'b READABLE', 'c SKIPPED'])
    expect(last).not.toHaveBeenCalled()
    await settle()
    requests[1].answer({ state: 'FAILED' })
    await settle()
    await imports.run('/g', 'main', [['a', readable('c3')]])
    expect(statesOf(imports)).toEqual(['b FAILED', 'a READABLE'])
    // The same name in a different branch is a different file.
    await imports.run('/g', 'other', [['b', async () => ({ commit: null, isSaved: true })]])
    expect(statesOf(imports)).toEqual(['b FAILED', 'a READABLE', 'b UNCHANGED'])
    expect(imports.of('/g', 'other').map(({ name }) => name)).toEqual(['b'])
  })
  it('keep their state while the server does not answer', async () => {
    vi.useFakeTimers()
    const imports = new Imports()
    await imports.run('/g', 'main', [['a', readable('c1')]])
    requests[0].fail()
    await vi.advanceTimersByTimeAsync(0)
    expect(imports.files[0]).toMatchObject({ state: 'READABLE', problem: expect.stringContaining('does not answer') })
    expect(requests).toHaveLength(1)
    await vi.advanceTimersByTimeAsync(5000)
    requests[1].answer({ detail: 'There is no commit.' }, 404)
    await vi.advanceTimersByTimeAsync(0)
    expect(imports.files[0]).toMatchObject({ state: 'UNKNOWN', error: { message: 'There is no commit.' } })
    expect(requests).toHaveLength(2)
  })
})

// [utest->dsn~ui-import-saving~3]
describe('the text for the user', () => {
  const text = (...states) => saving.sentenceOf(states.map((state) => ({ state })))
  it('tells if the user can close the window and delete the files', () => {
    expect(text('SAVED', 'READING')).toBe('Saved: 1 of 2 files. Keep this window open until the server has all files.')
    expect(text('READABLE')).toBe('Saved: 0 of 1 file. All users can read the data already. You can leave this page, but keep your files until they are saved.')
    expect(text('SAVED', 'UNCHANGED')).toBe('Saved: 2 of 2 files. You do not need to keep your files for the server.')
  })
  it('tells to keep a file that the server did not import completely', () => {
    const omitted = (count) => Array.from({ length: count }, () => ({ profile: 'SSH' }))
    expect(saving.sentenceOf([{ state: 'SAVED', name: 'delivery.zip', omitted: omitted(1) }])).toBe('Saved: 1 of 1 file. Keep delivery.zip: 1 file is not imported.')
    expect(saving.sentenceOf([{ state: 'SAVED', name: 'a.zip', omitted: omitted(2) }, { state: 'UNCHANGED', name: 'b.zip', omitted: omitted(1) }, { state: 'SAVED', name: 'c.zip' }])).toBe('Saved: 3 of 3 files. Keep a.zip and 1 more file: 3 files are not imported.')
  })
  it('asks for the files that are not saved', () => {
    for (const state of ['FAILED', 'ERROR', 'UNKNOWN', 'SKIPPED']) expect(text('SAVED', state)).toBe('Saved: 1 of 2 files. Correct the problem, and send the files that are not saved again.')
    // A question is not a problem that the user must correct.
    expect(text('SAVED', 'OPEN', 'OPEN')).toBe('Saved: 1 of 3 files. Select below what to do.')
    expect(text('READABLE', 'ERROR')).toMatch(/keep your files until they are saved\. Correct the problem/)
  })
})

// [utest->dsn~ui-import-saving~3]
describe('the imports that the server lost', () => {
  const NOW = Date.parse('2026-01-10T00:00:00Z')
  const entry = (result, models, rest) => ({ type: 'IMPORT', result, commit: 'c', author: 'anna', time: '2026-01-09T00:00:00Z', models, ...rest })
  const anna = { login: true, user: 'anna' }
  const lost = (log, session = anna) => saving.lostImports(log, session, NOW)
  it('are those of the user from the last seven days', () => {
    const own = entry('FAILED', ['m1'])
    expect(lost([own, entry('FAILED', ['m2'], { author: 'ben' }), entry('FAILED', ['m3'], { time: '2026-01-02T00:00:00Z' }), entry('DONE', ['m4']), entry('FAILED', ['m5'], { type: 'EXPORT' })])).toEqual([own])
    expect(lost([own, entry('FAILED', ['m2'], { author: 'ben' })], { login: false })).toHaveLength(2)
  })
  it('do not contain an error that the user saw immediately', () => {
    expect(lost([entry('FAILED', ['m1'], { commit: null })])).toEqual([])
  })
  it('disappear after somebody sent all of their models again', () => {
    const old = entry('FAILED', ['m1', 'm2'])
    expect(lost([entry('DONE', ['m1']), old])).toEqual([old])
    expect(lost([entry('SAVING', ['m1']), entry('NO_CHANGE', ['m2', 'm3'], { author: 'ben' }), old])).toEqual([])
    expect(lost([entry('FAILED', ['m1', 'm2'], { commit: null }), old])).toEqual([old])
    // The second attempt is also lost. One message is sufficient.
    expect(lost([entry('FAILED', ['m1', 'm2'], { time: '2026-01-09T01:00:00Z' }), old])).toHaveLength(1)
    // An earlier import does not count.
    expect(lost([old, entry('DONE', ['m1', 'm2'])])).toEqual([old])
  })
})

// [utest->dsn~ui-import-saving~3]
describe('an open save', () => {
  it('is the oldest one in the list', () => {
    expect(saving.openImport([{ id: 3, result: 'SAVING' }, { id: 2, result: 'SAVING' }, { id: 1, result: 'DONE' }])).toMatchObject({ id: 2 })
    expect(saving.openImport([{ id: 1, result: 'DONE' }])).toBeUndefined()
  })
  it('is the reason why an action on this branch waits', async () => {
    const test = async (name, state) => {
      const result = saving.isSavingBranch('/g', name)
      requests.at(-1).answer([{ type: 'tag', name: 'main', commit: 't' }, { type: 'branch', name: 'main', commit: 'c1' }])
      await settle()
      if (state) requests.at(-1).answer({ state })
      return result
    }
    expect([await test('main', 'SAVING'), await test('main', 'SAVED'), await test('other')]).toEqual([true, false, false])
    expect(requests.map(({ path }) => path)[1]).toBe('/g/version/commits/c1/saving?wait=0')
  })
  it('stops to wait if the user leaves the page', async () => {
    const page = new AbortController()
    const wait = saving.pause(60_000, page.signal)
    page.abort()
    await expect(wait).rejects.toMatchObject({ name: 'AbortError' })
  })
})

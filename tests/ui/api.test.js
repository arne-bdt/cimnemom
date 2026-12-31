import { afterEach, describe, expect, it, vi } from 'vitest'
import { logout, readPermissions, writePermissions } from '../../src/ui/lib/access.js'
import * as api from '../../src/ui/lib/api.js'
import { guard } from '../../src/ui/lib/unsaved.svelte.js'

afterEach(() => vi.unstubAllGlobals())
const answer = (body, status = 200, headers = {}) => new Response(typeof body === 'string' || body === null ? body : JSON.stringify(body), { status, headers })
const serve = (...answers) => vi.stubGlobal('fetch', vi.fn(async () => {
  const next = answers.shift()
  if (next instanceof Error) throw next
  return next
}))

// [utest->dsn~ui-problems~2]
describe('a problem with the service', () => {
  it('has a clear text and permits a second try if the network is cut', async () => {
    serve(new TypeError('fetch failed'))
    const error = await api.read('/a').catch((problem) => problem)
    expect(error).toMatchObject({ code: 'no_answer', message: expect.stringContaining('does not answer') })
    expect(api.canRetry(error)).toBe(true)
  })
  it('is not a problem if the page itself stopped the request', async () => {
    serve(new DOMException('stop', 'AbortError'))
    await expect(api.read('/a')).rejects.toMatchObject({ name: 'AbortError' })
  })
  it('contains the text, the code and the details of the service', async () => {
    serve(answer({ detail: 'The branch has newer commits.', code: 'merge_conflict', conflicts: [1], validations: [2], start: 'c1' }, 409))
    const error = await api.read('/a').catch((problem) => problem)
    expect(error).toMatchObject({ message: 'The branch has newer commits.', code: 'merge_conflict', conflicts: [1], reports: [2], start: 'c1', status: 409 })
    expect(api.canRetry(error)).toBe(false)
  })
  it('has a text also if the answer comes from a proxy and is not JSON', async () => {
    serve(answer('<html>Bad Gateway</html>', 502))
    const error = await api.read('/a').catch((problem) => problem)
    expect(error).toMatchObject({ message: 'The service returned the status 502.', conflicts: [], reports: [], start: null })
    expect(api.canRetry(error)).toBe(true)
  })
  // [utest->dsn~temporary-limits~1]
  it('shows which limit is full and permits a second try after the user discarded work', async () => {
    serve(answer({ detail: 'The unsaved work needs more space than the limit.', code: 'no_space' }, 507))
    const error = await api.read('/a').catch((problem) => problem)
    expect(error).toMatchObject({ message: 'The unsaved work needs more space than the limit.', code: 'no_space' })
    expect(api.canRetry(error)).toBe(true)
  })
  // [utest->dsn~ui-session~2]
  it('opens the login after the end of the session', async () => {
    const reload = vi.fn()
    vi.stubGlobal('location', { reload })
    serve(answer({ detail: 'no' }, 401))
    await expect(api.change('/a')).rejects.toMatchObject({ code: 'login' })
    expect(reload).toHaveBeenCalledOnce()
  })
  // [utest->dsn~ui-session~2]
  it('does not load the page again after the end of the session if this deletes the input of the user', async () => {
    const reload = vi.fn()
    vi.stubGlobal('location', { reload })
    serve(answer({ detail: 'no' }, 401))
    const end = guard(() => true)
    const error = await api.change('/a').catch((problem) => problem)
    end()
    expect(reload).not.toHaveBeenCalled()
    expect([error.code, error.message, api.canRetry(error)]).toEqual(['login', expect.stringContaining('Your input is still on this page.'), true])
  })
})

describe('an answer of the service', () => {
  it('has the commit of the data without the marks of the header', async () => {
    serve(answer([1], 200, { ETag: 'W/"c1"' }), answer([2]))
    expect(await api.readWithCommit('/a')).toEqual({ commit: 'c1', content: [1] })
    expect((await api.readWithCommit('/a')).commit).toBe('')
  })
  // [utest->dsn~ui-change-limits~1]
  it('is null if the changes are too long for a page, and the rest does not arrive', async () => {
    const block = new Uint8Array(1024 * 1024).fill(65)
    let sent = 0
    const stopped = vi.fn()
    const body = () => new ReadableStream({ pull(controller) { sent++; controller.enqueue(block) }, cancel: stopped })
    serve(new Response(body(), { headers: { ETag: '"c2"', 'SPARQL-VC-Bases': 'c1' } }), new Response(body()))
    expect(await api.readPatchSince('/a')).toEqual({ commit: 'c2', common: 'c1', text: null })
    expect(stopped).toHaveBeenCalledOnce()
    expect(sent).toBeLessThan(25)
    await expect(api.readResults('/a')).rejects.toMatchObject({ code: 'too_large' })
  })
  it('keeps a character that two parts of the answer divide', async () => {
    const bytes = new TextEncoder().encode('Größe')
    serve(new Response(new ReadableStream({ start(controller) { for (const byte of bytes) controller.enqueue(Uint8Array.of(byte)); controller.close() } })))
    expect(await api.readPatchOf('/a')).toBe('Größe')
  })
})

// [utest->dsn~ui-export~6]
describe('a downloaded file', () => {
  it('has the name from the service, and tells what is not in it', async () => {
    serve(answer('x', 200, { 'Content-Disposition': 'attachment; filename="grid.cimxml.zip"', 'Content-Type': 'application/zip', 'Cimnemom-Left-Out': '2', 'Cimnemom-Left-Out-Internal': 'AS,ER' }), answer('x'))
    const file = await api.download('/a')
    expect(file).toMatchObject({ name: 'grid.cimxml.zip', type: 'application/zip', leftOut: 2, internal: ['AS', 'ER'] })
    expect(await file.content.text()).toBe('x')
    expect(await api.download('/a')).toMatchObject({ name: undefined, leftOut: 0, internal: [] })
  })
  it('does not exist if there is nothing to send, and an error is not a file', async () => {
    serve(answer(null, 204), answer({ detail: 'No data.' }, 404))
    expect(await api.download('/a')).toBeNull()
    await expect(api.download('/a')).rejects.toThrow('No data.')
  })
})

describe('the user', () => {
  // [utest->dsn~ui-session~2]
  it('goes to the address of the login server after the logout', async () => {
    const assign = vi.fn()
    vi.stubGlobal('location', { assign })
    serve(answer({ location: 'https://login/end' }))
    await logout()
    expect(fetch.mock.calls[0]).toMatchObject(['/logout', { method: 'POST' }])
    expect(assign).toHaveBeenCalledWith('https://login/end')
  })
  // [utest->dsn~ui-permissions~8]
  it('saves permissions only on top of the version that the page shows', async () => {
    serve(answer({ number: 7, grants: [] }), answer([{ number: 7 }, { number: 6 }]), answer({ code: 'precondition_failed', detail: 'old' }, 412))
    const version = await readPermissions()
    expect(version).toEqual({ number: 7, grants: [], history: [{ number: 7 }, { number: 6 }] })
    await expect(writePermissions(version, { grants: [], rulesRoles: [] })).rejects.toMatchObject({ code: 'precondition_failed', status: 412 })
    expect(fetch.mock.calls[2][1].headers['If-Match']).toBe('"7"')
  })
})

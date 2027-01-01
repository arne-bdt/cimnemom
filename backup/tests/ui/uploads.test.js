import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

// Vitest does not compile Svelte.
globalThis.$state = Object.assign((value) => value, { raw: (value) => value })
const { Upload, uploads } = await import('../../src/ui/lib/uploads.svelte.js')

const FILES = [{ name: 'north.zip' }, { name: 'south 1.xml' }]
const NEW = [{ file: 'a.xml', result: 'NEW', model: { id: 1 } }, { file: 'b.txt', result: 'IGNORED' }]
const json = (value, status = 200) => new Response(JSON.stringify(value), { status })
let requests, answers

/** The part of XMLHttpRequest that the page uses. An answer is [status, body], or null for a lost connection. */
class Request extends EventTarget {
  upload = new EventTarget()
  #type
  open(method, path) { this.path = path }
  setRequestHeader(name, value) { if (name === 'Content-Type') this.#type = value }
  send(file) {
    requests.push({ path: this.path, name: file.name, type: this.#type })
    const answer = answers[file.name]?.shift()
    this.upload.dispatchEvent(Object.assign(new Event('progress'), { loaded: 1, total: 2 }))
    queueMicrotask(() => {
      const [status, body] = answer === undefined ? [200, NEW] : answer ?? []
      Object.assign(this, { status, responseText: JSON.stringify(body) })
      this.dispatchEvent(new Event(answer === null ? 'error' : 'load'))
    })
  }
}
let endAnswers
beforeEach(() => {
  requests = []; answers = {}; endAnswers = []
  vi.stubGlobal('XMLHttpRequest', Request)
  vi.stubGlobal('fetch', vi.fn(async (path, options) => {
    requests.push({ path, author: options.headers?.['SPARQL-VC-Author'] })
    return path.includes('/end') ? endAnswers.shift() ?? json({ run: { id: 'run-1', sets: {} }, otherTimes: [] }) : json({ id: 'run-1' }, 201)
  }))
})
afterEach(() => vi.unstubAllGlobals())
const paths = () => requests.map(({ path }) => path)

// [utest->dsn~ui-uploads~1]
describe('the upload of an import', () => {
  it('starts an import, sends all files, and ends it with their number', async () => {
    const changed = vi.fn()
    const upload = new Upload('day-ahead', FILES, { author: 'Zoë', parallel: 2, changed })
    await upload.send()
    const base = '/delivery-archives/day-ahead/runs'
    expect(paths()).toEqual([base, `${base}/run-1/files`, `${base}/run-1/files?name=south%201.xml`, `${base}/run-1/end?files=2`])
    expect(requests[0].author).toBe(encodeURIComponent('Zoë'))
    expect([upload.state, upload.isBusy, upload.results.length, upload.files.every(({ state, part }) => state === 'SENT' && part === 1)]).toEqual(['DONE', false, 4, true])
    // The lists load after the start and after the end.
    expect(changed).toHaveBeenCalledTimes(2)
  })
  it('sends only the lost files again', async () => {
    answers = { 'north.zip': [null] }
    const changed = vi.fn()
    const upload = new Upload('a', FILES, { changed })
    await upload.send()
    expect([upload.state, upload.canRepeat, upload.canEnd]).toEqual(['STOPPED', true, true])
    // The list then shows the files that arrived.
    expect(changed).toHaveBeenCalledTimes(2)
    expect(paths().some((path) => path.includes('/end'))).toBe(false)
    requests = []
    await upload.send()
    expect(requests.map(({ name }) => name).filter(Boolean)).toEqual(['north.zip'])
    expect(upload.state).toBe('DONE')
  })
  it('lets the user end an import without a wrong file', async () => {
    answers = { 'north.zip': [[400, { detail: 'This is not a complete ZIP archive.' }]] }
    const upload = new Upload('a', FILES, {})
    await upload.send()
    expect(upload.files[0].error.message).toMatch(/not a complete ZIP archive/)
    // The same file gives the same answer.
    expect([upload.canRepeat, upload.canEnd]).toEqual([false, true])
    await upload.end()
    expect([upload.state, paths().at(-1)]).toEqual(['DONE', '/delivery-archives/a/runs/run-1/end?files=1'])
  })
  it('does not end an import without any correct file', async () => {
    answers = { 'north.zip': [[400, { detail: 'wrong' }]] }
    const upload = new Upload('a', FILES.slice(0, 1), {})
    await upload.send()
    expect([upload.state, upload.canRepeat, upload.canEnd]).toEqual(['STOPPED', false, false])
  })
  it('can end the import again after a problem', async () => {
    endAnswers = [json({ detail: 'busy' }, 503)]
    const upload = new Upload('a', FILES, {})
    await upload.send()
    expect([upload.state, upload.error !== null]).toEqual(['NOT_ENDED', true])
    await upload.end()
    expect([upload.state, upload.error]).toEqual(['DONE', null])
  })
  it('tells that the import did not start', async () => {
    vi.stubGlobal('fetch', async () => json({ detail: 'You cannot do this.' }, 403))
    const upload = new Upload('a', FILES, {})
    await upload.send()
    expect([upload.state, upload.run, upload.error.message, upload.canRepeat]).toEqual(['STOPPED', '', 'You cannot do this.', false])
  })
  it('asks before the window closes, but only while files are on their way', async () => {
    const [add, remove] = [vi.fn(), vi.fn()]
    vi.stubGlobal('addEventListener', add)
    vi.stubGlobal('removeEventListener', remove)
    await new Upload('a', FILES, {}).send()
    expect([add.mock.calls[0][0], remove.mock.calls[0]]).toEqual(['beforeunload', add.mock.calls[0]])
  })
  it('keeps one upload for each archive', async () => {
    const count = uploads.count
    await Promise.all([uploads.start('a', FILES, {}), uploads.start('b', FILES, {})])
    const first = uploads.of('a')
    await uploads.start('a', FILES, {})
    expect([uploads.list.length, uploads.of('a') === first, uploads.count - count]).toEqual([2, false, 6])
    uploads.close('a')
    expect([uploads.of('a'), uploads.of('b')?.archive]).toEqual([null, 'b'])
    uploads.close('b')
  })
})

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

/**
 * The objects that contain the state of a page. Only the compiler of Svelte knows the runes. Here, a rune is a usual value,
 * thus these tests examine the steps of the objects, and not the update of the page. The browser tests examine the update.
 */
vi.stubGlobal('$state', Object.assign((value) => value, { raw: (value) => value }))
vi.mock('svelte', () => ({ getContext: () => null, setContext: (_, value) => value }))
vi.mock('svelte/reactivity', () => ({ SvelteMap: Map }))
const { Proposals } = await import('../../src/ui/lib/proposals.svelte.js')
const { Steps } = await import('../../src/ui/lib/steps.svelte.js')
const { Task } = await import('../../src/ui/lib/task.svelte.js')
const { Terms } = await import('../../src/ui/lib/terms.svelte.js')
const { ServiceError } = await import('../../src/ui/lib/api.js')

beforeEach(() => { vi.useFakeTimers() })
afterEach(() => { vi.useRealTimers() })

// [utest->dsn~ui-problems~2]
describe('an action of the user', () => {
  it('shows its text while it operates', async () => {
    const task = new Task(() => {}, 'old')
    let during
    await task.run('Save', async () => { during = task.text })
    expect([during, task.text, task.problem]).toEqual(['Save', '', null])
  })
  it('can start again after a break of the network, and the problem disappears', async () => {
    const reload = vi.fn()
    const task = new Task(reload, 'old')
    const action = vi.fn().mockRejectedValueOnce(new ServiceError('no answer', 'no_answer')).mockResolvedValueOnce()
    await task.run('Save', action)
    expect(task.problem).toMatchObject({ message: 'no answer', action: 'Save' })
    await task.problem.retry()
    expect([action.mock.calls.length, task.problem, task.text]).toEqual([2, null, ''])
    expect(reload).not.toHaveBeenCalled()
  })
  it('offers no second try if the request itself is not possible', async () => {
    const task = new Task(() => {}, 'old')
    await task.run('Save', async () => { throw new ServiceError('no', 'forbidden', [], [], null, 403) })
    expect(task.problem.retry).toBeUndefined()
  })
  it('loads the page again if a different user changed the data', async () => {
    const reload = vi.fn()
    const task = new Task(reload, 'A different user changed the data.')
    await task.run('Save', async () => { throw new ServiceError('no', 'precondition_failed', [], [], null, 412) })
    expect(task.problem).toMatchObject({ message: 'A different user changed the data.', action: 'Save' })
    expect(task.problem.retry).toBeUndefined()
    expect(reload).toHaveBeenCalledOnce()
  })
})

// [utest->dsn~ui-files~3]
it('the steps of an import load the lists again, also after a failure', async () => {
  const reload = vi.fn()
  const steps = new Steps(reload)
  await steps.run([['a.xml', async () => 'ready'], ['b.xml', async () => { throw new Error('wrong') }], ['c.xml', vi.fn()]])
  expect(steps.results.map(({ isDone, detail }) => [isDone, detail])).toEqual([[true, 'ready'], [false, 'wrong'], [false, 'This step did not start.']])
  expect([steps.text, steps.count, reload.mock.calls.length]).toEqual(['', 1, 1])
})

// [utest->dsn~ui-proposals~1]
describe('the proposals of the search', () => {
  const key = (name) => ({ key: name, preventDefault: vi.fn(), stopPropagation: vi.fn() })
  const open = async (items) => {
    const proposals = new Proposals(async () => items)
    proposals.enter('line')
    await vi.advanceTimersByTimeAsync(250)
    return proposals
  }
  it('start one search after the user stops to write', async () => {
    const find = vi.fn(async (text) => [text])
    const proposals = new Proposals(find)
    for (const text of ['l', 'li', 'lin']) { proposals.enter(text); await vi.advanceTimersByTimeAsync(200) }
    expect(find).not.toHaveBeenCalled()
    await vi.advanceTimersByTimeAsync(50)
    expect(find.mock.calls.map(([text]) => text)).toEqual(['lin'])
    expect([proposals.items, proposals.isOpen, proposals.active]).toEqual([['lin'], true, -1])
    proposals.enter(' l ')
    expect(proposals.isOpen).toBe(false)
  })
  it('ignore a late answer for an earlier text', async () => {
    const answers = new Map()
    const proposals = new Proposals((text) => new Promise((resolve) => { answers.set(text, resolve) }))
    proposals.enter('old')
    await vi.advanceTimersByTimeAsync(250)
    proposals.enter('new')
    await vi.advanceTimersByTimeAsync(250)
    answers.get('new')(['new'])
    await vi.advanceTimersByTimeAsync(0)
    answers.get('old')(['old'])
    await vi.advanceTimersByTimeAsync(0)
    expect(proposals.items).toEqual(['new'])
  })
  it('stay closed after a problem or without a result, thus the search is still possible', async () => {
    const failed = new Proposals(async () => { throw new Error('no') })
    failed.enter('line')
    await vi.advanceTimersByTimeAsync(250)
    expect([failed.isOpen, (await open([])).isOpen]).toEqual([false, false])
  })
  it('follow the arrow keys in a circle', async () => {
    const proposals = await open(['a', 'b', 'c'])
    const move = (name) => { proposals.key(key(name)); return proposals.active }
    expect(['ArrowUp', 'ArrowDown', 'ArrowDown', 'ArrowUp', 'ArrowUp'].map(move)).toEqual([2, 0, 1, 0, 2])
  })
  it('give the selected one with "Enter", and leave other keys to the page', async () => {
    const proposals = await open(['a', 'b'])
    const select = vi.fn()
    // Without a selected proposal, "Enter" starts the usual search.
    const [enter, letter, chosen] = [key('Enter'), key('x'), key('Enter')]
    proposals.key(enter, select)
    proposals.key(letter, select)
    expect([select, enter.preventDefault, letter.preventDefault].map((call) => call.mock.calls.length)).toEqual([0, 0, 0])
    proposals.key(key('ArrowDown'), select)
    proposals.key(chosen, select)
    expect(select).toHaveBeenCalledWith('a')
    expect([proposals.isOpen, chosen.preventDefault.mock.calls.length]).toEqual([false, 1])
    const other = await open(['a'])
    other.key(key('Escape'), select)
    expect(other.isOpen).toBe(false)
  })
})

describe('the descriptions of the names', () => {
  const [A, B] = ['urn:A', 'urn:B']
  afterEach(() => { fetchStub.mockReset() })
  const fetchStub = vi.fn()
  beforeEach(() => vi.stubGlobal('fetch', fetchStub))
  const asked = () => fetchStub.mock.calls.map(([path, { body }]) => [path, [...body.matchAll(/<(urn:\w+)>/g)].map(([, iri]) => iri)])
  const none = () => new Response('{"results":{"bindings":[]}}')
  const make = (parameters = 'branch=main') => { const terms = new Terms(); terms.use({ base: '/g' }, parameters); return terms }

  it('come with one request for all names of a page, and only one time', async () => {
    fetchStub.mockImplementation(async () => none())
    const terms = make()
    expect([terms.get(A), terms.get(B), terms.get('')]).toEqual([null, null, null])
    await terms.load([A])
    expect(asked()).toEqual([['/g/sparql?branch=main', [A, B]]])
    terms.get(A)
    await terms.load([A, B])
    expect(fetchStub).toHaveBeenCalledOnce()
  })
  it('also contain a name that the page needs during a request', async () => {
    let send
    fetchStub.mockImplementationOnce(() => new Promise((resolve) => { send = resolve })).mockImplementation(async () => none())
    const terms = make()
    const first = terms.load([A])
    await vi.advanceTimersByTimeAsync(0)
    const second = terms.load([B])
    send(none())
    await Promise.all([first, second])
    expect(asked().map(([, names]) => names)).toEqual([[A], [B]])
  })
  it('are not the ones of a version that the user left', async () => {
    let send
    fetchStub.mockImplementationOnce(() => new Promise((resolve) => { send = resolve })).mockImplementation(async () => none())
    const terms = make('branch=old')
    const old = terms.load([A])
    await vi.advanceTimersByTimeAsync(0)
    terms.use({ base: '/g' }, 'branch=new')
    send(none())
    await old
    await terms.load([A])
    expect(asked().map(([path]) => path)).toEqual(['/g/sparql?branch=old', '/g/sparql?branch=new'])
    // The same version keeps its descriptions.
    terms.use({ base: '/g' }, 'branch=new')
    await terms.load([A])
    expect(fetchStub).toHaveBeenCalledTimes(2)
  })
  const failOnce = () => fetchStub.mockImplementationOnce(async () => new Response('', { status: 503 })).mockImplementation(async () => none())
  it('are not necessary: after a problem, the visible names do not ask again and again', async () => {
    fetchStub.mockImplementation(async () => new Response('', { status: 500 }))
    const terms = make()
    expect(terms.get(A)).toBeNull()
    await terms.load([])
    for (let i = 0; i < 3; i++) { expect(terms.get(A)).toBeNull(); await vi.advanceTimersByTimeAsync(0) }
    expect(fetchStub).toHaveBeenCalledOnce()
  })
  it('come after a problem if a page or a file needs them again', async () => {
    failOnce()
    const terms = make()
    expect(await terms.load([A])).toBe(false)
    expect(await terms.load([A])).toBe(true)
    expect(fetchStub).toHaveBeenCalledTimes(2)
    // An empty answer is also an answer.
    expect(await terms.load([A])).toBe(true)
    expect(fetchStub).toHaveBeenCalledTimes(2)
  })
  it('come after a problem if the data loads again, or if the service answers a different request', async () => {
    failOnce()
    const terms = make()
    await terms.load([A])
    terms.use({ base: '/g' }, 'branch=main')
    terms.get(A)
    await terms.load([])
    expect(asked().map(([, names]) => names)).toEqual([[A], [A]])
    fetchStub.mockReset()
    failOnce()
    const other = make()
    await other.load([A])
    await other.load([B])
    other.get(A)
    await other.load([])
    expect(asked().map(([, names]) => names)).toEqual([[A], [B], [A]])
  })
})

// [utest->dsn~ui-preview~1]
describe('the card of a name', () => {
  it('opens after a short time, and closes after the pointer leaves it', () => {
    const terms = new Terms()
    terms.hover('a', { iri: 'urn:A' })
    vi.advanceTimersByTime(349)
    expect(terms.card).toBeNull()
    vi.advanceTimersByTime(1)
    expect(terms.card).toEqual({ anchor: 'a', iri: 'urn:A', isPinned: false })
    terms.leave()
    vi.advanceTimersByTime(200)
    // The pointer goes from the name to the card.
    terms.stay()
    vi.advanceTimersByTime(1000)
    expect(terms.card).not.toBeNull()
    terms.leave()
    vi.advanceTimersByTime(250)
    expect(terms.card).toBeNull()
  })
  it('stays the same while the pointer moves on the name', () => {
    const terms = new Terms()
    terms.hover('a', { iri: 'urn:A' })
    vi.advanceTimersByTime(200)
    terms.hover('a', { iri: 'urn:A' })
    vi.advanceTimersByTime(150)
    const { card } = terms
    expect(card).not.toBeNull()
    terms.leave()
    terms.hover('a', { iri: 'urn:A' })
    vi.advanceTimersByTime(1000)
    expect(terms.card).toBe(card)
    terms.hover('b', { iri: 'urn:B' })
    vi.advanceTimersByTime(350)
    expect(terms.card.anchor).toBe('b')
  })
  it('does not open if the pointer only crosses the name', () => {
    const terms = new Terms()
    terms.hover('a', {})
    terms.leave()
    vi.advanceTimersByTime(1000)
    expect(terms.card).toBeNull()
  })
  it('stays open after a click until the next click', () => {
    const terms = new Terms()
    terms.toggle('a', { iri: 'urn:A' })
    terms.hover('b', { iri: 'urn:B' })
    terms.leave()
    vi.advanceTimersByTime(1000)
    expect(terms.card).toMatchObject({ anchor: 'a', isPinned: true })
    terms.toggle('b', {})
    expect(terms.card.anchor).toBe('b')
    terms.toggle('b', {})
    expect(terms.card).toBeNull()
  })
})

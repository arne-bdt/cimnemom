import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { isLoading, startLoading } from '../../src/ui/lib/loading.js'
import { readSelection } from '../../src/ui/lib/model.js'
import { changedProfiles, eventsAddress, subscribe } from '../../src/ui/lib/refresh.js'

// [utest->dsn~ui-refresh~4]
describe('the messages for a page', () => {
  const address = (search) => eventsAddress(readSelection(search), { base: '/grid', entries: [] })
  it('are about the same data as the page', () => {
    expect(address('?view=overview&mas=a&scenarioTime=t')).toBe('/grid/models/events?')
    expect(address('?view=history&at=branch%3Dwork')).toBe('/grid/models/events?branch=work')
    expect(address('?view=map&mas=a&mas=b&scenarioTime=t&start=SV')).toBe('/grid/context/events?mas=a&mas=b&scenarioTime=t&start=SV')
  })
  it('do not exist for data that cannot change, and for pages with input', () => {
    for (const search of ['?view=map&at=tag%3Dv1', '?view=map&at=commit%3Dx', '?view=map&at=branch%3Dtemporary-1&into=main', '?view=edit', '?view=files', '?view=changes', '?view=review', '?view=validation']) expect(address(search), search).toBeNull()
  })
  it('become a short list of profiles', () => {
    expect(changedProfiles(['cgmes:model:SSH', 'cgmes:header:SSH', 'cgmes:boundary:EQ', 'cgmes:model:EQ:north:20260101T003000Z'])).toBe('EQ, EQ (boundary), SSH')
    expect(changedProfiles([...'abcdefgh'].map((name) => `cgmes:model:${name}`))).toBe('a, b, c, d, e, f and 2 more')
  })
})

// [utest->dsn~ui-refresh~4]
describe('the automatic reload', () => {
  it('waits for all parts of the page', () => {
    const [first, second] = [startLoading(), startLoading()]
    first()
    first()
    expect(isLoading()).toBe(true)
    second()
    expect(isLoading()).toBe(false)
  })
})

// [utest->dsn~ui-refresh~4]
describe('a subscription', () => {
  let sources
  class Source extends EventTarget {
    readyState = 0
    constructor(address) { super(); this.address = address; sources.push(this) }
    close() { this.readyState = 2 }
    tell(type, data) { this.dispatchEvent(Object.assign(new Event(type), { data: JSON.stringify(data) })) }
  }
  const listeners = () => ({ onchange: vi.fn(), onend: vi.fn(), onstate: vi.fn() })
  beforeEach(() => { sources = []; vi.useFakeTimers() })
  afterEach(() => vi.useRealTimers())

  it('gives the changes and stops after the end', () => {
    const on = listeners()
    subscribe('/x', on, Source)
    sources[0].tell('change', { commit: 'c', graphs: ['cgmes:model:EQ'] })
    expect(on.onchange).toHaveBeenCalledWith('c', ['cgmes:model:EQ'])
    sources[0].tell('end', { reason: 'gone' })
    expect(on.onend).toHaveBeenCalledWith('gone')
    expect(sources[0].readyState).toBe(2)
  })
  it('tells only about a long interruption', () => {
    const on = listeners()
    subscribe('/x', on, Source)
    sources[0].tell('error')
    vi.advanceTimersByTime(5000)
    sources[0].tell('open')
    vi.advanceTimersByTime(60_000)
    expect(on.onstate.mock.calls).toEqual([[true]])
    expect(sources).toHaveLength(1)
  })
  it('connects again after an error status, until the caller stops it', () => {
    const on = listeners()
    const stop = subscribe('/x', on, Source)
    const fail = (source) => { source.close(); source.tell('error') }
    fail(sources[0])
    vi.advanceTimersByTime(30_000)
    expect(on.onstate).toHaveBeenLastCalledWith(false)
    expect(sources).toHaveLength(2)
    sources[1].tell('open')
    expect(on.onstate).toHaveBeenLastCalledWith(true)
    fail(sources[1])
    stop()
    vi.advanceTimersByTime(60_000)
    expect(sources).toHaveLength(2)
  })
})

// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import App from '../../../src/ui/App.svelte'
import { close, json, open, press, rows, serve } from './page.svelte.js'

const session = { login: false, user: null, rights: ['READ', 'EDIT'], roles: [], grants: [], protectedBranches: [], internalProfiles: [], content: null }
const entry = (mas, scenarioTime) => ({ kind: 'grid', data: { data: `cgmes:model:EQ:${mas}:${scenarioTime}`, mas, profile: 'EQ', scenarioTime, uses: [] }, missing: [], exchanged: [], applies: { from: scenarioTime, until: scenarioTime } })
/** The answers of a service with one dataset */
const serviceWith = (entries, special = () => undefined) => serve(async (line, body) => await special(line, body) ?? (
  /GET \/session/.test(line) ? json(session) : /GET \/datasets/.test(line) ? json(['grid']) : /GET \/settings/.test(line) ? json([]) : /GET \/limits/.test(line) ? json({})
    : /version\/refs/.test(line) ? json([{ type: 'branch', name: 'main' }]) : /\/models\?/.test(line) ? json(entries, { headers: { ETag: '"c1"' } })
      : /\/context\?/.test(line) ? json({ commit: 'c1', models: [{ graph: 'cgmes:model:EQ', data: 'cgmes:model:EQ:a:1', profile: 'EQ', uses: [] }], leftOut: [], missing: [] })
        : /\/sparql/.test(line) ? rows([]) : undefined))
beforeEach(() => { localStorage.clear(); vi.stubGlobal('EventSource', class { addEventListener() {} close() {} }) })
afterEach(() => { close(); vi.unstubAllGlobals() })
const text = () => document.querySelector('main, body').textContent

// [utest->dsn~ui-problems~2]
describe('the classes of the schemas', () => {
  it('load again after a problem', async () => {
    let isDown = true
    serviceWith([entry('a', '2026-01-01T00:30:00Z')], (line, body) => isDown && /\/sparql/.test(line) && /subClassOf/.test(body) ? json({ detail: 'The store does not answer.' }, { status: 503 }) : undefined)
    open(App, '?dataset=grid&view=objects')
    await vi.waitFor(() => expect(text()).toContain('The store does not answer.'))
    isDown = false
    await press('Try again')
    await vi.waitFor(() => expect(text()).not.toContain('The store does not answer.'))
  })
})

const [NORTH, SOUTH] = ['http://north.example', 'http://south.example']
const at = (clock) => `2026-03-01T${clock}:00Z`
const times = [entry(NORTH, at('13:30')), entry(NORTH, at('14:30')), entry(NORTH, at('15:30')), entry(SOUTH, at('13:30'))]
const field = () => [...document.querySelectorAll('label')].find((label) => label.textContent.startsWith('Scenario time'))?.querySelector('select')
const timeOfAddress = () => new URLSearchParams(location.search).get('scenarioTime')
const chosen = () => field()?.selectedOptions[0]?.textContent
const linesOf = (requests, part) => requests.map(({ line }) => decodeURIComponent(line)).filter((line) => line.includes(part))

// [utest->dsn~ui-scenario-time~1]
describe('the scenario time', () => {
  beforeEach(() => { vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'], now: Date.parse(at('14:40')) }) })
  afterEach(() => { vi.useRealTimers() })

  it('is now, and the address and all requests contain the real time', async () => {
    const requests = serviceWith(times)
    open(App, '?view=objects')
    await vi.waitFor(() => expect(chosen() ?? '').toMatch(/^Now \(\d\d:30\)$/))
    expect([timeOfAddress(), new URLSearchParams(location.search).get('dataset')]).toEqual([at('14:30'), 'grid'])
    await vi.waitFor(() => expect(linesOf(requests, '/context?').length).toBeGreaterThan(0))
    for (const line of [...linesOf(requests, '/context?'), ...linesOf(requests, '/context/data?')]) expect(line).toContain(`scenarioTime=${at('14:30')}`)
    // The complete address does not load the data again.
    expect(linesOf(requests, '/models?')).toHaveLength(1)
    expect(text()).not.toContain('Newest')
  })
  it('of an address stays, also if a different time is now', async () => {
    serviceWith(times)
    open(App, `?dataset=grid&view=objects&scenarioTime=${at('13:30')}`)
    await vi.waitFor(() => expect(field()?.value).toBe(at('13:30')))
    expect(timeOfAddress()).toBe(at('13:30'))
  })
  it('is the last one of the user if the data does not contain now', async () => {
    vi.setSystemTime(Date.parse('2027-01-01T00:00:00Z'))
    serviceWith(times)
    open(App, '?dataset=grid&view=objects')
    await vi.waitFor(() => expect(timeOfAddress()).toBe(at('13:30')))
    field().value = at('15:30')
    field().dispatchEvent(new Event('change', { bubbles: true }))
    await vi.waitFor(() => expect(timeOfAddress()).toBe(at('15:30')))
    open(App, '?dataset=grid&view=objects')
    await vi.waitFor(() => expect(timeOfAddress()).toBe(at('15:30')))
  })
  it('does not jump to the next period. A notice offers it.', async () => {
    serviceWith(times)
    open(App, '?dataset=grid&view=objects')
    await vi.waitFor(() => expect(timeOfAddress()).toBe(at('14:30')))
    vi.setSystemTime(Date.parse(at('15:00')))
    vi.advanceTimersByTime(10_000)
    await vi.waitFor(() => expect(text()).toMatch(/Now is \d\d:30\. This page shows \d\d:30\./))
    expect(timeOfAddress()).toBe(at('14:30'))
    await press([...document.querySelectorAll('button')].find((item) => /^Show \d/.test(item.textContent.trim())).textContent.trim())
    expect(timeOfAddress()).toBe(at('15:30'))
    await vi.waitFor(() => expect(text()).not.toContain('This page shows'))
  })
  it('has no notice after "Not now", and none for a time that the user selected', async () => {
    serviceWith(times)
    open(App, `?dataset=grid&view=objects&scenarioTime=${at('13:30')}`)
    await vi.waitFor(() => expect(field()?.value).toBe(at('13:30')))
    vi.setSystemTime(Date.parse(at('15:00')))
    vi.advanceTimersByTime(10_000)
    await vi.waitFor(() => expect(field().options[0].value).toBe(at('15:30')))
    expect(text()).not.toContain('This page shows')
    vi.setSystemTime(Date.parse(at('14:40')))
    open(App, '?dataset=grid&view=objects')
    await vi.waitFor(() => expect(timeOfAddress()).toBe(at('14:30')))
    vi.setSystemTime(Date.parse(at('15:00')))
    vi.advanceTimersByTime(10_000)
    await press('Not now')
    await vi.waitFor(() => expect(text()).not.toContain('This page shows'))
    expect(timeOfAddress()).toBe(at('14:30'))
  })
})

// [utest->dsn~ui-absent-authorities~1]
describe('authorities without data at the scenario time', () => {
  it('are in the bar, and an empty search names their nearest time', async () => {
    serviceWith(times)
    open(App, `?dataset=grid&view=objects&search=T1&scenarioTime=${at('14:30')}`)
    await vi.waitFor(() => expect(text()).toContain('No object was found.'))
    expect(text()).toContain('All (1 of 2 has data at this time)')
    const link = [...document.querySelectorAll('a')].find((item) => item.closest('li')?.textContent.includes('south.example. Nearest time:'))
    expect(new URLSearchParams(link.getAttribute('href')).get('scenarioTime')).toBe(at('13:30'))
    link.click()
    await vi.waitFor(() => expect(text()).not.toContain('at this time'))
    await vi.waitFor(() => expect(text()).toContain('No object was found.'))
    expect(text()).not.toContain('Nearest time')
  })
  it('do not cause an error if the user selects only them', async () => {
    const requests = serviceWith(times)
    open(App, `?dataset=grid&view=objects&mas=${SOUTH}&scenarioTime=${at('14:30')}`)
    await vi.waitFor(() => expect(text()).toContain('Nearest time:'))
    expect(linesOf(requests, 'POST /grid/sparql?').filter((line) => line.includes('mas='))).toEqual([])
    expect(text()).toContain('south.example (no data)')
  })
})

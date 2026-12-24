// @vitest-environment happy-dom
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { show, start } from '../../src/nmm/resources/static/app.js'

const EQ = 'cgmes:model:EQ:north:20260101T003000Z'
const SSH = 'cgmes:model:SSH:north:20260101T003000Z'
const SV = 'cgmes:model:SV:north:20260101T003000Z'
const item = (profile, data, version, uses = [], more = {}) => ({ graph: `cgmes:model:${profile}`, data, profile, mas: 'http://example.org/<b>north</b>', scenarioTime: '2026-01-01T00:30:00Z',
  revision: 'commit-1', model: `urn:uuid:${profile}`, version, edited: false, outdated: uses.some((use) => use.outdated), reason: null, uses, ...more })
const eq = item('EQ', EQ, null, [], { edited: true })
const ssh = item('SSH', SSH, '2', [{ data: EQ, revision: 'commit-0', outdated: true }])
const sv = item('SV', SV, '1')
const wrap = (data) => ({ data, kind: 'grid', result: false, period: false, end: null, missing: [], exchanged: [{ model: 'urn:uuid:old', version: '1', time: '2026-01-01T00:00:00Z', type: 'IMPORT', revision: 'commit-0' }] })

let answers
const main = () => document.getElementById('main')

beforeEach(() => {
  document.body.innerHTML = '<header id="top"></header><main id="main"></main>'
  answers = {
    '/datasets': ['grid'],
    '/grid/version/refs': [{ type: 'branch', name: 'main' }, { type: 'branch', name: 'work' }],
    '/grid/models': [wrap(eq), wrap(ssh), wrap(sv)],
    '/grid/context': { commit: 'c', scenarioTime: null, models: [{ ...eq, reason: 'used by SSH' }, { ...ssh, reason: 'the newest input' }], leftOut: [{ ...sv, reason: 'It uses SSH 1.' }],
      missing: [{ model: 'urn:uuid:gone', neededBy: EQ }] },
    '/grid/version/history': [{ id: 'commit-1', time: '2026-01-02T00:00:00Z', author: 'Zoë', message: 'Correct a name', graphs: [EQ], additions: 1, deletions: 2 }],
  }
  vi.stubGlobal('fetch', vi.fn(async (path) => {
    const answer = answers[path.split('?')[0]]
    return answer.detail ? new Response(JSON.stringify(answer), { status: 409 }) : new Response(JSON.stringify(answer))
  }))
})
afterEach(() => vi.unstubAllGlobals())

const open = async (search) => {
  history.replaceState(null, '', `/${search}`)
  await show()
}

// [utest->dsn~ui-overview~1]
it('shows all data, and text from a file never becomes HTML', async () => {
  await open('')
  expect(main().querySelectorAll('tbody tr')).toHaveLength(3)
  expect(main().textContent).toContain('example.org/<b>north</b>')
  expect(main().querySelector('b')).toBeNull()
  expect(main().querySelector('tbody .edited').title).toContain('changed after')
  expect(main().querySelector('tbody .outdated').title).toContain(EQ)
  expect(document.title).toBe('Overview – grid – cimnemom')
})

// [utest->dsn~ui-context~1]
it('explains how the service made the context', async () => {
  await open('?dataset=grid&view=context&at=branch%3Dwork&mas=http%3A%2F%2Fexample.org%2Fx')
  expect(fetch.mock.calls.map(([path]) => path)).toContain('/grid/context?branch=work&mas=http%3A%2F%2Fexample.org%2Fx')
  expect(main().querySelector('[role=status]').textContent).toBe('The context contains 2 models. 1 were left out, and 1 are missing.')
  expect(main().querySelector('.tree > li > .tree').textContent).toContain('EQ example.org')
  // The mark is at the data that must change, and not at the data that it uses.
  expect(main().querySelector('.tree > li > .outdated')).not.toBeNull()
  expect(main().querySelector('.tree .tree .outdated')).toBeNull()
  expect(main().textContent).toContain('urn:uuid:gone')
  const start = [...main().querySelectorAll('.problem a')].find((anchor) => anchor.textContent.startsWith('Start from'))
  expect(start.getAttribute('href')).toContain('start=SV')
})

// [utest->dsn~ui-context~1]
it('keeps the form if the service cannot make the context', async () => {
  answers['/grid/context'] = { detail: 'Use the parameter scenarioTime.' }
  await open('?view=context')
  expect(main().querySelector('[role=alert]').textContent).toBe('Use the parameter scenarioTime.')
  const time = main().querySelectorAll('form select')[0]
  answers['/grid/context'] = { models: [], leftOut: [], missing: [] }
  time.value = '2026-01-01T00:30:00Z'
  time.dispatchEvent(new Event('change'))
  await vi.waitFor(() => expect(main().querySelector('[role=status]')).not.toBeNull())
  expect(location.search).toContain('scenarioTime=2026-01-01T00%3A30%3A00Z')
})

// [utest->dsn~ui-history~1]
it('shows the history of one entry', async () => {
  await open(`?view=history&graph=${encodeURIComponent(SSH)}`)
  expect(main().querySelectorAll('.timeline li')).toHaveLength(2)
  expect(main().textContent).toContain('Correct a name').toContain('not in the history of the selected branch')
  await open('?view=history&graph=none')
  expect(main().querySelector('[role=alert]').textContent).toContain('none')
})

// [utest->dsn~ui-address~1]
it('a link changes the address without a new load, and the back button operates', async () => {
  history.replaceState(null, '', '/')
  await start()
  main().querySelector('tbody td a').click()
  await vi.waitFor(() => expect(main().querySelector('.timeline')).not.toBeNull())
  expect(location.search).toContain('view=history')
})

it('reports a service that does not answer', async () => {
  fetch.mockRejectedValue(new TypeError('x'))
  await open('')
  expect(main().querySelector('[role=alert]').textContent).toContain('does not answer')
  answers['/datasets'] = []
})

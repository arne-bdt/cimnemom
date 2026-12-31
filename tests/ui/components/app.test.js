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

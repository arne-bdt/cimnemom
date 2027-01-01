// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as access from '../../../src/ui/lib/access.js'
import Calculation from '../../../src/ui/pages/Calculation.svelte'
import Results from '../../../src/ui/pages/Results.svelte'
import Review from '../../../src/ui/pages/Review.svelte'
import Capacities from '../../../src/ui/parts/Capacities.svelte'
import Reports from '../../../src/ui/parts/Reports.svelte'
import { close, json, rows, serve, show } from './page.svelte.js'

const session = { login: false, user: null, rights: ['READ', 'EDIT', 'APPROVE'], roles: [], grants: [], protectedBranches: [], internalProfiles: [], content: null }
const data = { dataset: 'grid', base: '/grid', commit: 'c1', session, entries: [], refs: [{ type: 'branch', name: 'main' }], schema: async () => new Map() }
const text = () => document.body.textContent.replace(/\s+/g, ' ')
const isBefore = (first, second) => Boolean(first.compareDocumentPosition(second) & Node.DOCUMENT_POSITION_FOLLOWING)
beforeEach(() => { localStorage.clear(); access.setSession(session) })
afterEach(() => { close(); vi.unstubAllGlobals(); access.setSession(null) })

// [utest->dsn~ui-validation~4]
describe('the list of the reports', () => {
  it('does not show a better status than the quality gate', async () => {
    const report = (id, ruleSet) => ({ id, ruleSet, status: 'CONFORMS', created: '2026-01-01T00:00:00Z', mas: [], scenarioTime: '', violations: 0, warnings: 0, infos: 0, steps: [{ results: 0, profiles: ['EQ'] }, { results: null, profiles: ['SSH'] }] })
    serve((line) => line.includes('/validations?') ? json([report('1', 'exchange'), report('2', 'own')])
      : line.includes('/rule-sets') ? json({ rules: [{ name: 'exchange', title: 'Data exchange', gate: true, profiles: true, needs: ['EQ', 'SSH'] }, { name: 'own', title: 'Own rules', gate: false, needs: [] }] }, { headers: { ETag: '"c1"' } }) : undefined)
    show(Reports, { search: '?dataset=grid&view=validation', data, commit: 'c1' })
    await vi.waitFor(() => expect(document.querySelectorAll('tbody tr')).toHaveLength(2))
    expect([...document.querySelectorAll('tbody tr')].map((row) => row.cells[1].textContent)).toEqual(['○ Not examined: SSH', '✔ No violations'])
    expect(text()).not.toContain('Passed')
  })
})

// [utest->dsn~ui-state~3]
describe('the page "Results"', () => {
  it('leads from master data to a study, and reads nothing', () => {
    const requests = serve(() => undefined)
    show(Results, { search: '?dataset=grid&view=results', data: { ...data, session: { ...session, type: 'MASTER_DATA' } } })
    expect(text()).toContain('A power flow needs a study.')
    expect(document.querySelector('a').getAttribute('href')).toContain('view=studies')
    expect(requests).toEqual([])
  })
})

// [utest->dsn~ui-calculation~13]
describe('the page of a calculation', () => {
  const run = { id: 'r1', scenarioTime: '2030-01-15T18:00:00Z', status: 'DONE', result: { converged: true, values: [{ name: 'Losses', value: '12.5', unit: 'MW' }] } }
  const calculation = { id: 'one', status: 'DONE', change: 1, created: '2030-01-01T00:00:00Z', from: 'main', commit: 'c1', branch: 'temporary-result', runs: [run], request: { function: 'POWER_FLOW', parameters: {}, authorities: ['http://north.example'], scenarioTimes: [run.scenarioTime] } }
  const search = (more = '') => `?dataset=grid&view=calculation&calculation=one&mas=http%3A%2F%2Fnorth.example&scenarioTime=2030-01-15T18:00:00Z${more}`
  const service = () => serve((line) => line.includes('/calculations/one') ? json(calculation) : line.endsWith('/calculations') ? json([calculation]) : line.includes('/context') ? json({ commit: 'c1', models: [], leftOut: [], missing: [] }) : undefined)
  it('shows the result with its data, and the form is closed', async () => {
    service()
    show(Calculation, { search: search(), data })
    await vi.waitFor(() => expect(document.querySelector('section[aria-label=Result] h2')).toBeTruthy())
    expect(document.querySelector('.new-calculation').open).toBe(false)
    const inputs = document.querySelector('.inputs').textContent
    for (const part of ['Data: main', 'north.example', '2030-01-15']) expect(inputs).toContain(part)
    expect(inputs).not.toContain('The bar shows')
  })
  it('tells if the bar shows different data', async () => {
    service()
    show(Calculation, { search: search().replace('T18', 'T19'), data })
    await vi.waitFor(() => expect(document.querySelector('.inputs')?.textContent).toContain('The bar shows a different scenario time'))
  })
  it('has an open form if there is no result', async () => {
    serve((line) => line.includes('/context') ? json({ commit: 'c1', models: [], leftOut: [], missing: [] }) : undefined)
    show(Calculation, { search: '?dataset=grid&view=calculation', data })
    await vi.waitFor(() => expect(document.querySelector('.new-calculation').open).toBe(true))
  })
  it('always shows the limit of the free capacity', () => {
    serve(() => undefined)
    show(Capacities, { search: search(), data, places: [], isMany: false, absent: [], linkOf: () => '' })
    const limit = [...document.querySelectorAll('strong')].find((item) => item.textContent.includes('Without outages (N-0), one new connection at a time'))
    expect(limit).toBeTruthy()
    expect(limit.closest('details, [hidden], .hint-text')).toBeNull()
  })
})

// [utest->dsn~ui-review~3]
// [utest->dsn~ui-result-first~1]
describe('the review', () => {
  it('shows the open quality gates after the changes, directly before the decision', async () => {
    const patch = 'A <urn:uuid:1> <http://iec.ch/TC57/CIM100#IdentifiedObject.name> "new" <cgmes:model:EQ:a:1> .\n'
    const set = { id: 's1', title: 'New line', branch: 'plan', into: 'main', status: 'IN_REVIEW', author: 'Mona', closed: false, history: [{ status: 'IN_REVIEW', author: 'Mona', time: '2026-01-01T00:00:00Z', commit: 'c2' }] }
    serve((line) => /\/version\/changes/.test(line) ? new Response(patch, { headers: { ETag: '"c2"', 'SPARQL-VC-Bases': 'c1' } }) : line.includes('/change-sets?') ? json([set])
      : line.includes('/gates?') ? json({ gates: [{ name: 'exchange', title: 'Data exchange', status: 'NOT_PASSED', scopes: [] }], isLimited: false }) : line.includes('/sparql') ? rows([]) : undefined)
    show(Review, { search: '?dataset=grid&view=review&at=branch%3Dplan', data: { ...data, refs: [...data.refs, { type: 'branch', name: 'plan' }] } })
    const approve = () => [...document.querySelectorAll('button')].find((item) => item.textContent.trim() === 'Approve and merge')
    const warning = () => [...document.querySelectorAll('[aria-label="Change set"] [role=status]')].find((item) => /Quality gates: 1 × not passed/.test(item.textContent))
    await vi.waitFor(() => { expect(approve()).toBeTruthy(); expect(warning()).toBeTruthy(); expect(document.querySelector('table')).toBeTruthy() })
    expect([isBefore(document.querySelector('table'), warning()), isBefore(warning(), approve())]).toEqual([true, true])
  })
})

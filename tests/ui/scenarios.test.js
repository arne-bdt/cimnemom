import { describe, expect, it } from 'vitest'
import { contextOf } from '../../src/ui/lib/model.js'
import * as scenarios from '../../src/ui/lib/scenarios.js'

// [utest->dsn~ui-scenarios~1]
describe('a new scenario', () => {
  const good = { name: 'study-1', start: '2026-01-01T00:00:00Z', end: '2026-01-02T00:00:00Z', mas: [], omit: [] }
  it('gets its times in UTC', () => {
    const time = '2026-07-01T10:15:00Z'
    expect(scenarios.toUtc(scenarios.toLocal(time))).toBe(time)
    expect([scenarios.toUtc(''), scenarios.toUtc('no'), scenarios.toLocal('')]).toEqual(['', '', ''])
  })
  it('contains all scenario times if the user changes nothing', () => {
    expect(scenarios.defaultPeriod(['2026-01-01T00:30:00Z', '2026-01-01T23:30:00Z'])).toEqual({ start: '2026-01-01T00:30:00Z', end: '2026-01-02T00:30:00Z' })
    expect(scenarios.defaultPeriod([])).toEqual({ start: '', end: '' })
  })
  it('needs a new name and a correct period', () => {
    expect(scenarios.problemOf(good, ['grid'])).toBe('')
    expect(scenarios.problemOf(good, ['Study-1'])).toContain('exists')
    expect(scenarios.problemOf({ ...good, name: 'a/b' }, [])).toContain('letters')
    expect(scenarios.problemOf({ ...good, end: good.start }, [])).toContain('after the start')
    expect(scenarios.problemOf({ ...good, start: '' }, [])).toContain('Enter the start')
  })
  it('sends only the members that the user selected', () => {
    expect(scenarios.requestOf(good)).toEqual({ name: 'study-1', start: good.start, end: good.end })
    expect(scenarios.requestOf({ ...good, mas: ['a'], omit: ['SV'] })).toMatchObject({ mas: ['a'], omit: ['SV'] })
  })
})

// [utest->dsn~ui-compare~1]
describe('the comparison of two scenarios', () => {
  const graph = 'cgmes:model:EQ:north:20260101T000000Z'
  const make = (isAdded, property, value) => ({ isAdded, graph, subject: 'urn:a', property: `urn:${property}`, value: { type: 'literal', value } })
  it('shows the value of each side, also if only one side changed it', () => {
    const [object] = scenarios.compareChanges([make(false, 'r', '1'), make(true, 'r', '2'), make(false, 'x', '1'), make(true, 'x', '5')], [make(false, 'x', '1'), make(true, 'x', '5'), make(true, 'name', 'new')])
    const values = Object.fromEntries(object.properties.map((item) => [item.property, [item.before, item.here, item.there].map((list) => list.map(({ value }) => value).join()).concat(item.isDifferent)]))
    expect(values).toEqual({ 'urn:r': ['1', '2', '1', true], 'urn:x': ['1', '5', '5', false], 'urn:name': ['', '', 'new', true] })
  })
  it('links to the context of the changed graph', () => {
    const entries = [{ kind: 'grid', data: { data: graph, mas: 'http://north', scenarioTime: '2026-01-01T00:00:00Z' } }]
    expect(contextOf(entries, graph)).toMatchObject({ mas: ['http://north'], scenarioTime: '2026-01-01T00:00:00Z' })
    expect(contextOf(entries, 'other')).toMatchObject({ mas: [], scenarioTime: '' })
  })
})

// [utest->dsn~ui-time-resolutions~1]
it('sends only the profiles that have a time resolution', () => {
  expect(scenarios.settingsOf(' ', { EQ: 'global', SV: '' })).toEqual({ timeZone: 'UTC', profiles: { EQ: 'global' } })
})

import { describe, expect, it } from 'vitest'
import { contextOf } from '../../src/ui/lib/model.js'
import * as studies from '../../src/ui/lib/studies.js'

// [utest->dsn~ui-studies~2]
describe('a new study', () => {
  const good = { name: 'study-1', start: '2026-01-01T00:00:00Z', end: '2026-01-02T00:00:00Z', mas: [], omit: [] }
  it('gets its times in UTC', () => {
    const time = '2026-07-01T10:15:00Z'
    expect(studies.toUtc(studies.toLocal(time))).toBe(time)
    expect([studies.toUtc(''), studies.toUtc('no'), studies.toLocal('')]).toEqual(['', '', ''])
  })
  it('contains the day of tomorrow if the user changes nothing', () => {
    const { start, end } = studies.defaultPeriod(new Date(2026, 11, 31, 15, 20))
    expect([studies.toLocal(start), studies.toLocal(end)]).toEqual(['2027-01-01T00:00', '2027-01-02T00:00'])
  })
  it('gets a free name from its branch and its start', () => {
    const start = studies.toUtc('2027-01-01T00:00')
    expect(studies.proposeName('main', start, [])).toBe('study-2027-01-01')
    expect(studies.proposeName('', start, ['Study-2027-01-01', 'study-2027-01-01-2'])).toBe('study-2027-01-01-3')
    expect(studies.proposeName('wind-park', start, [])).toBe('wind-park-2027-01-01')
  })
  it('gets its files one time', () => {
    studies.handOver('study-1', ['a'])
    expect([studies.takeFiles('other'), studies.takeFiles('study-1'), studies.takeFiles('study-1')]).toEqual([[], ['a'], []])
  })
  it('needs a new name and a correct period', () => {
    expect(studies.problemOf(good, ['grid'])).toBe('')
    expect(studies.problemOf(good, ['Study-1'])).toContain('exists')
    expect(studies.problemOf({ ...good, name: 'a/b' }, [])).toContain('letters')
    expect(studies.problemOf({ ...good, end: good.start }, [])).toContain('after the start')
    expect(studies.problemOf({ ...good, start: '' }, [])).toContain('Enter the start')
  })
  it('sends only the members that the user selected', () => {
    expect(studies.requestOf(good)).toEqual({ name: 'study-1', start: good.start, end: good.end })
    expect(studies.requestOf({ ...good, mas: ['a'], omit: ['SV'] })).toMatchObject({ mas: ['a'], omit: ['SV'] })
    expect(studies.requestOf({ ...good, projects: ['p'], study: 'other' })).toMatchObject({ grid: { projects: ['p'] }, operating: { study: 'other' } })
    expect(studies.requestOf({ ...good, projects: [] })).not.toHaveProperty('grid')
  })
})

// [utest->dsn~ui-compare~2]
describe('the comparison of two studies', () => {
  const graph = 'cgmes:model:EQ:north:20260101T000000Z'
  const make = (isAdded, property, value) => ({ isAdded, graph, subject: 'urn:a', property: `urn:${property}`, value: { type: 'literal', value } })
  it('shows the value of each side, also if only one side changed it', () => {
    const [object] = studies.compareChanges([make(false, 'r', '1'), make(true, 'r', '2'), make(false, 'x', '1'), make(true, 'x', '5')], [make(false, 'x', '1'), make(true, 'x', '5'), make(true, 'name', 'new')])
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
  expect(studies.settingsOf(' ', { EQ: 'daily', SV: '' })).toEqual({ timeZone: 'UTC', profiles: { EQ: 'daily' } })
})

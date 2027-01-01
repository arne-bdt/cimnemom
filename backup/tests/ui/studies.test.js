import { describe, expect, it } from 'vitest'
import { contextOf, readSelection } from '../../src/ui/lib/model.js'
import * as studies from '../../src/ui/lib/studies.js'

// [utest->dsn~ui-studies~4]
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
    expect(studies.proposeName('', start, [], '2030-06-30')).toBe('study-2027-01-01-grid-2030-06-30')
  })
  it('gets its files one time', () => {
    studies.handOver('study-1', ['a'])
    expect([studies.takeFiles('other'), studies.takeFiles('study-1'), studies.takeFiles('study-1')]).toEqual([null, { kind: '', files: ['a'] }, null])
    studies.handOver(studies.forNewStudy('grid'), ['a'], { kind: 'common' })
    expect(studies.takeFiles('grid')).toBe(null)
    expect(studies.takeFiles(studies.forNewStudy('grid')).kind).toBe('common')
    studies.handOver('study-1', [])
    expect(studies.takeFiles('study-1')).toBe(null)
  })
  // [utest->dsn~master-data-wrong-files~6]
  it('contains the complete days of its files', () => {
    const time = (local) => studies.toUtc(local)
    const profiles = [{ profile: 'EQ', firstTime: null, lastTime: null }, { profile: 'SSH', firstTime: time('2026-03-02T10:30'), lastTime: time('2026-03-03T23:30') },
      { profile: 'SV', firstTime: time('2026-03-01T09:30'), lastTime: null }, { profile: 'GL', firstTime: null, lastTime: null }]
    const times = studies.timesOf(profiles)
    expect(studies.daysOf(times)).toEqual({ start: time('2026-03-01T00:00'), end: time('2026-03-04T00:00') })
    expect(studies.isOutside(studies.daysOf(times), times)).toBe(false)
    expect(studies.isOutside({ start: time('2026-03-01T00:00'), end: time('2026-03-03T23:30') }, times)).toBe(true)
    expect(studies.isOutside({ start: time('2026-03-01T10:00'), end: time('2026-03-05T00:00') }, times)).toBe(true)
    expect([studies.daysOf(studies.timesOf([])), studies.isOutside(good, {})]).toEqual([null, false])
  })
  // [utest->dsn~ui-needs-study~1]
  it('has an address with the version or the date of the page', () => {
    const link = (search, change) => studies.newStudyLink(readSelection(search), change)
    expect(link('?dataset=grid&view=project&project=p', { at: 'branch=wind' })).toBe('?dataset=grid&view=studies&at=branch%3Dwind&mode=new')
    expect(Object.fromEntries(new URLSearchParams(link('?dataset=grid&view=objects&date=2031-01-01&agreed=1&type=x')))).toEqual({ dataset: 'grid', view: 'studies', date: '2031-01-01', agreed: '1', mode: 'new' })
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
    // Also without a project, the study keeps the date of its grid.
    const grid = { date: '2030-06-30', planned: true, projects: [] }
    expect(studies.requestOf({ ...good, grid, study: 'other' })).toMatchObject({ grid, timedData: { study: 'other' } })
  })
  // [utest->dsn~study-origin-grid~1]
  it('tells its grid in words', () => {
    const grids = [null, { date: '2030-06-30', leftOut: ['Wind'] }, { branch: 'p', project: 'Wind' }, { tag: 'v1' }, { branch: 'work' }]
    expect(grids.map((grid) => studies.gridText({ grid }))).toEqual(['', 'grid of 2030-06-30', 'project “Wind”', 'tag v1', 'branch work'])
    expect(grids.map((grid) => studies.leftOutText({ grid }))).toEqual(['', 'without 1 project', '', '', ''])
    expect(studies.leftOutText({ grid: { leftOut: ['a', 'b'] } })).toBe('without 2 projects')
  })
  // [utest->dsn~ui-missing-inputs~3]
  it('has the worst time of a result with missing data, and the loads first', () => {
    const type = (name, count) => ({ type: `http://iec.ch/TC57/CIM100#${name}`, profile: 'SSH', count, objects: [] })
    const report = (more) => ({ isComplete: false, profiles: [], models: [], withoutValues: [], ...more })
    const worst = report({ withoutValues: [type('CurrentLimit', 4), type('Breaker', 1), type('EnergyConsumer', 1)] })
    expect(studies.summaryOfMissing({ reports: [report({ isComplete: true }), report({ withoutValues: [type('Breaker', 1)] }), worst], failed: 0 })).toEqual({ isComplete: false, failed: 0, substitutes: [], times: 2, worst })
    expect(studies.summaryOfMissing({ reports: [report({ isComplete: true })], failed: 1 })).toMatchObject({ isComplete: false, failed: 1, worst: null })
    expect(studies.missingText(worst)).toBe('values of 6 objects')
    expect(studies.sortedTypes(worst.withoutValues).map(({ type }) => type.split('#')[1])).toEqual(['EnergyConsumer', 'Breaker', 'CurrentLimit'])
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

// [utest->dsn~substitutes~1]
it('puts the times with the same values of the master data into one group', () => {
  const at = (hour, ...profiles) => ({ scenarioTime: `2026-01-01T${hour}:00:00Z`, isComplete: true, substitutes: profiles.flatMap((profile) => ['north', 'south'].map((mas) => ({ data: 'x', mas: `http://${mas}`, profile }))) })
  const reports = [at('10', 'SSH'), at('11', 'SSH'), at('12', 'SSH', 'TP'), at('13')]
  expect(studies.substitutesOf(reports)).toEqual([{ times: ['2026-01-01T10:00:00Z', '2026-01-01T11:00:00Z'], all: 4, data: ['SSH of north, south'] },
    { times: ['2026-01-01T12:00:00Z'], all: 4, data: ['SSH of north, south', 'TP of north, south'] }])
  expect(studies.summaryOfMissing({ reports, failed: 0 })).toMatchObject({ isComplete: true, times: 0, substitutes: [{ all: 4 }, { all: 4 }] })
})

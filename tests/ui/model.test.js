import { describe, expect, it } from 'vitest'
import * as model from '../../src/ui/lib/model.js'

const entry = (profile, time, more = {}) => ({
  kind: 'grid', period: false, end: null, missing: [], exchanged: [], ...more,
  data: { data: `cgmes:model:${profile}:north`, profile, mas: 'http://example.org/north', scenarioTime: time, version: '1', edited: false, outdated: false, uses: [], ...more.data },
})

// [utest->dsn~ui-address~1]
describe('the address', () => {
  it('keeps the complete selection', () => {
    const search = '?dataset=grid&view=context&at=branch%3Dwork&scenarioTime=2026-01-01T00%3A30%3A00Z&start=SV&mas=a&mas=b'
    const selection = model.readSelection(search)
    expect(selection).toMatchObject({ dataset: 'grid', view: 'context', at: 'branch=work', start: 'SV', mas: ['a', 'b'], version: '' })
    expect(model.readSelection(model.writeSelection(selection))).toEqual(selection)
    expect(`${model.contextParameters(selection)}`).toBe('branch=work&mas=a&mas=b&scenarioTime=2026-01-01T00%3A30%3A00Z&start=SV')
  })
  // [utest->dsn~study-names~1]
  it('opens a page with its old name', () => {
    expect(model.readSelection('?dataset=grid&view=scenarios')).toEqual(model.readSelection('?dataset=grid&view=studies'))
    expect(model.readSelection('?view=scenarios').view).toBe('studies')
  })
  it('ignores incorrect values', () => {
    expect(model.readSelection('?view=other').view).toBe('start')
    expect(model.versionParameters('')).toEqual([])
    expect(model.versionParameters('other=x')).toEqual([])
    expect(model.versionParameters('tag=a=b')).toEqual([['tag', 'a=b']])
  })
})

// [utest->dsn~ui-overview~2]
describe('the overview', () => {
  it('has one row for each authority and profile, and one column for each time', () => {
    const table = model.overview([entry('SSH', '2026-01-01T01:30:00Z'), entry('SSH', '2026-01-01T00:30:00Z'), entry('EQ', '2026-01-01T00:30:00Z'),
      entry('EQ', '2026-01-01T00:30:00Z', { kind: 'boundary' }), entry('CO', '2026-01-01T00:00:00Z', { period: true })])
    expect(table.times).toEqual(['2026-01-01T00:30:00Z', '2026-01-01T01:30:00Z'])
    expect(table.rows.map((row) => `${row.kind} ${row.profile} ${row.cells.size}`)).toEqual(['grid EQ 1', 'grid SSH 2', 'boundary EQ 1'])
    expect(table.periods).toHaveLength(1)
    expect(table.days).toEqual([])
  })
  it('shows one day if there are too many times', () => {
    const hours = ['01', '02', '03'].flatMap((day) => Array.from({ length: 24 }, (_, hour) => entry('SSH', `2026-01-${day}T${String(hour).padStart(2, '0')}:30:00Z`)))
    expect(model.overview(hours, '', 'UTC')).toMatchObject({ days: ['2026-01-01', '2026-01-02', '2026-01-03'], day: '2026-01-03' })
    expect(model.overview(hours, '2026-01-02', 'UTC').times).toHaveLength(24)
    // The first hour of the day in Brussels is the last hour of the day before in UTC.
    expect(model.overview(hours, '2026-01-02', 'Europe/Brussels').times[0]).toBe('2026-01-01T23:30:00Z')
  })
  it('marks data that needs attention', () => {
    const item = entry('SSH', '', { missing: ['urn:uuid:1'], exchanged: [{ version: '4' }], data: { edited: true, outdated: true, version: null, uses: [{ data: 'eq', outdated: true }, { data: 'x', outdated: false }] } })
    expect(model.marks(item).map((mark) => mark.type)).toEqual(['edited', 'outdated', 'missing'])
    expect(model.marks(item)[1].text).toContain('eq').not.toContain('x')
    expect(model.marks(entry('SV', '', { data: { outdated: true } }))[0].text).toContain('indirectly')
    expect(model.versionLabel(item)).toBe('after 4')
    expect(model.marks(entry('EQ', ''))).toEqual([])
    // The valid boundary takes the place of an unknown one.
    expect(model.marks(entry('EQ', '', { notes: [{ named: 'urn:uuid:2', used: ['bd'] }] }))).toEqual([{ type: 'note', text: expect.stringContaining('urn:uuid:2') }])
    expect(model.versionLabel(entry('EQ', '', { data: { version: null } }))).toBe('new')
  })
})

// [utest->dsn~ui-context~4]
describe('the dependency trees', () => {
  const item = (data, ...uses) => ({ data, uses: uses.map((name) => ({ data: name, outdated: name === 'eq' })) })
  const names = (nodes) => nodes.map((node) => node.item.data + (node.repeated ? '*' : '') + (node.children.length ? `(${names(node.children)})` : '')).join()
  it('starts with the data that nothing uses, and shows each dependency one time', () => {
    expect(names(model.dependencyTrees([item('bd'), item('eq', 'bd'), item('ssh', 'eq'), item('tp', 'ssh'), item('sv', 'tp', 'ssh', 'gone')]))).toBe('sv(tp(ssh(eq(bd))),ssh*)')
  })
  it('also shows data in a circle', () => {
    expect(names(model.dependencyTrees([item('a', 'b'), item('b', 'a')]))).toBe('a(b(a*))')
  })
})

// [utest->dsn~ui-history~1]
it('the history contains commits, imports and exports in one sequence', () => {
  const commits = [{ id: 'c2', time: '2026-01-01T02:00:00Z' }, { id: 'c1', time: '2026-01-01T01:00:00Z' }]
  const exchanged = [{ type: 'EXPORT', time: '2026-01-01T03:00:00Z', revision: 'c2' }, { type: 'IMPORT', time: '2026-01-01T00:59:58Z', revision: 'c1' },
    { type: 'IMPORT', time: '2026-01-01T00:00:00Z', revision: 'other' }]
  const events = model.timeline(entry('EQ', '', { exchanged }), commits)
  expect(events.map((event) => event.type + (event.beside ? ' beside' : ''))).toEqual(['export', 'commit', 'import', 'commit', 'import beside'])
})

it('shows short texts', () => {
  expect(model.showAuthority('http://belgovia.bo/CGMES')).toBe('belgovia.bo/CGMES')
})

// [utest->dsn~ui-local-time~2]
it('shows times in the time zone of the user', () => {
  expect(model.showTime('2026-01-01T00:30:00Z', 'UTC')).toBe('2026-01-01 00:30')
  expect(model.showTime('2026-07-01T23:30:15.123Z', 'Europe/Brussels')).toBe('2026-07-02 01:30:15')
  // This hour occurs two times. Only the offset is different.
  expect(['2026-10-25T00:30:00Z', '2026-10-25T01:30:00Z'].map((time) => model.showTime(time, 'Europe/Brussels'))).toEqual(['2026-10-25 02:30 +02:00', '2026-10-25 02:30 +01:00'])
  expect(['2026-10-24T23:30:00Z', '2026-10-25T02:30:00Z'].map((time) => model.showTime(time, 'Europe/Brussels'))).toEqual(['2026-10-25 01:30', '2026-10-25 03:30'])
  expect(model.showTime(null)).toBe('')
  // The page shows the time zone one time. A detail has the difference from UTC.
  expect([model.zoneName('America/New_York'), model.showFullTime('2026-07-01T23:30:00Z', 'Europe/Brussels'), model.showFullTime('2026-07-01T23:30:00Z', 'UTC')]).toEqual(['America/New York', '2026-07-02 01:30 +02:00', '2026-07-01 23:30 UTC'])
})

// [utest->dsn~ui-types~3]
it('uses the newest scenario time if the user selected none', () => {
  const selection = model.readSelection('')
  const entries = [entry('SSH', '2026-01-01T01:30:00Z'), entry('SSH', '2026-01-01T00:30:00Z')]
  expect(model.withTime(selection, entries).scenarioTime).toBe('2026-01-01T01:30:00Z')
  expect(model.withTime(selection, entries.slice(1)).scenarioTime).toBe('')
  // The newest time of a different authority is not important.
  const grid = (mas, scenarioTime) => ({ kind: 'grid', period: false, data: { mas, scenarioTime } })
  expect(model.withTime({ ...selection, mas: ['a'] }, [grid('a', '1'), grid('a', '2'), grid('b', '3')]).scenarioTime).toBe('2')
  expect(model.withTime({ ...selection, scenarioTime: 'x' }, entries).scenarioTime).toBe('x')
})

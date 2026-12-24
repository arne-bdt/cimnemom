import { describe, expect, it } from 'vitest'
import * as model from '../../src/nmm/resources/static/model.js'

const entry = (profile, time, more = {}) => ({
  kind: 'grid', period: false, end: null, missing: [], exchanged: [], ...more,
  data: { data: `cgmes:model:${profile}:north`, profile, mas: 'http://example.org/north', scenarioTime: time, version: '1', edited: false, uses: [], ...more.data },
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
  it('ignores incorrect values', () => {
    expect(model.readSelection('?view=other').view).toBe('overview')
    expect(model.versionParameters('')).toEqual([])
    expect(model.versionParameters('other=x')).toEqual([])
    expect(model.versionParameters('tag=a=b')).toEqual([['tag', 'a=b']])
  })
})

// [utest->dsn~ui-overview~1]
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
    expect(model.overview(hours)).toMatchObject({ days: ['2026-01-01', '2026-01-02', '2026-01-03'], day: '2026-01-03' })
    expect(model.overview(hours, '2026-01-02').times).toHaveLength(24)
  })
  it('finds data that depends on outdated data', () => {
    const items = [{ data: 'sv', uses: [{ data: 'tp' }] }, { data: 'tp', uses: [{ data: 'ssh', outdated: true }] }, { data: 'ssh', uses: [] }]
    expect([...model.findOutdated(items)].sort()).toEqual(['sv', 'tp'])
    expect(model.marks(entry('SV', '', { data: { data: 'sv' } }), new Set(['sv'])).map((mark) => mark.type)).toEqual(['outdated'])
  })
  it('marks data that needs attention', () => {
    const item = entry('SSH', '', { missing: ['urn:uuid:1'], exchanged: [{ version: '4' }], data: { edited: true, version: null, uses: [{ data: 'eq', outdated: true }, { data: 'x', outdated: false }] } })
    expect(model.marks(item).map((mark) => mark.type)).toEqual(['edited', 'outdated', 'missing'])
    expect(model.marks(item)[1].text).toContain('eq').not.toContain('x')
    expect(model.versionLabel(item)).toBe('after 4')
    expect(model.marks(entry('EQ', ''))).toEqual([])
    expect(model.versionLabel(entry('EQ', '', { data: { version: null } }))).toBe('new')
  })
})

// [utest->dsn~ui-context~1]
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
  expect(model.showTime('2026-01-01T00:30:00Z')).toBe('2026-01-01 00:30 UTC')
  expect(model.showTime('2026-01-01T00:30:15.123Z')).toBe('2026-01-01 00:30:15 UTC')
  expect(model.showTime(null)).toBe('')
  expect(model.showAuthority('http://belgovia.bo/CGMES')).toBe('belgovia.bo/CGMES')
})

import { describe, expect, it } from 'vitest'
import { axisOf } from '../../src/ui/lib/criticaltimes.js'
import * as results from '../../src/ui/lib/resultseries.js'

const ZONE = 'Europe/Brussels'
const from = (start, count, minutes) => Array.from({ length: count }, (_, i) => new Date(Date.parse(start) + i * minutes * 60e3).toISOString().replace('.000', ''))
/** The answer of the reader for one time: a line, a transformer, and a voltage level of 380 kV. */
const found = (line = 40, { trafo = 20, voltage = 400, more = [], ...change } = {}) => ({ problem: '', loadings: [['line', line, 'A', 1000], ['trafo', trafo, 'MVA', 200], ...more].filter(([, percent]) => percent !== null).map(([object, percent, unit, limit]) => ({ object, percent, unit, limit, value: percent * limit / 100 })),
  voltages: [{ object: 'level', nominal: 380, low: 370, high: 410, lowest: voltage, highest: voltage }], losses: line / 10, withoutFlow: 0, hasFlows: true, leftOut: [], limited: new Set(['line', 'trafo', 'level']), limitedLevels: new Set(['level']), notCompared: new Map(), atBorder: 0, isPartial: false, hasEquipment: true, missing: [], sources: ['a'], ...change })
const NONE = { problem: 'There are no results of a power flow (SV).' }
function seriesOf(times, answers) {
  const series = results.makeSeries(times)
  answers.forEach((answer, i) => answer && results.addTime(series, i, answer))
  return series
}
const summary = (series, range = [...series.times.keys()]) => results.summaryOf(series, range, axisOf(series.times))
const rowOf = ({ rows }, name) => rows.find(({ object }) => object === name)

// [utest->dsn~ui-results-data~1]
describe('the series of the results', () => {
  it('keeps each value with its limit', () => {
    const series = seriesOf(['t'], [found(62.5, { voltage: 360 })])
    expect(results.valueAt(series, 0, 0)).toMatchObject({ percent: 62.5, limit: 1000, value: 625, unit: 'A', level: results.GOOD, isVoltage: false })
    const level = results.valueAt(series, 2, 0)
    expect(level).toMatchObject({ limit: 370, unit: 'kV', level: results.OVER, isVoltage: true, isLow: true })
    expect(level.value).toBeCloseTo(360, 3)
  })
  it('compares the exact value, not the stored one', () => {
    const levelAt = (percent) => results.valueAt(seriesOf(['t'], [found(percent)]), 0, 0).level
    expect([79.999999999, 80, 100, 100.000000001].map(levelAt)).toEqual([results.GOOD, results.NEAR, results.NEAR, results.OVER])
    expect(results.valueAt(seriesOf(['t'], [found(1, { voltage: 410 })]), 2, 0).level).toBe(results.GOOD)
    expect(results.valueAt(seriesOf(['t'], [found(1, { voltage: 410.0000001 })]), 2, 0)).toMatchObject({ level: results.OVER, isLow: false })
  })
  it('uses the side of a voltage that is nearest to its limit, and the nominal voltage without a limit', () => {
    const at = (voltage) => results.valueAt(seriesOf(['t'], [found(1, { voltages: [{ object: 'level', nominal: 380, ...voltage }], limitedLevels: new Set() })]), 2, 0)
    expect(at({ low: 370, high: 410, lowest: 360, highest: 415 })).toMatchObject({ isLow: true })
    const free = at({ lowest: 379, highest: 400 })
    expect(free).toMatchObject({ isFree: true, limit: 380, level: 0 })
    expect(free.value).toBeCloseTo(400, 3)
  })
  it('has an object without a value as "not compared", and an object out of service as good', () => {
    const series = seriesOf(['t'], [found(null, { trafo: null, notCompared: new Map([['trafo', false]]) })])
    const at = (name) => results.valueAt(series, series.index.get(name), 0)
    expect(at('line')).toMatchObject({ percent: 0, level: results.GOOD, isUnknown: false })
    expect(at('trafo')).toMatchObject({ isUnknown: true, hasValue: false })
    expect(results.valueAt(series, 0, 5)).toBeNull()
  })
})

// [utest->dsn~ui-results-layout~1]
describe('the summary of a period', () => {
  const quarters = from('2030-01-14T23:00:00Z', 96, 15)
  it('counts hours from the length of each time', () => {
    const series = seriesOf(quarters, quarters.map((_, i) => found(i >= 70 && i < 73 ? 112 : 50, { losses: i })))
    const all = summary(series)
    expect(all).toMatchObject({ hasHours: true, hours: { violated: 0.75, solved: 24 }, violated: [70, 71, 72], worst: 70, highest: { percent: 112, time: 70 }, losses: { value: 95, time: 95 }, isComplete: true })
    expect(rowOf(all, 'line')).toMatchObject({ duration: 0.75, level: results.OVER, time: 70 })
    expect(results.verdictOf(all, true)).toMatchObject({ kind: 'missing', sign: '✖', text: 'Limits violated for 0.75 of 24 h' })
  })
  it('counts times if they have no known length', () => {
    const times = ['2030-01-01T00:00:00Z', '2030-02-01T00:00:00Z', '2030-05-01T00:00:00Z']
    const all = summary(seriesOf(times, [found(), found(101), found()]))
    expect(all.hasHours).toBe(false)
    expect(results.verdictOf(all, true).text).toBe('Limits violated at 1 of 3 times')
  })
  it('never tells that all limits are satisfied if something is unknown', () => {
    const textOf = (...answers) => results.verdictOf(summary(seriesOf(quarters.slice(0, answers.length), answers)), answers.length > 1).text
    expect(textOf(found())).toBe('No violated limit')
    expect(textOf(found(101))).toBe('Limits violated')
    for (const change of [{ isPartial: true }, { leftOut: [{ data: 'x' }] }, { notCompared: new Map([['line', false]]) }]) expect(textOf(found(40, change))).toBe('No violated limit found')
    expect(textOf(found(), NONE)).toBe('No violated limit found')
    expect(textOf(NONE, NONE)).toBe('No usable results')
    expect(textOf(found(40, { limited: new Set() }))).toBe('No limits to compare')
    expect(textOf(found(101), NONE)).toBe('Limits violated for ≥ 0.25 of 0.25 h')
  })
  it('knows nothing about an object at a time without the data of its authority', () => {
    // The second authority has a result only each hour. At the other times, its equipment is not in the context at all.
    const both = found(40, { sources: ['a', 'b'] })
    const one = found(40, { trafo: null, limited: new Set(['line', 'level']) })
    const all = summary(seriesOf(quarters.slice(0, 8), [both, one, one, one, both, one, one, one]))
    expect(all).toMatchObject({ isComplete: false, unknownCount: 1, limitedCount: 3, absent: [{ authority: 'b', times: [1, 2, 3, 5, 6, 7] }], unusual: [1, 2, 3, 5, 6, 7], uncertain: [1, 2, 3, 5, 6, 7] })
    expect(results.verdictOf(all, true).text).toBe('No violated limit found')
    expect(results.groupsOf(all).unknown.map(({ object }) => object)).toEqual(['trafo'])
  })
  it('does not miss an authority if a common result contains its values', () => {
    const all = summary(seriesOf(quarters.slice(0, 2), [found(40, { sources: ['a', 'b'] }), found(40, { sources: ['common'] })]))
    expect(all).toMatchObject({ isComplete: true, absent: [], unusual: [] })
    // The page already tells the times with results that are not up to date.
    const old = summary(seriesOf(quarters.slice(0, 2), [found(40, { sources: ['a', 'b'] }), found(40, { trafo: null, notCompared: new Set(['trafo']), leftOut: [{ data: 'cgmes:model:SV:b:t' }] })]))
    expect(old).toMatchObject({ isComplete: false, absent: [], leftOut: [1] })
  })
  it('never tells that all limits are satisfied if one of the times has no limits or no equipment', () => {
    const none = { loadings: [], voltages: [], limited: new Set(), limitedLevels: new Set() }
    const all = summary(seriesOf(quarters.slice(0, 3), [found(), found(40, none), found(40, { ...none, hasFlows: false, hasEquipment: false, missing: ['urn:eq'] })]))
    expect(all).toMatchObject({ isComplete: false, withoutLimits: [1], withoutEquipment: [2], withoutFlows: [], uncertain: [1, 2] })
    expect(results.verdictOf(all, true).text).toBe('No violated limit found')
    // A grid without any limit has a text of its own.
    expect(summary(seriesOf(quarters.slice(0, 1), [found(40, none)])).withoutLimits).toEqual([])
  })
  it('names only the times with more unknown objects than usual', () => {
    const without = (...names) => found(40, { notCompared: new Set(names) })
    const all = summary(seriesOf(quarters.slice(0, 4), [without('level'), without('level', 'trafo'), without('level'), without('level', 'line')]))
    expect(all).toMatchObject({ unusual: [1, 3], unknownCount: 3, limitedCount: 3 })
    expect([...all.unknownAt.values()]).toEqual([1, 2, 1, 2])
  })
  it('finds the worst time: the highest overload, then the number of violations', () => {
    const worst = (...answers) => summary(seriesOf(quarters.slice(0, answers.length), answers)).worst
    expect(worst(found(50), found(90), found(40))).toBe(1)
    expect(worst(found(99), found(40, { voltage: 430 }))).toBe(1)
    expect(worst(found(120), found(104, { voltage: 430 }))).toBe(0)
    expect(worst(NONE, found(10))).toBe(1)
    expect(worst(NONE, NONE)).toBe(0)
  })
  it('only counts the times of its range, and ignores a time that is not there yet', () => {
    const series = seriesOf(quarters.slice(0, 4), [found(120), null, found(30), found(130)])
    expect(summary(series, [1, 2])).toMatchObject({ solved: [2], violated: [], highest: { percent: 30 } })
  })
})

// [utest->dsn~ui-results-table~1]
describe('the rows of the table', () => {
  const times = from('2030-01-15T00:00:00Z', 2, 60)
  const series = seriesOf(times, [found(85, { voltage: 420, more: [['b 10', 130, 'A', 100], ['b 9', 101, 'A', 100]] }), found(30, { notCompared: new Map([['trafo', false]]), more: [['b 9', 102, 'A', 100]] })])
  const groups = results.groupsOf(summary(series))
  const names = (rows) => rows.map(({ object }) => object)
  it('are in groups', () => {
    expect(Object.fromEntries(Object.entries(groups).map(([name, rows]) => [name, names(rows).sort()]))).toEqual({ over: ['b 10', 'b 9', 'level'], near: ['line'], unknown: ['b 10', 'trafo'], all: ['b 10', 'b 9', 'level', 'line', 'trafo'] })
    expect([results.usualGroup(groups), results.usualGroup({ over: [], near: [1] }), results.usualGroup({ over: [], near: [] })]).toEqual(['over', 'near', ''])
  })
  it('have the loadings first, and the worst one of them first', () => {
    expect(names(results.sortedRows(groups, 'over'))).toEqual(['b 10', 'b 9', 'level'])
    expect(names(results.sortedRows(groups, 'over', 'name', (object) => object))).toEqual(['b 9', 'b 10', 'level'])
    expect(names(results.sortedRows(groups, 'over', 'duration'))).toEqual(['b 9', 'b 10', 'level'])
    expect(names(results.sortedRows(groups, ''))).toEqual(['b 10', 'b 9', 'line', 'trafo'])
  })
  it('do not call a voltage level without a limit "not compared"', () => {
    const free = found(50, { voltages: [{ object: 'level', nominal: 380, lowest: 400, highest: 400 }], limited: new Set(['line', 'trafo']), limitedLevels: new Set() })
    const levels = summary(seriesOf(times, [free, found(50, { voltages: [], limited: new Set(['line', 'trafo']), limitedLevels: new Set() })]))
    expect(levels.isComplete).toBe(true)
    expect(rowOf(levels, 'level')).toMatchObject({ isFree: true, hasLimit: false, unknown: 0 })
  })
  it('have the objects without a value at the end, after the voltages', () => {
    const all = results.groupsOf(summary(seriesOf(times, [found(50, { trafo: null, notCompared: new Map([['trafo', false]]) }), NONE])))
    expect(names(results.sortedRows(all, 'all'))).toEqual(['line', 'level', 'trafo'])
  })
  it('do not call an object "not compared" only because a time has no result', () => {
    expect(results.groupsOf(summary(seriesOf(times, [found(), NONE]))).unknown).toEqual([])
  })
})

// [utest->dsn~ui-results-table~1]
describe('the columns of the table', () => {
  const columns = (times, isHours) => results.columnsOf(axisOf(times), [...times.keys()], isHours, ZONE)
  it('are hours of the clock with their quarters', () => {
    const day = columns(from('2030-01-14T23:00:00Z', 96, 15), true)
    expect(day).toHaveLength(24)
    expect([day[0], day[23]].map(({ clock, indexes }) => [clock, indexes])).toEqual([['00', [0, 1, 2, 3]], ['23', [92, 93, 94, 95]]])
    expect(results.daysOf(day)).toEqual([{ day: '2030-01-15', span: 24 }])
  })
  it('tell the two equal hours of a day with 25 hours apart', () => {
    const day = columns(from('2030-10-26T22:00:00Z', 100, 15), true)
    expect(day).toHaveLength(25)
    expect(day.map(({ clock }) => clock).slice(1, 5)).toEqual(['01', '02', '02', '03'])
    expect(day[2].offset).not.toBe(day[3].offset)
    expect(day[2].offset).toMatch(/02/)
    expect(new Set(day.map(({ key }) => key)).size).toBe(25)
  })
  it('have no column for the hour that a day with 23 hours does not have', () => {
    const day = columns(from('2030-03-30T23:00:00Z', 92, 15), true)
    expect(day).toHaveLength(23)
    expect(day.map(({ clock }) => clock).slice(0, 4)).toEqual(['00', '01', '03', '04'])
    expect(day.some(({ hasGap }) => hasGap)).toBe(false)
  })
  it('show a gap only where a time is absent, and no time that does not exist', () => {
    const times = ['00:00', '01:00', '02:00', '06:00', '06:15', '06:30', '12:00', '18:00', '19:00'].map((clock) => `2030-01-15T${clock}:00Z`)
    const found = columns(times, false)
    expect(found).toHaveLength(9)
    expect(found.flatMap(({ hasGap }, i) => hasGap ? [i] : [])).toContain(3)
    expect(results.hasParts(times, ZONE)).toBe(true)
    expect(columns(times, true)).toHaveLength(7)
  })
  it('do not show gaps between times that are far apart', () => {
    const found = columns(['2030-01-01T00:00:00Z', '2030-02-01T00:00:00Z'], false)
    expect(found.map(({ hasGap }) => hasGap)).toEqual([false, false])
    expect(results.daysOf(found)).toHaveLength(2)
  })
  it('know quarter hours', () => {
    expect([15, 30, 60].map((step) => results.isQuarters(axisOf(from('2030-01-01T00:00:00Z', 8, step))))).toEqual([true, false, false])
    expect(results.hasParts(from('2030-01-01T00:00:00Z', 24, 60), ZONE)).toBe(false)
  })
})

// [utest->dsn~ui-results-table~1]
describe('a cell of the table', () => {
  const times = from('2030-01-15T00:00:00Z', 4, 15)
  const cell = (answers, name = 'line', indexes = [...answers.keys()]) => { const series = seriesOf(times, answers); return results.cellOf(series, series.index.get(name), indexes) }
  it('has the worst value of the hour', () => {
    expect(cell([found(50), found(104.4), found(82), found(60)])).toMatchObject({ kind: 'over', text: '104', index: 1, isUnknown: false })
    expect(cell([found(50), found(82)])).toMatchObject({ kind: 'near', text: '82', index: 1 })
  })
  it('keeps a violation if a different quarter hour is unknown, and never shows an incomplete hour as good', () => {
    expect(cell([found(50), NONE])).toMatchObject({ kind: 'unknown', text: '50' })
    expect(cell([found(85), NONE])).toMatchObject({ kind: 'unknown', text: '85' })
    const over = cell([found(120), NONE])
    expect(over).toMatchObject({ kind: 'over', isUnknown: true })
    expect(results.wordOf(over)).toBe('limit violated, not completely compared')
  })
  it('tells an absent result from a value that is not compared', () => {
    expect(cell([found(50), NONE], 'line', [1])).toMatchObject({ kind: 'none', text: '' })
    expect(cell([found(50, { trafo: null, notCompared: new Map([['trafo', false]]) })], 'trafo')).toMatchObject({ kind: 'unknown', text: '' })
  })
  it('shows a voltage in kV, with a word for its side', () => {
    const [high, low] = [cell([found(1, { voltage: 421 })], 'level'), cell([found(1, { voltage: 350 })], 'level')]
    expect([high, low].map((item) => [item.text, results.wordOf(item), results.longText(item)])).toEqual([['421', 'voltage too high', '421.0 kV'], ['350', 'voltage too low', '350.0 kV']])
  })
  it('tells a time that the page did not read yet from a time without a result', () => {
    expect(cell([found(50), null, found(50)])).toMatchObject({ kind: 'pending', text: '' })
    expect(results.wordOf(cell([null, found(50)], 'line', [0]))).toBe('not read yet')
    expect(cell([found(120), null])).toMatchObject({ kind: 'over', text: '120' })
  })
  it('tells if a voltage is too low at one node and too high at a different one', () => {
    const level = (lowest, highest) => cell([found(1, { voltages: [{ object: 'level', nominal: 380, low: 370, high: 410, lowest, highest }] })], 'level')
    expect([level(340, 420), level(369, 460), level(340, 400)].map((item) => [results.wordOf(item), results.arrowOf(item)])).toEqual([['voltage too low, and too high at a different node', '▼▲'], ['voltage too high, and too low at a different node', '▲▼'], ['voltage too low', '▼']])
  })
  it('tells that a known value is not complete', () => {
    expect(results.wordOf(cell([found(50, { notCompared: new Set(['line']) })]))).toBe('not completely compared')
  })
  it('shows a violation above 100 as a violation, also if the number is rounded', () => {
    const almost = cell([found(100.04)])
    expect([almost.kind, almost.text, results.longText(almost)]).toEqual(['over', '100', '100.0 %'])
  })
})

// [utest->dsn~ui-results-table~1]
describe('the periods of an object', () => {
  const times = from('2030-01-15T15:00:00Z', 20, 15)
  const story = (answers, name = 'line') => { const series = seriesOf(times, answers); return results.storyOf(series, axisOf(times), rowOf(summary(series), name), '2030-01-15', ZONE) }
  it('tell the start, the end and the worst value', () => {
    expect(story(times.map((_, i) => found(i === 9 ? 112 : i >= 3 && i < 16 ? 103 : 60)))).toBe('highest 112.0 % at 18:15, limit violated 16:45 to 20:00')
    expect(story(times.map((_, i) => i === 2 ? NONE : found(i % 4 ? 60 : 105, { voltage: 360 })), 'line')).toBe('highest 105.0 % at 16:00, limit violated 16:00 to 16:15, 17:00 to 17:15, 18:00 to 18:15 and in 2 more periods, not known at 1 time')
    expect(story(times.map(() => found(60, { voltage: 360 })), 'level')).toBe('lowest 360.0 kV at 16:00, limit violated 16:00 to 21:00')
  })
  it('never tell that a limit is satisfied if a time is unknown', () => {
    expect(story(times.map(() => found(60)))).toBe('highest 60.0 % at 16:00, no violated limit')
    expect(story(times.map((_, i) => i ? found(60) : NONE))).toBe('highest 60.0 % at 16:15, no violated limit found, not known at 1 time')
  })
})

// [utest->dsn~ui-results-layout~1]
describe('one time', () => {
  it('has the objects without a complete value in a count of their own', () => {
    const series = seriesOf(['t', 'u'], [found(85, { trafo: 30, notCompared: new Set(['line', 'trafo']), more: [['b', 105, 'A', 1]] }), NONE])
    expect(results.unknownCountAt(series, 0)).toBe(2)
    expect(results.unknownCountAt(series, 1)).toBe(0)
    expect(results.rangesAt(series, 0).map(({ count }) => count)).toEqual([0, 0, 0, 1])
  })
  it('has the violations first, and a count for each range', () => {
    const series = seriesOf(['t'], [found(85, { voltage: 415, more: [['b', 100, 'A', 1], ['c', 105, 'A', 1]] })])
    expect(results.problemsAt(series, 0).map(({ object }) => object)).toEqual(['c', 'level', 'b', 'line', 'trafo'])
    expect(results.rangesAt(series, 0).map(({ text, count, isBad }) => [text, count, isBad])).toEqual([['below 50 %', 1, false], ['50 to 80 %', 0, false], ['80 to 100 %', 2, false], ['above 100 %', 1, true]])
  })
})

// [utest->dsn~ui-results-layout~1]
describe('the parts of a long period', () => {
  it('are days of the clock, and the selected time decides', () => {
    const week = from('2030-01-14T23:00:00Z', 672, 15)
    const parts = results.partsOf(week, 100, ZONE)
    expect(parts.map(({ key, times }) => [key, times.length])).toEqual(Array.from({ length: 7 }, (_, i) => [`2030-01-${15 + i}`, 96]))
    expect(results.partWith(parts, week[200]).key).toBe('2030-01-17')
    expect(results.partWith(parts, 'other').key).toBe('2030-01-15')
  })
  it('is only one part if the times are not too many, also with 25 hours', () => {
    expect(results.partsOf(from('2030-10-26T22:00:00Z', 100, 15), 100, ZONE)).toHaveLength(1)
    expect(results.partsOf([''], 100, ZONE)).toEqual([{ key: '', times: [''], text: '' }])
  })
  it('are numbers of times if a day has too many of them, or only one', () => {
    const sizes = (times) => results.partsOf(times, 100, ZONE).map(({ times: own }) => own.length)
    expect(sizes(from('2030-01-14T23:00:00Z', 288, 5))).toEqual([100, 100, 88])
    expect(sizes(from('2030-01-14T23:00:00Z', 250, 1440))).toEqual([100, 100, 50])
    const keys = results.partsOf(from('2030-01-14T23:00:00Z', 288, 5), 100, ZONE).map(({ key }) => key)
    expect(new Set(keys).size).toBe(3)
  })
  it('are necessary if the values need too much memory', () => {
    expect([results.isTooLarge(7000, 672, 5e6), results.isTooLarge(7500, 672, 5e6)]).toEqual([false, true])
  })
})

// [utest->dsn~ui-results-table~1]
describe('the curve', () => {
  it('has steps, and it stops at a gap and at a time without a value', () => {
    const points = [[0, 50], [10, 100], [20, null], [30, 25], [48, 25, true]].map(([x, value, hasGap = false]) => ({ x, width: 10, value, hasGap }))
    expect(results.curveOf(points, 100, 80)).toBe('M0 40H10V0H20M30 60H40M48 60H58')
  })
})

import { describe, expect, it } from 'vitest'
import * as critical from '../../src/ui/lib/criticaltimes.js'

const MINUTE = 60_000
const ZONE = 'Europe/Brussels'
const START = Date.parse('2030-01-01T00:00:00Z')
/** The minutes that each time counts. The parameters are the minutes after the start. */
const lengths = (...minutes) => critical.lengthsOf(minutes.map((minute) => START + minute * MINUTE)).map((length) => length === null ? null : length / MINUTE)
const problem = (object, percent, change) => ({ object, name: object, kind: 'OVERLOAD', percent, value: percent, limit: 100, unit: 'A', permittedSeconds: null, ...change })
const iso = (time) => new Date(time).toISOString().replace('.000Z', 'Z')
/** @param problems the violated limits, or a text for a failure, or null for a time that nobody calculated */
function run(time, problems, loading, count = problems?.length) {
  const scenarioTime = typeof time === 'number' ? iso(START + time * MINUTE) : time
  if (problems === null) return { id: scenarioTime, scenarioTime, status: 'WAITING' }
  if (typeof problems === 'string') return { id: scenarioTime, scenarioTime, status: 'FAILED', problem: problems }
  const values = [...count === undefined ? [] : [{ name: 'Violated limits', value: `${count}` }], ...loading === undefined ? [] : [{ name: 'Highest loading', value: `${loading}`, unit: '%' }]]
  return { id: scenarioTime, scenarioTime, status: 'DONE', result: { converged: true, values, violations: problems } }
}
const periods = ({ objects }, name = 'a') => objects.find((item) => item.name === name).periods.map((period) => [critical.periodText(period, '2030-01-01', 'UTC'), period.percent])

// [utest->dsn~ui-state~1]
describe('a list that is not complete', () => {
  it('gives no certain duration, also if it is short', () => {
    const runs = [run(0, [problem('a', 110)], 110), run(60, [problem('b', 120)], 120), run(120, [], 90)]
    runs[1].result.isShort = true
    // Without a violated limit, the last time has no list.
    runs[2].result = { converged: true, isShort: true, values: [] }
    const { isShort, objects, solved, unexamined } = critical.criticalTimes(runs)
    expect([isShort, solved, unexamined.length]).toEqual([true, 2, 1])
    expect(objects.map((item) => [item.name, critical.durationOf(item)])).toEqual([['b', '≥ 1'], ['a', '≥ 1']])
  })
})

// [utest->dsn~ui-critical-times~1]
describe('the length of each time', () => {
  it('is the distance to the next time', () => {
    expect(lengths(0, 60, 120)).toEqual([60, 60, 60])
    expect(lengths(0, 15, 30)).toEqual([15, 15, 15])
    expect(lengths(0, 60)).toEqual([60, 60])
  })
  it('can be different in one study', () => {
    expect(lengths(0, 60, 120, 135, 150)).toEqual([60, 60, 15, 15, 15])
    expect(lengths(0, 15, 30, 90, 150)).toEqual([15, 15, 60, 60, 60])
  })
  it('does not count the hours that are missing', () => {
    expect(lengths(0, 60, 120, 600, 660)).toEqual([60, 60, 60, 60, 60])
    // Two gaps after each other
    expect(lengths(0, 60, 300, 600, 660)).toEqual([60, 60, 60, 60, 60])
    // Quarter hours with a missing time, and then hours
    expect(lengths(0, 15, 45, 60)).toEqual([15, 15, 15, 15])
    expect(lengths(0, 15, 600, 660, 720)).toEqual([15, 15, 60, 60, 60])
    // One hour between quarter hours: three times are missing.
    expect(lengths(0, 15, 30, 90, 105)).toEqual([15, 15, 15, 15, 15])
  })
  it('is not known if all times are far apart, or if there is only one', () => {
    expect(lengths(0, 540)).toEqual([null, null])
    expect(lengths(0)).toEqual([null])
    // A time before the first known length
    expect(lengths(0, 600, 615)).toEqual([15, 15, 15])
  })
  it('counts 23 and 25 hours for the days with a change of the clocks', () => {
    const day = (from, until) => { const times = []; for (let time = Date.parse(from); time < Date.parse(until); time += 60 * MINUTE) times.push(run(iso(time), [problem('a', 110)], 110)); return critical.criticalTimes(times) }
    const [spring, autumn] = [day('2030-03-30T23:00:00Z', '2030-03-31T22:00:00Z'), day('2030-10-26T22:00:00Z', '2030-10-27T23:00:00Z')]
    expect([spring, autumn].map(({ violated, solved, gaps }) => [violated, solved, gaps.length])).toEqual([[23, 23, 0], [25, 25, 0]])
    expect(autumn.objects[0].periods).toHaveLength(1)
    expect(critical.periodText(autumn.objects[0].periods[0], '2030-10-27', ZONE)).toBe('00:00 to 24:00')
    expect(critical.commonDay(autumn.times, ZONE)).toBe('2030-10-27')
    // The repeated hour has its difference from UTC.
    expect(critical.periodText({ from: '2030-10-27T00:00:00Z', until: '2030-10-27T01:00:00Z' }, '2030-10-27', ZONE)).toBe('02:00 +02:00 to 02:00 +01:00')
    expect(critical.ticksOf(autumn.times, 25, ZONE).map(({ clock }) => clock)).toHaveLength(24)
  })
})

// [utest->dsn~ui-critical-times~1]
describe('the critical times', () => {
  it('do not exist for one time or without a result', () => {
    expect([[run(0, [], 80)], [run(0, 'x'), run(60, null)], []].map(critical.criticalTimes)).toEqual([null, null, null])
  })
  it('join the times with the same violated limit', () => {
    const found = critical.criticalTimes([run(0, [problem('a', 105)], 105), run(15, [problem('a', 112), problem('b', 101)], 112), run(30, [], 90), run(45, [problem('a', 103)], 103)])
    expect(periods(found)).toEqual([['00:00 to 00:30', 112], ['00:45 to 01:00', 103]])
    expect(found.objects.map((item) => [item.name, item.time, critical.durationOf(item)])).toEqual([['a', '2030-01-01T00:15:00Z', '0.75'], ['b', '2030-01-01T00:15:00Z', '0.25']])
    expect([found.violated, found.solved, found.worst.time, found.highest.loading]).toEqual([0.75, 1, '2030-01-01T00:15:00Z', 112])
    expect(found.times.map(({ x, width }) => [x, width])).toEqual([[0, 25], [25, 25], [50, 25], [75, 25]])
  })
  it('the largest difference from the limit is the worst voltage', () => {
    const low = (percent) => problem('v', percent, { kind: 'LOW_VOLTAGE', unit: 'kV' })
    expect(periods(critical.criticalTimes([run(0, [low(94)]), run(60, [low(90)]), run(120, [low(95)])]), 'v')).toEqual([['00:00 to 03:00', 90]])
  })
  it('stop at a time without a result and at missing times', () => {
    const found = critical.criticalTimes([run(0, [problem('a', 105)], 105), run(60, 'No solution.'), run(120, [problem('a', 106)], 106), run(180, [problem('a', 107)], 107), run(600, [problem('a', 108)], 108), run(660, null)])
    expect(periods(found)).toEqual([['00:00 to 01:00', 105], ['02:00 to 04:00', 107], ['10:00 to 11:00', 108]])
    expect([found.violated, found.solved]).toEqual([4, 4])
    expect(found.failed.map((item) => [critical.periodText(item, '2030-01-01', 'UTC'), item.reason])).toEqual([['01:00 to 02:00', 'No solution.']])
    expect(found.open.map((item) => critical.periodText(item, '2030-01-01', 'UTC'))).toEqual(['11:00 to 12:00'])
    expect(found.gaps.map((item) => critical.periodText(item, '2030-01-01', 'UTC'))).toEqual(['04:00 to 10:00'])
    // The line has a part for each of the three periods with values.
    expect(critical.linePath(found.times, 120).match(/M/g)).toHaveLength(3)
    // Different reasons are different periods.
    expect(critical.criticalTimes([run(0, [], 5), run(60, 'x'), run(120, 'x'), run(180, 'y')]).failed.map(({ reason, times }) => [reason, times.length])).toEqual([['x', 2], ['y', 1]])
  })
  it('count a result that the service did not store, and tell this', () => {
    const found = critical.criticalTimes([run(0, [], 80), { ...run(60, [problem('a', 105)], 105), status: 'FAILED', problem: 'The storage failed.' }])
    expect([found.solved, found.violated, found.failed]).toEqual([2, 1, []])
    expect(found.unstored.map((item) => [critical.periodText(item, '2030-01-01', 'UTC'), item.reason])).toEqual([['01:00 to 02:00', 'The storage failed.']])
  })
  it('tell the number of times if they are far apart', () => {
    const found = critical.criticalTimes([run(0, [problem('a', 105)], 105), run(540, [problem('a', 109)], 109), run(1440, [], 60)])
    expect(periods(found)).toEqual([['00:00', 105], ['09:00', 109]])
    expect([found.hasHours, found.gaps, critical.durationOf(found.objects[0])]).toEqual([false, [], '2'])
    expect(critical.figuresOfTimes({ request: {}, runs: found.times.map((time) => time.run) }, found)[2]).toMatchObject({ name: 'Times with a violated limit', unit: '', value: '2', all: '3' })
  })
  it('tell that a list is not complete', () => {
    const found = critical.criticalTimes([run(0, [problem('a', 105)], 105), run(60, [problem('b', 130)], 130, 51), run(120, [problem('a', 105)], 105)])
    expect(found.isShort).toBe(true)
    const [b, a] = found.objects
    expect([a, b].map((item) => [item.unknown.length, critical.durationOf(item)])).toEqual([[1, '≥ 2'], [0, '1']])
    // Exactly 50 violated limits are a complete list if the module tells the same number.
    const many = Array.from({ length: 50 }, (_, i) => problem(`o${i}`, 101 + i))
    const other = run(60, [], 80)
    expect([critical.criticalTimes([run(0, many, 150), other]), critical.criticalTimes([run(0, many, 150, 51), other]), critical.criticalTimes([{ ...run(0, many), result: { converged: true, values: [], violations: many } }, other])].map(({ isShort }) => isShort)).toEqual([false, true, true])
    expect(critical.figuresOfTimes({ request: {}, runs: found.times.map((time) => time.run) }, found).map(({ name, value }) => [name, value])).toEqual([['Highest loading', '130'], ['Objects with a violated limit', '≥ 2'], ['Duration of violated limits', '3']])
  })
  it('do not invent a loading or an examination', () => {
    const unexamined = { ...run(0, []), result: { converged: true, values: [] } }
    const found = critical.criticalTimes([unexamined, run(60, [], undefined), run(120, [], 80)])
    expect(found.times.map(({ state, loading, count }) => [state, loading, count])).toEqual([['unexamined', null, null], ['solved', null, 0], ['solved', 80, 0]])
    expect([found.solved, found.violated, found.unexamined.length]).toEqual([2, 0, 1])
    // Without an examination, the key figures do not tell zero violated limits.
    const none = critical.criticalTimes([unexamined, { ...unexamined, scenarioTime: iso(START + 60 * MINUTE) }])
    expect(critical.figuresOfTimes({ request: {}, runs: [unexamined] }, none)).toEqual([])
  })
  it('begin with an overload, then with the largest number of violated limits', () => {
    const voltage = problem('v', 90, { kind: 'LOW_VOLTAGE' })
    const found = critical.criticalTimes([run(0, [], 80), run(60, 'x'), run(120, [voltage], 60), run(180, [problem('a', 104)], 104), run(240, [], 95)])
    expect(critical.worstFirst(found.times).map(({ index }) => index)).toEqual([3, 2, 4, 0, 1])
  })
})

// [utest->dsn~ui-critical-times~1]
describe('the axis of the times', () => {
  const times = (count, step) => critical.criticalTimes(Array.from({ length: count }, (_, i) => run(i * step, [], 80))).times
  it('has a small number of labels', () => {
    const labels = (count, step, most = 8) => critical.ticksOf(times(count, step), most, 'UTC').map(({ clock, day }) => `${day} ${clock}`.trim())
    expect(labels(24, 60)).toEqual(['2030-01-01 00:00', '03:00', '06:00', '09:00', '12:00', '15:00', '18:00', '21:00'])
    expect(labels(96, 15)).toEqual(labels(24, 60))
    // A week in quarter hours
    expect(labels(672, 15)).toHaveLength(7)
    // The page is narrow. A label with its date must not go beyond the end.
    expect(labels(672, 15, 4)).toEqual(['2030-01-01 00:00', '2030-01-03 00:00', '2030-01-05 00:00'])
    expect(labels(672, 15, 3)).toEqual(['2030-01-01 00:00', '2030-01-04 00:00'])
    expect([20, 280, 350, 976, 3000].map(critical.mostTicks)).toEqual([1, 2, 3, 8, 8])
    expect(labels(2, 15)).toEqual(['2030-01-01 00:00'])
  })
  it('works for a week of quarter hours with 40 objects', () => {
    // Each object has a problem for two hours on each day. One time has no solution.
    const runs = Array.from({ length: 672 }, (_, i) => i === 100 ? run(i * 15, 'x') : run(i * 15, Array.from({ length: 40 }, (_, o) => problem(`o${o}`, 101 + o)).filter((_, o) => i % 96 >= o && i % 96 < o + 8), 90))
    const found = critical.criticalTimes(runs)
    expect([found.objects.length, found.solved, found.gaps.length]).toEqual([40, 167.75, 0])
    // The time without a solution is 01:00 on the second day. It divides the period of the object o4.
    const [first, last] = ['o4', 'o39'].map((name) => found.objects.find((item) => item.name === name))
    expect([first, last].map((item) => [item.duration, item.periods.length])).toEqual([[13.75, 7], [14, 7]])
    expect([found.times.at(-1).x + found.times.at(-1).width, found.violated]).toEqual([expect.closeTo(100, 6), 7 * 47 / 4 - 0.25])
  })
  it('leaves out the long periods between the times', () => {
    const [first, second] = critical.criticalTimes([run('2026-01-01T00:30:00Z', [], 80), run('2030-01-01T00:30:00Z', [], 80)]).times
    expect([first.x, second.x + second.width]).toEqual([0, 100])
    expect(second.x - first.width).toBeCloseTo(1.96, 1)
  })
  it('the scale of the loading contains the limit', () => {
    expect(critical.scaleOfLoading(80)).toEqual({ end: 125, ticks: [0, 25, 50, 75, 125] })
    expect(critical.scaleOfLoading(112).end).toBe(125)
    expect(critical.scaleOfLoading(900)).toEqual({ end: 1000, ticks: [0, 200, 400, 600, 800, 1000] })
    expect(critical.scaleOfLoading(12_000).ticks).not.toContain(0)
  })
})

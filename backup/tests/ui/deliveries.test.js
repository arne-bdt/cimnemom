import { afterEach, describe, expect, it, vi } from 'vitest'
import * as deliveries from '../../src/ui/lib/deliveries.js'

const BRUSSELS = 'Europe/Brussels'
const overviewOf = (from, times, authorities, step = 3600) => ({ from, step, times, newerImports: { count: 0, imports: [] }, authorities: authorities.map(([authority, states, marks, versions]) => (
  { authority, states, marks: marks ?? '.'.repeat(states.length), versions: versions ?? [...states].map((state) => state === '-' ? 0 : 1) })) })
/** An overview of whole days without data */
const daysOf = (day, days, zone) => {
  const { from, to } = deliveries.periodOf(day, days, zone)
  const times = (Date.parse(to) - Date.parse(from)) / 3600_000
  return overviewOf(from, times, [['http://a', '-'.repeat(times)]])
}
afterEach(() => vi.unstubAllGlobals())

// [utest->dsn~ui-deliveries~1]
describe('the times of the week', () => {
  it('starts at the first minute of a day, also if the clocks change then', () => {
    expect(deliveries.periodOf('2026-12-28', 7, BRUSSELS)).toEqual({ from: '2026-12-27T23:00:00Z', to: '2027-01-03T23:00:00Z' })
    expect(deliveries.startOfDay('2026-07-01', 'Asia/Kolkata')).toBe('2026-06-30T18:30:00Z')
    // There, the clock goes from 24:00 to 01:00.
    expect(deliveries.startOfDay('2026-04-24', 'Africa/Cairo')).toBe('2026-04-23T22:00:00Z')
    expect(deliveries.startOfDay('2026-07-01', 'Pacific/Kiritimati')).toBe('2026-06-30T10:00:00Z')
    expect(deliveries.startOfDay('2026-07-01', 'Pacific/Pago_Pago')).toBe('2026-07-01T11:00:00Z')
  })
  it('has days with 23, 24 and 25 hours', () => {
    const counts = (day, zone) => deliveries.daysIn(daysOf(day, 3, zone), zone).map(({ day: name, first, count }) => [name, first, count])
    expect(counts('2026-03-28', BRUSSELS)).toEqual([['2026-03-28', 0, 24], ['2026-03-29', 24, 23], ['2026-03-30', 47, 24]])
    expect(counts('2026-10-24', BRUSSELS)).toEqual([['2026-10-24', 0, 24], ['2026-10-25', 24, 25], ['2026-10-26', 49, 24]])
  })
  it('shows labels that have sufficient space, and one label for two equal hours', () => {
    const [, change] = deliveries.daysIn(daysOf('2026-10-24', 3, BRUSSELS), BRUSSELS)
    expect(deliveries.labelsOf(change, 6).map(({ text }) => text)).toEqual(['00', '06', '12', '18'])
    expect(deliveries.labelsOf(change, 6).map(({ place }) => place)).toEqual([0, 7, 13, 19])
    expect(deliveries.labelsOf(change, 40).filter(({ text }) => text === '02')).toHaveLength(1)
    const quarters = overviewOf('2026-12-27T23:00:00Z', 96, [], 900)
    expect(deliveries.labelsOf(deliveries.daysIn(quarters, BRUSSELS)[0], 10).slice(0, 3)).toEqual([{ place: 0, text: '00' }, { place: 4, text: '01' }, { place: 8, text: '02' }])
  })
  it('accepts only the periods and the steps of the page', () => {
    expect([deliveries.daysOf('3'), deliveries.daysOf('5'), deliveries.daysOf(undefined)]).toEqual([3, 7, 7])
    expect([deliveries.stepOf('PT15M'), deliveries.stepOf('P1D'), deliveries.minutesOf('PT5M')]).toEqual(['PT15M', 'PT1H', 5])
    expect([deliveries.isPossible(7, 'PT15M', 3000), deliveries.isPossible(7, 'PT5M', 2000), deliveries.isPossible(7, 'PT1H', 100)]).toEqual([true, false, false])
    expect(['2026-02-28', '2026-02-30', 'x', ''].map(deliveries.isDay)).toEqual([true, false, false, false])
    expect(deliveries.addDays('2026-12-28', 7)).toBe('2027-01-04')
  })
  it('selects the days with the most data, and always today', () => {
    const today = '2026-12-28'
    const near = (states) => { const period = deliveries.around(today, 7, BRUSSELS); return overviewOf(period.from, states.length, [['http://a', states]]) }
    const days = (text) => near([...text].map((day) => day.repeat(24)).join(''))
    // The 13 days are 2026-12-22 to 2027-01-03.
    expect(deliveries.firstDayOf(days('CCCCCCCC-----'), [], today, 7, BRUSSELS)).toBe('2026-12-23')
    expect(deliveries.firstDayOf(days('------CCC----'), [], today, 7, BRUSSELS)).toBe(today)
    expect(deliveries.firstDayOf(days('-----CCC-----'), [], today, 7, BRUSSELS)).toBe('2026-12-27')
    const imports = [{ status: 'FAILED', last: '2026-12-01T00:00:00Z' }, { status: 'COMPLETE' }, { status: 'COMPLETE', last: '2026-06-20T22:00:00Z' }]
    expect(deliveries.firstDayOf(days('-------------'), imports, today, 7, BRUSSELS)).toBe('2026-06-15')
    expect(deliveries.firstDayOf(days('-------------'), [], today, 7, BRUSSELS)).toBe(today)
  })
  it('finds the place of a time', () => {
    const overview = overviewOf('2026-12-28T00:00:00Z', 4, [])
    expect([deliveries.placeOf(overview, '2026-12-28T02:30:00Z'), deliveries.placeOf(overview, '2026-12-28T04:00:00Z'), deliveries.placeOf(overview, 'x')]).toEqual([2, null, null])
    expect(deliveries.timeAt(overview, 2)).toBe('2026-12-28T02:00:00Z')
  })
})

// [utest->dsn~ui-deliveries~1]
describe('the cells of the week', () => {
  const overview = overviewOf('2026-12-27T23:00:00Z', 8, [
    ['http://www.north.example/plan', 'CCOPIX--', '.TLVS...', [1, 2, 2, 1, 1, 1, 0, 0]],
    ['http://www.south.example/plan', '-C-C----'],
    ['http://www.west.example/plan', 'CC------'],
  ])
  const rows = deliveries.rowsOf(overview)
  it('has a state with a text for each letter', () => {
    expect(rows[0].cells.map(({ state }) => state)).toEqual(['complete', 'complete', 'older', 'partly', 'incomplete', 'conflict', 'nothing', 'nothing'])
    // Two of three authorities delivered the first hour. The third one is between two deliveries.
    expect(rows[1].cells.map(({ state }) => state)).toEqual(['missing', 'complete', 'missing', 'complete', 'nothing', 'nothing', 'nothing', 'nothing'])
    expect(rows[2].cells.map(({ state }) => state)).toEqual(['complete', 'complete', 'nothing', 'missing', 'nothing', 'nothing', 'nothing', 'nothing'])
    for (const { text, about } of Object.values(deliveries.STATES)) expect([Boolean(text), Boolean(about)]).toEqual([true, true])
  })
  it('counts the cells', () => {
    expect(deliveries.countStates(rows)).toEqual({ complete: 6, older: 1, partly: 1, incomplete: 1, conflict: 1, missing: 3, nothing: 11, changed: 1, other: 1, replaced: 1, assumed: 1, many: 2 })
  })
  it('tells everything about a cell in words', () => {
    expect(deliveries.describeCell(rows[0].cells[1])).toBe('complete with a file of a different time, 2 deliveries')
    expect(deliveries.describeCell(rows[0].cells[2])).toBe('older delivery for an assumed period, 2 deliveries')
    expect(deliveries.describeCell(rows[0].cells[3])).toBe('only a part of the time with a file that also exists with different content')
    expect(deliveries.describeCell(rows[1].cells[0])).toBe('missing')
  })
  it('shows each mark with a different sign, also together with a state that has a sign', () => {
    expect(rows[0].cells.slice(0, 6).map(deliveries.signOf)).toEqual(['', '~', '?', '≠', '↻', '×'])
    const signs = [...Object.values(deliveries.STATES), ...Object.values(deliveries.MARKS)].map(({ symbol }) => symbol).filter(Boolean)
    expect(new Set(signs).size).toBe(signs.length)
  })
  it('puts equal cells together for the table', () => {
    const [day] = deliveries.daysIn(overview, BRUSSELS)
    expect(deliveries.partsOfDay(rows[2].cells, day, overview, BRUSSELS).map(({ period, text }) => `${period}: ${text}`)).toEqual(
      ['00:00 to 02:00: complete', '02:00 to 03:00: nothing', '03:00 to 04:00: missing', '04:00 to 24:00: nothing'])
    const whole = overviewOf('2026-12-27T23:00:00Z', 24, [['http://a', 'C'.repeat(24)]])
    expect(deliveries.partsOfDay(deliveries.rowsOf(whole)[0].cells, deliveries.daysIn(whole, BRUSSELS)[0], whole, BRUSSELS)).toMatchObject([{ period: 'all day', time: '2026-12-27T23:00:00Z' }])
  })
  it('makes the names short, but it keeps them different', () => {
    expect(rows.map(({ name }) => name)).toEqual(['north', 'south', 'west'])
    expect(deliveries.shortNames(['a.example/plan'])).toEqual(['a.example/plan'])
    expect(deliveries.shortNames(['a.example/plan', 'a.example/plan/2'])).toEqual(['plan', 'plan/2'])
    expect(deliveries.shortNames(['a', 'b.example'])).toEqual(['a', 'b.example'])
  })
  it('moves the cursor with the keys', () => {
    const days = [{ first: 0, count: 23 }, { first: 23, count: 25 }]
    const move = (key, row, place, ctrlKey = false) => { const next = deliveries.moveCursor({ row, place }, { key, ctrlKey }, days, 15); return next && [next.row, next.place] }
    expect([move('ArrowRight', 0, 47), move('ArrowLeft', 0, 0), move('ArrowDown', 14, 3), move('ArrowUp', 1, 3)]).toEqual([[0, 47], [0, 0], [14, 3], [0, 3]])
    expect([move('ArrowRight', 0, 2, true), move('ArrowRight', 0, 30, true), move('ArrowLeft', 0, 30, true), move('ArrowLeft', 0, 23, true), move('ArrowLeft', 0, 5, true)]).toEqual([[0, 23], [0, 47], [0, 23], [0, 0], [0, 0]])
    expect([move('PageDown', 0, 1), move('PageUp', 4, 1), move('Home', 4, 9), move('End', 4, 9), move('Home', 4, 9, true), move('End', 4, 9, true)]).toEqual([[10, 1], [0, 1], [4, 0], [4, 47], [0, 0], [14, 47]])
    expect([move('a', 0, 0), move('constructor', 0, 0)]).toEqual([null, null])
  })
  it('tells what the week cannot show', () => {
    const period = { from: '2026-12-27T00:00:00Z', to: '2027-01-03T00:00:00Z' }
    const [inside, outside] = ['2026-12-28T00:00:00Z', '2026-11-01T00:00:00Z']
    const item = (status, started, files = {}, more = {}) => ({ status, started, files, ...more })
    expect(deliveries.notInWeek([item('OPEN', inside), item('FAILED', inside), item('FAILED', outside), item('COMPLETE', inside, { NEW: 2, UNREADABLE: 1, DAMAGED: 2 }), item('COMPLETE', inside, { NEW: 1, KNOWN: 4, IGNORED: 1 }),
      item('COMPLETE', outside, { CONFLICT: 1 }, { first: outside, last: inside }), item('COMPLETE', inside, { CONFLICT: 1 }, { first: outside, last: outside })], period))
      .toEqual([{ filter: 'OPEN', text: '1 open import' }, { filter: 'FAILED', text: '1 failed import' }, { filter: 'REJECTED', text: '2 imports with 4 rejected files' }])
    expect(deliveries.notInWeek([], period)).toEqual([])
  })
})

// [utest->dsn~ui-delivery~1]
describe('one hour of an authority', () => {
  const set = (id, start, end) => ({ id, start, end })
  it('requests the deliveries, and puts those of the same period together', async () => {
    const paths = []
    const [HALF, NEXT] = ['2026-12-28T00:30:00Z', '2026-12-28T01:30:00Z']
    vi.stubGlobal('fetch', async (path) => { paths.push(path); return new Response(JSON.stringify([set(1, HALF, NEXT), set(2, HALF, NEXT), set(3, '2026-12-27T23:30:00Z', HALF)])) })
    const { groups, sets } = await deliveries.readHour('day ahead', 'http://a', '2026-12-28T00:00:00Z', 'PT1H')
    expect(sets).toHaveLength(3)
    expect(groups.map(({ start, sets: list }) => [start, list.length])).toEqual([[HALF, 2], ['2026-12-27T23:30:00Z', 1]])
    // The files are for the middle of the hour. The service tells what applies at the start of the requested period, thus the page asks for that time.
    expect(paths.map((path) => new URL(path, 'http://x').searchParams.get('from'))).toEqual(['2026-12-28T00:00:00Z', HALF])
    expect(paths[0]).toMatch(/^\/delivery-archives\/day%20ahead\/sets\?/)
  })
  it('asks only one time for the usual hour', async () => {
    const fetch = vi.fn(async () => new Response(JSON.stringify([set(1, '2026-12-28T00:00:00Z', '2026-12-28T01:00:00Z')])))
    vi.stubGlobal('fetch', fetch)
    await deliveries.readHour('a', 'http://a', '2026-12-28T00:00:00Z', 'PT1H')
    expect(fetch).toHaveBeenCalledTimes(1)
  })
  it('uses only the known part of a delivery to find the start of the hour', () => {
    const [from, to, half] = ['2026-12-28T00:00:00Z', '2026-12-28T01:00:00Z', '2026-12-28T00:30:00Z']
    const late = set(1, half, '2026-12-28T01:30:00Z')
    expect(deliveries.beginOf([late], from, to)).toBe(half)
    expect(deliveries.beginOf([{ ...late, assumedFrom: '2026-12-28T00:45:00Z' }], from, to)).toBe(from)
    expect(deliveries.beginOf([{ ...late, assumedFrom: half }], from, to)).toBe(half)
  })
  it('names each mark of a delivery', () => {
    const names = (otherContents, otherTimes, oldVersions, assumedFrom) => deliveries.marksOf({ otherContents, otherTimes, oldVersions, assumedFrom }).map(({ name }) => name)
    expect(names([], [], [], null)).toEqual([])
    expect(names(['urn:uuid:1'], [{ profile: 'TP' }], ['urn:uuid:2'], '2026-12-28T00:00:00Z')).toEqual(['changed', 'other', 'replaced', 'assumed'])
    expect([deliveries.newerText({ count: 1 }), deliveries.newerText({ count: 12 })]).toEqual(['1 import with possibly newer data', '12 imports with possibly newer data'])
  })
  it('tells why a delivery applies or not', () => {
    const text = (isApplied, isOlder, status) => deliveries.verdictOf({ isApplied, isOlder, status }).text
    expect(text(true, false, 'COMPLETE')).toMatch(/is the newest/)
    expect(text(true, true, 'COMPLETE')).toMatch(/no newer delivery is usable/)
    expect(text(false, false, 'COMPLETE')).toMatch(/newer delivery is also complete/)
    expect(text(false, false, 'CONFLICT')).toMatch(/do not agree/)
    expect(text(false, false, 'INCOMPLETE')).toMatch(/not complete/)
    expect(deliveries.otherText({ profile: 'TP', start: '2026-12-27T23:00:00Z' }, BRUSSELS)).toBe('TP from 2026-12-28 00:00')
    expect(deliveries.otherText({ profile: 'TP' })).toBe('TP without a time')
    expect([deliveries.megabytes(812), deliveries.megabytes(12_345_678)]).toEqual(['0.00081', '12.3'])
  })
})

// [utest->dsn~ui-imports~1]
describe('the imports', () => {
  it('counts the results of the files', () => {
    const files = ['NEW', 'NEW', 'KNOWN', 'UNREADABLE', 'DAMAGED', 'IGNORED'].map((result) => ({ result }))
    expect(files.filter(deliveries.isRejected)).toHaveLength(2)
    expect(deliveries.resultText(deliveries.countResults(files))).toBe('2 new, 1 known, 1 not readable, 1 damaged, 1 ignored')
    expect(deliveries.resultText({})).toBe('no files')
    expect(deliveries.deliveryText({ COMPLETE: 1200, CONFLICT: 1, INCOMPLETE: 2 })).toBe('1,200 complete, 2 incomplete, 1 with a conflict')
    expect(deliveries.deliveryText()).toBe('no deliveries')
  })
  it('selects the imports of a state', () => {
    const list = [{ status: 'OPEN', files: {} }, { status: 'COMPLETE', files: { DAMAGED: 1 } }, { status: 'COMPLETE', files: { NEW: 1 } }]
    const count = (filter) => list.filter((item) => deliveries.hasFilter(item, filter)).length
    expect(['', undefined, 'OPEN', 'FAILED', 'COMPLETE', 'REJECTED'].map(count)).toEqual([3, 3, 1, 0, 2, 1])
  })
  it('writes the times', () => {
    expect(deliveries.timesText({}, BRUSSELS)).toBe('')
    expect(deliveries.timesText({ first: '2026-12-28T00:00:00Z', last: '2026-12-28T00:00:00Z' }, BRUSSELS)).toBe('2026-12-28 01:00')
    expect(deliveries.timesText({ first: '2026-12-28T00:00:00Z', last: '2026-12-28T05:00:00Z' }, BRUSSELS)).toBe('2026-12-28 01:00 to 06:00')
    const end = (ended) => deliveries.endText({ started: '2026-12-28T22:00:00Z', ended }, BRUSSELS)
    expect([end(undefined), end('2026-12-28T22:10:00Z'), end('2026-12-28T23:10:00Z')]).toEqual(['', '23:10', '2026-12-29 00:10'])
  })
})

// [utest->dsn~ui-archives~1]
describe('the archives', () => {
  const archives = [{ name: 'day-ahead', profiles: ['EQ', 'SSH'], longestSet: 'PT1H' }]
  it('selects the archive of the address, or the first one', () => {
    expect([deliveries.archiveOf(archives, ''), deliveries.archiveOf(archives, 'Day-Ahead')]).toEqual([archives[0], archives[0]])
    expect([deliveries.archiveOf(archives, 'other'), deliveries.archiveOf([], '')]).toEqual([null, null])
  })
  it('examines the form', () => {
    const problem = (change, old = null) => deliveries.problemOfArchive({ ...deliveries.newArchive(), name: 'week', ...change }, archives, old)
    expect(problem({})).toBe('')
    expect(problem({ name: ' ' })).toMatch(/name/)
    expect(problem({ name: 'DAY-ahead ' })).toMatch(/There is an archive/)
    expect(problem({ name: 'day-ahead' }, archives[0])).toBe('')
    expect(problem({ profiles: ' , ' })).toMatch(/profiles/)
    expect([problem({ minutes: '0' }), problem({ minutes: 'x' }), problem({ minutes: '' })]).toEqual(Array(3).fill('Enter the longest period of a delivery in minutes.'))
  })
  it('reads and writes the longest period in minutes', async () => {
    expect(['PT1H', 'PT24H', 'P1DT30M', 'PT15M', 'PT90S', 'x'].map(deliveries.minutesOfPeriod)).toEqual([60, 1440, 1470, 15, 1.5, 0])
    expect(deliveries.formOfArchive(archives[0])).toEqual({ name: 'day-ahead', profiles: 'EQ, SSH', minutes: '60' })
    const fetch = vi.fn(async () => new Response(null, { status: 204 }))
    vi.stubGlobal('fetch', fetch)
    await deliveries.saveArchive({ name: ' week 1 ', profiles: 'EQ SSH;TP, EQ', minutes: '1.5' })
    const [path, { method, body }] = fetch.mock.calls[0]
    expect([path, method, JSON.parse(body)]).toEqual(['/delivery-archives/week%201', 'PUT', { profiles: ['EQ', 'SSH', 'TP'], longestSet: 'PT90S' }])
  })
})

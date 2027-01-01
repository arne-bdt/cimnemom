import { isOverload } from '@cimnemom/drawing'
import { hoursOf, least } from './criticaltimes.js'
import { showClock, showFullTime, showTime, zoneOfBrowser } from './model.js'

/** The loadings and the voltages of all objects at many times, in little memory, and their table: columns, rows and cells. */

// [impl->dsn~ui-results-data~1]
/** The state of a value: two bits for the level, and one bit for each other fact. The state comes from the exact value, because the stored number has only seven digits. */
export const [GOOD, NEAR, OVER] = [1, 2, 3]
const [LEVEL, UNKNOWN, LOW, FREE] = [3, 4, 8, 16]
/** The start of the range "near the limit" in percent. The drawing uses the same step for its colors. */
const NEAR_FROM = 80
const UNITS = ['A', 'MVA', 'MW', 'kV']
const KILOVOLTS = UNITS.indexOf('kV')

/** @param times all times of the period from old to new. An empty text is data without a time. */
export const makeSeries = (times) => ({ times, objects: [], index: new Map(), at: new Array(times.length).fill(null), sources: new Set(), count: 0 })

/** The part of a voltage that is nearest to its limit. Without a limit, it is the largest difference from the nominal voltage. The percent of a low voltage are limit / value, thus more than 100 is always a violation. */
function entryOf({ nominal, low, high, lowest, highest }) {
  const sides = [...high === undefined ? [] : [{ percent: highest / high * 100, limit: high, flags: 0 }], ...low === undefined ? [] : [{ percent: low / lowest * 100, limit: low, flags: LOW }]]
  if (!sides.length) return nominal > 0 ? [{ percent: lowest / nominal * 100, limit: nominal, flags: FREE }, { percent: highest / nominal * 100, limit: nominal, flags: FREE }].reduce((a, b) => Math.abs(b.percent - 100) >= Math.abs(a.percent - 100) ? b : a) : null
  const { percent, limit, flags } = sides.reduce((a, b) => b.percent > a.percent ? b : a)
  return { percent, limit, flags: flags | (isOverload(percent) ? OVER : GOOD) }
}

/** Keep the values of one time: for each object the percent of the limit and the limit. The position in the lists is the number of the object. */
export function addTime(series, i, found) {
  series.count++
  if (found.problem) { series.at[i] = { problem: found.problem }; return series }
  const { loadings, voltages, limited, limitedLevels, notCompared } = found
  const entries = new Map()
  const put = (object, isVoltage, entry) => {
    if (!series.index.has(object)) { series.index.set(object, series.objects.length); series.objects.push({ object, isVoltage }) }
    entries.set(series.index.get(object), entry)
  }
  for (const { object, percent, limit, unit } of loadings) put(object, false, { percent, limit, unit: UNITS.indexOf(unit), flags: isOverload(percent) ? OVER : percent >= NEAR_FROM ? NEAR : GOOD })
  for (const item of voltages) { const entry = entryOf(item); if (entry) put(item.object, true, { ...entry, unit: KILOVOLTS }) }
  for (const object of limited) {
    const known = entries.get(series.index.get(object))
    if (notCompared.has(object)) put(object, limitedLevels.has(object), known ? { ...known, flags: known.flags | UNKNOWN } : { percent: NaN, limit: NaN, unit: 0, flags: UNKNOWN })
    // The results contain the flow zero, or no supply. Such an object is out of service, and it violates no limit.
    else if (!known) put(object, limitedLevels.has(object), { percent: 0, limit: 0, unit: limitedLevels.has(object) ? KILOVOLTS : 0, flags: GOOD })
  }
  const size = series.objects.length
  const at = { problem: '', percent: new Float32Array(size), limit: new Float32Array(size), flags: new Uint8Array(size), unit: new Uint8Array(size), losses: found.losses, withoutFlow: found.withoutFlow, hasFlows: found.hasFlows,
    limited: limited.size, notCompared: notCompared.size, atBorder: found.atBorder, isPartial: found.isPartial, isLeftOut: found.leftOut.length > 0, highest: null }
  for (const [number, { percent, limit, unit, flags }] of entries) {
    at.percent[number] = percent
    at.limit[number] = limit
    at.unit[number] = unit
    at.flags[number] = flags
  }
  for (const { percent } of loadings) if (!(percent <= at.highest)) at.highest = percent
  series.at[i] = at
  for (const source of found.sources) series.sources.add(source)
  return series
}

/** One value, or null if there is no result for this object. */
export function valueAt(series, number, i) {
  const [{ isVoltage }, at] = [series.objects[number], series.at[i]]
  const flags = at?.flags?.[number]
  if (!flags) return null
  const [percent, limit, isLow] = [at.percent[number], at.limit[number], Boolean(flags & LOW)]
  return { isVoltage, isLow, percent, limit, unit: UNITS[at.unit[number]], level: flags & LEVEL, isUnknown: Boolean(flags & UNKNOWN), isFree: Boolean(flags & FREE), hasValue: !Number.isNaN(percent),
    value: isLow ? limit * 100 / percent : percent * limit / 100 }
}
/** How bad a value is. A voltage without a limit has its difference from the nominal voltage, and comes after all others. */
const sizeOf = (percent, flags) => flags & FREE ? Math.abs(percent - 100) - 1000 : Number.isNaN(percent) ? -1 : percent

// [impl->dsn~ui-results-layout~1]
/**
 * What the page must know about all objects in a part of the times.
 * @param range the positions of the times
 * @param axis  the result of axisOf in criticaltimes.js for all times of the series
 */
export function summaryOf(series, range, axis) {
  const hasHours = axis.length > 0 && axis[0].length !== null
  const weight = (i) => hasHours ? axis[i].length / 3600_000 : 1
  const rows = series.objects.map(({ object, isVoltage }, number) => ({ number, object, isVoltage, isFree: false, level: 0, size: -Infinity, time: range[0], unknown: 0, duration: 0 }))
  const times = { solved: [], failed: [], violated: [], uncertain: [], leftOut: [], withoutFlows: [] }
  let [highest, losses, withoutFlow, notCompared, isPartial, limited] = [null, null, null, null, false, 0]
  for (const i of range) {
    const at = series.at[i]
    if (!at) continue
    if (at.problem) { times.failed.push(i); continue }
    times.solved.push(i)
    let isViolated = false
    for (let number = 0; number < rows.length; number++) {
      const [row, flags] = [rows[number], at.flags[number] ?? 0]
      if (!flags || flags & UNKNOWN) row.unknown++
      if (!flags) continue
      row.isFree ||= Boolean(flags & FREE)
      const [level, size] = [flags & LEVEL, sizeOf(at.percent[number], flags)]
      if (size > row.size) { row.size = size; row.time = i }
      if (level > row.level) row.level = level
      if (level === OVER) { row.duration += weight(i); isViolated = true }
    }
    if (isViolated) times.violated.push(i)
    if (!isViolated && (at.notCompared || at.isPartial || at.isLeftOut || !at.limited)) times.uncertain.push(i)
    if (at.highest !== null && !(at.highest <= highest?.percent)) highest = { percent: at.highest, time: i }
    if (at.losses !== null && !(at.losses <= losses?.value)) losses = { value: at.losses, time: i }
    if (!at.hasFlows) times.withoutFlows.push(i)
    else if (at.withoutFlow > (withoutFlow?.count ?? 0)) withoutFlow = { count: at.withoutFlow, time: i }
    if (at.notCompared > (notCompared?.count ?? 0)) notCompared = { count: at.notCompared, all: at.limited, atBorder: at.atBorder, time: i }
    if (at.isLeftOut) times.leftOut.push(i)
    isPartial ||= at.isPartial
    limited = Math.max(limited, at.limited)
  }
  // At a time without a result, nobody knows the value of an object.
  for (const row of rows) row.unknown += times.failed.length
  const sum = (list) => hasHours ? hoursOf(list.map((i) => axis[i])) : list.length
  return { rows, hasHours, ...times, highest, losses, withoutFlow, notCompared, isPartial, limited, hours: { violated: sum(times.violated), solved: sum(times.solved) },
    /** The worst time: overloads and voltages first, and then the highest loading. */
    worst: worstTime(series, times.solved) ?? times.failed[0] ?? range[0],
    isComplete: !times.failed.length && !notCompared && !isPartial && !times.leftOut.length }
}
/** An overload is worse than a voltage outside of its limits, because its size tells more. Then the number of the violations applies. */
function worstTime(series, solved) {
  let best = null
  for (const i of solved) {
    const at = series.at[i]
    const count = at.flags.reduce((sum, flags) => sum + ((flags & LEVEL) === OVER ? 1 : 0), 0)
    const key = [Math.max(100, at.highest ?? 0), count, at.highest ?? -1]
    const place = best ? key.findIndex((value, k) => value !== best.key[k]) : 0
    if (place >= 0 && (!best || key[place] > best.key[place])) best = { i, key }
  }
  return best?.i ?? null
}

/** The sentence next to the title. It never tells that all limits are satisfied if a value is missing. */
export function verdictOf({ solved, violated, uncertain, failed, isComplete, hasHours, hours, limited }, isMany) {
  if (!solved.length) return { kind: 'outdated', sign: '▲', text: 'No usable results' }
  if (violated.length) return { kind: 'missing', sign: '✖', text: !isMany ? 'Limits violated' : hasHours ? `Limits violated for ${least(hours.violated, uncertain.length + failed.length > 0)} of ${least(hours.solved)} h` : `Limits violated at ${least(violated.length, uncertain.length + failed.length > 0)} of ${solved.length} times` }
  if (!limited) return { kind: 'outdated', sign: '▲', text: 'No limits to compare' }
  return isComplete ? { kind: 'good', sign: '✔', text: 'No violated limit' } : { kind: 'outdated', sign: '▲', text: 'No violated limit found' }
}

// [impl->dsn~ui-results-table~1]
const STATES = { over: ({ level }) => level === OVER, near: ({ level, isVoltage }) => level === NEAR && !isVoltage, unknown: ({ isUnknown }) => isUnknown, all: () => true }
/** The rows of each selection. A time without any result does not make an object "not compared". */
export function groupsOf({ rows, failed, solved }) {
  const marked = rows.map((row) => ({ ...row, isUnknown: solved.length > 0 && row.unknown > failed.length && !row.isFree }))
  return Object.fromEntries(Object.entries(STATES).map(([name, test]) => [name, marked.filter(test)]))
}
/** The first selection with a problem. Without one, the page shows some of the highest loadings. */
export const usualGroup = ({ over, near }) => over.length ? 'over' : near.length ? 'near' : ''
const FEW = 5
/** The groups of the table. An object without any value is at the end, because its row tells only this. */
export const GROUPS = ['Loading (% of PATL)', 'Voltage (kV)', 'Without a value in the results']
export const groupOf = ({ isVoltage, isFree, level }) => !level && !isFree ? 2 : isVoltage ? 1 : 0
const worstFirst = (a, b) => b.size - a.size || a.number - b.number
/**
 * The rows in their sequence: the loadings, the voltages, and the objects without a value.
 * @param sort   "name", "duration", or an empty text for the worst value first
 * @param nameOf gives the name of an object
 */
export function sortedRows(groups, state, sort = '', nameOf = () => '') {
  const own = state ? groups[state] : groups.all.filter(({ isVoltage }) => !isVoltage).toSorted(worstFirst).slice(0, FEW)
  const names = sort === 'name' ? new Map(own.map(({ object }) => [object, nameOf(object)])) : null
  const compare = names ? (a, b) => names.get(a.object).localeCompare(names.get(b.object), 'en', { numeric: true }) || worstFirst(a, b) : sort === 'duration' ? (a, b) => b.duration - a.duration || worstFirst(a, b) : worstFirst
  return own.toSorted((a, b) => groupOf(a) - groupOf(b) || compare(a, b))
}

const HOUR = 3600_000
/** The distance that most users expect from a column with one time */
const QUARTER = HOUR / 4
export const isQuarters = (axis) => axis.length > 1 && axis.every(({ length }) => length === QUARTER)
/** An hour of the clock. The difference from UTC tells the two hours with the same name apart. */
const hourOf = (time, zone) => showFullTime(time, zone).replace(/^(\S+ \d\d)\S*/, '$1')
/** Does an hour contain more than one time? */
export const hasParts = (times, zone = zoneOfBrowser()) => times.length > 1 && new Set(times.map((time) => hourOf(time, zone))).size < times.length
/** With more columns, a cell is too narrow for a number. */
export const MAX_NUMBERS = 31
/** With fewer columns, there is space for the hour and the minute. */
const FEW_COLUMNS = 15

/**
 * The columns of the table, only for times that exist.
 * @param range the positions of the times
 * @returns for each column { key, indexes, clock, offset, day, hasGap }. The member hasGap tells that there is a gap before the column.
 */
export function columnsOf(axis, range, isHours, zone = zoneOfBrowser()) {
  const columns = []
  const isFar = axis[range[0]]?.length === null
  for (const i of range) {
    const { time } = axis[i]
    const [key, last] = [isHours ? hourOf(time, zone) : time, columns.at(-1)]
    if (last && last.key === key) { last.indexes.push(i); continue }
    const [clock, offset = ''] = showClock(time, zone).split(' ')
    columns.push({ key, indexes: [i], clock, offset, day: showTime(time, zone).slice(0, 10), hasGap: !isFar && Boolean(last) && axis[last.indexes.at(-1)].hasGap })
  }
  const isShort = isHours && !(columns.length < FEW_COLUMNS && columns.every(({ indexes }) => indexes.length === 1))
  if (isShort) for (const column of columns) column.clock = column.clock.slice(0, 2)
  return columns
}
/** The days above the columns, each with the number of its columns and gaps. */
export function daysOf(columns) {
  const days = []
  for (const { day, hasGap } of columns) {
    if (days.at(-1)?.day !== day) days.push({ day, span: 0 })
    days.at(-1).span += hasGap ? 2 : 1
  }
  return days
}

const round = (value, digits = 0) => value.toFixed(digits)
const WORDS = { over: 'limit violated', near: 'near the limit', good: 'good', free: 'no limit', unknown: 'not compared', none: 'no result' }
export const wordOf = ({ kind, isVoltage, isLow, isUnknown }) => `${kind === 'over' && isVoltage ? isLow ? 'voltage too low' : 'voltage too high' : WORDS[kind]}${kind === 'over' && isUnknown ? ', not completely compared' : ''}`
/** The number in a cell. Small voltages need a decimal. */
const shortText = ({ isVoltage, percent, value }) => isVoltage ? round(value, value < 100 ? 1 : 0) : round(percent)
/** The exact number with one decimal and its unit, for a text without a column header */
export const longText = ({ isVoltage, percent, value }) => isVoltage ? `${round(value, 1)} kV` : `${round(percent, 1)} %`

/**
 * The content of one cell: the worst of its values.
 * @returns { kind, text, index, percent, … } The kind is over, unknown, near, good, free or none. The index is the time with the worst value.
 */
export function cellOf(series, number, indexes) {
  let [best, index, isUnknown] = [null, indexes[0], false]
  for (const i of indexes) {
    const value = valueAt(series, number, i)
    if (!value || value.isUnknown) isUnknown = true
    if (!value?.hasValue) continue
    if (!best || value.level > best.level || value.level === best.level && sizeOf(value.percent, value.isFree ? FREE : 0) > sizeOf(best.percent, best.isFree ? FREE : 0)) { best = value; index = i }
  }
  if (!best) return { kind: indexes.some((i) => series.at[i]?.flags?.[number]) ? 'unknown' : 'none', text: '', index, isUnknown, isVoltage: series.objects[number].isVoltage }
  const kind = best.level === OVER ? 'over' : isUnknown ? 'unknown' : best.level === NEAR ? 'near' : best.isFree ? 'free' : 'good'
  return { ...best, kind, text: shortText(best), index, isUnknown }
}
export const SIGNS = { none: '–', unknown: '?' }

/** The problems of one time: violated limits with the largest one first, and then the highest loadings. */
export function problemsAt(series, i) {
  const all = series.objects.flatMap(({ object }, number) => { const value = valueAt(series, number, i); return value?.hasValue && (!value.isVoltage || value.level === OVER) ? [{ number, object, ...value }] : [] })
  return all.sort((a, b) => (b.level === OVER) - (a.level === OVER) || b.percent - a.percent || a.number - b.number)
}
const RANGES = [[50, 'below 50 %'], [NEAR_FROM, '50 to 80 %'], [Infinity, '80 to 100 %']]
/** How many loadings are in each range */
export function rangesAt(series, i) {
  const counts = [0, 0, 0, 0]
  const at = series.at[i]
  at?.flags?.forEach((flags, number) => {
    if (series.objects[number].isVoltage || Number.isNaN(at.percent[number]) || !flags) return
    counts[(flags & LEVEL) === OVER ? 3 : RANGES.findIndex(([end]) => at.percent[number] < end)]++
  })
  return [...RANGES.map(([, text], k) => ({ text, count: counts[k], isBad: false })), { text: 'above 100 %', count: counts[3], isBad: counts[3] > 0 }]
}

/**
 * The parts of a long period: its days. If the times have more than one day between them, or if a day has too many times, a part is a number of times.
 * @returns a list with one part if the times are not too many. The key of a part is its day, or its first time.
 */
export function partsOf(all, most, zone = zoneOfBrowser()) {
  if (all.length <= most) return [{ key: '', times: all, text: '' }]
  const days = [...Map.groupBy(all, (time) => showTime(time, zone).slice(0, 10))]
  const groups = days.length * 2 > all.length ? [['', all]] : days
  return groups.flatMap(([day, times]) => Array.from({ length: Math.ceil(times.length / most) }, (_, k) => {
    const own = times.slice(k * most, (k + 1) * most)
    const isDay = day && times.length <= most
    return { key: isDay ? day : own[0], times: own, text: isDay ? day : `${showTime(own[0], zone)} to ${showTime(own.at(-1), zone)}` }
  }))
}
export const partWith = (parts, time) => parts.find(({ times }) => times.includes(time)) ?? parts[0]
/** All times at once need memory for each value. */
export const isTooLarge = (objects, times, most) => objects * times > most

/** The highest loading as a line with steps, because a value applies until the next time. A part ends at a gap and at a time without a value. */
export function curveOf(points, top, height) {
  const y = (value) => Math.round((height - height * value / top) * 10) / 10
  let [path, last] = ['', null]
  for (const { x, width, value, hasGap } of points) {
    if (value === null) { last = null; continue }
    path += `${last === null || hasGap ? `M${x} ` : 'V'}${y(value)}H${Math.round((x + width) * 10) / 10}`
    last = value
  }
  return path
}

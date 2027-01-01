import { figuresOf, isShortList, limitsOfRuns, valueOfRun } from './calculations.js'
import { showTime, zoneOfBrowser } from './model.js'
import { showNumber } from './units.js'

/** The critical times of a power flow with many times. All data comes from the runs that the page already has. */

const HOUR = 3600 * 1000
export const LOADING = 'Highest loading'
const COUNT = 'Violated limits'

// [impl->dsn~ui-critical-times~3]
/**
 * How long each time counts, in milliseconds. A time counts until the next one, but for one hour at most, because a value for operation never
 * has a longer unit of time. A distance that is longer than the ones next to it is a gap: some times are missing there. The time before a gap,
 * and the last time, then count as long as the time before them.
 * @param times the times in milliseconds, from old to new
 * @returns a list that contains only null if all times are more than one hour apart
 */
export function lengthsOf(times) {
  const steps = times.slice(1).map((time, i) => time - times[i])
  const isShort = (step) => step <= HOUR
  const known = steps.map((step, i) => {
    const beside = [steps[i - 1], steps[i + 1]].filter(isShort)
    return isShort(step) && !(beside.length && beside.every((other) => step > other)) ? step : null
  })
  const next = known.find((step) => step !== null) ?? null
  let last = null
  return times.map((_, i) => {
    last = known[i] ?? last
    if (known[i] !== undefined && known[i] !== null) return known[i]
    return next === null ? null : Math.min(last ?? next, steps[i] ?? Infinity)
  })
}

/** Each time with its length, and with the information if there is a gap after it. Without a known length, all times are far apart. The times are in their sequence. */
export function axisOf(times) {
  const starts = times.map((time) => Date.parse(time))
  const lengths = lengthsOf(starts)
  return times.map((time, i) => ({ time, length: lengths[i], hasGap: i < starts.length - 1 && (lengths[i] === null || lengths[i] < starts[i + 1] - starts[i]) }))
}

/** The numbers of the module are texts. A missing value is not zero. */
const numberOf = (run, name) => { const value = valueOfRun(run, name); return value !== '' && Number.isFinite(Number(value)) ? Number(value) : null }
/** The states of a time: the module examined the limits, or it did not, or there is no result, or the calculation did not reach the time. */
function stateOf(run) {
  if (run.result?.converged) return run.result.violations ? 'solved' : 'unexamined'
  return run.status === 'FAILED' || run.result ? 'failed' : 'open'
}
const keyOf = ({ kind, object }) => `${kind} ${object}`

/** The groups of times that follow each other without a gap and that agree with the test. */
function groupsOf(times, test) {
  const groups = []
  let isNew = true
  for (const time of times) {
    if (test(time)) {
      if (isNew) groups.push([])
      groups.at(-1).push(time)
    }
    isNew = !test(time) || time.hasGap
  }
  return groups
}
/** The sum of the lengths in hours */
export const hoursOf = (times) => times.reduce((sum, { length }) => sum + length, 0) / HOUR
/** A group as a period. The end is not a part of it. Without a known length, the end is the last time itself. */
function periodOf(times) {
  const [first, last] = [times[0], times.at(-1)]
  return { from: first.time, until: last.length === null ? null : new Date(Date.parse(last.time) + last.length).toISOString(), last: last.time, x: first.x, width: last.x + last.width - first.x, times }
}

/** Overloads first, then the number of violated limits, then the loading. Times without a result are at the end. */
const compareTimes = (a, b) => (b.state === 'solved') - (a.state === 'solved') || Math.max(100, b.loading ?? 0) - Math.max(100, a.loading ?? 0) || (b.count ?? 0) - (a.count ?? 0) || (b.loading ?? -1) - (a.loading ?? -1) || a.index - b.index
export const worstFirst = (times) => times.toSorted(compareTimes)

/**
 * @returns null if there is only one time or no result. Otherwise:
 *   times      each time with its state, its values, its length and its place on the axis in percent
 *   objects    each violated limit with its periods, and with the periods for which the result does not tell it
 *   hasHours   false if no length is known. Then only the number of times has a meaning
 */
export function criticalTimes(runs) {
  if (runs.length < 2 || !runs.some((run) => run.result?.converged)) return null
  const sorted = runs.map((run, index) => ({ run, index })).sort((a, b) => Date.parse(a.run.scenarioTime) - Date.parse(b.run.scenarioTime))
  const axis = axisOf(sorted.map(({ run }) => run.scenarioTime))
  const hasHours = axis[0].length !== null
  const times = sorted.map(({ run, index }, i) => {
    const found = run.result?.converged ? run.result.violations ?? null : null
    const all = numberOf(run, COUNT)
    return { run, index, ...axis[i], state: stateOf(run),
      loading: run.result?.converged ? numberOf(run, LOADING) : null, count: found && Math.max(all ?? 0, found.length), isShort: isShortList({ result: { ...run.result, violations: found } }) }
  })
  place(times)
  const solved = times.filter(({ state }) => state === 'solved')
  const violated = solved.filter(({ count }) => count > 0)
  return { times, hasHours, objects: objectsOf(times, hasHours), isShort: times.some((time) => time.isShort),
    worst: worstFirst(times)[0], highest: times.reduce((a, b) => (b.loading ?? -1) > (a?.loading ?? -1) ? b : a, null),
    solved: hasHours ? hoursOf(solved) : solved.length, violated: hasHours ? hoursOf(violated) : violated.length,
    gaps: hasHours ? times.flatMap((item, i) => item.hasGap ? [{ from: new Date(Date.parse(item.time) + item.length).toISOString(), until: times[i + 1].time }] : []) : [],
    failed: periodsOf(times, ({ state }) => state === 'failed', reasonOf), open: periodsOf(times, ({ state }) => state === 'open'), unexamined: periodsOf(times, ({ state }) => state === 'unexamined'),
    // The module already sent the values before the service stored them. Thus they count, but nobody can open them.
    unstored: periodsOf(times, ({ state, run }) => run.status === 'FAILED' && state !== 'failed', reasonOf) }
}
/** A gap between the times is narrow, because a study can contain times that are years apart. */
function place(times) {
  const width = ({ length }) => length ?? 1
  const all = times.reduce((sum, time) => sum + width(time), 0)
  const gaps = times.filter(({ hasGap }) => hasGap).length
  const gap = Math.min(0.02, 0.3 / gaps) * all
  const scale = 100 / (all + (gaps ? gaps * gap : 0))
  let x = 0
  for (const time of times) {
    Object.assign(time, { x: x * scale, width: width(time) * scale })
    x += width(time) + (time.hasGap ? gap : 0)
  }
}
const reasonOf = ({ run }) => run.problem ?? ''
/** The periods that agree with the test. Times with a different reason are different periods. */
export function periodsOf(times, test, reasonOf = () => '') {
  return groupsOf(times, test).flatMap((group) => {
    const parts = []
    for (const time of group) {
      if (parts.length && reasonOf(parts.at(-1)[0]) === reasonOf(time)) parts.at(-1).push(time)
      else parts.push([time])
    }
    return parts.map((part) => ({ ...periodOf(part), reason: reasonOf(part[0]) }))
  })
}
function objectsOf(times, hasHours) {
  const found = new Map()
  for (const time of times) if (time.state === 'solved') for (const item of time.run.result.violations) {
    if (!found.has(keyOf(item))) found.set(keyOf(item), new Map())
    found.get(keyOf(item)).set(time, item)
  }
  return (limitsOfRuns(times.map(({ run }) => run)) ?? []).map((item) => {
    const own = found.get(keyOf(item))
    const periods = groupsOf(times, (time) => own.has(time)).map((group) => {
      const worst = group.reduce((a, b) => Math.abs(own.get(b).percent - 100) > Math.abs(own.get(a).percent - 100) ? b : a)
      return { ...periodOf(group), percent: own.get(worst).percent, time: worst.time }
    })
    // The list of a time contains only the largest problems. If this object is not in it, nobody knows if its limit is violated.
    const unknown = groupsOf(times, (time) => time.isShort && !own.has(time)).map(periodOf)
    return { ...item, periods, unknown, duration: hasHours ? hoursOf([...own.keys()]) : own.size }
  })
}

/** A number with two decimals at most, and with a sign if it can be larger */
export const least = (value, isLeast) => `${isLeast ? '≥ ' : ''}${showNumber(String(Number(value.toFixed(2))))}`
export const durationOf = ({ duration, unknown }) => least(duration, unknown.length > 0)
const HOURS = 'A time counts until the next one, for one hour at most. The last time counts as long as the time before it.'
const COUNTED = 'All times are more than one hour apart. Thus the page tells the number of times, and not a duration.'
/** The key figures for many times. The first ones replace the largest number of violated limits, which tells nothing about their duration. */
export function figuresOfTimes(calculation, { objects, isShort, hasHours, violated, solved }) {
  const others = figuresOf(calculation).filter(({ name }) => name !== COUNT)
  const isLoading = ({ name }) => name === LOADING
  if (!solved) return others
  return [...others.filter(isLoading), { name: 'Violated objects', value: least(new Set(objects.map(({ object }) => object)).size, isShort), isBad: objects.length > 0 },
    { name: hasHours ? 'Violated for' : 'Violated times', unit: hasHours ? 'h' : '', value: least(violated), all: least(solved), isBad: violated > 0, hint: hasHours ? HOURS : COUNTED }, ...others.filter((item) => !isLoading(item))]
}

const dayOf = (time, zone) => showTime(time, zone).slice(0, 10)
/** The day of all times, or an empty text. The page then shows it one time only. */
export function commonDay(times, zone) {
  const days = new Set([times[0], times.at(-1)].map(({ time }) => dayOf(time, zone)))
  return days.size === 1 ? [...days][0] : ''
}
/** For example "06:30 to 11:00". A date is only there if it is different from the date before it. The end of a day is 24:00. */
export function periodText({ from, until, last = from }, day = '', zone = zoneOfBrowser()) {
  const short = (time, before) => dayOf(time, zone) === before ? showTime(time, zone).slice(11) : showTime(time, zone)
  if (!until) return from === last ? short(from, day) : `${short(from, day)} to ${short(last, dayOf(from, zone))}`
  const isMidnight = showTime(until, zone).slice(11) === '00:00' && dayOf(new Date(Date.parse(until) - 1).toISOString(), zone) === dayOf(from, zone)
  return `${short(from, day)} to ${isMidnight ? '24:00' : short(until, dayOf(from, zone))}`
}

const STEPS = [1, 2, 3, 4, 6, 12, 24]
/** The labels of the axis: the first time in each part of a day, or of each day. Labels that are too near to the one before, or to the end, are absent. Each label needs a part of 1 / most, with its date. */
export function ticksOf(times, most, zone = zoneOfBrowser()) {
  const shown = times.map(({ time, x }) => ({ time, x, day: dayOf(time, zone), clock: showTime(time, zone).slice(11) }))
  const firstOf = (hours) => shown.filter((item, i) => { const part = ({ day, clock }) => `${day} ${Math.floor(Number(clock.slice(0, 2)) / hours)}`; return !i || part(item) !== part(shown[i - 1]) })
  const hours = STEPS.find((step) => firstOf(step).length <= most)
  const found = firstOf(hours ?? 24)
  const every = Math.ceil(found.length / most)
  const ticks = []
  for (const item of found.filter((_, i) => i % every === 0)) if (!ticks.length || item.x - ticks.at(-1).x >= 80 / most && item.x <= 100 - 76 / most) ticks.push(item)
  return ticks.map(({ x, day, clock }, i) => ({ x, clock, day: day === ticks[i - 1]?.day ? '' : day }))
}

const SIZES = [10, 20, 25, 50]
/** The width of a label with its date, in pixels, and the largest number of labels. */
const [LABEL, MOST] = [100, 8]
export const mostTicks = (width) => Math.min(MOST, Math.max(1, Math.floor(width / LABEL)))

/** The numbers at the side of the diagram. The limit has its own number, thus no other number is near it. */
export function scaleOfLoading(highest) {
  const top = Math.max(120, highest * 1.05)
  let factor = 1
  while (top / (50 * factor) > 5) factor *= 10
  const size = SIZES.map((step) => step * factor).find((step) => top / step <= 5)
  const end = Math.ceil(top / size) * size
  return { end, ticks: Array.from({ length: end / size + 1 }, (_, i) => i * size).filter((value) => Math.abs(value - 100) / end > 0.09) }
}
/** The line with steps, because a value applies until the next time. The size of the drawing is 100 x 100. */
export function linePath(times, end) {
  const y = ({ loading }) => 100 - 100 * loading / end
  return groupsOf(times, ({ loading }) => loading !== null).map((group) => group.map((time, i) => `${i ? 'V' : `M${time.x} `}${y(time)}H${time.x + time.width}`).join('')).join('')
}

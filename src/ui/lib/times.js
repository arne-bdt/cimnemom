/** The scenario time of a page: which time it shows, and which authorities have data at this time. */

const HOUR = 3600 * 1000
const isGrid = (entry) => entry.kind === 'grid'
const startsOf = (entries) => [...new Set(entries.map((entry) => entry.data.scenarioTime).filter(Boolean))].sort()

/**
 * The scenario times of the grids from old to new. As in the service, data with a period only gives a time if there is no other data,
 * and data for all times only if there is nothing else.
 */
export function scenarioTimes(entries) {
  const grids = entries.filter(isGrid)
  for (const list of [grids.filter((entry) => !entry.period), grids.filter((entry) => entry.applies?.from)]) if (startsOf(list).length) return startsOf(list)
  return startsOf(grids)
}
const ownOf = (entries, mas) => entries.filter((entry) => isGrid(entry) && (!mas.length || mas.includes(entry.data.mas)))
/** The times of the selected authorities. If they have none, the times of the dataset. */
const timesFor = (entries, mas) => { const own = ownOf(entries, mas); return scenarioTimes(own).length ? own : entries.filter(isGrid) }

// [impl->dsn~ui-scenario-time~2]
/** The period to which a scenario time belongs, or null. Without a time resolution, a time stands for its hour. */
function periodOf({ applies, data }) {
  const [from, until] = [applies?.from, applies?.until]
  if (applies && !from) return null
  const start = Date.parse(from ?? data.scenarioTime)
  const hour = Math.floor(start / HOUR) * HOUR
  return !applies || from === until ? [hour, hour + HOUR] : [start, until ? Date.parse(until) : Infinity]
}

/** The same rule as in the service: the last data that is not after the moment, and otherwise the first one. */
function isBetter(entry, other, moment) {
  const [one, two] = [entry, other].map(({ data }) => data.scenarioTime ? Date.parse(data.scenarioTime) : -Infinity)
  return one > moment === two > moment ? one > moment ? one < two : one > two : two > moment
}
/** The data that a context contains at a moment: one version for each profile of each authority. */
function chosenAt(entries, moment) {
  const chosen = new Map()
  for (const entry of entries) {
    const series = `${entry.kind} ${entry.data.profile} ${entry.data.mas}`
    if (!chosen.has(series) || isBetter(entry, chosen.get(series), moment)) chosen.set(series, entry)
  }
  return new Set(chosen.values())
}
const contextAt = (entries, time) => chosenAt(entries.filter((entry) => isAt(entry, time)), Date.parse(time))

const LONG = 23 * HOUR
/**
 * The scenario time whose period contains the present moment, or null. The shortest period applies.
 * Of equal periods, the last one that started applies, and otherwise the first one.
 * All data at this time must also apply now. Without this rule, a daily EQ would show the operation of midnight with the name "Now".
 * @param now the present moment in milliseconds
 * @returns the time, and whether its period is a day or longer
 */
export function nowOf(entries, mas = [], now = Date.now()) {
  const own = timesFor(entries, mas)
  const times = new Set(scenarioTimes(own))
  const isNow = (period) => period[0] <= now && now < period[1]
  const found = own.filter(({ data }) => times.has(data.scenarioTime)).map((entry) => ({ time: entry.data.scenarioTime, start: Date.parse(entry.data.scenarioTime), period: periodOf(entry) })).filter(({ period }) => period && isNow(period))
    .map(({ period: [from, until], ...item }) => ({ ...item, length: until - from }))
    .sort((a, b) => a.length - b.length || (a.start > now) - (b.start > now) || (a.start > now ? a.start - b.start : b.start - a.start))
  if (!found.length) return null
  const present = chosenAt(own.filter((entry) => { const period = periodOf(entry); return !period || isNow(period) }), now)
  const best = found.find(({ time }, i) => found.findIndex((item) => item.time === time) === i && contextAt(own, time).isSubsetOf(present))
  return best ? { time: best.time, isLong: best.length >= LONG } : null
}
/** The scenario time of now, or an empty text. */
export const timeOfNow = (entries, mas, now) => nowOf(entries, mas, now)?.time ?? ''

/**
 * The selection with a real time. Without a time in the address, this is the time of now, then the time that the user looked at last, then the first time.
 * @param data the data of the page with its entries and the member lastTime
 */
export function withTime(selection, data, now = Date.now()) {
  if (selection.scenarioTime) return selection
  const times = scenarioTimes(timesFor(data.entries, selection.mas))
  const scenarioTime = timeOfNow(data.entries, selection.mas, now) || (times.includes(data.lastTime) ? data.lastTime : times[0] ?? '')
  return scenarioTime ? { ...selection, scenarioTime } : selection
}

/** The time with the smallest distance. Of two equal distances, the earlier one. */
export const nearestTime = (times, time) => times.toSorted((a, b) => Math.abs(Date.parse(a) - Date.parse(time)) - Math.abs(Date.parse(b) - Date.parse(time)) || Date.parse(a) - Date.parse(b))[0] ?? ''

/** The same rule as in the service. The end is not a part of a period. */
function isAt({ applies, data }, time) {
  const [now, from, until] = [time, applies ? applies.from : data.scenarioTime, applies ? applies.until : data.scenarioTime].map((value) => value ? Date.parse(value) : null)
  if (from !== null && from === until) return now === from
  return (from === null || from <= now) && (until === null || now < until)
}

// [impl->dsn~ui-absent-authorities~3]
/**
 * Which of the selected authorities have data at the time of the selection.
 * @returns the authorities that the dataset contains, and those without data at this time, each with its nearest time
 */
export function authoritiesAt(entries, { mas, scenarioTime }) {
  const groups = Map.groupBy(ownOf(entries, mas).filter((entry) => entry.data.mas), (entry) => entry.data.mas)
  const absent = scenarioTime ? [...groups].filter(([, own]) => !own.some((entry) => isAt(entry, scenarioTime))) : []
  return { all: [...groups.keys()], absent: absent.map(([name, own]) => ({ mas: name, time: nearestTime(startsOf(own), scenarioTime) })) }
}

/**
 * The scenario time of each authority with the same data as at a different time. For example, the data of 14:30 applies to the complete hour.
 * @returns for each authority with data at this time its own scenario time, or an empty text if no scenario time has exactly this data
 */
export function ownTimesAt(entries, time) {
  const shared = entries.filter((entry) => !isGrid(entry))
  const groups = Map.groupBy(entries.filter((entry) => isGrid(entry) && entry.data.mas), (entry) => entry.data.mas)
  return new Map([...groups].filter(([, own]) => own.some((entry) => isAt(entry, time))).map(([mas, own]) => {
    const [all, times] = [[...own, ...shared], new Set(scenarioTimes(own))]
    const wanted = contextAt(all, time)
    const starts = [...new Set([...wanted].filter(isGrid).map((entry) => entry.data.scenarioTime))].filter((start) => times.has(start)).sort().reverse()
    const isSame = (start) => { const found = contextAt(all, start); return found.size === wanted.size && found.isSubsetOf(wanted) }
    return [mas, starts.find((start) => Date.parse(start) === Date.parse(time)) ?? starts.find(isSame) ?? '']
  }))
}

/**
 * What a request must contain: the real time, and only the authorities with data at this time. The service rejects the others.
 * If none has data, or if the entries belong to a different version, all of them stay.
 */
export function contextOfPage(selection, data) {
  const wanted = withTime(selection, data)
  if (!wanted.mas.length || data.at !== undefined && data.at !== selection.at) return wanted
  const { absent } = authoritiesAt(data.entries, wanted)
  const mas = wanted.mas.filter((name) => !absent.some((item) => item.mas === name))
  return mas.length && absent.length ? { ...wanted, mas } : wanted
}

/**
 * The same for a request about a period: an authority without data at the first time can have data at the others.
 * @param times the times of the period, from old to new
 * @returns the context, and the names of the selected authorities without data in the complete period
 */
export function contextOfPeriod(selection, data, times) {
  const wanted = withTime(selection, data)
  const [first, last] = [times[0], times.at(-1)].map((time) => Date.parse(time))
  const isIn = ({ applies, data: { scenarioTime } }) => {
    const [from, until] = [applies ? applies.from : scenarioTime, applies ? applies.until : scenarioTime].map((time) => time ? Date.parse(time) : null)
    return (from === null || from <= last) && (until === null || until > first || from === until && from === first)
  }
  const groups = Map.groupBy(ownOf(data.entries, wanted.mas).filter((entry) => entry.data.mas), (entry) => entry.data.mas)
  const absent = [...groups].filter(([, own]) => !own.some(isIn)).map(([mas]) => mas)
  const mas = wanted.mas.filter((name) => !absent.includes(name))
  return { context: mas.length ? { ...wanted, mas } : wanted, absent }
}

const LAST = 'cimnemom.times'
const readAll = (storage) => { try { return JSON.parse(storage?.getItem(LAST)) ?? {} } catch { return {} } }
/** The time that a user looked at last in a dataset. Without a login, the browser has one user. */
export const lastTime = (dataset, user, storage) => readAll(storage)[user ?? '']?.[dataset] ?? ''
/** @param datasets the datasets that exist. The browser forgets the times of the others. */
export function rememberTime(dataset, user, time, datasets, storage) {
  const all = readAll(storage)
  const own = Object.fromEntries(Object.entries(all[user ?? ''] ?? {}).filter(([name]) => datasets.includes(name)))
  try { storage?.setItem(LAST, JSON.stringify({ ...all, [user ?? '']: { ...own, [dataset]: time } })) } catch { /* The next visit then starts with a different time. */ }
}

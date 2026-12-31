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

// [impl->dsn~ui-scenario-time~1]
/** The period to which a scenario time belongs, or null. Without a time resolution, a time stands for its hour. */
function periodOf({ applies, data }) {
  const [from, until] = [applies?.from, applies?.until]
  if (applies && !from) return null
  const start = Date.parse(from ?? data.scenarioTime)
  const hour = Math.floor(start / HOUR) * HOUR
  return !applies || from === until ? [hour, hour + HOUR] : [start, until ? Date.parse(until) : Infinity]
}

/**
 * The scenario time whose period contains the present moment, or an empty text. The shortest period applies.
 * Of equal periods, the last one that started applies, and otherwise the first one.
 * @param now the present moment in milliseconds
 */
export function timeOfNow(entries, mas = [], now = Date.now()) {
  const own = timesFor(entries, mas)
  const times = new Set(scenarioTimes(own))
  const found = own.filter(({ data }) => times.has(data.scenarioTime)).map((entry) => ({ time: entry.data.scenarioTime, period: periodOf(entry) }))
    .filter(({ period }) => period && period[0] <= now && now < period[1])
  if (!found.length) return ''
  const length = Math.min(...found.map(({ period: [from, until] }) => until - from))
  const best = found.filter(({ period: [from, until] }) => until - from === length).map(({ time }) => time).sort()
  return best.findLast((time) => Date.parse(time) <= now) ?? best[0]
}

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

// [impl->dsn~ui-absent-authorities~1]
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

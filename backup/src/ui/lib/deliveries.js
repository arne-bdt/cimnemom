import { change, read } from './api.js'
import { showAuthority, showPeriod, showTime, zoneOfBrowser } from './model.js'
import { counted } from './names.js'

/** The deliveries of other authorities in an archive: the week, one hour, and the imports. The page calls a set of the service "delivery". */

const [MINUTE, DAY] = [60_000, 24 * 60 * 60_000]
const iso = (time) => new Date(time).toISOString().replace('.000Z', 'Z')

// [impl->dsn~ui-deliveries~1]
/** The archive in the address, or the first one. Null: the user cannot see such an archive. */
export const archiveOf = (archives, name) => (name ? archives.find((archive) => archive.name.toLowerCase() === name.toLowerCase()) : archives[0]) ?? null
export const pathOf = (archive) => `/delivery-archives/${encodeURIComponent(archive)}`
export const fileAddress = (archive, model) => `${pathOf(archive)}/models/${model}/file`

export const readOverview = (archive, { from, to, step, authority }, signal) =>
  read(`${pathOf(archive)}/overview?${new URLSearchParams({ from, to, step, ...authority ? { authority } : {} })}`, signal)
export const readImports = (archive, limit, before, signal) => read(`${pathOf(archive)}/runs?${new URLSearchParams({ limit, ...before ? { before } : {} })}`, signal)
export const readImport = (archive, id, signal) => read(`${pathOf(archive)}/runs/${encodeURIComponent(id)}`, signal)
const readSets = (archive, from, to, authority, signal) => read(`${pathOf(archive)}/sets?${new URLSearchParams({ from, to, authority })}`, signal)
export const deleteImport = (archive, id) => change(`${pathOf(archive)}/runs/${encodeURIComponent(id)}`, { method: 'DELETE' })

// ---- The times ----

export const PERIODS = [[1, '1 day'], [3, '3 days'], [7, '1 week']]
export const STEPS = [['PT1H', '1 hour', 60], ['PT30M', '30 minutes', 30], ['PT15M', '15 minutes', 15], ['PT5M', '5 minutes', 5]]
const [WEEK, HOUR] = [7, 'PT1H']
/** The address can contain any text. */
export const daysOf = (text) => PERIODS.find(([days]) => `${days}` === text)?.[0] ?? WEEK
export const stepOf = (text) => STEPS.find(([step]) => step === text)?.[0] ?? HOUR
export const minutesOf = (step) => STEPS.find(([name]) => name === step)[2]
/** A day can have 25 hours. */
const HOURS_OF_DAY = 25
export const isPossible = (days, step, maxTimes) => days * HOURS_OF_DAY * 60 / minutesOf(step) <= maxTimes

export const isDay = (text) => /^\d{4}-\d{2}-\d{2}$/.test(text) && !Number.isNaN(Date.parse(text)) && new Date(text).toISOString().startsWith(text)
export const dayOf = (time, zone) => showTime(time, zone).slice(0, 10)
const clockOf = (time, zone) => showTime(time, zone).slice(11)
export const addDays = (day, count) => new Date(Date.parse(day) + count * DAY).toISOString().slice(0, 10)

/** The first minute of a day. The clocks can change at midnight, thus the function looks for the first time with this date. */
export function startOfDay(day, zone = zoneOfBrowser()) {
  let [before, after] = [-15 * 60, 15 * 60]
  const at = (minutes) => iso(Date.parse(day) + minutes * MINUTE)
  while (after - before > 1) {
    const middle = Math.floor((before + after) / 2)
    if (dayOf(at(middle), zone) >= day) after = middle
    else before = middle
  }
  return at(after)
}
export const periodOf = (day, days, zone) => ({ from: startOfDay(day, zone), to: startOfDay(addDays(day, days), zone) })

/**
 * The days that contain data around now: as many of them as possible, and today.
 * @param overview the overview of the days around today
 * @param imports the newest imports. They tell the days if there is no data around now.
 */
export function firstDayOf(overview, imports, today, days, zone) {
  const all = overview.authorities.flatMap(({ states }) => [...states].flatMap((state, i) => state === '-' ? [] : [i]))
  const filled = new Set([...new Set(all)].map((i) => dayOf(timeAt(overview, i), zone)))
  if (!filled.size) {
    const last = imports.find((item) => item.status === 'COMPLETE' && item.last)?.last
    return last ? addDays(dayOf(last, zone), 1 - days) : today
  }
  const countFrom = (first) => Array.from({ length: days }, (_, i) => addDays(first, i)).filter((day) => filled.has(day)).length
  // The first one of two equal results applies. It is the latest one.
  const [first] = Array.from({ length: days }, (_, i) => addDays(today, -i)).map((day) => [day, countFrom(day)]).reduce((best, next) => next[1] > best[1] ? next : best)
  return first
}
/** The days for this search. */
export const around = (today, days, zone) => periodOf(addDays(today, 1 - days), 2 * days - 1, zone)

const timeAt = ({ from, step }, place) => iso(Date.parse(from) + place * step * 1000)

/** The days of an overview with their places. A day can have 23 or 25 hours, and some time zones start in the middle of an hour of UTC. */
export function daysIn(overview, zone) {
  const found = []
  for (let place = 0; place < overview.times; place++) {
    const time = timeAt(overview, place)
    const day = dayOf(time, zone)
    if (found.at(-1)?.day !== day) found.push({ day, first: place, count: 0, clocks: [] })
    found.at(-1).count++
    found.at(-1).clocks.push(clockOf(time, zone))
  }
  return found
}
/**
 * The labels above the hours of one day.
 * @param width the pixels of one place
 */
export function labelsOf({ clocks }, width) {
  const distance = [1, 2, 3, 6, 12, 24].find((hours) => hours * 60 >= minutesBetween(clocks) * Math.ceil(LABEL / width)) ?? 24
  // The second one of two equal hours has the difference from UTC. One label is sufficient.
  return clocks.flatMap((clock, place) => clock.slice(3, 5) === '00' && Number(clock.slice(0, 2)) % distance === 0 && clocks.findIndex((other) => other.slice(0, 5) === clock.slice(0, 5)) === place ? [{ place, text: clock.slice(0, 2) }] : [])
}
const LABEL = 20
const minutesBetween = ([one, other]) => other ? Math.max(1, (60 * 24 + minutes(other) - minutes(one)) % (60 * 24)) : 60
const minutes = (clock) => 60 * Number(clock.slice(0, 2)) + Number(clock.slice(3, 5))

// ---- The states ----

/** Each state has a symbol and a text, thus the color is never the only difference. */
export const STATES = {
  complete: { symbol: '', text: 'complete', about: 'The newest delivery contains all files.' },
  older: { symbol: '‹', text: 'older delivery', about: 'The newest delivery is not usable. The newest complete one before it applies.' },
  partly: { symbol: '', text: 'only a part of the time', about: 'For some minutes, there is no delivery.' },
  incomplete: { symbol: '!', text: 'incomplete', about: 'A file is missing or not readable. No delivery is usable.' },
  conflict: { symbol: '×', text: 'conflict', about: 'The files do not agree with each other. No delivery is usable.' },
  missing: { symbol: '–', text: 'missing', about: 'Nothing arrived, but the authority has deliveries before and after this time, or most authorities have one for this time.' },
  nothing: { symbol: '', text: 'nothing', about: 'Nothing arrived, and also most other authorities have no delivery for this time.' },
}
const LETTERS = { C: 'complete', O: 'older', P: 'partly', I: 'incomplete', X: 'conflict' }
/** The marks tell that the user must examine a delivery. The service sends the most important one of a cell. */
export const MARKS = {
  V: { name: 'changed', symbol: '≠', text: 'with a file that also exists with different content', about: 'An import contains a file with the same identifier and different content. The delivery uses the content that arrived first.' },
  T: { name: 'other', symbol: '~', text: 'with a file of a different time', about: 'No header tells that the file belongs to this time. Possibly a file is missing. This is correct if a profile has a larger distance between its times.' },
  S: { name: 'replaced', symbol: '↻', text: 'with a file for an older version', about: 'A file of the delivery names an older version of a different file, for example a TP the SSH before its correction. Possibly the TP needs a correction too.' },
  L: { name: 'assumed', symbol: '?', text: 'for an assumed period', about: 'No file tells the end of the delivery, and possibly the next delivery is missing.' },
}
export const OTHER = MARKS.T
export const MANY = { text: 'more than one delivery', about: 'More than one import contains this time, with different files.' }

/**
 * The cells of all authorities.
 * @returns rows with a list of { state, mark, versions }. The mark is a letter of MARKS or an empty text.
 */
export function rowsOf({ authorities, times }) {
  const isUsual = Array.from({ length: times }, (_, place) => 2 * authorities.filter(({ states }) => states[place] !== '-').length > authorities.length)
  const names = shortNames(authorities.map(({ authority }) => showAuthority(authority)))
  return authorities.map(({ authority, states, marks, versions }, i) => {
    const [first, last] = [states.search(/[^-]/), states.search(/[^-]-*$/)]
    return { authority, name: names[i], cells: Array.from({ length: times }, (_, place) => ({
      state: LETTERS[states[place]] ?? (isUsual[place] || place > first && place < last ? 'missing' : 'nothing'), mark: MARKS[marks[place]] ? marks[place] : '', versions: versions[place] })) }
  })
}
/** The names without the parts at the start and at the end that all of them have, for example "www." and "/planning". */
export function shortNames(names) {
  if (names.length < 2) return names
  const common = (parts) => { let count = 0; while (parts.every((list) => list.length > count + 1 && list[count] === parts[0][count])) count++; return count }
  const parts = names.map((name) => name.split(/(?<=[./])|(?=[./])/).filter(Boolean))
  const start = common(parts)
  const rest = parts.map((list) => list.slice(start))
  const end = common(rest.map((list) => list.toReversed()))
  return rest.map((list) => list.slice(0, list.length - end).join('').replace(/^[./]+|[./]+$/g, ''))
}
/** How many cells have each state. The marks are also members. */
export function countStates(rows) {
  const counts = { ...Object.fromEntries(Object.keys(STATES).map((state) => [state, 0])), ...Object.fromEntries(Object.values(MARKS).map(({ name }) => [name, 0])), many: 0 }
  for (const { cells } of rows) for (const { state, mark, versions } of cells) {
    counts[state]++
    if (mark) counts[MARKS[mark].name]++
    if (versions > 1) counts.many++
  }
  return counts
}
/** The mark is more important than the state, because the color also shows the state. */
export const signOf = ({ state, mark }) => MARKS[mark]?.symbol ?? STATES[state].symbol
export const describeCell = ({ state, mark, versions }) => [STATES[state].text + (mark ? ` ${MARKS[mark].text}` : ''), ...versions > 1 ? [`${versions} deliveries`] : []].join(', ')

/** Equal cells one after the other, as a text for the table. The parts of a day have only the time of the day. */
export function partsOfDay(cells, day, overview, zone) {
  const parts = []
  for (let place = day.first; place < day.first + day.count; place++) {
    const text = describeCell(cells[place])
    if (parts.at(-1)?.text === text) parts.at(-1).count++
    else parts.push({ text, place, count: 1, state: cells[place].state })
  }
  const clock = (place) => place === day.first + day.count ? '24:00' : day.clocks[place - day.first]
  return parts.map((part) => ({ ...part, time: timeAt(overview, part.place), period: part.count === day.count ? 'all day' : `${clock(part.place)} to ${clock(part.place + part.count)}`, zone }))
}

/** The new place of the cursor after a key, or null. */
export function moveCursor({ row, place }, { key, ctrlKey }, days, rowCount) {
  const last = days.at(-1).first + days.at(-1).count - 1
  const day = days.findLastIndex(({ first }) => first <= place)
  const limited = (value, most) => Math.min(most, Math.max(0, value))
  const moves = {
    ArrowRight: () => ctrlKey ? { row, place: days[day + 1]?.first ?? last } : { row, place: limited(place + 1, last) },
    ArrowLeft: () => ctrlKey ? { row, place: days[place > days[day].first ? day : Math.max(0, day - 1)].first } : { row, place: limited(place - 1, last) },
    ArrowDown: () => ({ row: limited(row + 1, rowCount - 1), place }), ArrowUp: () => ({ row: limited(row - 1, rowCount - 1), place }),
    PageDown: () => ({ row: limited(row + 10, rowCount - 1), place }), PageUp: () => ({ row: limited(row - 10, rowCount - 1), place }),
    Home: () => ({ row: ctrlKey ? 0 : row, place: 0 }), End: () => ({ row: ctrlKey ? rowCount - 1 : row, place: last }),
  }
  return Object.hasOwn(moves, key) ? moves[key]() : null
}
/** The place of a time, or null if it is not in the overview. */
export function placeOf(overview, time) {
  const place = Math.floor((Date.parse(time) - Date.parse(overview.from)) / 1000 / overview.step)
  return place >= 0 && place < overview.times ? place : null
}
export { timeAt }

// ---- One hour ----

// [impl->dsn~ui-delivery~1]
/** The scenario times are often in the middle of an hour. Then the time of the first delivery with the length of the step is the time of the hour. */
export function beginOf(sets, from, to) {
  const first = sets.map(({ start }) => start).filter((start) => Date.parse(start) >= Date.parse(from)).sort((a, b) => Date.parse(a) - Date.parse(b))[0]
  // The time after the usual end is only an assumption.
  const lastOf = ({ start, end, assumedFrom }) => assumedFrom && Date.parse(assumedFrom) > Date.parse(start) ? assumedFrom : end
  const isLong = (set) => Date.parse(lastOf(set)) - Date.parse(set.start) >= Date.parse(to) - Date.parse(from)
  return first && sets.some((set) => Date.parse(set.start) === Date.parse(first) && isLong(set)) ? first : from
}
/** All deliveries of an authority for one time, in groups with the same period. The newest one is the first in each group. */
export async function readHour(archive, authority, from, step, signal) {
  const to = iso(Date.parse(from) + minutesOf(step) * MINUTE)
  const all = await readSets(archive, from, to, authority, signal)
  const begin = beginOf(all, from, to)
  // The service tells what applies at the start of the requested period.
  const sets = Date.parse(begin) === Date.parse(from) ? all : await readSets(archive, begin, to, authority, signal)
  const groups = new Map()
  for (const set of sets) {
    const key = `${set.start} ${set.end}`
    if (!groups.has(key)) groups.set(key, { start: set.start, end: set.end, sets: [] })
    groups.get(key).sets.push(set)
  }
  return { from, to, groups: [...groups.values()], sets }
}
export const STATUS = { COMPLETE: STATES.complete, INCOMPLETE: STATES.incomplete, CONFLICT: STATES.conflict }
/** Which delivery applies, and why. */
export function verdictOf({ isApplied, isOlder, status }) {
  if (isApplied) return { isApplied, text: isOlder ? 'It applies, because no newer delivery is usable.' : 'It applies, because it is the newest delivery.' }
  if (status === 'COMPLETE') return { isApplied, text: 'It does not apply, because a newer delivery is also complete.' }
  return { isApplied, text: status === 'CONFLICT' ? 'It cannot apply, because its files do not agree with each other.' : 'It cannot apply, because it is not complete.' }
}
/** The marks of one delivery. One delivery can have more than one. */
export const marksOf = ({ otherContents, otherTimes, oldVersions, assumedFrom }) => [...otherContents.length ? [MARKS.V] : [], ...otherTimes.length ? [MARKS.T] : [], ...oldVersions.length ? [MARKS.S] : [], ...assumedFrom ? [MARKS.L] : []]
export const newerText = ({ count }) => `${counted(count, 'import')} with possibly newer data`
/** A file of a different time in a sentence, for example "TP from 2026-01-05 00:00" */
export const otherText = ({ profile, start }, zone) => `${profile} ${start ? `from ${showTime(start, zone)}` : 'without a time'}`

/** The sizes are very different, thus a small one also gets a number. */
export const megabytes = (bytes) => (bytes / 1e6).toLocaleString('en', bytes < 1e6 ? { maximumSignificantDigits: 2 } : { maximumFractionDigits: 1 })

// ---- The imports ----

// [impl->dsn~ui-imports~1]
export const IMPORT_STATES = { OPEN: { symbol: '…', text: 'Open', kind: 'edited' }, COMPLETE: { symbol: '✓', text: 'Complete', kind: 'good' }, FAILED: { symbol: '✗', text: 'Failed', kind: 'missing' } }
/** The results of the files. The first two are the usual ones. */
export const RESULTS = {
  NEW: { text: 'New', about: 'The archive did not have the file.' }, KNOWN: { text: 'Known', about: 'The archive had the same file before.' },
  CONFLICT: { text: 'Conflict', about: 'The archive has a file with the same identifier and different content.' }, UNREADABLE: { text: 'Not readable', about: 'The archive keeps the file, but nobody can use it.' },
  DAMAGED: { text: 'Damaged', about: 'The archive does not have this file.' }, IGNORED: { text: 'Ignored', about: 'This is not a CIMXML file.' },
}
const REJECTED = ['CONFLICT', 'UNREADABLE', 'DAMAGED']
export const isRejected = ({ result }) => REJECTED.includes(result)
export const rejectedOf = ({ files }) => REJECTED.reduce((sum, name) => sum + (files[name] ?? 0), 0)
/** How many files have each result. */
export const countResults = (files) => files.reduce((counts, { result }) => ({ ...counts, [result]: (counts[result] ?? 0) + 1 }), {})
/** For example "48 new, 2 not readable" */
export const resultText = (counts) => Object.entries(RESULTS).filter(([name]) => counts[name]).map(([name, { text }]) => `${counts[name].toLocaleString('en')} ${text.toLowerCase()}`).join(', ') || 'no files'
export const deliveryText = (sets = {}) => Object.entries(STATUS).filter(([name]) => sets[name]).map(([name, { text }]) => `${sets[name].toLocaleString('en')} ${name === 'CONFLICT' ? 'with a conflict' : text}`).join(', ') || 'no deliveries'
/** The end of an import. It is usually on the same day as the start, thus the time is sufficient. */
export const endText = ({ started, ended }, zone) => !ended ? '' : dayOf(ended, zone) === dayOf(started, zone) ? clockOf(ended, zone) : showTime(ended, zone)
/** The times of the files of an import */
export const timesText = ({ first, last }, zone) => !first ? '' : first === last ? showTime(first, zone) : showPeriod({ from: first, until: last }, zone).replace(/^from /, '')

/** The filter of the list */
export const FILTERS = [['', 'All'], ['OPEN', 'Open'], ['FAILED', 'Failed'], ['COMPLETE', 'Complete'], ['REJECTED', 'With rejected files']]
export const hasFilter = (item, filter) => !filter || (filter === 'REJECTED' ? rejectedOf(item) > 0 : item.status === filter)

// [impl->dsn~ui-deliveries~1]
/**
 * What the week cannot show: imports without deliveries, and files whose time nobody knows.
 * @param imports the newest imports
 * @returns texts, each with the filter of the list that shows these imports
 */
export function notInWeek(imports, { from, to }) {
  const [start, end] = [Date.parse(from), Date.parse(to)]
  // Without a known time, the start of the import decides.
  const here = imports.filter(({ first, last, started }) => Date.parse(first ?? started) < end && Date.parse(last ?? started) >= start)
  const [open, failed, rejected] = ['OPEN', 'FAILED', 'REJECTED'].map((filter) => here.filter((item) => hasFilter(item, filter)))
  const files = rejected.reduce((sum, item) => sum + rejectedOf(item), 0)
  return [
    ...open.length ? [{ filter: 'OPEN', text: counted(open.length, 'open import') }] : [],
    ...failed.length ? [{ filter: 'FAILED', text: counted(failed.length, 'failed import') }] : [],
    ...rejected.length ? [{ filter: 'REJECTED', text: `${counted(rejected.length, 'import')} with ${counted(files, 'rejected file')}` }] : [],
  ]
}

// ---- The archives ----

// [impl->dsn~ui-archives~1]
/** The service sends a period in the form of ISO 8601, for example PT1H or PT24H. */
export function minutesOfPeriod(text) {
  const [, days, hours, mins, seconds] = /^P(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:([\d.]+)S)?)?$/.exec(text) ?? []
  return Number(days ?? 0) * 24 * 60 + Number(hours ?? 0) * 60 + Number(mins ?? 0) + Number(seconds ?? 0) / 60
}
export const newArchive = () => ({ name: '', profiles: 'EQ, SSH, TP', minutes: '60' })
export const formOfArchive = ({ name, profiles, longestSet }) => ({ name, profiles: profiles.join(', '), minutes: `${minutesOfPeriod(longestSet)}` })
export const profilesOf = (text) => [...new Set(text.split(/[\s,;]+/).filter(Boolean))]
/** @param old the archive that the form changes, or null for a new one */
export function problemOfArchive(form, archives, old = null) {
  if (!form.name.trim()) return 'Enter a name for the archive.'
  if (!old && archiveOf(archives, form.name.trim())) return `There is an archive with the name ${form.name.trim()}.`
  if (!profilesOf(form.profiles).length) return 'Enter the profiles that a complete delivery needs, for example EQ, SSH, TP.'
  return Number(form.minutes) > 0 ? '' : 'Enter the longest period of a delivery in minutes.'
}
export const saveArchive = (form) => change(pathOf(form.name.trim()), { method: 'PUT', type: 'application/json',
  body: JSON.stringify({ profiles: profilesOf(form.profiles), longestSet: `PT${Math.round(Number(form.minutes) * 60)}S` }) })
export const deleteArchive = (name) => change(pathOf(name), { method: 'DELETE' })

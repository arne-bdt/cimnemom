import { contextOfPage, contextOfPeriod, nearestTime } from './times.js'
import { FIRST, VIEWS, showsLater } from './views.js'

/** Functions that change the answers of the service into the content of the pages. They do not use the document. */

const SINGLE = ['dataset', 'view', 'at', 'into', 'date', 'agreed', 'scenarioTime', 'start', 'version', 'graph', 'day', 'type', 'search', 'object', 'commit', 'page', 'sort', 'with', 'profile', 'report', 'mode', 'flow', 'project', 'calculation', 'property', 'state', 'group', 'run', 'archive', 'authority', 'time', 'days', 'step', 'import', 'from', 'to', 'objects', 'chosen']
/** The parameters that belong to one page. A link to a different page does not keep them. */
export const NO_DETAILS = { graph: '', day: '', type: '', search: '', object: '', commit: '', page: '', sort: '', with: '', profile: '', report: '', mode: '', flow: '', project: '', calculation: '', property: '', state: '', group: '', run: '', authority: '', time: '', days: '', step: '', import: '', from: '', to: '', objects: '', chosen: '' }
/** The filter, the sequence and the page of the table with the changes. They change only what the page shows, and not what it reads. */
export const NO_FILTER = { graph: '', type: '', property: '', state: '', search: '', sort: '', page: '' }
/** With more columns, the table is not readable. The user then selects a day. */
export const MAX_TIMES = 48

// [impl->dsn~ui-later-date~3]
/** The place of the calculated grid until the page knows its temporary branch. No request contains it. */
export const LATER = 'branch=temporary-grid'
const isDate = (text) => /^\d{4}-\d{2}-\d{2}$/.test(text) && !Number.isNaN(Date.parse(text))
const isCalculated = ({ at, into }) => at.startsWith('branch=temporary-') && !into
/** The selection of the grid at a later date, and without a date the selection of today. */
export const atDate = (selection, date, agreed = '') => ({ ...selection, at: date ? LATER : '', into: '', date, agreed: date ? agreed : '', kept: null, page: '' })

// [impl->dsn~ui-address~2]
/** Read the selection of the user from the address of the page. */
export function readSelection(search) {
  const parameters = new URLSearchParams(search)
  const selection = Object.fromEntries(SINGLE.map((name) => [name, parameters.get(name) ?? '']))
  selection.mas = parameters.getAll('mas')
  if (!Object.hasOwn(VIEWS, selection.view)) selection.view = FIRST
  const { dataset, date, agreed } = selection
  if (!isDate(date) || selection.at) return { ...selection, date: '', agreed: '', kept: null }
  // This page shows the grid of today. The next page shows the date of the user again.
  if (!showsLater(selection.view)) return { ...selection, date: '', agreed: '', kept: { dataset, date, agreed } }
  return { ...selection, at: LATER, into: '', kept: null }
}

/**
 * The address of a later date contains only the date, because the temporary branch disappears. A page without later dates keeps the date for the next page.
 * A different version and a different dataset have no date.
 */
export function writeSelection(selection) {
  const parameters = new URLSearchParams()
  const isLater = Boolean(selection.date) && isCalculated(selection)
  const { kept } = selection
  const later = isLater ? selection : kept && !selection.at && (!kept.dataset || kept.dataset === selection.dataset) ? kept : { date: '', agreed: '' }
  const values = { ...selection, at: isLater ? '' : selection.at, date: later.date, agreed: later.agreed }
  for (const name of SINGLE) if (values[name]) parameters.set(name, values[name])
  for (const authority of selection.mas) parameters.append('mas', authority)
  return `?${parameters}`
}

/** The parameters for a branch or a tag. The value has the form "branch=work" or "tag=v1". */
export function versionParameters(at) {
  const [type, ...name] = at.split('=')
  return ['branch', 'tag', 'commit', 'asOf'].includes(type) ? [[type, name.join('=')]] : []
}

// [impl->dsn~ui-scenario-time~2]
/**
 * The parameters that select the context of a request. All pages, exports and queries use this function. They always contain a real time.
 * @param data  the data of the page, or a different version with its entries
 * @param times the times of a request about a period. With an empty list, the request is about the scenario time.
 */
export function contextParameters(selection, data, times = []) {
  if (!data?.entries) throw new TypeError('A context needs the data of its version, because this data gives the scenario time.')
  const context = times.length ? contextOfPeriod(selection, data, times).context : contextOfPage(selection, data)
  const parameters = new URLSearchParams(versionParameters(context.at))
  for (const authority of context.mas) parameters.append('mas', authority)
  for (const name of ['scenarioTime', 'start', 'version']) if (context[name]) parameters.set(name, context[name])
  return parameters
}

// [impl->dsn~ui-local-time~3]
const formats = new Map()
/** A page can show the same time hundreds of times, for example the periods of a week, and its conversion is slow. */
const known = new Map()
const MAX_KNOWN = 10_000
export const zoneOfBrowser = () => Intl.DateTimeFormat().resolvedOptions().timeZone

/** The bar of the page shows the time zone one time, for all times of the page. */
export const zoneName = (zone = zoneOfBrowser()) => zone.replaceAll('_', ' ')

/** The parts of a time: the date, the time and the difference from UTC. */
function partsOf(time, zone) {
  const key = `${zone} ${time}`
  if (!known.has(key)) {
    if (known.size >= MAX_KNOWN) known.clear()
    known.set(key, findParts(time, zone))
  }
  return known.get(key)
}
function findParts(time, zone) {
  if (!formats.has(zone)) formats.set(zone, new Intl.DateTimeFormat('en-CA', { timeZone: zone, hourCycle: 'h23', timeZoneName: 'longOffset',
    year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit' }))
  const part = Object.fromEntries(formats.get(zone).formatToParts(new Date(time)).map(({ type, value }) => [type, value]))
  return { day: `${part.year}-${part.month}-${part.day}`, clock: `${part.hour}:${part.minute}${part.second === '00' ? '' : `:${part.second}`}`,
    offset: /^GMT(\+00:00)?$/.test(part.timeZoneName) ? 'UTC' : part.timeZoneName.replace('GMT', '') }
}
const HOUR = 3600 * 1000
/** At the end of the summer time, one hour occurs two times. Only there, the text has the difference from UTC. */
function clockOf(time, zone) {
  const { clock, offset } = partsOf(time, zone)
  const isRepeated = [-HOUR, HOUR].some((step) => partsOf(Date.parse(time) + step, zone).clock === clock)
  return isRepeated ? `${clock} ${offset}` : clock
}
export const isSameDay = (one, other, zone = zoneOfBrowser()) => partsOf(one, zone).day === partsOf(other, zone).day
export const showClock = (time, zone = zoneOfBrowser()) => clockOf(time, zone)
/** A time in the time zone of the user. */
export const showTime = (time, zone = zoneOfBrowser()) => time ? `${partsOf(time, zone).day} ${clockOf(time, zone)}` : ''
/** The time with its difference from UTC, for a text outside of the page or for a detail. */
export const showFullTime = (time, zone = zoneOfBrowser()) => time ? `${partsOf(time, zone).day} ${partsOf(time, zone).clock} ${partsOf(time, zone).offset}` : ''
// [impl->dsn~ui-change-table~1]
/** The times for which some data applies. The end is not a part of it. */
export function showPeriod({ from, until } = {}, zone = zoneOfBrowser()) {
  if (!from && !until) return 'for all times'
  if (from === until) return `only at ${showTime(from, zone)}`
  if (!until) return `from ${showTime(from, zone)}`
  if (!from) return `until ${showTime(until, zone)}`
  const isSameDay = partsOf(from, zone).day === partsOf(until, zone).day
  return `from ${showTime(from, zone)} to ${isSameDay ? clockOf(until, zone) : showTime(until, zone)}`
}
export const showAuthority = (authority) => (authority ?? '').replace(/^[a-z][a-z0-9+.-]*:\/*/i, '')

const compare = (a, b) => a < b ? -1 : a > b ? 1 : 0
const KINDS = ['grid', 'boundary', 'common']

// [impl->dsn~ui-overview~3]
/** What a user must know about working data. The text is the explanation. */
export function marks(entry) {
  const found = []
  if (entry.data.edited) found.push({ type: 'edited', text: 'changed after the last exchange' })
  if (entry.data.outdated) {
    const outdated = entry.data.uses.filter((use) => use.outdated).map((use) => use.data)
    found.push({ type: 'outdated', text: `made for an older version of ${outdated.join(', ') || 'data that it uses indirectly'}` })
  }
  if (entry.missing.length) found.push({ type: 'missing', text: `needs unknown models: ${entry.missing.join(', ')}` })
  if (entry.notes?.length) found.push({ type: 'note', text: `names unknown models: ${entry.notes.map(({ named }) => named).join(', ')}. The valid boundary or common data takes their place.` })
  return found
}

export function versionLabel(entry) {
  if (entry.data.version) return entry.data.version
  const last = entry.exchanged.find((model) => model.version)
  return last ? `after ${last.version}` : entry.data.model ? 'no version' : 'new'
}

/**
 * Put the working data into a table. A row is an authority and a profile, and a column is a scenario time.
 * Data that is valid for a period goes into a list of its own.
 * @param day  the day that the user selected
 * @param time the scenario time of the page. Without a selected day, its day or the nearest one is visible.
 */
export function overview(entries, day = '', time = '', zone = undefined) {
  const dayOf = (time) => showTime(time, zone).slice(0, 10)
  const exact = entries.filter((entry) => !entry.period)
  const allTimes = [...new Set(exact.map((entry) => entry.data.scenarioTime ?? ''))].sort()
  const days = allTimes.length > MAX_TIMES ? [...new Set(allTimes.filter(Boolean).map(dayOf))] : []
  const selectedDay = days.includes(day) ? day : !days.length ? '' : time ? dayOf(nearestTime(allTimes.filter(Boolean), time)) : days[0]
  const times = days.length ? allTimes.filter((time) => !time || dayOf(time) === selectedDay) : allTimes
  const rows = new Map()
  for (const entry of exact) {
    const time = entry.data.scenarioTime ?? ''
    if (!times.includes(time)) continue
    const key = JSON.stringify([KINDS.indexOf(entry.kind), entry.data.mas, entry.data.profile])
    if (!rows.has(key)) rows.set(key, { kind: entry.kind, authority: entry.data.mas, profile: entry.data.profile, cells: new Map() })
    rows.get(key).cells.set(time, entry)
  }
  const sortedRows = [...rows.values()].sort((a, b) => KINDS.indexOf(a.kind) - KINDS.indexOf(b.kind)
    || compare(a.authority ?? '', b.authority ?? '') || compare(a.profile, b.profile))
  const periods = entries.filter((entry) => entry.period).sort((a, b) => KINDS.indexOf(a.kind) - KINDS.indexOf(b.kind)
    || compare(a.data.profile, b.data.profile) || compare(a.data.mas ?? '', b.data.mas ?? '') || compare(a.data.scenarioTime ?? '', b.data.scenarioTime ?? ''))
  return { times, days, day: selectedDay, rows: sortedRows, periods }
}

// [impl->dsn~ui-context~4]
/**
 * Make trees from the links. The first level contains the data that no other data uses.
 * The children of data that occurs more than one time are only at its first location.
 */
export function dependencyTrees(models) {
  const byName = new Map(models.map((item) => [item.data, item]))
  const used = new Set(models.flatMap((item) => item.uses.map((use) => use.data)))
  const shown = new Set()
  const node = (item) => {
    if (shown.has(item.data)) return { item, repeated: item.uses.length > 0, children: [] }
    shown.add(item.data)
    const children = item.uses.filter((use) => byName.has(use.data)).map((use) => node(byName.get(use.data)))
    return { item, repeated: false, children }
  }
  const trees = models.filter((item) => !used.has(item.data)).map(node)
  // Incorrect files can contain a circle. No data in a circle is at the first level.
  for (const item of models) if (!shown.has(item.data)) trees.push(node(item))
  return trees
}

// [impl->dsn~ui-history~1]
/** All events of one entry from new to old: commits, imports and exports. */
export function timeline(entry, commits) {
  const known = new Map(commits.map((commit) => [commit.id, commit.time]))
  return [
    ...commits.map((commit) => ({ type: 'commit', time: commit.time, commit })),
    ...entry.exchanged.map((model) => ({ type: model.type.toLowerCase(), time: model.time, model, beside: !known.has(model.revision) })),
  ].map((event) => {
    // The commit of an import is ready some seconds after the start of the import. The two events belong together.
    const time = event.type === 'import' && !event.beside ? known.get(event.model.revision) : event.time
    return { event, time: Date.parse(time) }
  }).sort((a, b) => b.time - a.time || (a.event.type === 'commit') - (b.event.type === 'commit')).map(({ event }) => event)
}

/** The selection in which the objects of a stored graph are visible. */
export function contextOf(entries, graph) {
  const entry = entries.find((item) => item.data.data === graph)
  return { mas: entry?.kind === 'grid' && entry.data.mas ? [entry.data.mas] : [], scenarioTime: entry && !entry.period ? entry.data.scenarioTime ?? '' : '', start: '', version: '' }
}

export const kindOf = (item) => KINDS.find((kind) => item.data.startsWith(`cgmes:${kind}:`)) ?? 'grid'

import { read } from './api.js'
import { NO_DETAILS, contextParameters, writeSelection } from './model.js'
import { changedObjects } from './patch.js'
import { inParallel } from './tasks.js'

/** Functions for studies and for the settings of the time resolutions. */

// [impl->dsn~ui-studies~3]
/** The input field of the browser contains a local time without a zone. The services accept only UTC. */
export const toUtc = (local) => local && !Number.isNaN(Date.parse(local)) ? new Date(local).toISOString().replace(/\.000Z$/, 'Z') : ''
export function toLocal(time) {
  const date = new Date(time)
  return Number.isNaN(date.getTime()) ? '' : new Date(date.getTime() - date.getTimezoneOffset() * 60000).toISOString().slice(0, 16)
}

/** The start of a day in the time zone of the user. At a change to summer time, a day has 23 hours. */
const startOfDay = (time, days = 0) => new Date(time.getFullYear(), time.getMonth(), time.getDate() + days).toISOString().replace(/\.000Z$/, 'Z')
/** The proposal is the day of tomorrow. The end is not a part of a period. */
export const defaultPeriod = (now = new Date()) => ({ start: startOfDay(now, 1), end: startOfDay(now, 2) })
/** The complete days with the times of some files, or null without a time. */
export const daysOf = ({ firstTime, lastTime } = {}) => firstTime && lastTime ? { start: startOfDay(new Date(firstTime)), end: startOfDay(new Date(lastTime), 1) } : null
/** The first and the last time of all files with operating data. Structural data of a study has no time. */
export function timesOf(profiles) {
  const times = (name) => profiles.filter((item) => item.type !== 'structural' && item[name]).map((item) => item[name]).sort((a, b) => Date.parse(a) - Date.parse(b))
  return { firstTime: times('firstTime')[0], lastTime: times('lastTime').at(-1) }
}
/** Files without a known time give no warning. */
export const isOutside = ({ start, end }, { firstTime, lastTime } = {}) => Boolean(firstTime && lastTime) && (Date.parse(firstTime) < Date.parse(start) || Date.parse(lastTime) >= Date.parse(end))

/** The address of the page "Studies" with the open dialogue. The dialogue proposes the version or the date of the selection. */
export const newStudyLink = (selection, change = {}) => writeSelection({ ...selection, ...NO_DETAILS, into: '', ...change, view: 'studies', mode: 'new' })
/** The studies that start from this master data, with the newest period first. A dataset without an answer is not in the list. */
export const readStudiesOf = async (source, datasets, signal) => (await inParallel(datasets.filter((name) => name !== source).map((name) => () => read(`/${encodeURIComponent(name)}/study`, signal))))
  .map(({ value }) => value).filter((study) => study?.source === source).sort((a, b) => Date.parse(b.start) - Date.parse(a.start))
/** A name that is free, for example "study-2027-01-02" or "wind-park-2027-01-02" */
export function proposeName(branch, start, datasets) {
  const name = [branch && branch !== 'main' ? branch : 'study', toLocal(start).slice(0, 10)].filter(Boolean).join('-')
  for (let number = 1; ; number++) {
    const text = number > 1 ? `${name}-${number}` : name
    if (!datasets.some((other) => other.toLowerCase() === text.toLowerCase())) return text
  }
}

export function problemOf({ name, start, end }, datasets) {
  if (!/^[A-Za-z0-9][A-Za-z0-9._-]*$/.test(name)) return name ? 'The name can contain letters, numbers, points, hyphens and underscores.' : 'Enter a name.'
  if (datasets.some((other) => other.toLowerCase() === name.toLowerCase())) return 'A dataset with this name exists.'
  if (!start || !end) return 'Enter the start and the end.'
  return Date.parse(start) < Date.parse(end) ? '' : 'The end must be after the start.'
}

/**
 * @param projects the projects of a future grid, or null for a usual version
 * @param study    the study with the operating data, or an empty text
 */
export const requestOf = ({ name, start, end, mas, omit, projects = null, study = '' }) => ({ name, start, end, ...mas.length && { mas }, ...omit.length && { omit },
  ...projects?.length && { grid: { projects } }, ...study && { operating: { study } } })

/** Where the operating data of a new study comes from. With files and deliveries, the next page does the import. */
export const SOURCES = { '': 'None yet', study: 'From a different study', files: 'From files', deliveries: 'From deliveries' }

/**
 * The files for a study. They wait here until the page "Import and export" of the study opens, or until the dialogue for a new study opens.
 * @param place the name of the study, or forNewStudy(source)
 * @param more  kind: the content that the user selected. firstTime and lastTime: the times of the files, if the page knows them
 */
let waiting = null
export const handOver = (place, files, more = {}) => { waiting = files.length ? { place, given: { kind: '', ...more, files } } : null }
/** No dataset can have this name. */
export const forNewStudy = (source) => `new study: ${source}`
/** Each file goes only one time to the import. Without files for this place, the result is null. */
export function takeFiles(place) {
  if (waiting?.place !== place) return null
  const { given } = waiting
  waiting = null
  return given
}

// [impl->dsn~ui-missing-inputs~1]
/** What a calculation needs at the time of the page and does not find. Before the first import, the service selects the time. */
export function readMissing(selection, data, signal) {
  const parameters = contextParameters({ ...selection, start: '', version: '' }, data)
  return read(`${data.base}/study/missing?${parameters}`, signal)
}

// [impl->dsn~ui-compare~2]
/**
 * Compare the changes of two studies. The same graph and the same object have the same names in all studies.
 * Without a change on one side, this side has the old values.
 */
export function compareChanges(here, there) {
  const rows = new Map()
  const put = (side, changes) => {
    for (const object of changedObjects(changes)) for (const { property, before, after } of object.properties) {
      const key = `${object.graph} ${object.iri}`
      if (!rows.has(key)) rows.set(key, { graph: object.graph, iri: object.iri, properties: new Map() })
      const { properties } = rows.get(key)
      if (!properties.has(property)) properties.set(property, { property, before })
      properties.get(property)[side] = after
    }
  }
  put('here', here)
  put('there', there)
  const text = (values) => JSON.stringify(values.map((value) => [value.type, value.value]).sort())
  return [...rows.values()].map((object) => ({ ...object, properties: [...object.properties.values()].map((item) => {
    const [a, b] = [item.here ?? item.before, item.there ?? item.before]
    return { ...item, here: a, there: b, isDifferent: text(a) !== text(b) }
  }) }))
}

// [impl->dsn~ui-time-resolutions~1]
export const RESOLUTIONS = ['daily', 'hourly', 'quarter-hourly']
/** The settings for the service. A profile without a resolution is not in the list. */
export const settingsOf = (timeZone, profiles) => ({ timeZone: timeZone.trim() || 'UTC', profiles: Object.fromEntries(Object.entries(profiles).filter(([, resolution]) => resolution)) })

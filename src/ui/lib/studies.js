import { localName } from '@cimnemom/cim'
import { read } from './api.js'
import { limits } from './limits.js'
import { NO_DETAILS, contextParameters, showAuthority, writeSelection } from './model.js'
import { counted } from './names.js'
import { changedObjects } from './patch.js'
import { inParallel } from './tasks.js'

/** Functions for studies. */

// [impl->dsn~ui-studies~4]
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
/** The first and the last time of some files */
export function timesOf(profiles) {
  const times = (name) => profiles.filter((item) => item[name]).map((item) => item[name]).sort((a, b) => Date.parse(a) - Date.parse(b))
  return { firstTime: times('firstTime')[0], lastTime: times('lastTime').at(-1) }
}
/** Files without a known time give no warning. */
export const isOutside = ({ start, end }, { firstTime, lastTime } = {}) => Boolean(firstTime && lastTime) && (Date.parse(firstTime) < Date.parse(start) || Date.parse(lastTime) >= Date.parse(end))

/** The address of the page "Studies" with the open dialogue. The dialogue proposes the version or the date of the selection. */
export const newStudyLink = (selection, change = {}) => writeSelection({ ...selection, ...NO_DETAILS, into: '', ...change, view: 'studies', mode: 'new' })
/** The studies that start from this master data, with the newest period first. A dataset without an answer is not in the list. */
export const readStudiesOf = async (source, datasets, signal) => (await inParallel(datasets.filter((name) => name !== source).map((name) => () => read(`/${encodeURIComponent(name)}/study`, signal))))
  .map(({ value }) => value).filter((study) => study?.source === source).sort((a, b) => Date.parse(b.start) - Date.parse(a.start))
/**
 * A name that is free, for example "study-2027-01-02", "wind-park-2027-01-02" or "study-2027-01-02-grid-2030-06-30"
 * @param date the date of a future grid
 */
export function proposeName(branch, start, datasets, date = '') {
  const name = [branch && branch !== 'main' ? branch : 'study', toLocal(start).slice(0, 10), date && `grid-${date}`].filter(Boolean).join('-')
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
 * @param grid  a future grid: the date, the selection of the user and the projects in the calculated grid. It is null for a usual version.
 * @param study the study whose data with times goes into the new one, or an empty text
 */
export const requestOf = ({ name, start, end, mas, omit, grid = null, study = '' }) => ({ name, start, end, ...mas.length && { mas }, ...omit.length && { omit },
  ...grid && { grid }, ...study && { timedData: { study } } })

// [impl->dsn~study-origin-grid~1]
/** The grid of a study in words, for example "grid of 2030-06-30". It is empty for the newest master data. */
export const gridText = ({ grid }) => !grid ? '' : grid.date ? `grid of ${grid.date}` : grid.project ? `project “${grid.project}”` : grid.tag ? `tag ${grid.tag}` : `branch ${grid.branch}`
/** The projects that the user left out. Without this text, nobody knows that the grid is not complete. */
export const leftOutText = ({ grid }) => grid?.leftOut?.length ? `without ${grid.leftOut.length === 1 ? '1 project' : `${grid.leftOut.length} projects`}` : ''

/** Where the data with times of a new study comes from. With files and deliveries, the next page does the import. */
export const SOURCES = { '': 'None yet', study: 'From a different study', files: 'From files', deliveries: 'From deliveries' }

/**
 * The files for a study. They wait here until the page "Import and export" of the study opens, or until the dialogue for a new study opens.
 * @param place the name of the study, or forNewStudy(source)
 * @param more  kind: the content that the user selected. firstTime and lastTime: the times of the files, if the page knows them.
 *              target: the proposed target date of a new project. knowsVersions: the user knows that only the newest versions become valid.
 */
let waiting = null
export const handOver = (place, files, more = {}) => { waiting = files.length ? { place, given: { kind: '', ...more, files } } : null }
/** The place of files for a project: the page "Import and export" at its branch. A dataset cannot have such a name. */
export const forBranch = (dataset, branch) => `branch of ${dataset}: ${branch}`
/** The files wait until the user made the new project. */
export const forNewProject = (dataset) => `new project: ${dataset}`
/** No dataset can have this name. */
export const forNewStudy = (source) => `new study: ${source}`
/** Each file goes only one time to the import. Without files for this place, the result is null. */
export function takeFiles(place) {
  if (waiting?.place !== place) return null
  const { given } = waiting
  waiting = null
  return given
}

// [impl->dsn~ui-missing-inputs~3]
/** What a calculation needs at the time of the page and does not find. Before the first import, the service selects the time. */
export function readMissing(selection, data, signal) {
  const parameters = contextParameters({ ...selection, start: '', version: '' }, data)
  return read(`${data.base}/study/missing?${parameters}`, signal)
}

/** A commit never changes. Thus the answers stay, for example while the user looks at a different calculation. */
const answers = new Map()
const MAX_ANSWERS = 10_000
/**
 * What a calculation used and did not find, at each of its times.
 * @param commit the exact version
 * @returns { reports, failed }: the reports in the sequence of the times, and the number of times without an answer
 */
export async function readMissingAt(base, { commit, mas, times }, signal) {
  const found = await inParallel(times.map((time) => async () => {
    const path = `${base}/study/missing?${new URLSearchParams([['commit', commit], ...mas.map((name) => ['mas', name]), ...time ? [['scenarioTime', time]] : []])}`
    if (!answers.has(path)) {
      const report = await read(path, signal)
      if (answers.size >= MAX_ANSWERS) answers.clear()
      answers.set(path, report)
    }
    return answers.get(path)
  }), undefined, limits().parallelTimes)
  return { reports: found.map(({ value }) => value).filter(Boolean), failed: found.filter(({ error }) => error).length }
}
const countOf = (report) => report.withoutValues.reduce((sum, { count }) => sum + count, 0)
/** The missing profiles, each with its authorities */
export const profilesOf = (report) => [...Map.groupBy(report.profiles, ({ profile }) => profile)].map(([profile, list]) => ({ profile, owners: list.map(({ mas }) => showAuthority(mas)) }))
/** What is missing, for example "SSH of north, values of 6 objects" */
export const missingText = (report) => [profilesOf(report).map(({ profile, owners }) => `${profile}${owners.length > 2 ? ` of ${owners.length} authorities` : ` of ${owners.join(' and ')}`}`).join(', '),
  report.models.length && counted(report.models.length, 'model'), countOf(report) && `values of ${counted(countOf(report), 'object')}`].filter(Boolean).join(', ')
const weightOf = (report) => report.profiles.length * 1e9 + report.models.length * 1e6 + countOf(report)
/**
 * The facts about the inputs of many times.
 * @returns isComplete, and worst: the report of the time with the most missing data. times: how many times miss something
 */
export function summaryOfMissing({ reports, failed }) {
  const bad = reports.filter(({ isComplete }) => !isComplete)
  return { isComplete: !bad.length && !failed, failed, substitutes: substitutesOf(reports), times: bad.length, worst: bad.reduce((worst, report) => !worst || weightOf(report) > weightOf(worst) ? report : worst, null) }
}
// [impl->dsn~substitutes~1]
/**
 * The times at which values of the master data take the place of absent data. Times with the same data are in one group.
 * @returns groups of { times, all, data }: all is the number of all times, and data has lines, for example "SSH of north"
 */
export function substitutesOf(reports) {
  const used = reports.filter(({ substitutes }) => substitutes?.length)
    .map(({ scenarioTime, substitutes }) => ({ scenarioTime, data: [...Map.groupBy(substitutes, ({ profile }) => profile)].map(([profile, list]) => `${profile} of ${list.map(({ mas }) => showAuthority(mas)).join(', ')}`) }))
  return [...Map.groupBy(used, ({ data }) => data.join()).values()].map((items) => ({ times: items.map(({ scenarioTime }) => scenarioTime), all: reports.length, data: items[0].data }))
}
const FIRST_TYPES = /Consumer|Load|Machine|Injection|Source|GeneratingUnit|StationSupply|Compensator/
/** The load and the generation decide about a power flow. Thus they come first, and the limits last. */
export const sortedTypes = (list) => list.toSorted((a, b) => rankOf(a) - rankOf(b) || localName(a.type).localeCompare(localName(b.type)))
const rankOf = ({ type }) => { const name = localName(type); return /Limit/.test(name) ? 2 : FIRST_TYPES.test(name) ? 0 : 1 }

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

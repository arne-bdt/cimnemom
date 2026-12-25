import { changedObjects } from './patch.js'

/** Functions for scenarios and for the settings of the time resolutions. */

// [impl->dsn~ui-scenarios~1]
/** The input field of the browser contains a local time without a zone. The services accept only UTC. */
export const toUtc = (local) => local && !Number.isNaN(Date.parse(local)) ? new Date(local).toISOString().replace(/\.000Z$/, 'Z') : ''
export function toLocal(time) {
  const date = new Date(time)
  return Number.isNaN(date.getTime()) ? '' : new Date(date.getTime() - date.getTimezoneOffset() * 60000).toISOString().slice(0, 16)
}

/** The first proposal contains all scenario times of the dataset. The end is not a part of a period. */
export function defaultPeriod(times) {
  if (!times.length) return { start: '', end: '' }
  return { start: times[0], end: new Date(Date.parse(times.at(-1)) + 3600000).toISOString().replace(/\.000Z$/, 'Z') }
}

export function problemOf({ name, start, end }, datasets) {
  if (!/^[A-Za-z0-9][A-Za-z0-9._-]*$/.test(name)) return name ? 'The name can contain letters, numbers, points, hyphens and underscores.' : 'Enter a name.'
  if (datasets.some((other) => other.toLowerCase() === name.toLowerCase())) return 'A dataset with this name exists.'
  if (!start || !end) return 'Enter the start and the end.'
  return Date.parse(start) < Date.parse(end) ? '' : 'The end must be after the start.'
}

export const requestOf = ({ name, start, end, mas, omit }) => ({ name, start, end, ...mas.length && { mas }, ...omit.length && { omit } })

// [impl->dsn~ui-compare~1]
/**
 * Compare the changes of two scenarios. The same graph and the same object have the same names in all scenarios.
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
export const RESOLUTIONS = ['global', 'daily', 'hourly', 'quarter-hourly']
/** The settings for the service. A profile without a resolution is not in the list. */
export const settingsOf = (timeZone, profiles) => ({ timeZone: timeZone.trim() || 'UTC', profiles: Object.fromEntries(Object.entries(profiles).filter(([, resolution]) => resolution)) })

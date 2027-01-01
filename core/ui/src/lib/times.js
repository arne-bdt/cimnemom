/** The times of a study. A new step starts where a part starts or ends. */

const SCHEMA = 'schema'

/** @returns {{ from, until, profiles, missing }[]} "missing" names the profiles that the study has only at other times */
export function steps({ from, until, entries }) {
  const data = entries.filter(({ part }) => part.authority !== SCHEMA)
  // The server writes all times in UTC, but not always with the same number of digits.
  const moment = (time) => new Date(time).getTime()
  const limits = [...new Set([from, until, ...data.flatMap((entry) => [entry.from, entry.until])].map(moment))].filter((time) => time >= moment(from) && time <= moment(until)).sort((a, b) => a - b)
  const all = [...new Set(data.map(({ part }) => part.profile))].sort()
  return limits.slice(0, -1).map((start, i) => {
    const profiles = new Set(data.filter((entry) => moment(entry.from) <= start && moment(entry.until) > start).map(({ part }) => part.profile))
    return { from: new Date(start).toISOString(), until: new Date(limits[i + 1]).toISOString(), profiles: all.filter((profile) => profiles.has(profile)), missing: all.filter((profile) => !profiles.has(profile)) }
  })
}

/** The step with this time, or the first one with the most data. */
export function stepAt(list, time) {
  const at = new Date(time).getTime()
  return list.find((step) => new Date(step.from) <= at && new Date(step.until) > at)
    ?? list.reduce((best, step) => step.missing.length < best.missing.length ? step : best, list[0])
}

/** The day of the user that contains all these times. It is the proposal for a new study. */
export function dayOf(times, now = new Date()) {
  const dates = times.map((time) => new Date(time)).filter((date) => !Number.isNaN(date.getTime())).sort((a, b) => a - b)
  const from = new Date(dates[0] ?? now)
  from.setHours(0, 0, 0, 0)
  const until = new Date(dates.at(-1) ?? now)
  until.setHours(24, 0, 0, 0)
  return { from, until }
}

const two = (number) => `${number}`.padStart(2, '0')
/** The form of an input element of the type "datetime-local" */
export const localTime = (date) => `${date.getFullYear()}-${two(date.getMonth() + 1)}-${two(date.getDate())}T${two(date.getHours())}:${two(date.getMinutes())}`

/** The times in the headers of the files. The header is at the start of a file. */
export const timesIn = (content) => [...content.matchAll(/Model\.scenarioTime[^>]*>\s*([^<\s]+)/g)].map(([, time]) => time)

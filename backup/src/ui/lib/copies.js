import { change } from './api.js'
import { showTime } from './model.js'

/** Copy the inputs of one scenario time to a different one, for example for the next day. */

// [impl->dsn~ui-time-copy~3]
export function problemOfCopy({ to, times }) {
  if (!to) return 'Enter the new scenario time.'
  return times.some((time) => Date.parse(time) === Date.parse(to)) ? `There is already data for ${showTime(to)}.` : ''
}
export function copyTime(base, { branch, mas = [], from, to, author }) {
  const address = new URLSearchParams([['branch', branch], ...mas.map((name) => ['mas', name]), ...from ? [['scenarioTime', from]] : []])
  return change(`${base}/context/copy?${address}`, { type: 'application/json', body: JSON.stringify({ scenarioTime: to }), author })
}

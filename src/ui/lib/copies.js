import { change } from './api.js'
import { showTime } from './model.js'
import { createBranch, deleteBranch, problemOfBranch } from './session.js'

/** Copy the inputs of one scenario time to a different one, for example for a grid of the future or for the next day. */

// [impl->dsn~ui-time-copy~2]
export function problemOfCopy({ to, times }) {
  if (!to) return 'Enter the new scenario time.'
  return times.some((time) => Date.parse(time) === Date.parse(to)) ? `There is already data for ${showTime(to)}.` : ''
}
export function copyTime(base, { branch, mas = [], from, to, author }) {
  const address = new URLSearchParams([['branch', branch], ...mas.map((name) => ['mas', name]), ...from ? [['scenarioTime', from]] : []])
  return change(`${base}/context/copy?${address}`, { type: 'application/json', body: JSON.stringify({ scenarioTime: to }), author })
}
/** A calculated grid disappears after some time. Thus it first gets a branch. If the copy is not possible, the name is free again. */
export async function keepGrid(base, dataset, { name, grid, ...copy }) {
  await createBranch(dataset, name, grid)
  try {
    return await copyTime(base, { ...copy, branch: name })
  } catch (error) {
    await deleteBranch(dataset, name).catch(() => {})
    throw error
  }
}
export { problemOfBranch }

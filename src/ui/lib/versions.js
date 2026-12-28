import { showTime } from './model.js'

/** Readable names for the versions of the data. The technical name is always a part of them, because other pages and other clients use it. */

export const NO_TITLES = { projects: new Map(), sets: new Map(), content: null }

/** The titles for the branches: the open projects, and the change sets that are not merged. */
export function titlesOf(projects, sets, content = null) {
  return { content, projects: new Map(projects.filter(({ project }) => !project.closed).map(({ project }) => [project.branch, project.title])),
    sets: new Map(sets.filter((set) => !set.closed).toSorted((a, b) => a.changed.localeCompare(b.changed)).map((set) => [set.branch, set.title])) }
}

const MAIN = { OFFICIAL: 'Official data', SCENARIO: 'Scenario data' }
// [impl->dsn~ui-version-names~2]
/** @param at the version in the address, for example "branch=main" */
export function versionName(at, { projects, sets, content } = NO_TITLES) {
  const [type, name] = [at.slice(0, at.indexOf('=')), at.slice(at.indexOf('=') + 1)]
  if (type === 'commit') return `State of one change (commit ${name.slice(-8)})`
  if (type === 'asOf') return `State of ${showTime(name)}`
  if (type !== 'branch') return `Marked state ${name} (${type})`
  if (name === 'main') return `${MAIN[content] ?? 'Current data'} (main)`
  if (projects.has(name)) return `Project: ${projects.get(name)} (${name})`
  if (sets.has(name)) return `Changes: ${sets.get(name)} (${name})`
  return `Branch ${name}`
}

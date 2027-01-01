import { marks } from './model.js'
import { cellOf, isOpen as isOpenProject } from './projects.js'
import { isOpen } from './reviews.js'

/** Functions for the first page. */

// [impl->dsn~ui-start~6]
/**
 * The change sets that are important for the user.
 * @param mayMerge tells if the user can change a branch
 * @returns own: the open and the rejected change sets of the user. waiting: the change sets that need a decision.
 */
export function reviewsOf(sets, session, mayMerge) {
  const isOwn = (set) => !session.login || set.author === session.user
  const approvesOwn = !session.login || session.grants.some((grant) => grant.approveOwn)
  return { own: session.login ? sets.filter((set) => !set.closed && isOwn(set) && (isOpen(set) || set.status === 'REJECTED')) : sets.filter((set) => !set.closed && set.status === 'DRAFT'),
    waiting: sets.filter((set) => !set.closed && set.status === 'IN_REVIEW' && mayMerge(set.into) && (!isOwn(set) || approvesOwn)) }
}

/** The open projects that need work: a conflict, a newer model of the parent, or a target date in the past. */
export const projectsOf = (views) => views.filter(({ project, checks }) => isOpenProject(project) && (cellOf(checks?.counts).style === 'missing' || checks?.counts?.DATES))
  .toSorted((a, b) => a.project.target.localeCompare(b.project.target))

const TEXTS = { missing: 'need other models that nobody imported', outdated: 'were made for an older version of other data', edited: 'changed after the last exchange' }
const SINGLE_TEXTS = { missing: 'needs other models that nobody imported', outdated: 'was made for an older version of other data', edited: 'changed after the last exchange' }
/**
 * The number of models with each mark. The most important mark is first.
 * @param isCalculated nobody exchanges a calculated grid. Thus only the models that nobody imported are a problem in it.
 */
export function problemsOf(entries, isCalculated = false) {
  const found = entries.flatMap((entry) => marks(entry).map(({ type }) => type))
  return Object.entries(TEXTS).map(([type, text]) => ({ type, text, count: found.filter((item) => item === type).length }))
    .filter(({ type, count }) => count && (!isCalculated || type === 'missing')).map((item) => item.count === 1 ? { ...item, text: SINGLE_TEXTS[item.type] } : item)
}

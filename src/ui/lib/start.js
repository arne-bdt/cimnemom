import { marks } from './model.js'
import { isOpen } from './reviews.js'

/** Functions for the first page. */

// [impl->dsn~ui-start~1]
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

const TEXTS = { missing: 'need other models that nobody imported', outdated: 'were made for an older version of other data', edited: 'changed after the last exchange' }
/** The number of models with each mark. The most important mark is first. */
export function problemsOf(entries) {
  const found = entries.flatMap((entry) => marks(entry).map(({ type }) => type))
  return Object.entries(TEXTS).map(([type, text]) => ({ type, text, count: found.filter((item) => item === type).length })).filter(({ count }) => count)
}

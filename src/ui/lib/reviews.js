import { mayMerge, may } from './access.js'
import { change, read } from './api.js'

/** The change sets of a dataset and their reviews. */

export const STATUSES = { DRAFT: 'draft', IN_REVIEW: 'in review', APPROVED: 'approved', REJECTED: 'rejected' }
export const MAX_TITLE = 200
const pathOf = (base) => `${base}/change-sets`

// [impl->dsn~ui-review~2]
export const readChangeSets = (base, signal) => read(pathOf(base), signal)

/** The change set that the page shows for a branch: the open one, or the newest one that is not closed. */
export async function readChangeSet(base, branch, into, signal) {
  const sets = (await read(`${pathOf(base)}?${new URLSearchParams({ branch })}`, signal)).filter((set) => set.into === into && !set.closed)
  return sets.find(isOpen) ?? sets[0] ?? null
}

const post = (path, body, options) => change(path, { ...options, type: 'application/json', body: JSON.stringify(body) })
export const propose = (base, body, options) => post(pathOf(base), body, options)
export const addStep = (base, set, body, options) => post(`${pathOf(base)}/${encodeURIComponent(set.id)}`, body, options)

/** A proposal for the title: the newest message of a user. The server writes the other messages. */
export const titleFrom = (commits) => (commits.map(({ message }) => message.split('\n')[0].trim()).find((message) => message && !/^(Merge|Revert) /.test(message)) ?? '').slice(0, MAX_TITLE)

export const isOpen = (set) => set.status === 'DRAFT' || set.status === 'IN_REVIEW'

/** The steps that the user can do now. The server examines each step again. */
export function stepsOf(set) {
  if (!may('EDIT') || set.closed || set.status === 'APPROVED') return []
  const isDecision = set.status === 'IN_REVIEW' && mayMerge(set.into)
  return [
    ...isDecision ? [{ status: 'APPROVED', text: 'Approve and merge' }, { status: 'REJECTED', text: 'Reject', needsComment: true }] : [],
    ...set.status !== 'IN_REVIEW' ? [{ status: 'IN_REVIEW', text: 'Ask for a review' }] : [],
    ...set.status !== 'DRAFT' ? [{ status: 'DRAFT', text: 'Set back to draft' }] : [],
    { status: undefined, text: 'Add the comment', needsComment: true },
  ]
}

/** The branch got new commits after the last request for a review. */
export const isChanged = (set, commit) => set.status === 'IN_REVIEW' && set.history.findLast((entry) => entry.status === 'IN_REVIEW')?.commit !== commit

export function entryText(entry, i) {
  const parts = [entry.status && (i ? `set the status "${STATUSES[entry.status]}"` : `made the change set with the status "${STATUSES[entry.status]}"`),
    i && entry.title && `changed the title to "${entry.title}"`].filter(Boolean)
  return parts.join(' and ') || 'wrote a comment'
}

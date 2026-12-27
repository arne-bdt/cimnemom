import { inGraphs } from '@cimnemom/cim'
import { change, query, read, tryRevert } from './api.js'
import { may } from './access.js'
import { versionParameters } from './model.js'
import { manyFactsQuery } from './table.js'
import { changesSince, MAX_STATEMENTS } from './changes.js'

/** Undo a saved commit with a new commit, or delete steps that nobody saved. */

const INFO = { type: 'application/json' }
const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
const SCENARIO = 'cgmes:scenario'

// [impl->dsn~ui-undo~1]
// [impl->dsn~ui-history-summary~1]
/**
 * The undone commits of a version, and the undo of each one. Only the service knows which commits came with a merge.
 * @param since a commit. The undo of an older commit is possibly not in the result.
 */
export async function readUndone(base, at, since, signal) {
  const found = await read(`${base}/version/reverts?${new URLSearchParams([...versionParameters(at), ['since', since]])}`, signal)
  return new Map(found.map(({ commit, by }) => [commit, by]))
}
export const isContained = async (base, at, commit, signal) => (await read(`${base}/version/contains?${new URLSearchParams([...versionParameters(at), ['id', commit]])}`, signal)).contains
/** The branch that gets the undo. A tag or a commit never changes. */
export const branchFor = (at) => !at ? 'main' : at.startsWith('branch=') ? at.slice('branch='.length) : null

/** Why the user cannot undo a commit, or an empty text. The page shows the undo of an undone commit itself. */
export function reasonAgainst(commit, at, isInHistory = true) {
  if (!may('EDIT')) return 'You do not have the right to change data.'
  if (!commit.parents.length) return 'This is the first commit. There is no data before it.'
  if (commit.graphs.includes(SCENARIO)) return 'This commit contains the start of the scenario. You can delete the scenario instead.'
  if (commit.additions === undefined) return 'The commit contains data that you cannot see. Ask a user who can see all of it.'
  if (branchFor(at) === null) return 'You see a fixed version. To undo the commit, select a branch as the version.'
  if (!isInHistory) return `The branch ${branchFor(at)} does not contain this commit.`
  return ''
}

const TRIES = 3
/**
 * What an undo would change, and the newest commit of the branch at this time. If the user must decide first, the result contains the conflicts.
 * @returns { head, conflicts } or { head, text, kept }
 */
export async function preview(base, request, signal) {
  for (let i = 1; ; i++) {
    const { commit: head } = await read(`${base}/version/branches/${encodeURIComponent(request.branch)}`, signal)
    try {
      return { head, conflicts: null, ...await tryRevert(base, request, head, signal) }
    } catch (error) {
      if (error.code === 'merge_conflict' && error.conflicts.length) return { head, conflicts: error.conflicts }
      // Somebody changed the branch between the two requests.
      if (error.code !== 'precondition_failed' || i === TRIES) throw error
    }
  }
}

/** @param message a message has a maximum of 5,000 characters */
export const messageFor = (commit) => `Undo: ${commit.message || `the commit ${commit.id.slice(-8)}`}`.slice(0, 5000)
/** Make the new commit. The result is null if there is nothing to change. */
export const saveUndo = (base, request, options) => change(`${base}/version/revert`, { ...INFO, ...options, body: JSON.stringify(request) })

// [impl->dsn~ui-undo-conflicts~1]
export const keyOf = ({ graph, subject, predicate }) => [graph, subject, predicate].filter(Boolean).join(' ')
/** An entry for a complete object also decides about its properties. Two entries for the same data are an error. */
const isPart = (choice, of) => choice.graph === of.graph && (!of.subject || choice.subject === of.subject && (!of.predicate || choice.predicate === of.predicate))
/**
 * All decisions for the next preview. The service can ask more than one time.
 * @param decisions for each key of a conflict: NOW or BEFORE
 */
export const withDecisions = (choices, conflicts, decisions) => [...choices.filter((choice) => !conflicts.some((conflict) => isPart(choice, conflict))),
  ...conflicts.map(({ graph, subject, predicate }) => ({ graph, ...subject && { subject }, ...predicate && { predicate }, keep: decisions[keyOf({ graph, subject, predicate })] }))]

/**
 * The decisions that are still correct after somebody changed the branch: all for data that did not change since then.
 * @param before the newest commit at the time of the decisions
 */
export async function validChoices(base, branch, before, choices, signal) {
  if (!choices.length) return choices
  const { changes } = await changesSince(base, branch, before, signal)
  if (!changes || changes.length > MAX_STATEMENTS) return []
  return choices.filter((choice) => !changes.some((item) => isPart({ graph: item.graph, subject: item.subject, predicate: item.property }, choice)))
}

const countQuery = (graphs) => `SELECT ?graph (COUNT(DISTINCT ?s) AS ?count) WHERE { ${inGraphs(graphs, '?s a ?type')} } GROUP BY ?graph`
/**
 * The two sides of some conflicts: the values of a property, the number of the values of an object, or the number of the objects in a graph.
 * @param described { base, now, before }: the present commit and the commit before the undone one
 * @returns a map from the key of the conflict to { now, before }, each with { values, count }
 */
export async function readSides({ base, now, before }, conflicts, signal) {
  const subjects = [...new Set(conflicts.map(({ subject }) => subject).filter(Boolean))]
  const graphs = [...new Set(conflicts.filter(({ subject }) => subject).map(({ graph }) => graph))]
  const complete = conflicts.filter(({ subject }) => !subject).map(({ graph }) => graph)
  const [present, old] = await Promise.all([now, before].map(async (commit) => {
    const ask = (sparql) => query(base, new URLSearchParams({ commit }), sparql, signal)
    const [facts, counts] = await Promise.all([subjects.length ? ask(manyFactsQuery(subjects, graphs)) : [], complete.length ? ask(countQuery(complete)) : []])
    return ({ graph, subject, predicate }) => {
      if (!subject) return { values: [], count: Number(counts.find((row) => row.graph.value === graph)?.count.value ?? 0) }
      const own = facts.filter((row) => row.graph.value === graph && row.object.value === subject && (!predicate || row.property.value === predicate))
      // The class is not a value for the user.
      return { values: predicate ? own.map((row) => row.value) : [], count: own.filter((row) => row.property.value !== TYPE).length, exists: own.length > 0 }
    }
  }))
  return new Map(conflicts.map((conflict) => [keyOf(conflict), { now: present(conflict), before: old(conflict) }]))
}

// [impl->dsn~ui-undo-step~1]
/** The commits of a temporary branch that the usual branch does not contain, from new to old */
export const readSteps = (base, branch, into, signal) => read(`${base}/version/commits?${new URLSearchParams({ branch, since: into })}`, signal)

/**
 * The steps that can disappear: the newest commit and its first parents. A step from the merge of a different branch is not one of them.
 * @returns for each step: this step and all later ones, from new to old
 */
export function stepsFrom(steps, newest) {
  const byId = new Map(steps.map((step) => [step.id, step]))
  const found = new Map()
  const later = []
  for (let step = byId.get(newest); step && !found.has(step.id); step = byId.get(step.parents[0])) {
    later.push(step)
    found.set(step.id, [...later])
  }
  return found
}
/** Delete a step and all later ones. The service rejects this if there is a newer step than the user sees. */
export const deleteSteps = (base, branch, step, newest) => change(`${base}/version/branches/${encodeURIComponent(branch)}/commits/${encodeURIComponent(step)}`, { method: 'DELETE', expected: newest })

import { inGraphs } from '@cimnemom/cim'
import { change, query, read, tryRevert } from './api.js'
import { may } from './access.js'
import { versionParameters } from './model.js'
import { counted } from './names.js'
import { BLOCK, manyFactsQuery } from './table.js'
import { inParallel } from './tasks.js'

/** Undo a saved commit with a new commit, or delete steps that nobody saved. */

const INFO = { type: 'application/json' }
const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
const STUDY = 'cgmes:study'

// [impl->dsn~ui-undo~2]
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

/**
 * Why the user cannot undo a commit, or an empty text. The page shows the undo of an undone commit itself.
 * @param selection the version of the page. A temporary branch without "into" is a calculated grid or a result, and not the changes of the user.
 */
export function reasonAgainst(commit, { at, into, date }, isInHistory = true) {
  if (!may('EDIT')) return 'You do not have the right to change data.'
  if (date) return 'This is a calculated grid. Open the project to change it.'
  if (at.startsWith('branch=temporary-') && !into) return 'This is a calculated version. Nobody can change it.'
  if (!commit.parents.length) return 'This is the first commit. There is no data before it.'
  if (commit.graphs.includes(STUDY)) return 'This commit contains the start of the study. You can delete the study instead.'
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

// [impl->dsn~ui-undo-conflicts~2]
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
 * The decisions that are still correct after somebody changed the branch: all for data that did not change since then. The page compares only the
 * data of the decisions. Thus the size of the new commits is not important.
 * @param before the newest commit at the time of the decisions
 * @param now the commit of the preview
 */
export async function validChoices(base, before, now, choices, signal) {
  if (!choices.length || before === now) return choices
  // If somebody deleted steps, the old version has commits that the branch does not have now.
  const between = await Promise.all([[now, before], [before, now]].map(([commit, since]) => read(`${base}/version/commits?${new URLSearchParams({ commit, since })}`, signal)))
  const changed = new Set(between.flat().flatMap(({ graphs }) => graphs))
  const open = choices.filter(({ graph, subject }) => subject && changed.has(graph))
  const subjects = [...new Set(open.map(({ subject }) => subject))]
  const graphs = [...new Set(open.map(({ graph }) => graph))]
  const blocks = Array.from({ length: Math.ceil(subjects.length / BLOCK) }, (_, i) => subjects.slice(i * BLOCK, (i + 1) * BLOCK))
  const answers = await inParallel(blocks.flatMap((block) => [before, now].map((commit) => () => query(base, new URLSearchParams({ commit }), manyFactsQuery(block, graphs), signal))))
  const failed = answers.find(({ error }) => error)
  if (failed) throw failed.error
  /** The facts of each object in each graph at one of the two versions */
  const factsAt = (side) => Map.groupBy(answers.flatMap(({ value }, i) => i % 2 === side ? value : []), (row) => `${row.graph.value} ${row.object.value}`)
  const [old, present] = [factsAt(0), factsAt(1)]
  const textOf = (facts, { graph, subject, predicate }) => (facts.get(`${graph} ${subject}`) ?? []).filter(({ property }) => !predicate || property.value === predicate)
    .map(({ property, value }) => JSON.stringify([property.value, value.type, value.value, value.datatype, value['xml:lang']])).sort().join('\n')
  // Each answer gives blank nodes new names. Thus the page cannot compare them.
  const hasBlank = ({ graph, subject, predicate }) => (present.get(`${graph} ${subject}`) ?? []).some(({ property, value }) => value.type === 'bnode' && (!predicate || property.value === predicate))
  return choices.filter((choice) => !changed.has(choice.graph) || choice.subject && !hasBlank(choice) && textOf(old, choice) === textOf(present, choice))
}
/** What the page tells about the decisions that the user must repeat. */
export const lostText = (before, after, isKnown = true) => before === after ? '' : isKnown
  ? ` The new version has different data for ${counted(before - after, 'decision')} of you. The preview asks for ${before - after === 1 ? 'it' : 'them'} again, if it is still necessary.`
  : ' The page could not examine if your decisions still apply. Thus the preview asks for all of them again.'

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

import { ServiceError, change, read, readWithCommit } from './api.js'
import { versionParameters } from './model.js'
import { authoritiesAt, contextOfPage } from './times.js'
import { shapesName } from './shapes.js'

/** Rule sets, descriptions of profiles, and the validations that the service does. */

// [impl->dsn~ui-rules~3]
export const TRIGGERS = [['edit', 'Changes in an edit'], ['commit', 'Each commit on a branch'], ['branch', 'New branches'], ['merge', '"Save" and other merges'], ['project', 'Open projects together']]
/** The types of the datasets for a rule set. Most rule sets apply to the two types. */
export const APPLIES = [['', 'Master data and studies'], ['MASTER_DATA', 'Only master data'], ['STUDY', 'Only studies']]
export const appliesText = ({ appliesTo }) => APPLIES.find(([key]) => key === (appliesTo ?? ''))?.[1] ?? appliesTo
export const appliesIn = ({ appliesTo }, type) => !appliesTo || appliesTo === type
/** A study has no projects. */
export const triggersOf = ({ appliesTo }) => TRIGGERS.filter(([key]) => key !== 'project' || appliesTo !== 'STUDY')
/** The service examines the grid of the future only in the background, because a finding about a project never stops an action. */
export const modesOf = (trigger) => trigger === 'project' ? MODES.filter(([mode]) => mode !== 'REQUIRED') : MODES
export const MODES = [['OFF', 'no validation'], ['BACKGROUND', 'in the background'], ['REQUIRED', 'before the action']]
export const SEVERITIES = [['VIOLATION', 'violations'], ['WARNING', 'violations and warnings'], ['INFO', 'all results']]
const modeText = (mode) => MODES.find(([key]) => key === mode)?.[1] ?? mode
/** The actions that start a validation, and what they do with it. */
export const activeTriggers = (rule) => triggersOf(rule).filter(([key]) => rule[key] !== 'OFF').map(([key, name]) => [name, modeText(rule[key])])

/** A name for a program that no rule set of the list has. */
export function freeName(start, rules) {
  let [name, number] = [start, 1]
  while (rules.some((rule) => rule.name === name)) name = `${start}-${++number}`
  return name
}
export const newRule = (rules) => {
  let number = rules.length + 1
  while (rules.some((rule) => rule.name === `rules-${number}`)) number++
  return { name: `rules-${number}`, title: '', profiles: true, shapes: [], severities: [], gate: false, needs: [], edit: 'OFF', commit: 'BACKGROUND', branch: 'OFF', merge: 'OFF', project: 'OFF', onlyNew: true, severity: 'VIOLATION' }
}
/** A variant of a rule set. Its actions are off, because one of the two is usually sufficient for them. */
export const copyOf = (rule, rules) => ({ ...rule, name: freeName(`${rule.name}-copy`, rules), title: `Copy of ${nameOfRule(rule)}`, ...Object.fromEntries(TRIGGERS.map(([key]) => [key, 'OFF'])) })
/** The name for the user. The short name is for programs. */
export const nameOfRule = (rule) => rule.title || rule.name

/** The reason why the service would reject this rule set, or an empty text. */
export function problemOfRule(rule, others) {
  if (!/^[A-Za-z0-9._-]+$/.test(rule.name)) return 'The short name can contain only letters, digits, points, underscores and hyphens.'
  if (others.some((other) => other.name === rule.name)) return 'A different rule set has this short name.'
  return rule.profiles || rule.shapes.length ? '' : 'Select one or more sets of shapes.'
}

const inBranch = (base, name, branch) => `${base}/${name}?${new URLSearchParams({ branch })}`
/** The rule sets of a version, together with its commit. */
export const readRules = async (base, at, signal) => {
  const { commit, content } = await readWithCommit(`${base}/rule-sets?${new URLSearchParams(versionParameters(at))}`, signal)
  return { commit, rules: content.rules }
}
const isSame = (one, other) => JSON.stringify(one) === JSON.stringify(other)
const TRIES = 5
/**
 * Change one rule set and keep the others. The request contains the commit that this function read, thus no change of a different user disappears.
 * @param before the rule set that the user saw, or null for a new one
 * @param after the new content, or null to delete the rule set
 */
export async function changeRule(base, branch, before, after, author, message) {
  for (let i = 1; ; i++) {
    const { commit, rules } = await readRules(base, `branch=${branch}`)
    const now = before && rules.find((rule) => rule.name === before.name)
    if (before && !isSame(now, before)) throw new ServiceError(now ? 'A different user changed this rule set after you opened it. Your changes are not saved. Load the page again to see the newest content.' : 'A different user deleted this rule set after you opened it.', 'rules_changed')
    const problem = after && problemOfRule(after, rules.filter((rule) => rule !== now))
    if (problem) throw new ServiceError(problem, 'invalid', [], [], null, 400)
    const next = !after ? rules.filter((rule) => rule !== now) : now ? rules.map((rule) => rule === now ? after : rule) : [...rules, after]
    try {
      return await change(inBranch(base, 'rule-sets', branch), { method: 'PUT', type: 'application/json', body: JSON.stringify({ rules: next }), author, message, expected: commit })
    } catch (error) {
      // The branch has a new commit. It is only a problem if it contains this rule set, and the next read tells this.
      if (error.code !== 'precondition_failed' || i === TRIES) throw error
    }
  }
}

export const readProfiles = (base, at, signal) => read(`${base}/profiles?${new URLSearchParams(versionParameters(at))}`, signal)
export const descriptionPath = (base, at, name, isNew) => `${base}/profiles/${encodeURIComponent(name)}?${new URLSearchParams([...versionParameters(at), ['generate', isNew]])}`
export const addDescriptions = (base, branch, name, body, author) => change(inBranch(base, 'profiles', branch), {
  type: /\.zip$/i.test(name) ? 'application/zip' : /\.ttl$/i.test(name) ? 'text/turtle' : 'application/rdf+xml', body, author, message: `Load the descriptions from ${name}` })

/** One text for the needs of a set, for example "EQ (names), TP (subclasses)". */
export const showNeeds = (needs) => needs.map(({ profile, kind }) => `${profile} (${kind === 'hierarchy' ? 'subclasses' : 'names'})`).join(', ')

// [impl->dsn~ui-validation~5]
export function startValidation(base, selection, data, rules, author) {
  const { mas, scenarioTime } = scopeOf(selection, data)
  const parameters = new URLSearchParams([['rules', rules], ...versionParameters(selection.at), ...mas.map((authority) => ['mas', authority]), ...scenarioTime ? [['scenarioTime', scenarioTime]] : []])
  return change(`${base}/validations?${parameters}`, { author })
}
/**
 * The context of a validation. It always names the time. If the data has only one authority, it also names this one.
 * The report then belongs to the same scope as the reports of the validations that a commit starts, and a quality gate can use it.
 */
export function scopeOf(selection, data) {
  const grids = data.entries.filter((entry) => entry.kind === 'grid')
  const authorities = [...new Set(grids.map((entry) => entry.data.mas).filter(Boolean))]
  const mas = selection.mas.length || authorities.length !== 1 ? selection.mas : authorities
  const context = contextOfPage({ ...selection, mas }, data)
  return { mas: context.mas, scenarioTime: context.scenarioTime }
}

/**
 * The same context in the version before an edit. This version can have less data.
 * @param before the version with its entries
 * @returns the selection, or null if this version has no data of the authorities at this time
 */
export function selectionBefore(selection, data, before) {
  const { mas, scenarioTime } = scopeOf(selection, data)
  const { all, absent } = authoritiesAt(before.entries, { mas, scenarioTime })
  if (all.length === absent.length && (all.length || mas.length)) return null
  return { ...selection, at: before.at, mas: mas.filter((name) => all.includes(name) && !absent.some((item) => item.mas === name)), scenarioTime }
}

/** The parameters for a report with the severities of a rule set in the selected version. */
export const severityParameters = (rules, at) => rules ? `?${new URLSearchParams([['rules', rules], ...versionParameters(at)])}` : ''

export const isDone = (report) => !['QUEUED', 'RUNNING'].includes(report.status)

// "Passed" is the word for a quality gate. A report without a violation does not tell that a gate is passed.
const STATUS = { QUEUED: 'waits', RUNNING: 'operates', CONFORMS: '✔ No violations', VIOLATIONS: '✖ Not passed', INCOMPLETE: 'not complete', FAILED: 'failed', NOTHING: 'no shapes apply', REPLACED: 'replaced by a newer change' }
const SENTENCES = { CONFORMS: '✔ No violations', VIOLATIONS: '✖ Not passed', INCOMPLETE: 'The validation is not complete', FAILED: 'The validation failed',
  NOTHING: 'No rules apply to this data', REPLACED: 'A newer change replaced this validation', QUEUED: 'The validation waits', RUNNING: 'The validation operates' }
/**
 * The necessary profiles of a quality gate whose data no set of shapes examined. The service does not tell that such a gate is passed, and the report must
 * not look better than the gate. If the gate names its sets, its author knows which profiles they examine.
 */
// [impl->dsn~ui-validation~5]
export const notExamined = ({ status, steps }, rule) => status !== 'CONFORMS' || !rule?.gate || !rule.profiles ? []
  : (rule.needs ?? []).filter((profile) => !steps?.some((step) => step.results !== null && step.profiles.includes(profile)))
const gapText = (report, rule) => { const profiles = notExamined(report, rule); return profiles.length ? `○ Not examined: ${profiles.join(', ')}` : '' }
/** The result as a sentence. @param rule the rule set of the report, if the page knows it */
export const statusSentence = (report, rule = null) => gapText(report, rule) || (SENTENCES[report.status] ?? report.status)
export const statusText = (report, rule = null) => gapText(report, rule) || (STATUS[report.status] ?? report.status)
/** The class for the color. The text always tells the same. */
export const statusKind = (report, rule = null) => notExamined(report, rule).length ? 'outdated' : ({ CONFORMS: 'good', VIOLATIONS: 'missing', FAILED: 'missing', INCOMPLETE: 'outdated' })[report.status] ?? 'quiet'
const TRIGGER = { EDIT: 'edit', COMMIT: 'commit', BRANCH: 'new branch', MERGE: 'merge', MANUAL: 'request of a user' }
export const triggerText = (report) => TRIGGER[report.trigger] ?? report.trigger
export const countText = ({ violations, warnings, infos }) => [[violations, 'violation'], [warnings, 'warning'], [infos, 'info']].filter(([count]) => count).map(([count, name]) => `${count.toLocaleString('en')} ${name}${count === 1 ? '' : 's'}`).join(', ') || 'no results'

export const pause = (time, signal) => new Promise((resolve, reject) => {
  const timer = setTimeout(resolve, time)
  signal?.addEventListener('abort', () => { clearTimeout(timer); reject(new DOMException('The page does not need the result.', 'AbortError')) }, { once: true })
})
/** Wait for the end of a validation. The time between two requests becomes longer. */
export async function waitForReport(base, id, signal, wait = 200, parameters = '') {
  for (let time = wait; ; time = Math.min(time * 1.5, 3000)) {
    const report = await read(`${base}/validations/${encodeURIComponent(id)}${parameters}`, signal)
    if (isDone(report)) return report
    await pause(time, signal)
  }
}

/** The sets that operated, and the others with the cause. */
export function splitSteps(steps) {
  return { used: steps.filter((step) => step.results !== null), failed: steps.filter((step) => step.isError), skipped: steps.filter((step) => step.results === null && !step.isError),
    gaps: steps.filter((step) => step.missing.length) }
}

/** The shapes in the graph, together with the facts of the service about them. */
export const withFacts = (sets, facts) => sets.map((set) => ({ ...set, ...facts.find((item) => item.graph === set.graph) ?? { profiles: [], needs: [], unknown: [] }, name: shapesName(set.graph) }))

import { change, read } from './api.js'
import { versionParameters, withTime } from './model.js'
import { shapesName } from './shapes.js'

/** Rule sets, descriptions of profiles, and the validations that the service does. */

// [impl->dsn~ui-rules~1]
export const TRIGGERS = [['edit', 'Changes in an edit'], ['commit', 'Each commit on a branch'], ['branch', 'New branches'], ['merge', '"Save" and other merges'], ['project', 'Open projects together']]
/** The service examines the grid of the future only in the background, because a finding about a project never stops an action. */
export const modesOf = (trigger) => trigger === 'project' ? MODES.filter(([mode]) => mode !== 'REQUIRED') : MODES
export const MODES = [['OFF', 'no validation'], ['BACKGROUND', 'in the background'], ['REQUIRED', 'before the action']]
export const SEVERITIES = [['VIOLATION', 'violations'], ['WARNING', 'violations and warnings'], ['INFO', 'all results']]
export const modeText = (mode) => MODES.find(([key]) => key === mode)?.[1] ?? mode

export const newRule = (rules) => {
  let number = rules.length + 1
  while (rules.some((rule) => rule.name === `rules-${number}`)) number++
  return { name: `rules-${number}`, title: '', profiles: true, shapes: [], disabled: [], edit: 'OFF', commit: 'BACKGROUND', branch: 'OFF', merge: 'OFF', project: 'OFF', onlyNew: true, severity: 'VIOLATION' }
}

/** The reason why the service would reject this rule set, or an empty text. */
export function problemOfRule(rule, others) {
  if (!/^[A-Za-z0-9._-]+$/.test(rule.name)) return 'The name can contain only letters, digits, points, underscores and hyphens.'
  if (others.some((other) => other.name === rule.name)) return 'A different rule set has this name.'
  if (!rule.profiles && !rule.shapes.length) return 'Select one or more sets of shapes.'
  const wrong = rule.disabled.find((iri) => !/^[a-z][a-z0-9+.-]*:[^\s<>"{}|^`\\]*$/i.test(iri))
  return wrong ? `This is not the IRI of a shape: ${wrong}` : ''
}

const inBranch = (base, name, branch) => `${base}/${name}?${new URLSearchParams({ branch })}`
export const readRules = async (base, at, signal) => (await read(`${base}/rule-sets?${new URLSearchParams(versionParameters(at))}`, signal)).rules
export const writeRules = (base, branch, rules, author, message) =>
  change(inBranch(base, 'rule-sets', branch), { method: 'PUT', type: 'application/json', body: JSON.stringify({ rules }), author, message })

export const readProfiles = (base, at, signal) => read(`${base}/profiles?${new URLSearchParams(versionParameters(at))}`, signal)
export const descriptionPath = (base, at, name, isNew) => `${base}/profiles/${encodeURIComponent(name)}?${new URLSearchParams([...versionParameters(at), ['generate', isNew]])}`
export const addDescriptions = (base, branch, name, body, author) => change(inBranch(base, 'profiles', branch), {
  type: /\.zip$/i.test(name) ? 'application/zip' : /\.ttl$/i.test(name) ? 'text/turtle' : 'application/rdf+xml', body, author, message: `Load the descriptions from ${name}` })

/** One text for the needs of a set, for example "EQ (names), TP (subclasses)". */
export const showNeeds = (needs) => needs.map(({ profile, kind }) => `${profile} (${kind === 'hierarchy' ? 'subclasses' : 'names'})`).join(', ')

// [impl->dsn~ui-validation~2]
export function startValidation(base, selection, entries, rules, author) {
  const { mas, scenarioTime } = withTime(selection, entries)
  const parameters = new URLSearchParams([['rules', rules], ...versionParameters(selection.at), ...mas.map((authority) => ['mas', authority]), ...scenarioTime ? [['scenarioTime', scenarioTime]] : []])
  return change(`${base}/validations?${parameters}`, { author })
}

export const isDone = (report) => !['QUEUED', 'RUNNING'].includes(report.status)

const STATUS = { QUEUED: 'waits', RUNNING: 'operates', CONFORMS: 'conforms', VIOLATIONS: 'does not conform', INCOMPLETE: 'not complete', FAILED: 'failed', NOTHING: 'no shapes apply', REPLACED: 'replaced by a newer change' }
const SENTENCES = { CONFORMS: 'The data conforms to the rules', VIOLATIONS: 'The data does not conform to the rules', INCOMPLETE: 'The validation is not complete', FAILED: 'The validation failed',
  NOTHING: 'No rules apply to this data', REPLACED: 'A newer change replaced this validation', QUEUED: 'The validation waits', RUNNING: 'The validation operates' }
/** The result as a sentence. */
export const statusSentence = (report) => SENTENCES[report.status] ?? report.status
export const statusText = (report) => STATUS[report.status] ?? report.status
/** The class for the color. The text always tells the same. */
export const statusKind = (report) => ({ CONFORMS: 'good', VIOLATIONS: 'missing', FAILED: 'missing', INCOMPLETE: 'outdated' })[report.status] ?? 'quiet'
const TRIGGER = { EDIT: 'edit', COMMIT: 'commit', BRANCH: 'new branch', MERGE: 'merge', MANUAL: 'request of a user' }
export const triggerText = (report) => TRIGGER[report.trigger] ?? report.trigger
export const countText = ({ violations, warnings, infos }) => [[violations, 'violation'], [warnings, 'warning'], [infos, 'info']].filter(([count]) => count).map(([count, name]) => `${count.toLocaleString('en')} ${name}${count === 1 ? '' : 's'}`).join(', ') || 'no results'

const pause = (time, signal) => new Promise((resolve, reject) => {
  const timer = setTimeout(resolve, time)
  signal?.addEventListener('abort', () => { clearTimeout(timer); reject(new DOMException('The page does not need the result.', 'AbortError')) }, { once: true })
})
/** Wait for the end of a validation. The time between two requests becomes longer. */
export async function waitForReport(base, id, signal, wait = 200) {
  for (let time = wait; ; time = Math.min(time * 1.5, 3000)) {
    const report = await read(`${base}/validations/${encodeURIComponent(id)}`, signal)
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

import { read } from './api.js'
import { versionParameters } from './model.js'
import { counted } from './names.js'
import { countText, freeName, newRule, scopeOf } from './rules.js'
import { inParallel } from './tasks.js'
import { ownTimesAt } from './times.js'

/** Quality gates: rule sets that tell if data is ready for one task. */

// [impl->dsn~ui-gates~3]
/** The texts, and a symbol for each status. Thus the color is never the only difference. */
const STATUS = { PASSED: ['✔', 'Passed', 'good'], NOT_PASSED: ['✖', 'Not passed', 'missing'], OUT_OF_DATE: ['▲', 'Out of date', 'outdated'], NOT_EXAMINED: ['○', 'Not examined', 'quiet'], RUNNING: ['…', 'Running', 'edited'],
  LIMITED: ['–', 'You cannot read all data of this gate', 'quiet'] }
export const statusOf = (status) => { const [symbol, text, kind] = STATUS[status] ?? ['', status, 'quiet']; return { symbol, text, kind } }
export const isRunning = (gate) => gate.status === 'RUNNING' || gate.scopes.some((scope) => scope.status === 'RUNNING')
/** A validation can give this scope a status. */
export const isOpen = (scope) => ['OUT_OF_DATE', 'NOT_EXAMINED'].includes(scope.status) && scope.cause !== 'NO_SHAPES'
/** The last validation gave an error. The cause is possibly temporary, for example a restart of the store. */
export const canRepeat = (scope) => scope.cause === 'ERROR' && Boolean(scope.report)
/** A rule that is off has no results. Thus the numbers do not tell that it exists. */
export const offText = (count) => count ? `${counted(count, 'rule')} ${count === 1 ? 'is' : 'are'} off` : ''
export const offOf = (gate) => Math.max(0, ...gate.scopes.map((scope) => scope.status === 'OUT_OF_DATE' ? 0 : scope.off ?? 0))
/** Without this text, two gates can have the same numbers and a different status. */
const LIMITS = { WARNING: 'Warnings also stop this gate', INFO: 'Each result stops this gate' }

/** Why the scope has this status. The user must see what "passed" means. */
export function detailOf(scope, severity = 'VIOLATION') {
  if (scope.cause === 'NO_DATA') return [scope.missing.length && `no data for ${scope.missing.join(', ')}`, scope.models?.length && `the dataset does not contain ${counted(scope.models.length, 'model')} that this data needs`,
    scope.objects?.length && `the valid boundary does not contain ${counted(new Set(scope.objects.map(({ object }) => object)).size, 'object')} that this data uses, for example ${scope.objects[0].object}`].filter(Boolean).join(', and ')
  if (scope.cause === 'NO_SHAPES') return scope.missing.length ? `no shapes examined the data of ${scope.missing.join(', ')}` : 'no shapes apply to this data'
  if (scope.cause === 'ERROR') return scope.message ? `the validation gave an error: ${scope.message}` : 'the validation gave an error'
  // The numbers of the old report would look like the numbers of this version.
  if (scope.status === 'OUT_OF_DATE') return 'the data or the rules changed after the last validation'
  if (scope.sets === null || scope.sets === undefined) return ''
  return [`${countText(scope)} from ${counted(scope.sets, 'set')} of shapes${scope.skipped ? `, ${scope.skipped} not used` : ''}`, offText(scope.off), scope.changed && `An own severity applies to ${counted(scope.changed, 'result')}`, LIMITS[severity]].filter(Boolean).join('. ')
}
// [impl->dsn~ui-result-first~1]
/** The gates that are not passed, in one short text for the place of a decision. Without this text, a gate without a status looks like a passed one. */
export function openText(overview, problem = null) {
  if (problem) return 'The status of the quality gates did not load.'
  if (!overview) return 'The status of the quality gates loads.'
  const scopes = overview.gates.flatMap((gate) => gate.scopes.length ? gate.scopes : [gate])
  const parts = ORDER.filter((status) => status !== 'PASSED').map((status) => [scopes.filter((scope) => scope.status === status).length, statusOf(status).text]).filter(([count]) => count)
  return parts.length ? `Quality gates: ${parts.map(([count, text]) => `${count} × ${text.toLowerCase()}`).join(', ')}` : ''
}
export const readGates = (base, at, parameters, signal) => read(`${base}/gates?${new URLSearchParams([...versionParameters(at), ...parameters])}`, signal)
/** The status of each rule set, also if it is not a quality gate. */
export const ALL_RULE_SETS = ['ruleSets', 'all']

const ORDER = ['NOT_PASSED', 'RUNNING', 'OUT_OF_DATE', 'NOT_EXAMINED', 'LIMITED', 'PASSED']
/** The status of a gate from its scopes, by the rule of the service. */
const statusOfScopes = (scopes, isLimited) => { const found = ORDER.find((status) => scopes.some((scope) => scope.status === status)) ?? 'NOT_EXAMINED'; return found === 'PASSED' && isLimited ? 'LIMITED' : found }

/**
 * The gates at one scenario time. If the user selected no authority, each authority has a scope.
 * @param context    the authorities and the time of the page
 * @param data       the data of the page
 * @param isTogether add a scope with all authorities together, for a page that can validate them together
 * @param more       other parameters
 */
export async function readForContext(base, at, context, data, { isTogether = false, more = [] } = {}, signal = undefined) {
  const scope = scopeOf(context, data)
  const authorities = new Set(data.entries.filter((entry) => entry.kind === 'grid' && entry.data.mas).map((entry) => entry.data.mas))
  if (scope.mas.length || authorities.size < 2) return readGates(base, at, [...contextOfGate(scope), ...more], signal)
  const time = scope.scenarioTime
  const [each, together] = await Promise.all([time ? readEach(base, at, time, data, more, signal) : readGates(base, at, more, signal), isTogether && time ? readGates(base, at, contextOfGate(scope), signal).catch((error) => {
    if (signal?.aborted) throw error
    // The data of the authorities does not always agree. Then only the status of each authority exists.
    return null
  }) : null])
  return { ...each, next: null, gates: each.gates.map((gate) => {
    const scopes = [...gate.scopes, ...together?.gates.find(({ name }) => name === gate.name)?.scopes ?? []]
    return { ...gate, scopes, status: statusOfScopes(scopes, each.isLimited) }
  }) }
}
/**
 * The gates of each authority with data at one time. The report of an authority belongs to its own scenario time, for example 14:00 for a page at 14:30.
 * The status of an authority must never be absent, because the gate would then look passed.
 */
async function readEach(base, at, time, data, more, signal) {
  const own = ownTimesAt(data.entries, time)
  const isSame = (one, other) => Date.parse(one) === Date.parse(other)
  const starts = [...new Set([...own.values()].filter(Boolean))]
  const lists = await Promise.all((starts.length ? starts : [time]).map((start) => readGates(base, at, [['times', 'all'], ['from', start], ...more], signal)))
  const scopesOf = (name) => lists.flatMap((list) => list.gates.find((gate) => gate.name === name)?.scopes ?? []).filter((scope) => scope.mas.length === 1 && isSame(scope.scenarioTime, own.get(scope.mas[0])))
  const isKnown = (mas) => lists[0].gates.every((gate) => scopesOf(gate.name).some((scope) => scope.mas[0] === mas))
  // No scenario time of these authorities has the same data. Thus the service must examine this time.
  const others = lists[0].gates.length ? [...own.keys()].filter((mas) => !isKnown(mas)) : []
  const answers = await inParallel(others.map((mas) => () => readGates(base, at, [...contextOfGate({ mas: [mas], scenarioTime: time }), ...more], signal)))
  return { ...lists[0], isLimited: [...lists, ...answers.map(({ value }) => value)].some((list) => list?.isLimited), gates: lists[0].gates.map((gate) => ({ ...gate, scopes: [...scopesOf(gate.name).filter((scope, i, all) => !others.includes(scope.mas[0]) && all.findIndex((item) => item.mas[0] === scope.mas[0]) === i),
    ...others.flatMap((mas, i) => answers[i].value?.gates.find(({ name }) => name === gate.name)?.scopes ?? [{ mas: [mas], scenarioTime: time, status: 'NOT_EXAMINED', cause: null, missing: [], report: null }])] })) }
}
/** The rule sets that are no quality gate, with the scope that has the worst result. Rule sets without a result are not in the list. */
export const resultsOf = (overview) => overview.gates.filter((gate) => !gate.isGate).flatMap((gate) => {
  const scopes = gate.scopes.filter((scope) => scope.report && ['PASSED', 'NOT_PASSED'].includes(scope.status))
  const worst = scopes.find(({ status }) => status === 'NOT_PASSED') ?? scopes[0]
  return worst ? [{ ...gate, worst, count: scopes.filter(({ status }) => status === worst.status).length, all: gate.scopes.length }] : []
})
/** The parameters for one context. Without an authority and a time, the service tells the status of each authority. */
export const contextOfGate = ({ mas, scenarioTime }) => [...mas.map((authority) => ['mas', authority]), ...scenarioTime ? [['scenarioTime', scenarioTime]] : []]

/** One row for each authority and time, with the scope of each gate. */
export function gateTable(gates) {
  const rows = new Map()
  gates.forEach((gate, i) => gate.scopes.forEach((scope) => {
    const key = JSON.stringify([scope.scenarioTime, scope.mas])
    if (!rows.has(key)) rows.set(key, { key, mas: scope.mas, scenarioTime: scope.scenarioTime, scopes: gates.map(() => null) })
    rows.get(key).scopes[i] = scope
  }))
  return [...rows.values()]
}
export const openScopes = (gates) => gates.flatMap((gate) => gate.scopes.filter(isOpen).map((scope) => ({ gate, scope })))

// [impl->dsn~ui-gate-drafts~3]
/** The names are those of the profiles that the standard needs for these calculations. They only propose a rule, and the user can change it. A draft selects sets of shapes of the dataset by their profiles. A calculation needs a study, thus also its draft. */
const DRAFTS = [{ name: 'power-flow', title: 'Ready for power flow (draft)', profiles: ['EQ', 'EQBD', 'SSH', 'TP'], needs: ['EQ', 'SSH'] },
  { name: 'short-circuit', title: 'Ready for short circuit (draft)', profiles: ['EQ', 'EQBD', 'SC', 'SSH', 'TP'], needs: ['EQ', 'SC', 'SSH'] }]
/**
 * @param sets the sets of shapes with their profiles. A set without a profile is for all data.
 * @returns the drafts, each with its sets, the profiles without shapes, and the reason if it is not possible
 */
export const draftsOf = (sets, rules) => DRAFTS.map(({ name, title, profiles, needs }) => {
  const used = sets.filter((set) => set.profiles.every((profile) => profiles.includes(profile)))
  const without = profiles.filter((profile) => !used.some((set) => set.profiles.includes(profile)))
  const missing = needs.filter((profile) => without.includes(profile))
  return { name, title, needs, sets: used, without, problem: missing.length ? `This dataset has no shapes for ${missing.join(' and ')}.` : '',
    rule: { ...newRule(rules), name: freeName(name, rules), title, gate: true, needs, appliesTo: 'STUDY', profiles: false, shapes: used.map((set) => set.name), commit: 'OFF' } }
})

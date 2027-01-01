import { change, read } from './api.js'
import { adviceFor } from './limits.js'
import { counted } from './names.js'
import { showAuthority, showTime, versionParameters } from './model.js'
import { contextOfPage, scenarioTimes, withTime } from './times.js'

/** Calculations with external modules. The service describes the modules and their parameters, thus a new module needs no change here. */

// [impl->dsn~ui-calculation~15]
/** A check is a step of a workflow. Thus a module with only this function has nothing for the form. A module without an answer has no functions. */
// [impl->dsn~workflow-checks~1]
export const forCalculations = (modules) => modules.map((module) => module.functions ? { ...module, functions: module.functions.filter((name) => name !== 'CHECK') } : module).filter(({ functions }) => !functions || functions.length)
export const readModules = async (signal) => forCalculations(await read('/modules', signal))
export const readCalculations = (base, signal) => read(`${base}/calculations`, signal)
export const isDone = ({ status }) => ['DONE', 'FAILED', 'STOPPED'].includes(status)

/** The setting of the user: the module, and for each module only the parameters that are different from the usual values. */
export const chosenModule = (modules, setting) => modules.find((module) => module.available && module.name === setting.module) ?? modules.find((module) => module.available) ?? null
export function valuesOf(module, setting) {
  const own = setting.parameters?.[module.name] ?? {}
  return Object.fromEntries(module.parameters.map((item) => [item.name, own[item.name] ?? item.initial]))
}
/** A new version of a module possibly does not know an old parameter. Such a value has no effect. */
export const changedValues = (module, values) => Object.fromEntries(module.parameters.filter((item) => values[item.name] !== item.initial).map((item) => [item.name, values[item.name]]))
export const withValues = (setting, module, values) => ({ module: module.name, parameters: { ...setting.parameters, [module.name]: changedValues(module, values) } })

const FUNCTIONS = { POWER_FLOW: 'Power flow', OUTAGES: 'Outages (N-1)', CAPACITY: 'Capacity for connections', CHECK: 'Check' }
export const functionText = (name) => FUNCTIONS[name] ?? valueText(name)
/** The function and the start identify a calculation for the user. */
export const titleOf = (name, created) => `${functionText(name)} of ${showTime(created)}`
/** Only a power flow has a result that a user can open. The other functions give a report. */
export const isReport = ({ request }) => Boolean(request.function) && request.function !== 'POWER_FLOW'
/** The module with only the parameters of one function. The setting of the user keeps the others. */
export const forFunction = (module, name) => ({ ...module, parameters: module.parameters.filter((item) => !item.function || item.function === name) })

/** The parameters in groups. The groups keep the sequence of the module. */
export function groupsOf(parameters, search = '') {
  const words = search.toLowerCase().split(/\s+/).filter(Boolean)
  const found = parameters.filter((item) => words.every((word) => `${item.name} ${item.title} ${item.description ?? ''} ${item.group}`.toLowerCase().includes(word)))
  return Object.entries(Object.groupBy(found, (item) => item.group))
}

/** Why a value cannot be correct, or an empty text. The module examines all values again. */
export function problemOfValue({ type, initial, values }, value) {
  if (value === initial) return ''
  if (type === 'INTEGER') return /^\d+$/.test(value) ? '' : 'Enter a whole number.'
  if (type === 'NUMBER') return value.trim() !== '' && Number.isFinite(Number(value)) ? '' : 'Enter a number with a decimal point.'
  if (type === 'LIST' && values && value) {
    const wrong = value.split(',').filter((item) => !values.includes(item))
    return wrong.length ? `Not permitted: ${wrong.join(', ')}` : ''
  }
  return ''
}
/** MAIN_CONNECTED becomes "Main connected". */
export const valueText = (value) => /^[A-Z][A-Z0-9_]*_[A-Z0-9_]*$|^[A-Z]{4,}$/.test(value) ? `${value[0]}${value.slice(1).toLowerCase().replaceAll('_', ' ')}` : value

/** @param times the times for a calculation of more than one time. With an empty list, the calculation uses the selected time. */
export function startCalculation(base, selection, data, { module, parameters, authority, incomplete, times = [], function: name }) {
  const { mas, scenarioTime } = times.length ? { mas: selection.mas, scenarioTime: '' } : contextOfPage(selection, data)
  const address = new URLSearchParams([...new URLSearchParams(versionParameters(selection.at)), ...mas.map((name) => ['mas', name]), ...scenarioTime ? [['scenarioTime', scenarioTime]] : []])
  return change(`${base}/calculations?${address}`, { type: 'application/json', body: JSON.stringify({ module, ...name ? { function: name } : {}, parameters, ...authority ? { authority } : {}, ...times.length ? { scenarioTimes: times } : {}, incomplete }) })
}

/** Wait until the user sees the window. A hidden window sends no requests, thus it does not keep the session open. */
const whenVisible = (signal) => new Promise((next) => {
  if (!globalThis.document?.hidden) return next()
  const examine = () => { if (document.hidden && !signal?.aborted) return; document.removeEventListener('visibilitychange', examine); next() }
  document.addEventListener('visibilitychange', examine)
  signal?.addEventListener('abort', examine, { once: true })
})
/** Tell each new status until the end. The service answers when the status changes, thus there is no delay. */
export async function follow(base, calculation, tell, signal) {
  let state = calculation
  while (!isDone(state)) {
    await whenVisible(signal)
    state = await read(`${base}/calculations/${state.id}?after=${state.change}`, signal)
    tell(state)
    // Many times end one after the other. The page then shows a group of changes and not each one.
    if (state.runs.length > 5 && !isDone(state)) await new Promise((next) => setTimeout(next, 300))
  }
  return state
}
/** Stop a calculation. Its entry stays in the list. */
export const stop = (base, { id }) => change(`${base}/calculations/${id}/stop`)
/** Delete a calculation and its results. */
export const discard = (base, { id }) => change(`${base}/calculations/${id}`, { method: 'DELETE' })

const STATUS = { WAITING: 'waits for a free module', LOADING: 'reads the grid', CALCULATING: 'calculates', STORING: 'stores the result', DONE: 'complete', FAILED: 'failed', STOPPED: 'stopped' }
export const statusText = ({ status }) => STATUS[status] ?? status
export const statusKind = ({ status }) => ({ DONE: 'good', FAILED: 'missing' })[status] ?? 'outdated'
const timesText = (times) => times.length > 1 ? `${times.length} times from ${showTime(times[0])} to ${showTime(times.at(-1))}` : times[0] && showTime(times[0])
export const inputsText = ({ request }) => [request.authorities.map(showAuthority).join(', ') || 'all authorities', timesText(request.scenarioTimes)].filter(Boolean).join(', ')
/**
 * What the bar of the page shows differently from the inputs of a result. The bar belongs to the next calculation, but it is directly above the result.
 * @param selection the selection with the real scenario time
 */
// [impl->dsn~ui-calculation~15]
export function differentInputs({ from, commit, request }, selection, data) {
  const branch = !selection.at ? 'main' : selection.at.startsWith('branch=') ? selection.at.slice(7) : null
  const setOf = (list) => list.toSorted().join('\n')
  const { scenarioTimes: times } = request
  return [from !== branch && commit !== data.commit && 'version', setOf(request.authorities) !== setOf(selection.mas) && 'selection of authorities',
    selection.scenarioTime && times.length && !times.some((time) => Date.parse(time) === Date.parse(selection.scenarioTime)) && 'scenario time'].filter(Boolean)
}
/** How many runs ended, and how many of them have no result. */
export function progressOf({ runs }) {
  const failed = runs.filter((run) => run.status === 'FAILED').length
  const done = failed + runs.filter((run) => run.status === 'DONE').length
  return { all: runs.length, done, failed, text: `${done} of ${runs.length} times complete${failed ? `, ${failed} without a result` : ''}` }
}
/** The part that is complete. For one time, the message of the module contains the two numbers, for example "63 of 182 outages". */
export function partOf({ runs }) {
  if (runs.length > 1) { const { all, done, text } = progressOf({ runs }); return { done, all, text } }
  const [, done, all] = /^(\d+) of (\d+) /.exec(runs[0].problem ?? '') ?? []
  return Number(all) ? { done: Number(done), all: Number(all), text: runs[0].problem } : null
}
export const parametersText = ({ request }) => Object.entries(request.parameters).map(([name, value]) => `${name} = ${value}`).join(', ') || 'usual values'
const STEPS = { load: 'Read the grid', calculate: 'Calculate', store: 'Store the result', outages: 'Examine the outages', capacity: 'Examine the places' }
export const stepsOf = ({ result }) => Object.entries(result?.milliseconds ?? {}).map(([name, time]) => [STEPS[name] ?? name, secondsText(time)])
export const secondsText = (milliseconds) => `${(milliseconds / 1000).toLocaleString('en', { minimumFractionDigits: 2, maximumFractionDigits: 2 })} s`
/**
 * The branch that can get the result: a permanent branch, or the changes that the user did not save. It is null if the input was a commit,
 * a tag, or the result of a different calculation, because this result disappears.
 */
export const targetOf = ({ from }, edits = []) => /^[0-9a-f]{8}-[0-9a-f-]{27}$/.test(from) || from.startsWith('temporary-') && !edits.some((edit) => edit.branch === from) ? null : from
/**
 * Why the user cannot adopt a result, or an empty text. A merge of the result also brings its inputs. If the user deleted a step after the
 * start of the calculation, the merge would bring this step back.
 */
export async function reasonAgainstAdopt(base, { from, commit }, target) {
  if (!from.startsWith('temporary-')) return ''
  // After a save, a usual branch contains the inputs. The service examines all of them in one request.
  const { contains } = await read(`${base}/version/contains?${new URLSearchParams({ ...target ? { branch: target } : { anyBranch: true }, id: commit })}`)
  return contains ? '' : 'The inputs of this calculation contain changes that do not exist any more. With this result, they would come back. Calculate again.'
}
/**
 * What happened to the inputs and to the result of a calculation later.
 * @param target the branch that can get the result, or null
 * @param entries the models of the page. Each of them tells if its data is a result.
 * @returns isOld: the branch has newer data, and not only results. isAdopted: the branch contains the result.
 */
export async function laterFacts(base, { commit, branch }, target, entries, signal) {
  if (target === null) return { isOld: false, isAdopted: false }
  const [commits, own] = await Promise.all([read(`${base}/version/commits?${new URLSearchParams({ branch: target, since: commit })}`, signal),
    branch ? read(`${base}/version/branches/${encodeURIComponent(branch)}`, signal).catch((error) => { if (error.name === 'AbortError') throw error; return null }) : null])
  const contains = own ? (await read(`${base}/version/contains?${new URLSearchParams({ branch: target, id: own.commit })}`, signal)).contains : false
  const results = new Set(entries.filter(({ result }) => result).map(({ data }) => data.data))
  const isInput = (graph) => /^cgmes:(model|common|boundary):/.test(graph) && !results.has(graph)
  return { isOld: commits.some(({ graphs }) => graphs.some(isInput)), isAdopted: contains }
}
/**
 * The authority of the result, if the grid contains more than one: the selection of the user, then the authority of the newest calculation,
 * then the only authority that already has a result. Without them, the user must select one, because each authority owns its own results.
 */
export function authorityOf(selected, owners, list = [], models = []) {
  if (owners.length < 2) return ''
  const before = [...new Set(models.filter(({ data }) => data.startsWith('cgmes:model:SV:')).map(({ mas }) => mas))]
  return [selected, list.find(({ request }) => request.authority)?.request.authority, before.length === 1 ? before[0] : ''].find((name) => owners.includes(name)) ?? ''
}
/** What the user must do before the start of a calculation. A button that waits without a reason is a riddle. */
export const reasonsAgainstStart = ({ hasProblem, needsOwner, hasWrongTime, needsPermission }) => [hasWrongTime && 'Select a time in the period of the study.', needsOwner && 'Select the authority of the result.', needsPermission && 'Permit a calculation without the missing models.', hasProblem && 'Correct the parameters.'].filter(Boolean).join(' ')

const dayOf = (time) => showTime(time).slice(0, 10)
/** The choices for the times: the selected time, one day, or all times. */
export function timeChoices(selection, data) {
  return choicesOfTimes(timesOf(selection, data.entries), withTime(selection, data).scenarioTime)
}
/** The times of the data that a calculation reads. An earlier result makes no time. Data without a time applies to all of them. */
export function timesOf(selection, entries) {
  const own = ownOf(selection, entries)
  const times = inputTimes(own)
  return times.length ? times : scenarioTimes(own)
}
const ownOf = ({ mas }, entries) => entries.filter((entry) => !mas.length || mas.includes(entry.data.mas))
const inputTimes = (entries) => scenarioTimes(entries.filter(({ result }) => !result))
// [impl->dsn~substitutes~1]
/** If no data of a study has a time, for example with values of the master data only, the user selects the time. */
export const needsTime = (selection, { study, entries }) => Boolean(study) && !inputTimes(ownOf(selection, entries)).length
export function choicesOfTimes(all, selected) {
  if (all.length < 2) return []
  const days = Object.entries(Object.groupBy(all, dayOf)).filter(([, times]) => times.length > 1 && times.length < all.length)
  return [{ text: `Only ${showTime(selected)}`, times: [] }, ...days.map(([day, times]) => ({ text: `The ${times.length} times of ${day}`, times })), { text: `All ${all.length} times`, times: all }]
}
/** The values of many times. A value that is the same for all times needs no column. */
export function valuesOfRuns(runs) {
  const results = runs.filter((run) => run.result)
  const all = [...new Map(results.flatMap((run) => run.result.values).map((item) => [item.name, item])).values()]
  const isSame = ({ name, value }) => results.length > 1 && results.every((run) => valueOfRun(run, name) === value)
  return { same: all.filter(isSame), different: all.filter((item) => !isSame(item)).map(({ name, value, unit }) => ({ name, unit, isNumber: /^-?[\d.]+$/.test(value) })) }
}
/** The number of all violated limits. Reports have a longer name for it. It is null if the module does not tell it. */
const countOf = ({ result }) => { const found = result.values?.find(({ name }) => name.startsWith('Violated limits')); return found && Number.isFinite(Number(found.value)) ? Number(found.value) : null }
/** A module sends only the largest problems of a time. If it does not tell the number of all problems, nobody knows if the list is complete. */
export function isShortList(run) {
  const found = run.result?.violations
  return Boolean(found?.length) && (countOf(run) ?? Infinity) > found.length
}
/** Why the lists of the violated limits are not complete, or an empty text */
export function shortText(runs, setting) {
  const short = runs.filter(isShortList)
  const most = Math.max(...short.map((run) => run.result.violations.length))
  return short.length ? `${runs.length > 1 ? 'For each time, the' : 'The'} list contains only the ${most === 1 ? 'largest problem' : `${most} largest problems`}.${advice(setting)}` : ''
}
const advice = (setting) => setting ? ` ${adviceFor(setting)}` : ''
/** The complete name of a setting of the module that calculated, or an empty text if its description does not contain it. */
export const settingOf = (modules, { request }, name) => modules.find((item) => item.name === request.module)?.limits?.find(({ setting }) => setting.endsWith(`.${name}`))?.setting ?? ''
const PROBLEMS = { OVERLOAD: 'Overload', HIGH_VOLTAGE: 'Voltage too high', LOW_VOLTAGE: 'Voltage too low' }
/** The colors of the drawing that show a violation. */
export const modeFor = (violation) => /VOLTAGE$/.test(violation?.kind ?? '') ? 'voltage' : 'loading'
export const problemText = ({ kind }) => PROBLEMS[kind] ?? valueText(kind)
/** The violated limits of all runs, with the worst time of each object. It is null if no module examined the limits. */
export function limitsOfRuns(runs) {
  const examined = runs.filter((run) => run.result?.converged && run.result.violations)
  if (!examined.length) return null
  const all = examined.flatMap((run) => run.result.violations.map((item) => ({ ...item, permittedSeconds: item.permittedSeconds ?? null, time: run.scenarioTime })))
  const size = ({ percent }) => Math.abs(percent - 100)
  const kinds = Object.keys(PROBLEMS)
  return Object.values(Object.groupBy(all, (item) => `${item.kind} ${item.object}`)).map((items) => ({ ...items.reduce((a, b) => size(b) > size(a) ? b : a), times: items.length }))
    .sort((a, b) => kinds.indexOf(a.kind) - kinds.indexOf(b.kind) || size(b) - size(a) || a.name.localeCompare(b.name))
}
/**
 * The entries of a large report that are absent, for the time with the most of them. The module does not send all entries, and the service keeps
 * fewer entries for many times. The values contain the number of all entries.
 */
function absentIn(runs, list, name) {
  const own = runs.filter((run) => run.result?.[list]).map(({ result, ...run }) => ({ kept: result[list].length, service: result.leftOut ?? 0, all: Number(valueOfRun({ ...run, result }, name)) || 0 }))
  return { service: Math.max(0, ...own.map(({ service }) => service)), module: Math.max(0, ...own.map(({ kept, service, all }) => all - kept - service)) }
}
const upTo = (runs, count, noun) => `${runs.length > 1 ? 'For a time, up to ' : ''}${counted(count, noun)}`
/** The table shows the worst time of the entries that it has. The absent entry of a different time can be worse. */
const ofTimes = (runs, text) => runs.length > 1 ? `Thus ${text} than the table shows. ` : ''
const WORSE = { place: 'a place can have less capacity', outage: 'an outage can be worse, or occur at more times,' }
const ofService = (runs, count, noun, worse, other) => `${upTo(runs, count, noun)} ${count === 1 ? 'is' : 'are'} absent, because the service keeps a limited number of entries. ${ofTimes(runs, worse)}${runs.length > 1 ? 'Calculate fewer times together. ' : other}${adviceFor('nmm.calculation-entries')}`
/** Why the list of the outages is not complete: one text for each reason. */
export function absentOutages(runs, setting) {
  const { service, module } = absentIn(runs, 'outages', 'Outages with a problem')
  return [...module > 0 ? [`${upTo(runs, module, 'less serious outage')} ${module === 1 ? 'is' : 'are'} absent, because the module sends only the most serious ones. ${ofTimes(runs, WORSE.outage)}`.trim() + advice(setting)] : [],
    ...service > 0 ? [ofService(runs, service, 'less serious outage', WORSE.outage, '')] : []]
}
/** Why the list of the places is not complete. The user usually searches for a place with much capacity, and these places are absent. */
export function absentPlaces(runs) {
  const { service, module } = absentIn(runs, 'capacities', 'Examined places')
  const other = 'Use the nominal voltages in the parameters to examine fewer places. '
  return [...module > 0 ? [`${upTo(runs, module, 'place')} with the most capacity ${module === 1 ? 'is' : 'are'} absent, because the module sends a limited number of places. ${ofTimes(runs, WORSE.place)}${other}${adviceFor('powsybl.places')}`] : [],
    ...service > 0 ? [ofService(runs, service, 'place', WORSE.place, other).replace(/ (is|are) absent/, ' with the most capacity $1 absent')] : []]
}
/** The list of the service contains no reports, because they can be large. The page then reads the calculation again. */
export const needsReport = (calculation) => isReport(calculation) && isDone(calculation) && calculation.runs.some((run) => run.status === 'DONE') && !calculation.runs.some((run) => run.result?.outages || run.result?.capacities)
export const readCalculation = (base, { id }, signal) => read(`${base}/calculations/${id}`, signal)
const KINDS = { LINE: 'Line', TRANSFORMER: 'Transformer', GENERATOR: 'Generator' }
export const outageKind = ({ kind }) => KINDS[kind] ?? valueText(kind)
export function outageProblem({ status, count, lostLoad }) {
  if (status === 'NO_SOLUTION') return 'No solution'
  return [count && counted(count, 'violated limit'), lostLoad && 'Load without a supply'].filter(Boolean).join(', ')
}
/** The outages of all runs, with the worst time of each element. It is null if no run examined outages. */
export function outagesOfRuns(runs) {
  const examined = runs.filter((run) => run.result?.outages)
  if (!examined.length) return null
  const loading = ({ violations }) => Math.max(0, ...violations.filter(({ kind }) => kind === 'OVERLOAD').map(({ percent }) => percent))
  const compare = (a, b) => (b.status === 'NO_SOLUTION') - (a.status === 'NO_SOLUTION') || loading(b) - loading(a) || b.lostLoad - a.lostLoad || b.count - a.count || a.name.localeCompare(b.name)
  const all = examined.flatMap((run) => run.result.outages.map((item) => ({ ...item, time: run.scenarioTime })))
  return Object.values(Object.groupBy(all, (item) => item.object)).map((items) => ({ ...items.sort(compare)[0], times: items.length })).sort(compare)
}
/** The free capacity of each place, at the time when it is the smallest. It is null if no run examined places. */
export function capacitiesOfRuns(runs) {
  const examined = runs.filter((run) => run.result?.capacities)
  if (!examined.length) return null
  const compare = (a, b) => a.capacity - b.capacity || a.name.localeCompare(b.name)
  const all = examined.flatMap((run) => run.result.capacities.map((item) => ({ ...item, time: run.scenarioTime })))
  // A voltage level can have more than one bus. The name then tells which one it is.
  return Object.values(Object.groupBy(all, (item) => `${item.object} ${item.name}`)).map((items) => items.sort(compare)[0]).sort(compare)
}
/** The values that a person needs first, for each function. The largest value of all times is important. */
const FIGURES = { POWER_FLOW: ['Violated limits', 'Highest loading'], OUTAGES: ['Outages with a problem', 'Outages without a solution', 'Outages with violated limits', 'Outages with lost load'], CAPACITY: ['Places without capacity', 'Places with the largest power'] }
/** A module supplies these values only if there is something to examine. */
const WARNINGS = ['Generators that do not reach their voltage', 'Voltages that the tap changers do not reach', 'Generators outside their active power limits']
const TOTALS = { 'Outages with a problem': 'Examined outages', 'Places without capacity': 'Examined places' }
const HARMLESS = ['Places with the largest power']
/** Short titles for values with a long name. The modules and their results keep the names. */
const TITLES = { 'Generators that do not reach their voltage': 'Generator voltages not reached', 'Voltages that the tap changers do not reach': 'Tap changer voltages not reached', 'Generators outside their active power limits': 'Generators outside P limits' }
export const titleOfValue = (name) => TITLES[name] ?? name
/** The key figures of a calculation. For many times, each one tells the time with the largest value. */
export function figuresOf({ request, runs }) {
  const own = FIGURES[request.function || 'POWER_FLOW'] ?? []
  return [...own, ...WARNINGS].flatMap((name) => {
    const found = runs.map((run) => ({ run, item: run.result?.values.find((item) => item.name === name) })).filter(({ item }) => item && Number.isFinite(Number(item.value)))
    if (!found.length) return []
    const { run, item } = found.reduce((a, b) => Number(b.item.value) > Number(a.item.value) ? b : a)
    const isBad = !HARMLESS.includes(name) && (item.unit === '%' ? Number(item.value) > 100 : Number(item.value) > 0)
    return [{ name, value: item.value, unit: item.unit ?? '', all: valueOfRun(run, TOTALS[name]), time: runs.length > 1 && Number(item.value) > 0 ? run.scenarioTime : null, isBad }]
  })
}
/** The other values. They are in the details. */
export const detailsOf = (values, figures) => values.filter(({ name }) => !figures.some((item) => item.name === name))

const REASONS = { NO_RESERVE: 'The generators have no more reserve', NO_SOLUTION: 'No solution with more power', LARGEST_POWER: 'The largest examined power' }
export const capacityReason = ({ limit, reason }) => limit ? `${problemText(limit)}${reason === 'VIOLATED_BEFORE' ? ', also without the connection' : ''}` : REASONS[reason] ?? valueText(reason)
export const valueOfRun = (run, name) => run.result?.values.find((item) => item.name === name)?.value ?? ''

/** The newest older result for the same authorities and the same time, or undefined. */
export const previousResult = (list, item, run) => list.filter((other) => other.branch && other.id !== item.id && other.created < item.created && `${other.request.authorities}` === `${item.request.authorities}`
  && other.runs.some(({ status, scenarioTime }) => status === 'DONE' && scenarioTime === run.scenarioTime)).toSorted((a, b) => a.created < b.created ? 1 : -1)[0]
/** The page does not follow the other calculations. Thus it reads the list again, because one of them possibly ended. */
export const readPrevious = async (base, item, run) => previousResult(await readCalculations(base), item, run)

// [impl->dsn~ui-calculation-overview~1]
export const readOverview = (signal) => read('/calculations', signal)
export const baseOf = ({ dataset }) => `/${encodeURIComponent(dataset)}`
/** The words for the status of a calculation in the overview, with their styles. */
export const STATES = { waiting: '', running: '', successful: 'good', failed: 'missing', stopped: 'outdated' }
export const stateOf = ({ status }) => ({ WAITING: 'waiting', DONE: 'successful', FAILED: 'failed', STOPPED: 'stopped' })[status] ?? 'running'
const RUNNING = { LOADING: 'reads the grid', STORING: 'stores the result' }
/** What follows the word for the status: the progress, or the reason of a failure. */
export function detailOf({ status, progress, problem, times }) {
  const count = `${times.done + times.failed} of ${times.all} times`
  if (status === 'FAILED') return problem ? `: ${problem}` : ''
  if (status === 'DONE') return times.failed ? `, ${times.failed} of ${times.all} times failed` : ''
  if (status === 'STOPPED') return times.all > 1 ? ` after ${count}` : ''
  if (status === 'WAITING') return ''
  const step = times.all > 1 ? count : progress ?? RUNNING[status]
  return step ? `, ${step}` : ''
}
/** The choices of the filter: each status with the number of its calculations. */
export const stateChoices = (list) => [['', `All (${list.length})`], ...Object.keys(STATES).map((state) => [state, `${state[0].toUpperCase()}${state.slice(1)} (${list.filter((item) => stateOf(item) === state).length})`])]
/** The data of a calculation. For many times, the days are sufficient, because a longer text makes each row of the overview higher. */
export const dataText = ({ authorities, times }) => [authorities.map(showAuthority).join(', ') || 'all authorities', times.all > 1 ? `${times.all} times, ${[...new Set([times.first, times.last].map(dayOf))].join(' to ')}` : times.first && showTime(times.first)].filter(Boolean).join(', ')
/** The calculations that ended after the last answer, for a screen reader. */
export const endsOf = (before, after) => after.filter((item) => isDone(item) && before.some((old) => old.id === item.id && !isDone(old))).map((item) => `${titleOf(item.function, item.created)}: ${stateOf(item)}.`).join(' ')
/** Hours, minutes and seconds, for example 0:01:20 */
export function durationText(milliseconds) {
  const seconds = Math.round(milliseconds / 1000)
  const two = (number) => String(number).padStart(2, '0')
  return `${Math.floor(seconds / 3600)}:${two(Math.floor(seconds / 60) % 60)}:${two(seconds % 60)}`
}

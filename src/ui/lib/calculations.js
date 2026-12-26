import { change, read } from './api.js'
import { showAuthority, showTime, versionParameters, withTime } from './model.js'

/** Calculations with external modules. The service describes the modules and their parameters, thus a new module needs no change here. */

// [impl->dsn~ui-calculation~1]
export const readModules = (signal) => read('/modules', signal)
export const readCalculations = (base, signal) => read(`${base}/calculations`, signal)
export const isDone = ({ status }) => status === 'DONE' || status === 'FAILED'

/** The setting of the user: the module, and for each module only the parameters that are different from the usual values. */
export const chosenModule = (modules, setting) => modules.find((module) => module.available && module.name === setting.module) ?? modules.find((module) => module.available) ?? null
export function valuesOf(module, setting) {
  const own = setting.parameters?.[module.name] ?? {}
  return Object.fromEntries(module.parameters.map((item) => [item.name, own[item.name] ?? item.initial]))
}
/** A new version of a module possibly does not know an old parameter. Such a value has no effect. */
export const changedValues = (module, values) => Object.fromEntries(module.parameters.filter((item) => values[item.name] !== item.initial).map((item) => [item.name, values[item.name]]))
export const withValues = (setting, module, values) => ({ module: module.name, parameters: { ...setting.parameters, [module.name]: changedValues(module, values) } })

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

export function startCalculation(base, selection, entries, { module, parameters, authority, incomplete }) {
  const { mas, scenarioTime } = withTime(selection, entries)
  const address = new URLSearchParams([...new URLSearchParams(versionParameters(selection.at)), ...mas.map((name) => ['mas', name]), ...scenarioTime ? [['scenarioTime', scenarioTime]] : []])
  return change(`${base}/calculations?${address}`, { type: 'application/json', body: JSON.stringify({ module, parameters, ...authority ? { authority } : {}, incomplete }) })
}

/** Tell each new status until the end. The service answers when the status changes, thus there is no delay. */
export async function follow(base, calculation, tell, signal) {
  let state = calculation
  while (!isDone(state)) {
    state = await read(`${base}/calculations/${state.id}?after=${state.status}`, signal)
    tell(state)
  }
  return state
}

const STATUS = { WAITING: 'waits', LOADING: 'reads the grid', CALCULATING: 'calculates', STORING: 'has a result, and the service stores it', DONE: 'complete', FAILED: 'failed' }
export const statusText = ({ status }) => STATUS[status] ?? status
export const statusKind = ({ status }) => ({ DONE: 'good', FAILED: 'missing' })[status] ?? 'outdated'
export const inputsText = ({ request }) => [request.authorities.map(showAuthority).join(', ') || 'all authorities', request.scenarioTime && showTime(request.scenarioTime)].filter(Boolean).join(', ')
export const parametersText = ({ request }) => Object.entries(request.parameters).map(([name, value]) => `${name} = ${value}`).join(', ') || 'usual values'
const STEPS = { load: 'Read the grid', calculate: 'Calculate', store: 'Store the result' }
export const stepsOf = ({ result }) => Object.entries(result?.milliseconds ?? {}).map(([name, time]) => [STEPS[name] ?? name, secondsText(time)])
export const secondsText = (milliseconds) => `${(milliseconds / 1000).toLocaleString('en', { minimumFractionDigits: 2, maximumFractionDigits: 2 })} s`
/** The branch that can get the result, or null if the input was a commit or a tag. */
export const targetOf = ({ from }) => /^[0-9a-f]{8}-[0-9a-f-]{27}$/.test(from) ? null : from

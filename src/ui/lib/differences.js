import { localName, profileOf } from '@cimnemom/cim'
import { read } from './api.js'
import { contextParameters, showTime, versionParameters } from './model.js'
import { nearestTime, scenarioTimes } from './times.js'

/** Compare the selected data with a different state: a different time, version or authority. */

export const ROWS = 100

// [impl->dsn~ui-differences~2]
/** The other state from the address. An empty member means: the same as on this page. */
export function readOther(text) {
  const parameters = new URLSearchParams(text)
  return { at: parameters.get('at') ?? '', scenarioTime: parameters.get('scenarioTime') ?? '', mas: parameters.getAll('mas') }
}
export function writeOther({ at, scenarioTime, mas }) {
  const parameters = new URLSearchParams([...at ? [['at', at]] : [], ...scenarioTime ? [['scenarioTime', scenarioTime]] : [], ...mas.map((name) => ['mas', name])])
  return `${parameters}`
}

/**
 * The complete selection of the other state.
 * @param here    the selection of the page with its scenario time
 * @param entries the working data in the version of the other state
 */
export function selectionOf(here, other, entries) {
  const mas = other.mas.length ? other.mas : here.mas
  const times = scenarioTimes(entries.filter((entry) => !mas.length || mas.includes(entry.data.mas)))
  const isSameVersion = !other.at || other.at === here.at
  // Without a selection, the time before this one is the usual question: what is different from the last hour?
  const before = isSameVersion && !other.mas.length ? times.filter((time) => time < here.scenarioTime).at(-1) : undefined
  const scenarioTime = [other.scenarioTime, before, here.scenarioTime].find((time) => time && times.includes(time)) ?? nearestTime(times, here.scenarioTime)
  return { at: other.at || here.at, mas, scenarioTime, start: '', version: '' }
}
const textOf = ({ at, mas, scenarioTime }) => JSON.stringify([at, mas, scenarioTime])
export const isSameState = (a, b) => textOf(a) === textOf(b)

/**
 * @param here  one state: its selection, and the entries of its version
 * @param other the other state
 * @param group the selected group, or null
 */
export function readDifferences(base, here, other, group, page, signal) {
  const parameters = contextParameters(here.selection, here)
  parameters.set('with', `${contextParameters(other.selection, other)}`)
  if (group) for (const [name, value] of Object.entries({ graph: group.graph, kind: group.kind, name: group.name, offset: page * ROWS, limit: ROWS })) parameters.set(name, value)
  return read(`${base}/context/differences?${parameters}`, signal)
}
export const readEntries = (base, at, signal) => read(`${base}/models?${new URLSearchParams(versionParameters(at))}`, signal)

export const isGroup = (group, { graph, type, mode }) => group.graph === graph && group.name === type && group.kind === (mode || 'VALUE')

/** A sum has a meaning only for a power. A sum of voltages does not. */
export const hasSum = (group, unit) => group.sum !== undefined && ['W', 'var', 'VA'].includes(unit?.symbol)

const LONGEST = 30
/** The headers of the two columns. Long names would make the table too wide. */
export const headersOf = (other, here) => [other, here].some((name) => name.length > LONGEST) ? ['Other state', 'This state'] : [other, here]

const ORDER = ['NEW', 'DELETED', 'VALUE']
export const sortGroups = (groups) => groups.toSorted((a, b) => ORDER.indexOf(a.kind) - ORDER.indexOf(b.kind) || profileOf(a.graph).localeCompare(profileOf(b.graph)) || localName(a.name).localeCompare(localName(b.name)))

/** The data that only one state contains. The table does not show its objects. */
export function missingTexts(graphs, here, other) {
  const names = (state) => graphs.filter((item) => item.state === state).map(({ graph }) => profileOf(graph)).join(', ')
  return [[names('ADDED'), here], [names('MISSING'), other]].filter(([profiles]) => profiles).map(([profiles, text]) => `Only ${text} contains data of ${profiles}.`)
}

/**
 * Short names for the two states. They contain only what is different.
 * @param nameOf gives the name of a version
 */
export function namesOfStates(here, other, nameOf, authorityOf) {
  const parts = [
    ...here.at !== other.at ? [[here.at, other.at].map(nameOf)] : [],
    ...`${here.mas}` !== `${other.mas}` ? [[here.mas, other.mas].map((mas) => mas.map(authorityOf).join(', ') || 'all authorities')] : [],
    ...here.scenarioTime !== other.scenarioTime ? [[here.scenarioTime, other.scenarioTime].map((time) => showTime(time))] : [],
  ]
  return [0, 1].map((side) => parts.map((part) => part[side]).join(', '))
}

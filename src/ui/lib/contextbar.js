import { scenarioTimes, showAuthority, showTime, withTime } from './model.js'

// [impl->dsn~ui-context-bar~1]
/** What the bar offers for the context: the authorities and the scenario times of the grids. A selection that the data does not contain stays visible. */
export function choicesOf(entries, selection) {
  const grids = entries.filter((entry) => entry.kind === 'grid')
  return {
    authorities: [...new Set([...grids.map((entry) => entry.data.mas).filter(Boolean), ...selection.mas])].sort((a, b) => showAuthority(a).localeCompare(showAuthority(b), 'en')),
    times: [...new Set([...scenarioTimes(entries), selection.scenarioTime].filter(Boolean))].sort(),
  }
}

/** The selected authorities in a short text. */
export const authoritiesText = ({ mas }) => mas.length > 2 ? `${mas.length} selected` : mas.map(showAuthority).join(', ') || 'All'

/** The time that applies if the user selects none. */
export function automaticTime(entries, selection) {
  const own = entries.filter((entry) => !selection.mas.length || selection.mas.includes(entry.data.mas))
  return showTime(withTime({ ...selection, scenarioTime: '' }, entries).scenarioTime || scenarioTimes(own).at(-1))
}

/** The part of the selection that only the page "Context" can change, or an empty text. */
export const specialText = ({ start, version }) => [start && `newest ${start} and its inputs`, version && `exchanged version ${version}`].filter(Boolean).join(', ')

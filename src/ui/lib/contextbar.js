import { isSameDay, showAuthority, showClock, showTime } from './model.js'
import { authoritiesAt, nowOf, scenarioTimes } from './times.js'

// [impl->dsn~ui-context-bar~2]
/** What the bar offers for the authorities. A selection that the data does not contain stays visible. */
export const choicesOf = (entries, selection) => [...new Set([...entries.filter((entry) => entry.kind === 'grid').map((entry) => entry.data.mas).filter(Boolean), ...selection.mas])]
  .sort((a, b) => showAuthority(a).localeCompare(showAuthority(b), 'en'))

// [impl->dsn~ui-scenario-time~2]
/** The texts for the time of now and a time beside it. The clock alone is not clear if the time stands for a day, or if one time is on a different day. */
export function textsNearNow(times, isLong, now) {
  return times.map(isLong || times.some((time) => !isSameDay(time, now)) || new Set(times.map((time) => showClock(time))).size < times.length ? (time) => showTime(time) : (time) => showClock(time))
}
/** The scenario times of the selection: first the time of now, then all others from old to new. */
export function choicesOfTime(entries, selection, now) {
  const { time: present, isLong } = nowOf(entries, selection.mas, now) ?? {}
  const others = [...new Set([...scenarioTimes(entries), selection.scenarioTime])].filter((time) => time && time !== present).sort()
  return [...present ? [{ time: present, text: `Now (${textsNearNow([present], isLong, now)[0]})` }] : [], ...others.map((time) => ({ time, text: showTime(time) }))]
}

/** The scenario time of the selection with the same name as in the list. */
export const textOfTime = (entries, selection, now) => choicesOfTime(entries, selection, now).find(({ time }) => time === selection.scenarioTime)?.text ?? ''

// [impl->dsn~ui-absent-authorities~2]
/** The selected authorities in a short text. It tells how many of them have data at the selected time, if not all have. */
export function authoritiesText(selection, entries) {
  const { mas } = selection
  const text = mas.length > 2 ? `${mas.length} selected` : mas.map(showAuthority).join(', ') || 'All'
  const { all, absent } = authoritiesAt(entries, selection)
  const count = all.length - absent.length
  if (!absent.length) return text
  // Two long names would hide the number, because the bar shows only the start of a long text.
  return all.length === 1 ? `${text} (no data)` : `${mas.length ? `${mas.length} selected` : text} (${count} of ${all.length} ${count === 1 ? 'has' : 'have'} data at this time)`
}

/** The part of the selection that only the page "Context" can change, or an empty text. */
export const specialText = ({ start, version }) => [start && `newest ${start} and its inputs`, version && `exchanged version ${version}`].filter(Boolean).join(', ')

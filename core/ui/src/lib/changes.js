import { readable, valueName } from './names.js'

/** What a preview tells about single values. */

const keyOf = (part, object, property) => JSON.stringify([part.authority, part.profile, object, property])

/** All changed values, one line for each. */
export const changedValues = (preview) => (preview?.changes ?? []).flatMap(({ part, from, until, objects }) => objects.flatMap(({ object, kind, properties }) =>
  properties.map((change) => ({ part, from, until, object, kind, ...change, key: `${from} ${keyOf(part, object.id, change.property.id)}` }))))

/** The changed objects, and the old values of each changed property at one time. */
export function changesAt(preview, time) {
  const values = changedValues(preview).filter((value) => isAt(value, time))
  const old = new Map(values.map(({ part, object, property, before }) => [keyOf(part, object.id, property.id), before]))
  return { objects: new Set(values.map(({ object }) => object.id)), before: (part, object, property) => old.get(keyOf(part, object, property)) }
}

/** The time at which a person wants to see the change: its shortest period, because this is the most exact time. */
export const timeOf = (preview) => (preview?.changes ?? []).toSorted((a, b) => (new Date(a.until) - new Date(a.from)) - (new Date(b.until) - new Date(b.from)))[0]?.from

/** The number in "3 unsaved changes". A new or deleted part is one change. A conflict is also a change, which needs a decision. */
export const countOf = (preview) => (preview?.changes ?? []).reduce((sum, { objects, more }) => sum + (objects.reduce((all, { properties }) => all + Math.max(1, properties.length), 0) + more || 1), preview?.conflicts.length ?? 0)

/** The findings of all checks. Each one has its check. */
export const findingsOf = (preview) => (preview?.checks ?? []).flatMap(({ check, required, findings }) => findings.map((finding) => ({ ...finding, check, required })))

const isAt = ({ from, until }, time) => new Date(from) <= new Date(time) && new Date(time) < new Date(until)
/** The objects of the findings at this time */
export const marksAt = (preview, time) => findingsOf(preview).filter((finding) => isAt(finding, time)).flatMap((finding) => finding.objects.map(({ id }) => ({ object: id, finding })))

const shown = (values) => values.map((value) => valueName(value)).join(', ') || '–'
/** A proposal for the text of the change, so that the history is useful also without an own text. */
export function proposal(preview) {
  const values = changedValues(preview)
  if (values.length === 1) return `${values[0].object.name ?? readable(values[0].object.type)}: ${readable(values[0].property.name)} ${shown(values[0].before)} → ${shown(values[0].after)}`
  const names = [...new Set(values.map(({ object }) => object.name ?? readable(object.type)))]
  const parts = [...new Set((preview?.changes ?? []).filter(({ objects }) => !objects.length).map(({ part }) => part.profile))]
  const all = [...parts, ...names]
  return all.length > 4 ? `${all.slice(0, 3).join(', ')} + ${all.length - 3}` : all.join(', ')
}

import { localName, profileOf } from '@cimnemom/cim'
import { hasSum } from './differences.js'
import { showPeriod } from './model.js'
import { counted, namesOfProperties, readable } from './names.js'
import { dataText, partsOf, timesOf } from './places.js'
import { isNumeric, scaleOf, showNumber } from './units.js'

/** The table of the changes: rows, filter, sequence and totals. */

export const ROWS = 50
/** With more totals, the user selects the data first. */
export const MAX_TOTALS = 10
const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
export const STATES = [['changed', 'Changed'], ['new', 'New'], ['deleted', 'Deleted'], ['moved', 'Moved']]
const collator = new Intl.Collator('en', { numeric: true, sensitivity: 'base' })

export const nameOf = (object) => object.name || object.label || localName(object.iri)
/** SSH also contains objects that EQ creates. The object is then not new, but it has new values. */
export const stateText = ({ state, graph, home }) => state === 'moved' ? profileOf(home) === profileOf(graph) ? 'Moved object' : 'Moved values' : profileOf(home) === profileOf(graph) ? state === 'new' ? 'New object' : 'Deleted object' : `${state === 'new' ? 'New' : 'Deleted'} values`
/** All properties of an object, without its class */
export const valuesOf = (object) => object.properties.filter(({ property }) => property !== TYPE)
/** The page shows the class as an object. Its change is a row only if the object stays. */
export const isType = (property) => property === TYPE

// [impl->dsn~ui-move-changes~2]
const timeOf = (graph) => graph.split(':').slice(4).join(':')
const isEqual = (a, b) => a.length === b.length && a.every(({ value, type, datatype, 'xml:lang': language }) => b.some((other) => other.value === value && other.type === type && other.datatype === datatype && other['xml:lang'] === language))
/**
 * An object that one graph lost and a different graph of the same profile got becomes one entry with the state "moved". The member "from" is the old graph.
 * Its properties are only the ones with a different value.
 */
export function joinMoves(objects) {
  const lost = Map.groupBy(objects.filter(({ state }) => state === 'deleted'), ({ iri }) => iri)
  const gone = new Set()
  const moved = objects.map((object) => {
    if (object.state !== 'new') return object
    const same = (lost.get(object.iri) ?? []).filter((other) => !gone.has(other) && profileOf(other.graph) === profileOf(object.graph))
    // A boundary and a grid can have different times. Then the only graph is the correct one.
    const old = same.find((other) => timeOf(other.graph) === timeOf(object.graph)) ?? (same.length === 1 ? same[0] : null)
    if (!old) return object
    gone.add(old)
    const before = new Map(old.properties.map((item) => [item.property, item.before]))
    const after = new Map(object.properties.map((item) => [item.property, item.after]))
    const properties = [...new Set([...before.keys(), ...after.keys()])].map((property) => ({ property, before: before.get(property) ?? [], after: after.get(property) ?? [] })).filter((item) => !isEqual(item.before, item.after))
    return { ...object, state: 'moved', from: old.graph, properties }
  })
  return gone.size ? moved.filter((object) => !gone.has(object)) : objects
}

// [impl->dsn~ui-change-table~1]
/** What the user selected in the address of the page */
export const filterOf = ({ graph, type, property, state, search, sort, page }) => ({ graph, type, property, state, search, sort: sort.replace(/^-/, ''), isDown: sort.startsWith('-'), page: Number(page) || 0 })
export const isFiltered = (filter) => Boolean(filter.graph || filter.type || filter.property || filter.state || filter.search)

export function filterObjects(objects, { graph, type, property, state, search }) {
  const text = search.trim().toLowerCase()
  return objects.filter((object) => (!graph || object.graph === graph) && (!type || object.type === type) && (!state || object.state === state)
    && (!text || nameOf(object).toLowerCase().includes(text)) && (!property || object.properties.some((item) => item.property === property)))
}

/**
 * A row for each changed property, and one row for each new or deleted object.
 * If the user selects a property, new and deleted objects also show its value.
 */
export const rowsOf = (objects, property = '') => objects.flatMap((object) => object.state !== 'changed' && !property ? [{ key: object.key, object, property: '', before: [], after: [] }, ...object.state === 'moved' ? rowsOf([{ ...object, state: 'changed' }]).map((row) => ({ ...row, object })) : []]
  : object.properties.filter((item) => !property || item.property === property).map((item) => ({ ...item, key: `${object.key} ${item.property}`, object })))

const single = (values) => values.length === 1 && values[0].type === 'literal' && values[0].value.trim() ? Number(values[0].value) : NaN
/** The value after minus the value before, or null */
export function differenceOf({ before, after }) {
  const result = single(after) - single(before)
  return Number.isFinite(result) ? result : null
}

/**
 * The unit of each property, with the prefix for its values.
 * @param termOf gives the facts of the schema about a property
 */
export function measuresOf(objects, termOf) {
  const values = new Map()
  for (const { properties } of objects) for (const { property, before, after } of properties) {
    if (!values.has(property)) values.set(property, [])
    for (const value of before) values.get(property).push(value)
    for (const value of after) values.get(property).push(value)
  }
  return new Map([...values].map(([property, list]) => {
    const unit = termOf(property)?.unit ?? null
    // The function Math.max does not accept very many arguments.
    const largest = list.reduce((most, { value }) => Math.abs(Number(value)) > Math.abs(Number(most)) ? value : most, '0')
    return [property, { unit, scale: scaleOf([largest], unit), isNumber: list.length > 0 && list.every((value) => value.type === 'literal' && (isNumeric(value.datatype) || Boolean(unit)) && value.value.trim() !== '' && Number.isFinite(Number(value.value))) }]
  }))
}

/** The columns with values. If all rows have the same unit, the headers contain it. */
export function columnsOf(rows, measures) {
  const values = rows.filter((row) => row.property).map((row) => measures.get(row.property))
  const units = new Set(values.map(({ scale }) => scale.text))
  const isNumber = values.length > 0 && values.every((measure) => measure.isNumber)
  return { unit: units.size === 1 ? [...units][0] : '', hasUnits: units.size > 1, isNumber, hasDifference: rows.some((row) => row.property && measures.get(row.property).isNumber && differenceOf(row) !== null), canSort: isNumber && units.size === 1 }
}

export function sortRows(rows, { sort, isDown }, propertyName, canSort) {
  const numberOf = { before: (row) => single(row.before), after: (row) => single(row.after), difference: (row) => Math.abs(differenceOf(row) ?? NaN) }[canSort ? sort : '']
  const textOf = { type: (row) => row.object.type ? readable(row.object.type) : '', property: (row) => row.property ? propertyName(row.property) : '' }[sort] ?? ((row) => nameOf(row.object))
  const keyed = rows.map((row) => ({ row, key: (numberOf ?? textOf)(row), name: nameOf(row.object), data: row.object.graph, property: row.property ? propertyName(row.property) : '' }))
  const sign = isDown ? -1 : 1
  const compare = numberOf ? (a, b) => Number.isNaN(a) - Number.isNaN(b) || (Number.isNaN(a) ? 0 : sign * (a - b)) : (a, b) => sign * collator.compare(a, b)
  return keyed.sort((a, b) => compare(a.key, b.key) || collator.compare(a.name, b.name) || (a.data < b.data ? -1 : a.data > b.data ? 1 : 0) || collator.compare(a.property, b.property)).map(({ row }) => row)
}

/** The same form as in the summary of a commit */
export const countsOf = (objects) => [...objects.reduce((all, { graph, type, state }) => {
  const key = `${graph} ${type}`
  if (!all.has(key)) all.set(key, { graph, type, added: 0, changed: 0, deleted: 0, moved: 0 })
  all.get(key)[state === 'new' ? 'added' : state]++
  return all
}, new Map()).values()]

/** One line for each authority and profile: what changed, and for which times it applies. Moved objects have a line of their own for each old place. */
export const linesOf = (objects, places, mode) => [...Map.groupBy(objects, ({ from }) => from ? dataText(places.get(from)) : '')].sort(([a], [b]) => a < b ? -1 : 1)
  .flatMap(([from, list]) => partsOf(countsOf(list), (graph) => places.get(graph), mode).map((part) => from ? { ...part, text: `${part.text} from ${from}` } : part)).map(({ data, text, places: own }) => {
  const times = own.map(({ applies }) => applies).filter(Boolean)
  const start = times.map(({ from }) => from).filter(Boolean).sort()[0]
  const ends = times.map(({ until }) => until)
  const end = ends.includes(undefined) || ends.includes(null) ? undefined : ends.sort().at(-1)
  return { data, text, period: !times.length ? '' : own.length === 1 ? showPeriod(times[0]) : `at ${own.length} times ${showPeriod({ from: start, until: end })}` }
})

// [impl->dsn~ui-study-deletion~2]
/**
 * How many values and times the deleted objects concern, or an empty text. For one graph, the other lines are sufficient.
 * An object is deleted if the profile that creates it does not contain it now.
 */
export function deletedText(objects, places) {
  const isDeleted = ({ state }) => state === 'deleted'
  // An import can move an object to a different graph. The object then still exists.
  const present = new Set(objects.filter(({ state }) => state === 'new').map(({ iri }) => iri))
  const gone = new Set(objects.filter((object) => isDeleted(object) && !present.has(object.iri) && profileOf(object.home) === profileOf(object.graph)).map(({ iri }) => iri))
  const own = objects.filter((object) => isDeleted(object) && gone.has(object.iri))
  const graphs = [...new Set(own.map(({ graph }) => graph))]
  if (graphs.length < 2) return ''
  const always = graphs.filter((graph) => !timesOf([places.get(graph)]).length)
  const countIn = (list) => own.filter(({ graph }) => list.includes(graph)).reduce((sum, object) => sum + valuesOf(object).reduce((all, { before }) => all + before.length, 0), 0)
  const timed = graphs.filter((graph) => !always.includes(graph))
  const parts = [...timed.length ? [`${counted(countIn(timed), 'value')} at ${counted(timesOf(timed.map((graph) => places.get(graph))).length, 'time')}`] : [],
    ...always.length ? [`${counted(countIn(always), 'value')} for all times`] : []]
  return `${counted(gone.size, 'object is', 'objects are')} deleted, with ${parts.join(' and ')}.`
}

/** The total of each property with a useful sum, in one graph, and the largest change */
export function totalsOf(objects, measures) {
  const totals = new Map()
  for (const object of objects) for (const { property, before, after } of object.properties) {
    if (!hasSum({ sum: 0 }, measures.get(property)?.unit)) continue
    const [old, now] = [single(before), single(after)].map((value) => Number.isFinite(value) ? value : null)
    if (old === null && now === null) continue
    const key = `${object.graph} ${property}`
    if (!totals.has(key)) totals.set(key, { key, graph: object.graph, property, before: 0, after: 0, count: 0, largest: null })
    const total = totals.get(key)
    total.before += old ?? 0
    total.after += now ?? 0
    total.count++
    if (old !== null && now !== null && Math.abs(now - old) > Math.abs((total.largest?.after ?? 0) - (total.largest?.before ?? 0))) total.largest = { object, before: old, after: now }
  }
  return [...totals.values()].filter(({ count }) => count > 1)
}
/** For example "48.4 to 53.24 MW" */
export const spanText = ({ before, after }, { scale }) => `${showNumber(String(before), scale.shift)} to ${showNumber(String(after), scale.shift)}${scale.text ? ` ${scale.text}` : ''}`

/** The choices of the filter. A choice with only one entry is not useful. */
export function choicesOf(objects, places, mode) {
  const properties = [...new Set(objects.flatMap((object) => object.properties.map(({ property }) => property)))].filter((property) => !isType(property))
  const names = namesOfProperties(properties, mode)
  const types = [...new Set(objects.map(({ type }) => type).filter(Boolean))]
  const byText = (a, b) => collator.compare(a.text, b.text)
  const known = new Set(objects.map(({ state }) => state))
  return { names, types: types.map((value) => ({ value, text: mode === 'cim' ? localName(value) : readable(value) })).sort(byText), properties: properties.map((value) => ({ value, text: names.get(value) })).sort(byText),
    data: [...places.values()].filter((place) => place.kind).map((place) => ({ value: place.graph, text: `${dataText(place)}${place.applies ? `, ${showPeriod(place.applies)}` : ''}` })).sort(byText), states: STATES.filter(([state]) => known.has(state)).map(([value, text]) => ({ value, text })) }
}

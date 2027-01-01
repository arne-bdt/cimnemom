import { PREFIXES, localName, profileOf, withSubclasses } from '@cimnemom/cim'
import { query } from './api.js'
import { datatypeOf } from './edit.js'
import { choiceName, readable } from './names.js'
import { isNumeric } from './units.js'

/**
 * Properties that refer to a property of a schema, for example the target of a time series.
 * Marks in the RDFS file tell what they mean. Thus this file contains no name of a profile.
 */

const OWN = 'https://arne-bdt.github.io/cimnemom/vocabulary#'
const NO_MARKS = { links: new Map(), profiles: new Map(), kinds: new Map() }

// [impl->dsn~ui-property-input~1]
export const MARKS = `PREFIX own: <${OWN}>
SELECT ?item ?kind ?value WHERE {
  GRAPH ?graph { VALUES ?kind { own:isPropertyOf own:isProfileOf own:refersTo } ?item ?kind ?value }
  FILTER(STRSTARTS(STR(?graph), "cgmes:schema:"))
}`
/**
 * @returns { links, profiles, kinds }:
 *   links    from a property whose value is a property, to the link with the object that has this property
 *   profiles from a property whose value is the short name of a profile, to the property whose value this profile contains
 *   kinds    from a class to "numbers" or "booleans"
 */
export function readMarks(rows) {
  const of = (name) => new Map(rows.filter((row) => row.kind.value === OWN + name).map((row) => [row.item.value, row.value.value]))
  return { links: of('isPropertyOf'), profiles: of('isProfileOf'), kinds: of('refersTo') }
}
export const marksOf = (classes) => classes?.marks ?? NO_MARKS

/** Put the marks on the fields of a type. */
export function markFields(fields, classes, type, options = []) {
  const { links, profiles, kinds } = marksOf(classes)
  if (!links.size) return fields
  const accepts = [...kinds].find(([name]) => withSubclasses(classes, name).includes(type))?.[1] ?? ''
  const own = options.filter((item) => !accepts || item.kind === accepts)
  for (const properties of fields.values()) for (const [property, field] of properties) {
    if (links.has(property)) Object.assign(field, { kind: 'property', of: links.get(property), accepts, options: own })
    if (profiles.has(property)) field.profileFor = profiles.get(property)
  }
  return fields
}

const PROPERTIES = `${PREFIXES}
SELECT DISTINCT ?graph ?property ?domain ?datatype ?primitive ?isPrimitive WHERE {
  GRAPH ?graph {
    ?property cims:dataType ?datatype ; rdfs:domain ?domain .
    BIND(EXISTS { ?datatype cims:stereotype "Primitive" } AS ?isPrimitive)
    OPTIONAL { ?datatype ^rdfs:domain ?v . ?v cims:dataType ?primitive ; rdfs:label ?vl . FILTER(STR(?vl) = "value") }
  }
  FILTER(STRSTARTS(STR(?graph), "cgmes:schema:"))
}`
/**
 * The numbers and booleans that a user can enter: { property, domain, kind, profiles, short }.
 * A result is not an input, and data of an independent profile describes other data. The member "short" is the name if it occurs one time.
 */
export function readProperties(rows, classes) {
  const omitted = new Set((classes.schemas ?? []).filter((item) => item.isResult || item.isIndependent).map(({ name }) => name))
  const isUsed = new Map()
  const hasObjects = (domain) => isUsed.get(domain) ?? isUsed.set(domain, withSubclasses(classes, domain).some((type) => [...classes.get(type) ?? []].some(([profile, entry]) => entry.concrete && !omitted.has(profile)))).get(domain)
  const found = new Map()
  for (const row of rows) {
    const [profile, property, domain] = [profileOf(row.graph.value), row.property.value, row.domain.value]
    const datatype = datatypeOf(localName(row.isPrimitive?.value === 'true' ? row.datatype.value : row.primitive?.value ?? ''))
    const kind = datatype.endsWith('#boolean') ? 'booleans' : isNumeric(datatype) ? 'numbers' : ''
    if (!kind || omitted.has(profile) || !hasObjects(domain)) continue
    if (!found.has(property)) found.set(property, { property, domain, kind, profiles: [] })
    if (!found.get(property).profiles.includes(profile)) found.get(property).profiles.push(profile)
  }
  const names = Map.groupBy(found.keys(), localName)
  return [...found.values()].map((item) => ({ ...item, profiles: item.profiles.sort(), short: names.get(localName(item.property)).length === 1 ? localName(item.property) : item.property }))
    .sort((a, b) => localName(a.property).localeCompare(localName(b.property), 'en'))
}

const known = new WeakMap()
/** The properties of the schemas. Without a mark in a schema, no page needs them. */
export function loadProperties(base, version, classes) {
  if (!marksOf(classes).links.size) return Promise.resolve([])
  if (!known.has(classes)) known.set(classes, query(base, version, PROPERTIES).then((rows) => readProperties(rows, classes)).catch((error) => { known.delete(classes); throw error }))
  return known.get(classes)
}

/** The properties that an object of this type has */
export const optionsFor = (options, classes, type) => options.filter(({ domain }) => withSubclasses(classes, domain).includes(type))

/** For example "p (Energy consumer)" */
export const propertyName = (property, mode = 'readable') => mode === 'cim' || !localName(property).includes('.') ? localName(property) : `${readable(property)} (${readable(localName(property).replace(/\.[^.]*$/, ''))})`

// [impl->dsn~ui-property-input~1]
/** The text of a cell for a property. A name that the schemas contain two times is not sufficient. */
export const shortOf = (field, property) => field.options?.find((item) => item.property === property)?.short ?? property
/** The input from the text of a cell, or a text with the problem */
export function propertyIn(text, field) {
  const wanted = text.trim()
  if (!wanted || field.before.some(({ value }) => value === wanted)) return { input: wanted }
  const found = (field.options ?? []).filter(({ property }) => property === wanted || localName(property) === wanted)
  if (found.length === 1) return { input: found[0].property }
  return { problem: found.length ? `More than one property has the name "${wanted}". Enter its complete address.` : `The schemas contain no ${{ numbers: 'number', booleans: 'boolean' }[field.accepts] ?? 'property'} with the name "${wanted}".` }
}

// [impl->dsn~ui-names~2]
/**
 * The text after "of" in the name of an object without a name, for example "HÄLLAN_G1 (p, PLAN.1)".
 * @param links      the names of the objects to which it refers: { property, name }, in the sequence of the properties
 * @param properties the properties of a schema to which it refers: { property, value }
 */
export function targetText(links, properties, classes) {
  if (!properties.length) return links[0]?.name ?? ''
  const main = links.find(({ property }) => property === marksOf(classes).links.get(properties[0].property))
  const others = links.filter((item) => item !== main).map(({ name }) => name)
  const details = [...properties.map(({ value }) => choiceName(value)), ...others].join(', ')
  return main ? `${main.name} (${details})` : details
}

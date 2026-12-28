import { commonProperties, homes, inGraphs, iri, localName, profileOf, rank, withSubclasses } from '@cimnemom/cim'
import { regionPath } from '@cimnemom/hierarchy'
import { serviceOf } from './keys.js'
import { nameFrom, readable } from './names.js'
import { namesQuery, readObjects } from './objects.js'
import { propertyName, targetText } from './references.js'
import { TSM } from './seriesnames.js'
import { inBlocks } from './view.js'

/**
 * What the mapping of time series covers, its problems and its gaps.
 *
 * A "source" is { ask, classes, models, properties }: a function for queries of stored graphs, the classes of the schemas, the models of the context,
 * and the numbers and booleans that a user can enter. The stored graphs are necessary, because only they tell the authority of an object.
 */

export const ROWS = 50
/** The page reads at most this number of targets. The design contains the reason. */
export const MOST_TARGETS = 20000
/** Rounded shares can differ from 1 by this value. The rule set of the profile has the same limit. */
const TOLERANCE = 0.0005

const list = (iris) => iris.map(iri).join(' ')
const optional = (subject, property, variable) => `OPTIONAL { ${subject} ${iri(property)} ${variable} }`
const nameOf = (classes, subject, variable) => `OPTIONAL { VALUES ?np { ${list(commonProperties(classes, 'name'))} } ${subject} ?np ${variable} }`
const SIZE = 'ABS(<http://www.w3.org/2001/XMLSchema#double>(STR(?value)))'

/** The models that create objects of one of these classes */
const creatorsOf = (models, classes, types) => models.filter((item) => types.some((type) => rank(classes, type, item.graph) === 0))
export const mappingsOf = (models, classes) => creatorsOf(models, classes, [TSM.series])
const ofProfile = (models, profile) => models.filter((item) => profileOf(item.graph) === profile)
const names = (models) => [...new Set(models.map(({ data }) => data))]
/**
 * Two patterns in the data of the same authority, for example a value and the type of its object. The variable "graph" is the graph of the second one.
 * With all graphs in each part, a query for 20 grids needs some seconds, because it looks for each object in each grid.
 */
const inPairs = (first, second, [before, after], more = () => '') => first.flatMap((a) => second.filter((b) => b.mas === a.mas)
  .map((b) => `{ GRAPH ${iri(a.data)} { ${before} } GRAPH ${iri(b.data)} { ${after} } BIND(${iri(b.data)} AS ?graph) ${more(b.mas)} }`)).join(' UNION ')
/** The parts of a query, or null if no authority has the two types of data */
const select = (head, pattern, tail = '') => pattern && `${head} WHERE {\n  ${pattern}\n}${tail}`
const askIf = async (ask, sparql) => sparql ? ask(sparql) : []

export const providersQuery = (graphs, classes) => `SELECT ?graph ?provider ?name ?group WHERE {
  ${inGraphs(graphs, `?provider a ${iri(TSM.provider)} . ${nameOf(classes, '?provider', '?name')} ${optional('?provider', TSM.group, '?group')}`)}
}`
export const seriesQuery = (graphs, classes) => `SELECT ?graph ?series ?name ?provider WHERE {
  ${inGraphs(graphs, `?series a ${iri(TSM.series)} . ${nameOf(classes, '?series', '?name')} ${optional('?series', TSM.providerOf, '?provider')}`)}
}
LIMIT ${MOST_TARGETS + 1}`
/** These members of a target must have exactly one value. */
const NECESSARY = [['series', TSM.seriesOf, 'time series'], ['object', TSM.objectOf, 'object'], ['property', TSM.propertyOf, 'property'], ['profile', TSM.profileOf, 'profile']]
const OF_NUMBER = [['rule', TSM.rule, 'rule'], ['share', TSM.share, 'share'], ['unit', TSM.unit, 'unit'], ['factor', TSM.factor, 'factor']]
const OF_BOOLEAN = [['conversion', TSM.conversion, 'conversion']]
const MEMBERS = [...NECESSARY, ...OF_NUMBER, ...OF_BOOLEAN, ['parts', TSM.parts, 'number of parts']]
export const targetsQuery = (graphs) => `SELECT ?graph ?target ?type ${MEMBERS.map(([name]) => `?${name}`).join(' ')} WHERE {
  ${inGraphs(graphs, `VALUES ?type { ${list([TSM.numberTarget, TSM.booleanTarget])} } ?target a ?type . ${MEMBERS.map(([name, property]) => optional('?target', property, `?${name}`)).join(' ')}`)}
}
LIMIT ${MOST_TARGETS + 1}`

/** One entry for each object. A member with more than one value occurs in more than one row. */
function collect(rows, key, members) {
  const found = new Map()
  for (const row of rows) {
    if (!row[key]) continue
    const id = row[key].value
    if (!found.has(id)) found.set(id, { iri: id, data: row.graph.value, type: row.type?.value ?? '', ...Object.fromEntries(members.map((name) => [name, new Set()])) })
    for (const name of members) if (row[name]) found.get(id)[name].add(row[name].value)
  }
  return found
}
const one = (values) => values.size === 1 ? [...values][0] : ''

/** All parts of the mapping: { providers, series, targets, isComplete } */
export async function readMapping({ ask, classes, models }) {
  const graphs = names(mappingsOf(models, classes))
  const [providers, series, targets] = await Promise.all([providersQuery, seriesQuery, targetsQuery].map((sparql) => ask(sparql(graphs, classes))))
  return { providers: collect(providers, 'provider', ['name', 'group']), series: collect(series, 'series', ['name', 'provider']), targets: collect(targets, 'target', MEMBERS.map(([name]) => name)),
    isComplete: series.length <= MOST_TARGETS && targets.length <= MOST_TARGETS }
}

/** The objects of all targets, in the data of the authority of the mapping */
const ownersQuery = ({ classes, models }) => {
  const own = new Set(mappingsOf(models, classes))
  const results = new Set((classes.schemas ?? []).filter(({ isResult }) => isResult).map(({ name }) => name))
  return select('SELECT DISTINCT ?graph ?object ?type ?name', inPairs([...own], models.filter((item) => !own.has(item) && !results.has(profileOf(item.graph))),
    [`?target ${iri(TSM.objectOf)} ?object`, `?object a ?type . ${nameOf(classes, '?object', '?name')}`]))
}
/** The objects of the targets, and the stored graphs that contain an entry for them: { objects, entries } */
export async function readOwners({ ask, classes, models }, mapping) {
  const own = new Set(names(mappingsOf(models, classes)))
  const graphs = names(models).filter((name) => !own.has(name))
  const rows = (await askIf(ask, ownersQuery({ classes, models }))).filter((row) => row.object)
  const created = new Set(rows.filter((row) => rank(classes, row.type.value, row.graph.value) === 0).map((row) => row.object.value))
  // Usually, only objects of incorrect targets are in other data.
  const others = [...new Set([...mapping.targets.values()].flatMap(({ object }) => [...object]))].filter((object) => !created.has(object))
  if (others.length && graphs.length) rows.push(...(await inBlocks({ ask, classes, graphs }, others, namesQuery)))
  return { objects: readObjects(rows, classes), entries: new Set(rows.map((row) => `${row.graph.value} ${row.object.value}`)) }
}

const percent = (share) => `${Number((share * 100).toFixed(2))} %`
export const isWhole = (sum) => Math.abs(sum - 1) <= TOLERANCE
/** The key of one value in the data. The targets with the same key and the same group are the parts of one sum. */
const placeOf = (target) => JSON.stringify([target.object, target.property, target.profile])

// [impl->dsn~ui-series-problems~1]
/**
 * Examine the mapping. An error stops the values of a target, and a warning does not.
 * @returns { targets, problems, groups }
 *   targets  { iri, isNumber, object, property, profile, series, group, isValid }. An absent value is an empty text.
 *   problems { iri, label, text, group, isWarning }, with the errors first
 *   groups   the groups of all providers
 */
export function checkMapping({ providers, series, targets }, { objects, entries }, { models, classes, properties }) {
  const problems = []
  const authorities = new Map(models.map((item) => [item.data, item.mas]))
  const known = new Map(properties.map((item) => [item.property, item]))
  const broken = new Set()
  const groupOf = (id) => one(providers.get(one(series.get(id)?.provider ?? new Set()))?.group ?? new Set())
  const note = (item, label, group, message, isWarning = false) => problems.push({ iri: item.iri, label, group, text: message, isWarning })
  const report = (item, label, group, message) => { note(item, label, group, message); broken.add(item.iri) }
  const seriesName = (id) => one(series.get(id)?.name ?? new Set())

  const sameName = (items, keyOf) => [...Map.groupBy([...items.values()].filter(keyOf), keyOf).values()].filter((same) => same.length > 1).flat()
  for (const item of providers.values()) {
    if (item.name.size !== 1) report(item, one(item.name), one(item.group), 'A provider must have one name.')
    if (item.group.size !== 1) report(item, one(item.name), '', 'A provider must have one group.')
  }
  for (const item of sameName(providers, ({ data, name, group }) => one(name) && one(group) && JSON.stringify([data, one(name), one(group)]))) report(item, one(item.name), one(item.group), 'A different provider of this group has the same name.')
  for (const item of series.values()) {
    if (item.name.size !== 1) report(item, one(item.name), groupOf(item.iri), 'A time series must have one name.')
    if (!providers.has(one(item.provider))) report(item, one(item.name), '', 'A time series must have one provider.')
  }
  for (const item of sameName(series, ({ name, provider }) => one(name) && one(provider) && JSON.stringify([one(provider), one(name)]))) report(item, one(item.name), groupOf(item.iri), 'The provider has two objects for this time series.')

  const all = [...targets.values()].map((item) => {
    const values = Object.fromEntries(MEMBERS.map(([name]) => [name, one(item[name])]))
    const links = [[TSM.objectOf, objects.get(values.object)?.name], [TSM.seriesOf, seriesName(values.series)]].filter(([, name]) => name).map(([property, name]) => ({ property, name }))
    const label = targetText(links, values.property ? [{ property: TSM.propertyOf, value: values.property }] : [], classes)
    return { ...item, ...values, raw: item, isNumber: item.type === TSM.numberTarget, group: groupOf(values.series), label: label && nameFrom(item.type, label) }
  })
  const fail = (target, message) => report(target, target.label, target.group, message)
  for (const target of all) {
    for (const [name, , title] of [...NECESSARY, ...target.isNumber ? OF_NUMBER : OF_BOOLEAN]) if (target.raw[name].size !== 1) fail(target, `The target must have one ${title}.`)
    if (target.series && !series.has(target.series)) fail(target, 'The time series does not exist.')
    if (target.share && !(Number(target.share) > 0 && Number(target.share) <= 1)) fail(target, 'The share must be more than 0 and not more than 1.')
    if (target.factor && Number(target.factor) === 0) fail(target, 'The factor must not be 0.')
    if (target.object) checkObject(target, fail, { object: objects.get(target.object), entries, models, authorities })
    if (target.property) checkProperty(target, fail, { type: objects.get(target.object)?.type, item: known.get(target.property), classes })
  }

  for (const own of Map.groupBy(all.filter((item) => item.object && item.property && item.profile && item.group), (item) => JSON.stringify([placeOf(item), item.group])).values()) {
    for (const target of own.filter(({ isNumber }) => isNumber)) if (Number(target.parts || 1) !== own.length) fail(target, `The property has ${own.length} ${own.length === 1 ? 'target' : 'targets'}, but this target tells the number ${Number(target.parts || 1)}.`)
    if (own.length === 1) continue
    if (new Set(own.map(({ rule }) => rule)).size > 1) own.forEach((target) => fail(target, 'All targets of one property in the same group must have the same rule.'))
    for (const same of Map.groupBy(own, ({ series: id }) => id).values()) if (same.length > 1) same.forEach((target) => fail(target, 'A different target connects the same time series with the same property.'))
    for (const target of own.filter(({ isNumber }) => !isNumber)) fail(target, 'A property with true or false can have only one target in a group.')
  }

  // A series with an incorrect sum or with two units is one problem, and not one for each target.
  for (const [id, own] of Map.groupBy(all.filter((item) => item.isNumber && series.has(item.series)), (item) => item.series)) {
    if (new Set(own.map(({ unit }) => unit).filter(Boolean)).size > 1) {
      note({ iri: id }, seriesName(id), groupOf(id), 'The targets of this time series have different units. One of the factors is incorrect.')
      own.forEach((target) => broken.add(target.iri))
    }
    for (const [property, parts] of Map.groupBy(own.filter((item) => item.property), (item) => item.property)) {
      const sum = parts.reduce((total, { share }) => total + (Number(share) || 0), 0)
      if (isWhole(sum) || !sum) continue
      const isMore = sum > 1
      note({ iri: id }, seriesName(id), groupOf(id), `The sum of the shares for ${propertyName(property)} is ${percent(sum)}. ${isMore ? 'A part counts two times.' : 'A part is missing.'}`, !isMore)
      if (isMore) parts.forEach((target) => broken.add(target.iri))
    }
  }

  const isBroken = (target) => broken.has(target.iri) || broken.has(target.series) || broken.has(one(series.get(target.series)?.provider ?? new Set()))
  const compare = (a, b) => a.localeCompare(b, 'en', { numeric: true })
  return { problems: problems.sort((a, b) => a.isWarning - b.isWarning || compare(a.text, b.text) || compare(a.label, b.label)), groups: [...new Set([...providers.values()].flatMap(({ group }) => [...group]))].sort(compare),
    targets: all.map((target) => ({ iri: target.iri, isNumber: target.isNumber, object: target.object, property: target.property, profile: target.profile, series: target.series, group: target.group, isValid: !isBroken(target) })) }
}

/** The rule set of the profile cannot examine the authority and the entry, because it does not know which data contains a fact. */
function checkObject(target, fail, { object, entries, models, authorities }) {
  if (!object) return fail(target, 'The selected data does not contain the object.')
  const authority = authorities.get(target.data)
  if (authorities.get(object.graph) !== authority) return fail(target, 'The object is in the data of a different authority.')
  if (target.profile && !ofProfile(models, target.profile).some(({ data, mas }) => mas === authority && entries.has(`${data} ${object.iri}`))) fail(target, `The object has no entry in the data ${target.profile} of its authority at this time.`)
  return undefined
}
function checkProperty(target, fail, { type, item, classes }) {
  if (!item) return fail(target, `The schemas contain no value ${localName(target.property)} that a user can enter.`)
  if ((item.kind === 'numbers') !== target.isNumber) return fail(target, target.isNumber ? 'The property is not a number.' : 'The property is not a value with true or false.')
  if (type && !withSubclasses(classes, item.domain).includes(type)) return fail(target, `The type ${readable(type)} does not have the property ${propertyName(target.property)}.`)
  if (target.profile && !item.profiles.includes(target.profile)) fail(target, `The profile ${target.profile} does not contain the property.`)
  return undefined
}

/** How many objects of each type have a value for these properties, and the sum of the values */
export const countsQuery = ({ properties, types, values }) => select('SELECT ?graph ?type ?property (COUNT(DISTINCT ?object) AS ?count) (SUM(?size) AS ?sum)',
  inPairs(values, types, [`VALUES ?property { ${list(properties)} } ?object ?property ?value`, '?object a ?type'], () => `BIND(${SIZE} AS ?size)`), '\nGROUP BY ?graph ?type ?property')

export const keyOf = ({ type, property, profile }) => JSON.stringify([type, property, profile])

// [impl->dsn~ui-series-coverage~1]
/**
 * One row for each type and property of the group. A similar object has the same type as an object of a target, and a value for the same property.
 * @param counts { profile, rows } with the results of countsQuery
 * @param values the values of the connected objects, with the key "object property profile" as in placeOf
 * @param hasOthers also show the types without a target
 * @returns { type, property, profile, isNumber, total, connected, sum, rest }: "connected" is a map from each object with a series to its value, or to undefined.
 *   "rest" is the sum of the absolute values without a series.
 */
export function readCoverage(targets, { objects, counts, values, classes, properties, hasOthers }) {
  const known = new Map(properties.map((item) => [item.property, item]))
  const rows = new Map()
  const rowOf = (type, property, profile) => {
    const key = keyOf({ type, property, profile })
    if (!rows.has(key)) rows.set(key, { type, property, profile, isNumber: known.get(property)?.kind === 'numbers', total: 0, connected: new Map(), sum: 0 })
    return rows.get(key)
  }
  const used = new Set()
  for (const [place, own] of Map.groupBy(targets.filter((item) => item.object && item.property && item.profile), placeOf)) {
    const { object, property, profile } = own[0]
    const type = objects.get(object)?.type
    // A target with an error also shows which values the user wants to connect.
    if (!type || !withSubclasses(classes, known.get(property)?.domain ?? '').includes(type)) continue
    used.add(JSON.stringify([property, profile]))
    const row = rowOf(type, property, profile)
    if (own.every(({ isValid }) => isValid)) row.connected.set(object, values.get(place))
    // An entry without a value also gets one from the series.
    if (row.connected.has(object) && !values.has(place)) row.total++
  }
  const found = counts.flatMap(({ profile, rows: own }) => own.filter((row) => row.type).map((row) => ({ profile, graph: row.graph.value, type: row.type.value, property: row.property.value, count: Number(row.count.value), sum: Number(row.sum?.value ?? 0) })))
  for (const own of Map.groupBy(found, keyOf).values()) {
    const { type, property, profile } = own[0]
    if (!used.has(JSON.stringify([property, profile])) || !hasOthers && !rows.has(keyOf(own[0]))) continue
    const row = rowOf(type, property, profile)
    for (const { count, sum } of homes(classes, own)) { row.total += count; row.sum += sum }
  }
  return [...rows.values()].filter(({ total }) => total).map((row) => {
    const connected = [...row.connected.values()].reduce((sum, value) => sum + sizeOf(value), 0)
    return { ...row, rest: restOf(row.sum, connected, row.total - row.connected.size) }
  }).sort((a, b) => (b.connected.size > 0) - (a.connected.size > 0) || localName(a.type).localeCompare(localName(b.type), 'en') || localName(a.property).localeCompare(localName(b.property), 'en'))
}
const sizeOf = (value) => Math.abs(Number(value ?? 0)) || 0
/** The difference of two sums has rounding errors. */
const restOf = (sum, connected, count) => count > 0 ? Math.max(0, Number((sum - connected).toPrecision(12))) : 0

/** The values of the objects of all targets: a map from placeOf to the text of the value */
async function readValues({ ask, classes, models }, targets) {
  const profiles = [...new Set(targets.map(({ profile }) => profile))].filter(Boolean)
  const rows = await Promise.all(profiles.map((profile) => askIf(ask, select('SELECT DISTINCT ?object ?property ?value', inPairs(mappingsOf(models, classes), ofProfile(models, profile),
    [`?target ${iri(TSM.objectOf)} ?object ; ${iri(TSM.propertyOf)} ?property`, '?object ?property ?value'])))))
  return new Map(rows.flatMap((own, i) => own.filter((row) => row.object).map((row) => [placeOf({ object: row.object.value, property: row.property.value, profile: profiles[i] }), row.value.value])))
}

/** The rows for one group, as in readCoverage */
export async function readRows(source, { objects, targets }, group, hasOthers) {
  const { ask, classes, models, properties } = source
  const own = targets.filter((item) => item.group === group)
  const domains = new Map(properties.map((item) => [item.property, item.domain]))
  const byProfile = Map.groupBy(own.filter(({ property, profile }) => profile && domains.has(property)), ({ profile }) => profile)
  const [values, ...counts] = await Promise.all([readValues(source, own), ...[...byProfile].map(async ([profile, some]) => {
    const wanted = [...new Set(some.map(({ property }) => property))]
    return { profile, rows: await askIf(ask, countsQuery({ properties: wanted, values: ofProfile(models, profile), types: creatorsOf(models, classes, wanted.flatMap((property) => withSubclasses(classes, domains.get(property)))) })) }
  })])
  return readCoverage(own, { objects, counts, values, classes, properties, hasOthers })
}

/** The property that tells if an object is in service, and the models that contain it */
function serviceIn({ models, properties }) {
  const service = serviceOf(properties)
  return { property: service?.property, models: service ? models.filter((item) => service.profiles.includes(profileOf(item.graph))) : [] }
}
/** The objects of a row that have a value. The member "region" is an address, or "none". */
function patternOf(source, { type, property, profile }, { isInService, region = '', hasRegion }) {
  const { classes, models } = source
  const [path, service] = [regionPath(classes), serviceIn(source)]
  const inRegion = !path || !hasRegion && !region ? '' : region && region !== 'none' ? `?object ${path} ${iri(region)} .` : `OPTIONAL { ?object ${path} ?region }`
  const inService = (mas) => { const own = service.models.filter((item) => item.mas === mas); return isInService && own.length ? `${own.map(({ data }) => `OPTIONAL { GRAPH ${iri(data)} { ?object ${iri(service.property)} ?on } }`).join(' ')} FILTER(!BOUND(?on) || STR(?on) != "false")` : '' }
  return inPairs(ofProfile(models, profile), creatorsOf(models, classes, [type]), [`?object ${iri(property)} ?value`, `?object a ${iri(type)} . ${inRegion} ${nameOf(classes, '?object', '?name')}`],
    (mas) => `BIND(${SIZE} AS ?size) ${inService(mas)} ${region === 'none' ? 'FILTER(!BOUND(?region))' : ''}`)
}
export const regionsQuery = (source, row, filter) => select('SELECT ?region (COUNT(DISTINCT ?object) AS ?count) (SUM(?size) AS ?sum)', patternOf(source, row, { ...filter, region: '', hasRegion: true }), '\nGROUP BY ?region')
/** The largest values first. The query cannot leave the connected objects out, thus the limit is larger by their number. */
export const gapsQuery = (source, row, filter, limit) => select('SELECT DISTINCT ?graph ?object ?name ?value ?size', patternOf(source, row, filter), `\nORDER BY ${row.isNumber ? 'DESC(?size) ' : ''}LCASE(STR(?name)) ?object\nLIMIT ${limit}`)

/** The region of each object, and if it is out of service: a map from the object to { region, isOut } */
function readPlace(rows) {
  const places = new Map()
  for (const found of rows.filter((row) => row.object)) {
    const place = places.get(found.object.value) ?? { region: '', isOut: null }
    places.set(found.object.value, { region: found.region?.value ?? place.region, isOut: found.on ? found.on.value === 'false' : place.isOut })
  }
  return places
}
const NOWHERE = { region: '', isOut: null }
/** The places of all objects that a target connects with the property of a row */
function connectedQuery(source, { type, property }) {
  const { classes, models } = source
  const [path, service, own] = [regionPath(classes), serviceIn(source), mappingsOf(models, classes)]
  const target = `?target ${iri(TSM.objectOf)} ?object ; ${iri(TSM.propertyOf)} ${iri(property)}`
  return select('SELECT DISTINCT ?object ?region ?on', [...path ? [inPairs(own, creatorsOf(models, classes, [type]), [target, `?object ${path} ?region`])] : [],
    inPairs(own, service.models, [target, `?object ${iri(service.property ?? '')} ?on`])].filter(Boolean).join(' UNION '))
}
/** The places of the objects on one page */
function placesQuery(source, { type }, iris) {
  const { classes, models } = source
  const [path, service] = [regionPath(classes), serviceIn(source)]
  const parts = [...path ? [inGraphs(names(creatorsOf(models, classes, [type])), `?object ${path} ?region`)] : [], ...service.models.length ? [inGraphs(names(service.models), `?object ${iri(service.property)} ?on`)] : []]
  return parts.length && iris.length ? `SELECT ?object ?region ?on WHERE { VALUES ?object { ${list(iris)} }\n  ${parts.join(' UNION ')}\n}` : ''
}

// [impl->dsn~ui-series-gaps~1]
/**
 * The objects of one row that have no series.
 * @param row    a row of readCoverage
 * @param filter { isInService, region, page }
 * @returns { regions, count, objects }
 *   regions { region, total, connected, rest }, with the largest rest first. An empty region means that the data does not tell it.
 *   objects { iri, name, type, graph, value, region, isOut } of one page. The member "isOut" is null if the data does not tell it.
 */
export async function readGaps(source, row, { isInService = false, region = '', page = 0 }) {
  const { ask } = source
  const [counts, found, places] = await Promise.all([askIf(ask, regionsQuery(source, row, { isInService })), askIf(ask, gapsQuery(source, row, { isInService, region }, (page + 1) * ROWS + row.connected.size)),
    row.connected.size ? askIf(ask, connectedQuery(source, row)).then(readPlace) : new Map()])
  const regions = new Map(counts.filter((item) => Number(item.count?.value)).map((item) => [item.region?.value ?? '', { region: item.region?.value ?? '', total: Number(item.count.value), sum: Number(item.sum?.value ?? 0), connected: 0, own: 0 }]))
  for (const [object, value] of row.connected) {
    const place = places.get(object) ?? NOWHERE
    const entry = regions.get(place.region)
    if (value === undefined || !entry || isInService && place.isOut) continue
    entry.connected++
    entry.own += sizeOf(value)
  }
  const all = [...regions.values()].map(({ sum, own, ...entry }) => ({ ...entry, rest: row.isNumber ? restOf(sum, own, entry.total - entry.connected) : 0 }))
    .sort((a, b) => b.rest - a.rest || (b.total - b.connected) - (a.total - a.connected))
  const shown = [...new Map(found.filter((item) => item.object && !row.connected.has(item.object.value)).map((item) => [item.object.value, item])).values()].slice(page * ROWS, (page + 1) * ROWS)
  const more = readPlace(await askIf(ask, placesQuery(source, row, shown.map((item) => item.object.value))))
  return { regions: all, count: all.filter((entry) => !region || (entry.region || 'none') === region).reduce((sum, entry) => sum + entry.total - entry.connected, 0),
    objects: shown.map((item) => ({ iri: item.object.value, name: item.name?.value ?? '', type: row.type, graph: item.graph.value, value: item.value.value, ...NOWHERE, ...more.get(item.object.value) })) }
}

// [impl->dsn~ui-series-connect~1]
/** The form of a new target that already has its object and its property. The graph is the mapping of the authority of the object, also if it does not exist yet. */
export function connectTo(object, { property, profile, isNumber }, models) {
  const authority = models.find(({ data }) => data === object.graph)?.mas
  return { type: isNumber ? TSM.numberTarget : TSM.booleanTarget, with: [TSM.objectOf, object.iri, TSM.propertyOf, property, TSM.profileOf, profile].join(' '),
    graph: models.find((item) => item.isMapping && item.mas === authority)?.data ?? '' }
}
/** The places for a mapping, with the places that do not exist yet. */
export const withMappings = (models, classes) => { const own = new Set(mappingsOf(models, classes)); return models.map((item) => ({ ...item, isMapping: own.has(item) })) }

// [impl->dsn~ui-series-object~1]
/** The targets of one object, in the graphs of a context. */
export const seriesOfObjectQuery = (object, graphs, classes) => `SELECT ?target ?type ?series ?name ?group ?property ?profile ?share WHERE {
  ${inGraphs(graphs, `?target ${iri(TSM.objectOf)} ${iri(object)} ; a ?type . ${optional('?target', TSM.propertyOf, '?property')} ${optional('?target', TSM.profileOf, '?profile')} ${optional('?target', TSM.share, '?share')}
    OPTIONAL { ?target ${iri(TSM.seriesOf)} ?series . ${nameOf(classes, '?series', '?name')} OPTIONAL { ?series ${iri(TSM.providerOf)}/${iri(TSM.group)} ?group } }`)}
}`
export const sharesQuery = (series, graphs) => `SELECT ?series ?property (SUM(?share) AS ?sum) WHERE {
  VALUES ?series { ${list(series)} }
  ${inGraphs(graphs, `?target ${iri(TSM.seriesOf)} ?series ; ${iri(TSM.propertyOf)} ?property ; ${iri(TSM.share)} ?share`)}
}
GROUP BY ?series ?property`
/**
 * The series that supply values for an object. Without the profile in the schemas, there is no query.
 * @returns { target, series, name, group, property, profile, share, sum }: the shares are numbers in percent, or null for true and false
 */
export async function readSeriesOf({ ask, classes, graphs }, object) {
  const own = graphs.filter((graph) => rank(classes, TSM.series, graph) === 0)
  if (!own.length) return []
  const rows = (await ask(seriesOfObjectQuery(object, own, classes))).filter((row) => row.target)
  const series = [...new Set(rows.filter((row) => row.series).map((row) => row.series.value))]
  const sums = new Map((series.length ? await ask(sharesQuery(series, own)) : []).filter((row) => row.series).map((row) => [`${row.series.value} ${row.property.value}`, Number(row.sum.value)]))
  const inPercent = (share) => share === undefined ? null : Number((share * 100).toFixed(2))
  const value = (row, name) => row[name]?.value ?? ''
  return rows.map((row) => ({ target: value(row, 'target'), series: value(row, 'series'), name: value(row, 'name'), group: value(row, 'group'), property: value(row, 'property'), profile: value(row, 'profile'),
    share: inPercent(row.share && Number(row.share.value)), sum: inPercent(sums.get(`${value(row, 'series')} ${value(row, 'property')}`)) }))
    .sort((a, b) => localName(a.property).localeCompare(localName(b.property), 'en') || a.group.localeCompare(b.group, 'en') || a.name.localeCompare(b.name, 'en', { numeric: true }))
}

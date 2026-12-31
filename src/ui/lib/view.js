import { available, explain, foundQuery, knownQuery, profileOf, rank, readFound, readKnown, sourcesOf } from '@cimnemom/cim'
import { query, queryTable, read } from './api.js'
import * as model from './model.js'
import { nameFrom } from './names.js'
import { dataText, placeOf } from './places.js'
import { brokenLinksQuery } from './changes.js'
import { namedQuery, namesQuery, readObjects, readTargets, targetsQuery } from './objects.js'
import { inParallel } from './tasks.js'

/** What the pages about objects need for their queries: the context, its graphs and the classes of the schemas. */
export async function openContext(data, selection, signal) {
  const parameters = model.contextParameters(model.withTime(selection, data.entries))
  const [report, classes] = await Promise.all([read(`${data.base}/context?${parameters}`, signal), data.schema()])
  const graphs = [...new Set(report.models.map((item) => item.graph))]
  /** In the view of the files, each model has a graph of its own. */
  const files = new URLSearchParams([...parameters, ['view', 'files']])
  return { report, classes, graphs, ask: (sparql) => query(data.base, parameters, sparql, signal), askFiles: (sparql) => query(data.base, files, sparql, signal),
    table: (sparql) => queryTable(data.base, parameters, sparql, signal), tableOfFiles: (sparql) => queryTable(data.base, files, sparql, signal) }
}
/** The name of a model in the view of the files. */
export const fileOf = ({ data }) => data.replace(/^cgmes:(boundary|common):/, 'cgmes:$1-file:').replace(/^cgmes:model:/, 'cgmes:file:')
// [impl->dsn~ui-results~4]
/** The models of the context with the results of a power flow, the newest one first. The identifier of a commit starts with its time. */
export function resultModels({ report, classes, graphs }) {
  const sources = new Set(['SvPowerFlow', 'SvVoltage'].flatMap((name) => sourcesOf(classes, graphs, name).flatMap((source) => source.graphs)))
  const compare = (a, b) => a < b ? 1 : a > b ? -1 : 0
  return report.models.filter((item) => sources.has(item.graph)).sort((a, b) => compare(a.revision, b.revision) || compare(b.data, a.data))
}

const profileNames = new WeakMap()
// [impl->dsn~ui-object~2]
/** The titles of the profiles from the schemas of a version, for example "Core Equipment" for EQ. Without them, the page is still complete. */
export function readProfileNames(data, selection) {
  if (!profileNames.has(data)) profileNames.set(data, read(`${data.base}/schemas?${new URLSearchParams(model.versionParameters(selection.at))}`)
    .then((list) => new Map(list.filter(({ title }) => title).map(({ name, title }) => [name, title.replace(/ (Vocabulary|Profile)$/i, '')])), () => new Map()))
  return profileNames.get(data)
}

const BLOCK = 200
/** Small queries, thus one address or one time limit is not a problem. */
export async function inBlocks(context, iris, sparql) {
  const blocks = []
  for (let start = 0; start < iris.length; start += BLOCK) blocks.push(iris.slice(start, start + BLOCK))
  const answers = await inParallel(blocks.map((block) => () => context.ask(sparql(block, context.graphs, context.classes))), () => {}, 6)
  const failed = answers.find(({ error }) => error)
  if (failed) throw failed.error
  return answers.flatMap(({ value }) => value)
}
// [impl->dsn~ui-names~2]
/** The names of many objects. An object without a name gets a label from the object to which it refers. */
export async function readNames(context, iris) {
  const found = readObjects(await inBlocks(context, iris, namesQuery), context.classes)
  const nameless = [...found.values()].filter((object) => !object.name)
  // A drawing or a report can contain thousands of them, and there the labels are not visible.
  if (nameless.length && nameless.length <= 2 * BLOCK) {
    const targets = readTargets(await inBlocks(context, nameless.map((object) => object.iri), targetsQuery), context.classes)
    for (const object of nameless) if (targets.has(object.iri)) found.set(object.iri, { ...object, label: nameFrom(object.type, targets.get(object.iri)) })
  }
  return found
}

// [impl->dsn~ui-csv~6]
/** All objects that have one of these names: a map from the name to a list of objects. */
export async function readNamed(context, names) {
  const objects = readObjects(await inBlocks(context, names, namedQuery), context.classes)
  return Map.groupBy(objects.values(), ({ name }) => name)
}

export const NO_GAPS = { links: [], rests: [] }
/**
 * The links that refer to nothing after some changes, and the deleted objects that a different profile still describes.
 * An object exists only if a profile creates it. For example, SSH only adds values to the loads of EQ.
 * @param targets the objects that possibly do not exist after the changes
 * @param changes the changes that the context does not contain. For changes that it contains, the list is empty.
 * @returns { links, rests }
 */
export async function readBrokenLinks(context, targets, changes = []) {
  const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
  const types = changes.filter((change) => change.property === TYPE)
  // An object can stay in one profile and disappear from a different one. The context has the short names of the graphs.
  const placeOf = (graph, iri) => `${graph.split(':').slice(0, 3).join(':')} ${iri}`
  const deleted = new Set(types.filter((change) => !change.isAdded).map((change) => placeOf(change.graph, change.subject)))
  const rows = await inBlocks(context, targets, namesQuery)
  const places = [...types.filter((change) => change.isAdded).map(({ subject, value, graph }) => ({ iri: subject, type: value.value, graph })),
    ...rows.filter((row) => !deleted.has(placeOf(row.graph.value, row.object.value))).map((row) => ({ iri: row.object.value, type: row.type.value, graph: row.graph.value }))]
  const present = new Set(places.filter(({ type, graph }) => rank(context.classes, type, graph) < 2).map(({ iri }) => iri))
  const absent = targets.filter((iri) => !present.has(iri))
  if (!absent.length || !context.graphs.length) return NO_GAPS
  const known = readObjects(rows, context.classes)
  const rests = absent.map((iri) => ({ object: known.get(iri) ?? { iri, name: '' }, profiles: [...new Set(places.filter((place) => place.iri === iri).map(({ graph }) => profileOf(graph)))].sort() })).filter(({ profiles }) => profiles.length)
  const found = await context.ask(brokenLinksQuery(absent, context.graphs))
  const gone = new Set(changes.filter((change) => !change.isAdded).map((change) => `${change.subject} ${change.property} ${change.value.value}`))
  const stay = found.map((row) => ({ subject: row.s.value, property: row.property.value, target: row.target.value })).filter((link) => !gone.has(`${link.subject} ${link.property} ${link.target}`))
  const missing = new Set(absent)
  const next = changes.filter((change) => change.isAdded && change.value.type === 'uri' && missing.has(change.value.value)).map((change) => ({ subject: change.subject, property: change.property, target: change.value.value }))
  const links = [...new Map([...stay, ...next].map((link) => [JSON.stringify(link), link])).values()]
  const names = await readNames(context, [...new Set(links.map(({ subject }) => subject))])
  return { links: links.map(({ subject, property, target }) => ({ object: names.get(subject) ?? { iri: subject, name: '' }, property, target })), rests }
}

const schemas = new WeakMap()
/**
 * Which functions of the packages can operate with this context?
 * @param contracts for example { map: contract }. The result has the same keys.
 */
export async function readAvailable({ classes, graphs, ask }, contracts) {
  const all = Object.values(contracts)
  const names = all.map((contract) => contract.package).join()
  // The schemas do not change while a page is open. A change of the schemas makes new classes.
  if (!schemas.has(classes)) schemas.set(classes, new Map())
  const known = schemas.get(classes)
  if (!known.has(names)) known.set(names, classes.size ? readKnown(await ask(knownQuery(classes, all))) : new Map())
  const found = classes.size && graphs.length ? readFound(await ask(foundQuery(classes, graphs, all))) : new Set()
  return Object.fromEntries(Object.entries(contracts).map(([key, contract]) => [key, available(contract, known.get(names), found)]))
}
// [impl->dsn~ui-context~4]
/** Name the newer data that the context does not contain, because other data refers to an older version. The text is empty if there is none. */
export const newerOf = (report) => {
  const names = [...new Set(report.leftOut.filter(({ newer }) => newer).map(({ profile, mas }) => `${profile} of ${model.showAuthority(mas)}`))]
  return names.length ? `There is newer data, but other data refers to the older data: ${names.join(', ')}.` : ''
}
const MOST_OBJECTS = 10
/** The objects of a boundary or of common data that the context does not contain, one entry for each data that uses them. */
export function lostObjects(report, entries) {
  return [...Map.groupBy(report.missingObjects ?? [], ({ neededBy }) => neededBy)].map(([neededBy, items]) => {
    const objects = [...new Set(items.map(({ object }) => object))]
    return { data: dataText(placeOf(neededBy, entries)), model: items[0].model, named: [...new Set(items.map(({ named }) => named))], objects: objects.slice(0, MOST_OBJECTS), more: Math.max(0, objects.length - MOST_OBJECTS) }
  })
}
/** A header can name a different version of a boundary or of common data. This is no error. */
export function notesOf(report, entries) {
  const nameOf = (graph) => { const place = placeOf(graph, entries); return `${dataText(place)}${place.time ? ` from ${model.showTime(place.time)}` : ''}` }
  return (report.notes ?? []).map(({ neededBy, named, used }) => {
    const names = used.map(nameOf)
    const isSame = used.length === 1 && used[0] === named
    return { data: nameOf(neededBy), named: named.startsWith('cgmes:') ? nameOf(named) : `the unknown model ${named}`,
      text: isSame ? 'with an earlier content. The context contains the newest content.' : names.length ? `The context contains ${names.join(', ')}.` : 'You cannot read the version in the context.' }
  })
}
/** Why a function is not available. If the service left out data of the necessary profile, its reason is a part of the text. */
export const reasonOf = (item, report) => [explain(item), ...report.leftOut.filter(({ data }) => item.gaps.some(({ type, profiles }) => type === 'data' && profiles.includes(data.split(':')[2]))).slice(0, 1).map(({ reason }) => reason)].join(' ')

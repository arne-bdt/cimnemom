import { inGraphs, iri, profileOf, rank } from '@cimnemom/cim'
import { mayChangeProfile, whoChangesProfile } from './access.js'
import { query, read } from './api.js'
import { changesOf, merge, sendChanges } from './changes.js'
import { counted } from './names.js'
import { dataText, placeOf, timesOf } from './places.js'
import { showTime } from './model.js'
import { inParallel } from './tasks.js'

/** The deletion of objects in a study. It includes the values at all other times. */

const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
/** The largest numbers of objects and of graphs in one query */
const OBJECTS = 1000
const GRAPHS = 100
export const NO_OTHERS = { isStudy: false, graphs: [], values: 0, times: 0, profiles: [], data: [], hasResults: false, locked: [] }

/** Only a study has values for each time that belong to one state of the grid. The service calls such a dataset a scenario. */
const isStudy = (session) => session?.content === 'SCENARIO'

// [impl->dsn~ui-study-deletion~2]
/**
 * The names of the results in the context of a study. A deletion does not change them. With a change, they would get links to the newest inputs,
 * and the service would show them as current. Without a change, it shows them as out of date.
 */
export const keptResults = (session, models) => new Set(isStudy(session) ? models.filter(({ result }) => result).map(({ data }) => data) : [])
/** The context for the examination of a deletion. Its results are out of date after the deletion, thus their links are not important. */
export const withoutResults = (context, kept) => kept.size ? { ...context, graphs: [...new Set(context.report.models.filter(({ data }) => !kept.has(data)).map(({ graph }) => graph))] } : context

// [impl->dsn~ui-study-deletion~2]
/**
 * The working data of a study that the selected context does not contain.
 * If the user selected some authorities, only their data is in the list. This is the same limit as for the context.
 *
 * @param models the data of the context
 * @returns { inputs, results } A calculation makes the results again. Without a change, the service knows that they are out of date.
 */
export function otherData(entries, models, authorities) {
  const used = new Set(models.map(({ data }) => data))
  const owners = new Set([...authorities, ...models.map(({ mas }) => mas)])
  const others = entries.filter(({ data }) => !used.has(data.data) && (!authorities.length || owners.has(data.mas)))
  return { inputs: others.filter(({ result }) => !result), results: others.filter(({ result }) => result) }
}

const blocksOf = (list, size) => Array.from({ length: Math.ceil(list.length / size) }, (_, i) => list.slice(i * size, (i + 1) * size))
const readModels = (base, commit, signal) => read(`${base}/models?${new URLSearchParams({ commit })}`, signal)
/** The class of an object is a statement, but not a value that the user knows. */
export const countsQuery = (objects, graphs) => `SELECT ?graph (COUNT(DISTINCT ?object) AS ?objects) (SUM(IF(?property = ${iri(TYPE)}, 0, 1)) AS ?values) WHERE {
  VALUES ?object { ${objects.map(iri).join(' ')} }
  ${inGraphs(graphs, '?object ?property ?value')}
}
GROUP BY ?graph`

/** The numbers of the objects and of their values in each graph that contains one of them: a map from the graph to { objects, values } */
async function countIn(base, commit, objects, graphs, signal) {
  const tasks = blocksOf(graphs, GRAPHS).flatMap((some) => blocksOf(objects, OBJECTS)
    .map((block) => () => query(base, new URLSearchParams({ commit }), countsQuery(block, some), signal)))
  const answers = await inParallel(tasks)
  const failed = answers.find(({ error }) => error)
  if (failed) throw failed.error
  const found = new Map()
  // Without a result, the store possibly returns one empty row.
  for (const row of answers.flatMap(({ value }) => value).filter(({ graph }) => graph)) {
    const { objects: known, values } = found.get(row.graph.value) ?? { objects: 0, values: 0 }
    found.set(row.graph.value, { objects: known + Number(row.objects.value), values: values + Number(row.values.value) })
  }
  return found
}

/**
 * What the study contains about some objects outside of the context.
 *
 * @param data    the data of the page: base, entries, commit, session
 * @param report  the report of the context. The numbers belong to its commit.
 * @param objects the objects that the user wants to delete
 * @returns { isStudy, graphs, values, times, profiles, hasResults, locked }. The profiles in "locked" are internal, and the user cannot change them.
 */
export async function readOthers({ base, entries, commit, session }, report, authorities, objects, signal) {
  if (!isStudy(session) || !objects.length) return NO_OTHERS
  // A different window can add data after the page read the list.
  const all = commit === report.commit ? entries : await readModels(base, report.commit, signal)
  const { inputs, results } = otherData(all, report.models, authorities)
  const counts = await countIn(base, report.commit, objects, inputs.map(({ data }) => data.data), signal)
  const found = describe(counts, all, report.models.map(({ data }) => data))
  return { isStudy: true, ...found, hasResults: results.length > 0 || keptResults(session, report.models).size > 0, locked: found.profiles.filter((profile) => !mayChangeProfile(profile)) }
}

/**
 * What a user must know about the values in some graphs.
 * @param context more graphs that the user sees. If the data belongs to more than one authority, the texts name the authority.
 */
function describe(counts, entries, context) {
  const graphs = [...counts.keys()].sort()
  const places = graphs.map((graph) => placeOf(graph, entries))
  const hasOwners = new Set([...places, ...context.map((graph) => placeOf(graph, entries)).filter(({ kind }) => kind === 'grid')].map(({ kind, authority }) => `${kind} ${authority}`)).size > 1
  return { graphs, values: [...counts.values()].reduce((sum, { values }) => sum + values, 0), times: timesOf(places).length,
    profiles: [...new Set(graphs.map(profileOf))].sort(), data: [...new Set(places.map((place) => hasOwners ? dataText(place) : place.profile))].sort() }
}

/**
 * The part of the update that deletes the objects in these graphs. A rule is shorter than all statements: a week has 168 graphs for each profile.
 * The request also contains the commit that the user saw. Thus the rule deletes exactly the values of the preview.
 */
export const deletionRule = (objects, graphs) => !graphs.length || !objects.length ? '' : `DELETE { GRAPH ?graph { ?object ?property ?value } } WHERE {
  VALUES ?object { ${objects.map(iri).join(' ')} }
  ${inGraphs(graphs, '?object ?property ?value')}
}`

/** For example "167 other times". Data without a time of its own is also possible, for example an older EQ for all times. */
const whereText = ({ times, graphs }) => times ? counted(times, 'other time') : counted(graphs.length, 'other model')
const valuesText = (others) => `${counted(others.values, 'value')} of ${others.data.join(', ')} at ${whereText(others)}`
/** The end of the message of the commit. If there are too many changes for a table, the user still sees these numbers there. */
export const messageEnd = (others) => others.graphs.length ? `, with ${valuesText(others)}` : ''
/** The sentence before the deletion. In a dataset that is not a study, it is empty. */
export function othersText(others, count = 1) {
  if (!others.isStudy) return ''
  const results = others.hasResults ? ' The results of calculations stay at all times. If they used these values, they are then out of date.' : ''
  if (!others.graphs.length) return `The study has no more values of ${count === 1 ? 'this object' : 'these objects'} at other times.${results}`
  return `It also deletes ${valuesText(others)} of the study.${results}`
}
export const lockedText = ({ locked }, count = 1) => locked.length
  ? `You cannot delete ${count === 1 ? 'the object' : 'all of these objects'}, because internal data at other times also contains ${count === 1 ? 'it' : 'them'}. ${whoChangesProfile(locked)}` : ''

/**
 * The message if the service rejects a deletion. The service deletes everything or nothing.
 * It names only data that the user can read. Without such a name, the message is general.
 */
export function deletionProblem(error, entries) {
  if (error.code !== 'forbidden' || !/\bpermission DELETE\b/.test(error.message)) return error
  const graph = /\b(cgmes:\w+:[^\s"]*[^\s".])/.exec(error.message)?.[1]
  const place = entries.some(({ data }) => data.data === graph) ? placeOf(graph, entries) : null
  const text = place ? ` of ${dataText(place)}${place.time ? ` at ${showTime(place.time)}` : ''}` : ''
  return Object.assign(new Error(`Nothing was deleted. You do not have the permission to delete all values${text}. A model administrator can give it to you.`), { code: error.code, status: error.status })
}

const isTimeless = ({ applies, result }) => Boolean(applies) && !applies.until && !result
/** The authority in the name of a graph */
const ownerOf = (graph) => graph.split(':')[3] ?? ''

/**
 * The objects that one version deleted since a different version. An object that only moved to a different graph is not one of them.
 * With too many changes for the browser, the function reads only the data for all times. It has far fewer statements, and it usually creates the objects.
 * @returns { objects, owners, common }
 */
async function deletedObjects({ base, entries, schema }, commit, since, signal) {
  const version = [['commit', commit]]
  let found = await changesOf(base, version, since, signal)
  if (!found.changes) {
    const graphs = entries.filter(isTimeless).map(({ data }) => ['graph', data.data])
    if (graphs.length) found = await changesOf(base, [...version, ...graphs], since, signal)
    if (!found.changes) return { objects: [], owners: new Set(), common: found.common }
  }
  const classes = await schema()
  const types = found.changes.filter(({ property, graph, value }) => property === TYPE && rank(classes, value.value, graph) < 2)
  const added = new Set(types.filter(({ isAdded }) => isAdded).map(({ subject }) => subject))
  const deleted = types.filter(({ isAdded, subject }) => !isAdded && !added.has(subject))
  const candidates = [...new Set(deleted.map(({ subject }) => subject))]
  if (!candidates.length) return { objects: [], owners: new Set(), common: found.common }
  // A second graph can also create the object.
  const profiles = new Set(deleted.map(({ graph }) => profileOf(graph)))
  const homes = (await readModels(base, commit, signal)).filter(({ data, result }) => !result && profiles.has(data.profile)).map(({ data }) => data.data)
  const answers = await inParallel(homes.length ? blocksOf(candidates, OBJECTS).map((block) => () => query(base, new URLSearchParams({ commit }), presentQuery(block, homes), signal)) : [])
  const failed = answers.find(({ error }) => error)
  if (failed) throw failed.error
  const present = new Set(answers.flatMap(({ value }) => value).map(({ object }) => object.value))
  return { objects: candidates.filter((object) => !present.has(object)), owners: new Set(deleted.map(({ graph }) => ownerOf(graph))), common: found.common }
}
const presentQuery = (objects, graphs) => `SELECT DISTINCT ?object WHERE {
  VALUES ?object { ${objects.map(iri).join(' ')} }
  ${inGraphs(graphs, '?object a ?type')}
}`

export const NO_RESTS = { objects: [], graphs: [], values: 0, times: 0, profiles: [], data: [], isBehind: false }
/**
 * The values that a study would still contain after a merge, although one side deleted their object. There is no conflict for them.
 * An example is a new time that somebody else added to the target branch after the user deleted the object.
 *
 * @param data the data of the page: base, entries, session, schema
 * @returns the objects, their graphs and the numbers. "isBehind" tells that the target has newer commits, "head" is its newest commit.
 */
export async function readRests(data, { branch, into }, signal) {
  const { base, session } = data
  if (!isStudy(session)) return NO_RESTS
  const [mine, head] = (await Promise.all([branch, into].map((name) => read(`${base}/version/branches/${encodeURIComponent(name)}`, signal)))).map(({ commit }) => commit)
  const own = await deletedObjects(data, mine, head, signal)
  const isBehind = own.common !== head
  const theirs = isBehind ? await deletedObjects(data, head, mine, signal) : null
  const sides = [{ ...own, deleting: mine, other: head, isOwn: true }, ...isBehind ? [{ ...theirs, deleting: head, other: mine, isOwn: false }] : []].filter(({ objects }) => objects.length)
  if (!sides.length) return { ...NO_RESTS, isBehind, head }
  const models = new Map(await Promise.all([...new Set([mine, head, own.common])].map(async (commit) => [commit, await readModels(base, commit, signal)])))
  const counts = new Map()
  const add = (graph, { objects, values }) => counts.set(graph, { objects: (counts.get(graph)?.objects ?? 0) + objects, values: (counts.get(graph)?.values ?? 0) + values })
  for (const { objects, owners, deleting, other, isOwn } of sides) {
    const countAt = (commit) => countIn(base, commit, objects, models.get(commit).filter(({ data: item, result }) => !result && owners.has(ownerOf(item.data))).map(({ data: item }) => item.data), signal)
    if (isOwn) for (const [graph, count] of await countAt(deleting)) add(graph, count)
    if (!isBehind) continue
    // If the other side changed a present value of the object, the merge has a conflict, and the user decides about it.
    const before = await countAt(own.common)
    for (const [graph, count] of await countAt(other)) {
      const old = before.get(graph) ?? { objects: 0, values: 0 }
      if (count.objects > old.objects) add(graph, { objects: count.objects - old.objects, values: Math.max(count.values - old.values, 0) })
    }
  }
  const entries = [...models.values()].flat()
  return { ...NO_RESTS, isBehind, head, objects: [...new Set(sides.flatMap(({ objects }) => objects))], ...describe(counts, entries, [...models.get(mine)].map(({ data: item }) => item.data)) }
}

/** Delete these values in the branch of the user. The branch first gets the newest data of the target, thus it contains them. */
export async function deleteRests(base, { branch, into }, rests, options) {
  if (rests.isBehind) await merge(base, branch, into, { ...options, message: `Use the newest data of the branch ${into}` })
  const { commit } = await read(`${base}/version/branches/${encodeURIComponent(branch)}`)
  return sendChanges(base, branch, [], { ...options, message: `Delete ${restsText(rests)}`, expected: commit, rule: deletionRule(rests.objects, rests.graphs) })
}
/** For example "2 values of SSH at 1 time" */
export const restsText = (rests) => `${counted(rests.values, 'value')} of ${rests.data.join(', ')} at ${rests.times ? counted(rests.times, 'time') : counted(rests.graphs.length, 'model')}`

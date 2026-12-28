import { inGraphs, iri, profileOf } from '@cimnemom/cim'
import { mayChangeProfile, whoChangesProfile } from './access.js'
import { query, read } from './api.js'
import { counted } from './names.js'
import { dataText, placeOf, timesOf } from './places.js'
import { showTime } from './model.js'
import { inParallel } from './tasks.js'

/** The deletion of objects in a study. It includes the values at all other times. */

const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
/** The largest numbers of objects and of graphs in one query */
const OBJECTS = 1000
const GRAPHS = 100
export const NO_OTHERS = { isStudy: false, graphs: [], values: 0, times: 0, profiles: [], hasResults: false, locked: [] }

/** Only a study has values for each time that belong to one state of the grid. The service calls such a dataset a scenario. */
const isStudy = (session) => session?.content === 'SCENARIO'

// [impl->dsn~ui-study-deletion~1]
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
/** The class of an object is a statement, but not a value that the user knows. */
export const countsQuery = (objects, graphs) => `SELECT ?graph (SUM(IF(?property = ${iri(TYPE)}, 0, 1)) AS ?values) WHERE {
  VALUES ?object { ${objects.map(iri).join(' ')} }
  ${inGraphs(graphs, '?object ?property ?value')}
}
GROUP BY ?graph`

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
  const version = new URLSearchParams({ commit: report.commit })
  // A different window can add data after the page read the list.
  const all = commit === report.commit ? entries : await read(`${base}/models?${version}`, signal)
  const { inputs, results } = otherData(all, report.models, authorities)
  const tasks = blocksOf(inputs.map(({ data }) => data.data), GRAPHS).flatMap((graphs) => blocksOf(objects, OBJECTS)
    .map((block) => () => query(base, version, countsQuery(block, graphs), signal)))
  const answers = await inParallel(tasks)
  const failed = answers.find(({ error }) => error)
  if (failed) throw failed.error
  // Without a result, the store possibly returns one empty row.
  const rows = answers.flatMap(({ value }) => value).filter(({ graph }) => graph)
  const graphs = [...new Set(rows.map(({ graph }) => graph.value))].sort()
  const profiles = [...new Set(graphs.map(profileOf))].sort()
  return { isStudy: true, graphs, values: rows.reduce((sum, { values }) => sum + Number(values.value), 0), profiles,
    times: timesOf(graphs.map((graph) => placeOf(graph, all))).length, hasResults: results.length > 0, locked: profiles.filter((profile) => !mayChangeProfile(profile)) }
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
const valuesText = (others) => `${counted(others.values, 'value')} of ${others.profiles.join(', ')} at ${whereText(others)}`
/** The end of the message of the commit. If there are too many changes for a table, the user still sees these numbers there. */
export const messageEnd = (others) => others.graphs.length ? `, with ${valuesText(others)}` : ''
/** The sentence before the deletion. In a dataset that is not a study, it is empty. */
export function othersText(others, count = 1) {
  if (!others.isStudy) return ''
  const results = others.hasResults ? ' The results of calculations at other times stay, and they are then out of date.' : ''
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

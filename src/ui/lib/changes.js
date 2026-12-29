import { change, query, read, readPatchSince } from './api.js'
import { inGraphs, iri } from '@cimnemom/cim'
import { nameFrom } from './names.js'
import { namesQuery, readObjects, readTargets, targetsQuery, LINK_LIMIT } from './objects.js'
import { changedObjects, readPatch } from './patch.js'
import { placeOf } from './places.js'
import { inParallel } from './tasks.js'
import { literalOf, updateOf } from './edit.js'

/** What the pages with changes read from the service. */

// [impl->dsn~ui-change-limits~1]
/** With more statements, there is no table, because a part of it could hide a change. The reader of the text has a limit of its own. */
export const MAX_STATEMENTS = 50000
const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
const MAX_GRAPHS = 200
/** The largest number of objects and of changed graphs in one query. */
const BLOCK = 1000
const MANY = 100

async function namesIn(base, commit, iris, graphs, classes, signal) {
  if (!commit || !iris.length || !graphs.length) return new Map()
  return readObjects(await query(base, new URLSearchParams({ commit }), namesQuery(iris, graphs, classes), signal), classes)
}
/** The names at a commit. The stored graphs have their full names, thus no context is necessary. */
export const namesAt = (base, commit, objects, classes, signal) =>
  namesIn(base, commit, [...new Set(objects.map(({ iri }) => iri))], [...new Set(objects.map(({ graph }) => graph))], classes, signal)

/**
 * The graphs that can contain the names of the changed objects. For example, SSH contains no names, and its model tells which EQ it uses.
 * The first ones are the most important ones.
 */
export function relatedGraphs(graphs, entries) {
  const byName = new Map(entries.map((entry) => [entry.data.data, entry]))
  const found = new Set()
  const follow = (graph) => {
    for (const { data } of byName.get(graph)?.data.uses ?? []) if (!found.has(data)) { found.add(data); follow(data) }
  }
  graphs.forEach(follow)
  const placeOfEntry = ({ data }) => `${data.mas} ${data.scenarioTime}`
  const places = new Set(graphs.map((graph) => byName.get(graph)).filter(Boolean).map(placeOfEntry))
  for (const entry of entries) if (entry.period || entry.kind !== 'grid' || places.has(placeOfEntry(entry))) found.add(entry.data.data)
  // Data without a time applies to all times. The newest data of the same authority contains the names.
  const timeless = new Set(graphs.map((graph) => byName.get(graph)).filter((entry) => entry && !entry.data.scenarioTime).map((entry) => entry.data.mas))
  const newest = new Map()
  for (const entry of entries) {
    const key = `${entry.data.mas} ${entry.data.profile}`
    if (timeless.has(entry.data.mas) && !entry.result && !((newest.get(key)?.data.scenarioTime ?? '') > (entry.data.scenarioTime ?? ''))) newest.set(key, entry)
  }
  for (const entry of newest.values()) found.add(entry.data.data)
  return [...found].filter((graph) => !graphs.includes(graph)).slice(0, MANY)
}

/** Groups of objects that one query can ask for. */
export function blocksOf(objects) {
  const blocks = []
  let block = null
  for (const { iri, graph } of objects.toSorted((a, b) => a.graph < b.graph ? -1 : a.graph > b.graph ? 1 : 0)) {
    if (!block || block.iris.size >= BLOCK || block.graphs.size >= MANY && !block.graphs.has(graph)) blocks.push(block = { iris: new Set(), graphs: new Set() })
    block.iris.add(iri)
    block.graphs.add(graph)
  }
  return blocks
}

/** The names of objects from two versions. The first version that contains an object applies, and the member "side" tells which one it is. */
async function namesFrom(base, objects, sides, related, classes, signal) {
  const names = new Map()
  let open = objects
  for (const { side, commit } of sides) {
    if (!commit || !open.length) continue
    const answers = await inParallel(blocksOf(open).map(({ iris, graphs }) => () => query(base, new URLSearchParams({ commit }), namesQuery([...iris], [...graphs, ...related], classes), signal)))
    const failed = answers.find(({ error }) => error)
    if (failed) throw failed.error
    for (const [key, object] of readObjects(answers.flatMap(({ value }) => value), classes)) if (!names.has(key)) names.set(key, { ...object, side })
    open = open.filter((object) => !names.has(object.iri))
  }
  return names
}

/** The working data of the page, and also of the versions if the page does not know all changed graphs. */
export async function readEntriesOf(base, graphs, entries, commits, signal) {
  let all = entries
  for (const commit of commits) {
    const known = new Set(all.map((entry) => entry.data.data))
    if (!commit || graphs.every((graph) => known.has(graph))) break
    const more = await read(`${base}/models?${new URLSearchParams({ commit })}`, signal)
    all = [...all, ...more.filter((entry) => !known.has(entry.data.data))]
  }
  return all
}

/** An object is new or deleted if the changes add or delete its class. The summary of a commit has the same rule. */
export function stateOf({ properties }) {
  const type = properties.find(({ property }) => property === TYPE)
  return type?.after.length && !type.before.length ? 'new' : type?.before.length && !type.after.length ? 'deleted' : 'changed'
}

// [impl->dsn~ui-changes~2]
/**
 * The changed objects with their names, their states and the places of their data.
 * @param changes  the statements. Without them, or with too many of them, the result is null.
 * @param versions { before, after }: the two commits that contain the objects. The member "first" is the side whose names are more important.
 * @param now      the data of the page: base, entries, schema
 */
export async function describeChanges(now, changes, versions, signal) {
  if (!changes || changes.length > MAX_STATEMENTS) return null
  const found = changedObjects(changes)
  const [first, second] = versions.first === 'before' ? ['before', 'after'] : ['after', 'before']
  const sides = [first, second].map((side) => ({ side, commit: versions[side] }))
  const graphs = [...new Set(found.map(({ graph }) => graph))]
  const [entries, classes] = await Promise.all([readEntriesOf(now.base, graphs, now.entries, sides.map(({ commit }) => commit), signal), now.schema()])
  const related = relatedGraphs(graphs, entries)
  const names = await namesFrom(now.base, found, sides, related, classes, signal)
  const all = entries.map((entry) => entry.data.data)
  const known = all.length <= MAX_GRAPHS ? [...new Set([...graphs, ...all])] : [...graphs.slice(0, MANY), ...related]
  // With these labels, the search and the sequence also use them. For more objects, only the visible rows get a label.
  const nameless = [...names.values()].filter((object) => !object.name)
  const labels = nameless.length <= BLOCK ? await labelsOf(now.base, nameless, sides, known, classes, signal) : new Map()
  const objects = found.map((object) => {
    const [name, state] = [names.get(object.iri), stateOf(object)]
    const type = object.properties.find(({ property }) => property === TYPE)
    return { ...object, state, name: name?.name ?? '', label: labels.get(object.iri) ?? '', type: name?.type ?? (type?.after[0] ?? type?.before[0])?.value ?? '', home: name?.graph ?? object.graph,
      side: name?.side ?? (state === 'deleted' ? 'before' : state === 'new' ? 'after' : first), key: `${object.graph} ${object.iri}` }
  })
  return { base: now.base, objects, names, sides, classes, entries, graphs: known,
    places: new Map(graphs.map((graph) => [graph, placeOf(graph, entries)])) }
}

// [impl->dsn~ui-names~2]
/** Labels for objects without a name. The member "side" of an object tells which version contains it. */
async function labelsOf(base, objects, sides, graphs, classes, signal) {
  const labels = new Map()
  for (const { side, commit } of sides) {
    const own = objects.filter((object) => object.side === side)
    if (!commit || !own.length || !graphs.length) continue
    const targets = readTargets(await query(base, new URLSearchParams({ commit }), targetsQuery(own.map(({ iri: object }) => object), graphs, classes), signal), classes)
    for (const object of own) if (targets.has(object.iri)) labels.set(object.iri, nameFrom(object.type, targets.get(object.iri)))
  }
  return labels
}

const isObject = (value) => value.type === 'uri' && /^urn:uuid:/i.test(value.value)
/**
 * The names that only the visible rows need: the objects to which the values refer, and labels for objects without a name.
 * @param values  the visible values
 * @param objects the visible objects
 */
export async function readVisible({ base, names, sides, classes, graphs }, values, objects, signal) {
  const wanted = [...new Set(values.filter(isObject).map(({ value }) => value))].filter((item) => !names.has(item))
  const found = new Map()
  for (const { side, commit } of sides) {
    const open = wanted.filter((item) => !found.has(item))
    for (const [key, object] of await namesIn(base, commit, open, graphs, classes, signal)) found.set(key, { ...object, side })
  }
  const nameless = [...objects.map((object) => names.get(object.iri)), ...found.values()].filter((object) => object && !object.name)
  const labels = await labelsOf(base, nameless, sides, graphs, classes, signal)
  for (const object of nameless) if (labels.has(object.iri)) found.set(object.iri, { ...object, label: labels.get(object.iri) })
  return found
}

/** The changes of a branch since its newest common commit with a different branch. If there are too many, the list is null. */
export const changesSince = (base, branch, since, signal) => changesOf(base, [['branch', branch]], since, signal)

// [impl->dsn~ui-own-edits~1]
/** The number of the changed objects, or null if there are too many of them or if only other data changed. */
export async function countChanges(base, { branch, into }, signal) {
  const { changes, others } = await changesSince(base, branch, into, signal)
  const count = new Set(changes?.map(({ subject }) => subject)).size
  return !changes || !count && others.length ? null : count
}

export const isModel = ({ graph }) => /^cgmes:(model|boundary|common):/.test(graph)
const isInformation = ({ graph }) => /^cgmes:\w+-info:/.test(graph)
/** Shapes and schemas are not objects of a model. The user must see all the same that they changed. */
export const otherGraphs = (changes) => [...new Set(changes.filter((change) => !isModel(change) && !isInformation(change)).map(({ graph }) => graph))].sort()

/** @param version the parameters of the version, for example a tag */
export async function changesOf(base, version, since, signal) {
  const { text, commit, common } = await readPatchSince(`${base}/version/changes?${new URLSearchParams([...version, ['since', since]])}`, signal)
  if (text === null) return { changes: null, others: [], information: [], commit, common }
  const all = readPatch(text)
  return { changes: all.filter(isModel), others: otherGraphs(all), information: all.filter(isInformation), commit, common }
}

/** Links to objects that do not exist. */
export const brokenLinksQuery = (targets, graphs) => `SELECT DISTINCT ?s ?property ?target WHERE {
  VALUES ?target { ${targets.map(iri).join(' ')} }
  ${inGraphs(graphs, '?s ?property ?target')}
}
LIMIT ${LINK_LIMIT}`

const MAX_TARGETS = 200
/**
 * The objects that the changes delete, and the targets of new links. After the changes, some of them possibly do not exist.
 * @returns the first ones, and if there are more
 */
export function possibleGaps(objects, changes) {
  const all = [...new Set([...objects.filter((object) => object.state === 'deleted').map((object) => object.iri),
    ...changes.filter((change) => change.isAdded && isModel(change) && isObject(change.value)).map((change) => change.value.value)])]
  return { targets: all.slice(0, MAX_TARGETS), hasMore: all.length > MAX_TARGETS }
}


/**
 * Send statements to a branch. The server rejects them if a different client changed the branch after the user read it.
 * The option "rule" is a second part of the same update, for changes that are too long as statements.
 */
export const sendChanges = (base, branch, changes, { rule = '', ...options } = {}) => changes.length || rule
  ? change(`${base}/update?${new URLSearchParams({ branch })}`, { body: [updateOf(changes), rule].filter(Boolean).join(' ;\n'), type: 'application/sparql-update', ...options }) : null

/** Only a blank node has a name without a scheme. */
const termOf = (value) => /^[a-z][a-z0-9+.-]*:/i.test(value) ? iri(value) : `_:${value}`
// [impl->dsn~ui-study-deletion~1]
/**
 * If the last object of a graph disappears, the service also deletes the information about this data, for example its time.
 * An update that brings back objects of such a graph must also bring back this information. Otherwise, the service rejects it.
 * @param changes     the statements that the update adds and deletes
 * @param information the changes of the information that the update must cancel
 */
export function informationRule(changes, information) {
  const wanted = new Set(changes.filter(({ isAdded }) => isAdded).map(({ graph }) => graph.replace(/^(cgmes:\w+):/, '$1-info:')))
  const lost = [...Map.groupBy(information, ({ graph }) => graph)].filter(([graph, list]) => wanted.has(graph) && list.every(({ isAdded }) => !isAdded))
  return !lost.length ? '' : `INSERT DATA {\n${lost.map(([graph, list]) => `  GRAPH ${iri(graph)} {\n${list.map(({ subject, property, value }) =>
    `    ${termOf(subject)} ${iri(property)} ${value.type === 'bnode' ? termOf(value.value) : value.type === 'uri' ? iri(value.value) : literalOf(value)} .\n`).join('')}  }\n`).join('')}}`
}

export const merge = (base, into, from, options = {}) =>
  change(`${base}/version/merge`, { body: JSON.stringify({ into, from }), type: 'application/json', ...options })

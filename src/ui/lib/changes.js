import { change, query, readPatchSince } from './api.js'
import { inGraphs, iri } from '@cimnemom/cim'
import { namesQuery, propertiesQuery, readObjects, readProperties, LINK_LIMIT } from './objects.js'
import { changedObjects, readPatch } from './patch.js'
import { updateOf } from './edit.js'

/** What the pages with changes read from the service. */

export const MAX_OBJECTS = 200

/** The names at a commit. The stored graphs have their full names, thus no context is necessary. */
export async function namesAt(base, commit, objects, classes, signal) {
  if (!commit || !objects.length) return new Map()
  const rows = await query(base, new URLSearchParams({ commit }), namesQuery([...new Set(objects.map(({ iri }) => iri))], [...new Set(objects.map(({ graph }) => graph))], classes), signal)
  return readObjects(rows, classes)
}

// [impl->dsn~ui-changes~1]
/** The changed objects with their names, their states and the units of their properties. */
export async function describeChanges(base, changes, before, after, classes, signal) {
  const objects = changedObjects(changes)
  const shown = objects.slice(0, MAX_OBJECTS)
  const properties = [...new Set(shown.flatMap((object) => object.properties.map(({ property }) => property)))]
  const [now, old, info] = await Promise.all([namesAt(base, after, shown, classes, signal), namesAt(base, before, shown, classes, signal),
    properties.length ? query(base, new URLSearchParams({ commit: after }), propertiesQuery(properties), signal).then(readProperties) : new Map()])
  return { count: objects.length, info, objects: shown.map((object) => ({ ...object, ...(now.get(object.iri) ?? old.get(object.iri)), graph: object.graph,
    state: !old.has(object.iri) ? 'new' : !now.has(object.iri) ? 'deleted' : 'changed' })) }
}

/** The changes of a branch since its newest common commit with a different branch. If there are too many, the list is null. */
export const changesSince = (base, branch, since, signal) => changesOf(base, [['branch', branch]], since, signal)

/** @param version the parameters of the version, for example a tag */
export async function changesOf(base, version, since, signal) {
  const { text, commit, common } = await readPatchSince(`${base}/version/changes?${new URLSearchParams([...version, ['since', since]])}`, signal)
  if (text === null) return { changes: null, others: [], commit, common }
  const all = readPatch(text)
  const isModel = ({ graph }) => /^cgmes:(model|boundary|common):/.test(graph)
  // Shapes and schemas are not objects of a model. The user must see all the same that they changed.
  const others = [...new Set(all.filter((change) => !isModel(change) && !/^cgmes:\w+-info:/.test(change.graph)).map(({ graph }) => graph))].sort()
  return { changes: all.filter(isModel), others, commit, common }
}

/** Links to objects that do not exist. */
export const brokenLinksQuery = (targets, graphs) => `SELECT DISTINCT ?s ?property ?target WHERE {
  VALUES ?target { ${targets.map(iri).join(' ')} }
  ${inGraphs(graphs, '?s ?property ?target')}
}
LIMIT ${LINK_LIMIT}`

/** Send statements to a branch. The server rejects them if a different client changed the branch after the user read it. */
export const sendChanges = (base, branch, changes, options = {}) => changes.length
  ? change(`${base}/update?${new URLSearchParams({ branch })}`, { body: updateOf(changes), type: 'application/sparql-update', ...options }) : null

export const merge = (base, into, from, options = {}) =>
  change(`${base}/version/merge`, { body: JSON.stringify({ into, from }), type: 'application/json', ...options })

import { localName } from '@cimnemom/cim'
import { readStatements } from '@cimnemom/diagrams'
import { query } from './api.js'
import { gridsOf, informationQuery, ownerName } from './target.js'

/** The first data of an independent profile. It belongs to one authority, and it has no time and no link to other data. */

const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
const AUTHORITY = /[#/](Model\.modelingAuthoritySet|isVersionOf)$/
const PROFILES = /[#/](Model\.profile|conformsTo)$/
const KEYWORD = 'http://www.w3.org/ns/dcat#keyword'
const isGrid = ({ graph }) => graph.startsWith('cgmes:model:')

// [impl->dsn~ui-first-data~1]
/**
 * The models of the context, and a place for each independent profile and each authority of a grid that has no such data.
 * A page can use this place as if it contained data. The member "isFirst" tells that the data does not exist.
 * @param entries all working data of the version. The context can leave data out, and then no second place is correct.
 */
export function withFirstData(models, entries, classes) {
  const profiles = (classes.schemas ?? []).filter((item) => item.isIndependent && item.versions.length)
  if (!profiles.length) return models
  const independent = new Set(profiles.map(({ graph }) => graph.replace('cgmes:schema:', 'cgmes:model:')))
  const grids = gridsOf(models, classes)
  const authorities = Map.groupBy((grids.length ? grids : models.filter((item) => isGrid(item) && !independent.has(item.graph))).filter(({ mas }) => mas), ({ mas }) => mas)
  const known = new Set([...models.map(({ data }) => data), ...entries.map((entry) => entry.data.data)])
  const places = profiles.flatMap(({ name, versions }) => [...authorities].map(([mas, own]) =>
    ({ graph: `cgmes:model:${name}`, data: `cgmes:model:${name}:${ownerName(mas)}`, mas, isFirst: true, profileIri: versions[0], like: own.at(-1).data })))
  return [...models, ...places.filter(({ data }) => !known.has(data))]
}

/**
 * The information about the first data. It has the form of the header of the grid, because some programs need the same form in all files.
 * @param rows the information about data of the grid
 */
export function firstInformation(rows, { data, graph, profileIri }) {
  const own = readStatements(rows.filter((row) => row.s.value !== undefined && row.o.type !== 'bnode'))
  const first = (pattern) => own.filter(({ property }) => pattern.test(property)).slice(0, 1)
  const isDataset = own.some(({ property, value }) => property === KEYWORD || property === TYPE && localName(value.value) === 'Dataset')
  return [...own.filter(({ property }) => property === TYPE), ...first(AUTHORITY), ...first(PROFILES).map((item) => ({ ...item, value: { ...item.value, value: profileIri } })),
    ...isDataset ? [{ property: KEYWORD, value: { type: 'literal', value: graph.split(':')[2] } }] : []]
    .map(({ property, value }) => ({ isAdded: true, graph: data.replace('cgmes:model:', 'cgmes:model-info:'), subject: data, property, value }))
}

/** The changes, together with the information about the data that they make. */
export async function withInformation(base, version, changes, models) {
  const used = new Set(changes.filter(({ isAdded }) => isAdded).map(({ graph }) => graph))
  const places = models.filter((item) => item.isFirst && used.has(item.data))
  const information = await Promise.all(places.map(async (place) => firstInformation(await query(base, version, informationQuery(place.like.replace('cgmes:model:', 'cgmes:model-info:'))), place)))
  return [...information.flat(), ...changes]
}

import { PREFIXES, inGraphs, iri, localName, rank } from '@cimnemom/cim'
import { readStatements } from '@cimnemom/diagrams'

/** The place of a new diagram in the working data of the service: the graph, its authority and its links. */

const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
const OWN = 'https://arne-bdt.github.io/cimnemom/vocabulary#'
const uri = (value) => ({ type: 'uri', value })
const literal = (value) => ({ type: 'literal', value })
const infoOf = (graph) => graph.replace(/^(cgmes:\w+):/, '$1-info:')
export const informationQuery = (graph) => `SELECT ?s ?p ?o WHERE { GRAPH ${iri(graph)} { ${iri(graph.replace(/^(cgmes:\w+)-info:/, '$1:'))} ?p ?o BIND(${iri(graph.replace(/^(cgmes:\w+)-info:/, '$1:'))} AS ?s) } }`
export const profileQuery = (profile) => `${PREFIXES}SELECT ?profile WHERE { GRAPH ${iri(`cgmes:schema:${profile}`)} { ?s <http://www.w3.org/2002/07/owl#versionIRI> ?profile } }`

/** The place for the diagrams of an authority: data that exists in the context, or new data next to its grid. */
export function targetOf(models, grid, profile) {
  const existing = models.find((item) => item.graph === `cgmes:model:${profile}` && item.mas === grid.mas)
  return existing ? { graph: existing.data, isNew: false } : { graph: grid.data.replace(/^cgmes:model:[^:]+:/, `cgmes:model:${profile}:`), isNew: true }
}
/** The models of the context that create substations. */
export const gridsOf = (models, classes) => {
  const substations = [...classes.keys()].filter((type) => localName(type) === 'Substation')
  return models.filter((item) => item.graph.startsWith('cgmes:model:') && substations.some((type) => rank(classes, type, item.graph) === 0)).sort((a, b) => (a.data < b.data ? -1 : 1))
}

/** Which model contains each substation. The names in a context do not tell this. */
export const ownersQuery = (classes, grids) => `SELECT ?data ?s WHERE { VALUES ?type { ${[...classes.keys()].filter((type) => localName(type) === 'Substation').map(iri).join(' ')} } ${inGraphs(grids.map((grid) => grid.data), '?s a ?type').replaceAll('AS ?graph', 'AS ?data')} }`
// [impl->dsn~shared-diagrams~1]
/** The grids that contain the drawn substations, and their authorities. With more than one authority, the diagram is common data. */
export function sourcesOfDiagram(owners, grids, substations) {
  const used = new Set([...substations].map((id) => owners.get(id)))
  const found = grids.length === 1 ? grids : grids.filter((grid) => used.has(grid.data))
  return { grids: found, authorities: [...new Set(found.map((grid) => grid.mas ?? ''))].sort() }
}
/** The authorities of the common data. The data with the profile for diagrams comes first. */
export const commonAuthorities = (models, profile) => [...new Set(models.filter((item) => item.mas && item.data.startsWith('cgmes:common:'))
  .sort((a, b) => (b.data.split(':')[2] === profile) - (a.data.split(':')[2] === profile) || (a.data < b.data ? -1 : 1)).map((item) => item.mas))]
export const problemOfAuthority = (authority, sources) => !authority.trim() ? 'Enter the authority of the shared diagram.'
  : !/^[a-z][a-z0-9+.-]*:[^\s<>"{}|\\^`]*[a-z0-9]/i.test(authority.trim()) ? 'The authority is an address, for example http://example.org/region.'
  : sources.some((source) => ownerName(source) === ownerName(authority)) ? 'This is the authority of one of the grids. A shared diagram needs an authority of its own.' : ''

/** The short form of an authority in the names of graphs. The service calculates the same form from the header of a model. */
export const ownerName = (authority) => authority.trim().replace(/^[A-Za-z][A-Za-z0-9+.-]*:\/*/, '').replace(/[/#:]+$/, '').replace(/[^A-Za-z0-9._-]/g, '_')
const timeOf = (grid) => grid.data.split(':')[4] ?? ''
/** The place for a diagram of more than one authority. "model" is the grid with the last start. The new data gets its time from it. */
export function sharedTargetOf(authority, grids, profile) {
  const model = [...grids].sort((a, b) => (timeOf(a) < timeOf(b) ? 1 : timeOf(a) > timeOf(b) ? -1 : a.data < b.data ? -1 : 1))[0]
  return { graph: ['cgmes:common', profile, ownerName(authority), ...timeOf(model) ? [timeOf(model)] : []].join(':'), model }
}

const PROFILES = /[#/](Model\.profile|conformsTo)$/
const OMITTED = /[#/](Model\.description|title|description|identifier)$/
/**
 * The information about new data. It has the same authority and the same time as the grid. Without this information, the service rejects the data.
 * @param rows the information about the grid
 */
export function informationStatements(rows, { grid, graph, profile, profileIri }) {
  const subject = graph
  const oldProfile = grid.split(':')[2]
  const statements = readStatements(rows).filter(({ property, value }) => !property.startsWith(OWN) && value.type !== 'bnode' && !PROFILES.test(property) && !OMITTED.test(property))
    .map((item) => ({ ...item, subject, value: item.value.type === 'literal' && item.value.value === oldProfile ? { ...item.value, value: profile } : item.value }))
  const property = rows.map((row) => row.p.value).find((name) => PROFILES.test(name))
  return [...statements, ...property ? [{ subject, property, value: rows.find((row) => row.p.value === property).o.type === 'uri' ? uri(profileIri) : literal(profileIri) }] : [], { subject, property: `${OWN}uses`, value: uri(grid) }]
    .map((item) => ({ isAdded: true, graph: infoOf(graph), ...item }))
}

const AUTHORITY = /[#/](Model\.modelingAuthoritySet|isVersionOf)$/
const KEPT = /[#/](Model\.scenarioTime|startDate|endDate)$/
const KEYWORD = 'http://www.w3.org/ns/dcat#keyword'
/** Two authorities can have the same name in graphs. Their data must not mix. */
export const isOwnedBy = (rows, authority) => rows.filter((row) => AUTHORITY.test(row.p.value)).every((row) => row.o.value === authority.trim())
/** The statements that link a diagram to the grids. The service adds the commit of each grid. */
export function linkStatements(rows, { graph, grids }) {
  const known = new Set(rows.filter((row) => row.p.value === `${OWN}uses`).map((row) => row.o.value.split('#')[0]))
  return grids.filter((grid) => !known.has(grid.data)).map((grid) => ({ isAdded: true, graph: infoOf(graph), subject: graph, property: `${OWN}uses`, value: uri(grid.data) }))
}
/**
 * The information about new common data for diagrams of more than one authority. It has the form and the time of one grid, and an authority of its own.
 * @param rows the information about this grid
 */
export function sharedInformation(rows, { graph, grids, authority, profile, profileIri }) {
  const own = readStatements(rows.filter((row) => row.s.value !== undefined && row.o.type !== 'bnode'))
  const like = (pattern, value) => { const old = own.find(({ property }) => pattern.test(property)); return old ? [{ property: old.property, value: { ...old.value, value } }] : [] }
  const isDataset = own.some(({ property }) => property === KEYWORD) || own.some(({ property, value }) => property === TYPE && localName(value.value) === 'Dataset')
  return [...own.filter(({ property }) => property === TYPE || KEPT.test(property)), ...like(AUTHORITY, authority.trim()), ...like(PROFILES, profileIri),
    // The keyword CD tells an importer that this is common data. The header md:FullModel has no such property.
    ...isDataset ? [profile, 'CD'].map((value) => ({ property: KEYWORD, value: literal(value) })) : []]
    .map(({ property, value }) => ({ isAdded: true, graph: infoOf(graph), subject: graph, property, value })).concat(linkStatements([], { graph, grids }))
}

const PART = 20000
/** Large changes in more than one request, because each request has a time limit. The information is in the first part. */
export const inParts = (changes) => Array.from({ length: Math.ceil(changes.length / PART) }, (_, i) => changes.slice(i * PART, (i + 1) * PART))

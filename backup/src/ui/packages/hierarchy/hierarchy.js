import { inGraphs, iri, localName, namespaces } from '@cimnemom/cim'

/** The structure of a grid in CGMES 3.0. The older versions of CGMES use the same names. */

/** The containers, from the top to the bottom. The number is the position in a list with different types. */
export const CONTAINERS = ['GeographicalRegion', 'SubGeographicalRegion', 'Substation', 'VoltageLevel', 'Bay', 'DCConverterUnit', 'Line', 'DCLine', 'EquivalentNetwork']
export const isContainer = (type) => CONTAINERS.includes(localName(type ?? ''))

/** The links from a container to the container above it. */
const PARENTS = ['SubGeographicalRegion.Region', 'Substation.Region', 'Line.Region', 'DCLine.Region', 'VoltageLevel.Substation', 'DCConverterUnit.Substation', 'Bay.VoltageLevel']
/** The links that stay in one substation. The equipment of a bay is also equipment of the voltage level. */
const INNER = ['VoltageLevel.Substation', 'DCConverterUnit.Substation', 'Bay.VoltageLevel']
const EQUIPMENT = ['Equipment.EquipmentContainer', 'EquivalentEquipment.EquivalentNetwork']

/** The classes that have a link to their container. All equipment is below them. */
const ROOTS = EQUIPMENT.map((name) => name.split('.')[0])
export const isEquipmentRoot = (type) => ROOTS.includes(localName(type))

const all = (classes, names) => namespaces(classes).flatMap((namespace) => names.map((name) => iri(namespace + name)))
const values = (variable, classes, names) => `VALUES ${variable} { ${all(classes, names).join(' ')} }`
const name = (classes, variable) => `OPTIONAL { ${values('?np', classes, ['IdentifiedObject.name'])} ${variable} ?np ?n }`

// [impl->dsn~ui-structure~1]
/** The regions, and all containers that have no link to a container above them. */
export const rootsQuery = (classes, graphs) => `SELECT ?object ?type (MIN(?n) AS ?name) WHERE {
  ${inGraphs(graphs, `${values('?type', classes, CONTAINERS)} ?object a ?type . FILTER NOT EXISTS { ${values('?link', classes, PARENTS)} ?object ?link ?parent } ${name(classes, '?object')}`)}
}
GROUP BY ?object ?type`

/**
 * The containers whose link has a target that is not in this context. There are many containers, but only a small number of different targets.
 * Thus the query first finds the targets. In one query with the regions, it needs more than 2 seconds for a large grid.
 */
export const lostQuery = (classes, graphs) => `SELECT ?object ?type (MIN(?n) AS ?name) WHERE {
  { SELECT ?lost WHERE {
    { SELECT DISTINCT ?lost WHERE { ${inGraphs(graphs, `${values('?link', classes, PARENTS)} ?any ?link ?lost`)} } }
    FILTER NOT EXISTS { ${inGraphs(graphs, '?lost a ?lostType')} }
  } }
  ${inGraphs(graphs, `${values('?link', classes, PARENTS)} ?object ?link ?lost ; a ?type . ${name(classes, '?object')}`)}
}
GROUP BY ?object ?type`

/** The containers directly below a container. */
export const childrenQuery = (classes, graphs, parent) => `SELECT ?object ?type (MIN(?n) AS ?name) WHERE {
  ${inGraphs(graphs, `${values('?link', classes, PARENTS)} ?object ?link ${iri(parent)} ; a ?type . ${name(classes, '?object')}`)}
}
GROUP BY ?object ?type`

/** How many containers are below each of these containers? Without this number, the user opens empty lists. */
export const childCountsQuery = (classes, graphs, objects) => `SELECT ?object (COUNT(DISTINCT ?child) AS ?count) WHERE {
  VALUES ?object { ${objects.map(iri).join(' ')} }
  ${inGraphs(graphs, `${values('?link', classes, PARENTS)} ?child ?link ?object`)}
}
GROUP BY ?object`

export const parentQuery = (classes, graphs, object) => `SELECT ?parent WHERE {
  ${inGraphs(graphs, `${values('?link', classes, PARENTS)} ${iri(object)} ?link ?parent`)}
}
LIMIT 1`

/** The equipment in a container and in the containers of the same substation below it. */
export const contentQuery = (classes, graphs, container, limit) => `SELECT ?graph ?object ?type ?container (MIN(?n) AS ?name) (MIN(?c) AS ?containerName) WHERE {
  ${inGraphs(graphs, `${iri(container)} ^(${all(classes, INNER).join('|')})* ?container . ${values('?link', classes, EQUIPMENT)} ?object ?link ?container ; a ?type . ${name(classes, '?object')} OPTIONAL { ${values('?cp', classes, ['IdentifiedObject.name'])} ?container ?cp ?c }`)}
}
GROUP BY ?graph ?object ?type ?container
ORDER BY ?type ?name
LIMIT ${limit}`

/** The links from a container of equipment to its region */
const REGIONS = ['Substation.Region', 'Line.Region', 'DCLine.Region']
// [impl->dsn~ui-series-gaps~1]
/** The path from equipment to its region. Without the classes for it, the text is empty. */
export function regionPath(classes) {
  const spaces = namespaces(classes).filter((namespace) => classes.has(`${namespace}Substation`))
  const any = (names) => `(${spaces.flatMap((namespace) => names.map((name) => iri(namespace + name))).join('|')})`
  return spaces.length ? `${any(['Equipment.EquipmentContainer'])}/${any(INNER)}*/${any(REGIONS)}` : ''
}

const compare = (a, b) => a.localeCompare(b, 'en', { numeric: true, sensitivity: 'base' })
const order = (type) => (CONTAINERS.indexOf(localName(type)) + CONTAINERS.length + 1) % (CONTAINERS.length + 1)

/** The containers in the sequence of the structure, and then by name. */
export function readChildren(rows, counts = []) {
  const count = new Map(counts.filter((row) => row.object).map((row) => [row.object.value, Number(row.count.value)]))
  const found = new Map()
  for (const row of rows) if (row.object) found.set(row.object.value, { iri: row.object.value, type: row.type.value, name: row.name?.value ?? '', count: count.get(row.object.value) ?? 0 })
  return [...found.values()].sort((a, b) => order(a.type) - order(b.type) || compare(a.name, b.name) || compare(a.iri, b.iri))
}
export const readContent = (rows) => rows.filter((row) => row.object).map((row) => ({ iri: row.object.value, type: row.type.value, name: row.name?.value ?? '', graph: row.graph.value,
  container: { iri: row.container.value, type: '', name: row.containerName?.value ?? '' } })).sort((a, b) => compare(localName(a.type), localName(b.type)) || compare(a.name, b.name))

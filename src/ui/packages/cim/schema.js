/** What the RDFS files tell about classes and properties. The program contains no list of classes or profiles. */

export const PREFIXES = `PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
PREFIX cims: <http://iec.ch/TC57/1999/rdf-schema-extensions-19990926#>
PREFIX uml: <http://iec.ch/TC57/NonStandard/UML#>
`
export const localName = (iri) => iri.slice(Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/')) + 1) || iri
export const profileOf = (graph) => graph.split(':')[2] ?? ''
const isTrue = (term) => term?.value === 'true'

export const CLASSES = `${PREFIXES}
SELECT ?graph ?class ?parent ?concrete ?described WHERE {
  GRAPH ?graph {
    ?class a rdfs:Class .
    OPTIONAL { ?class rdfs:subClassOf ?parent }
    BIND(EXISTS { ?class cims:stereotype uml:concrete } AS ?concrete)
    BIND(EXISTS { ?class cims:stereotype "Description" } AS ?described)
  }
  FILTER(STRSTARTS(STR(?graph), "cgmes:schema:"))
}`

// [impl->dsn~ui-home-profile~1]
/**
 * Read the result of the query CLASSES.
 * A profile creates the objects of a class if its RDFS file marks the class as concrete and not as a description.
 * It also does not create the objects of a class if it only describes a subclass. SSH needs this: it describes Breaker,
 * but its file contains Equipment as a concrete class without the mark.
 * The member "parents" has the key "profile class".
 */
export function readClasses(rows) {
  const classes = new Map()
  const parents = new Map()
  for (const row of rows) {
    const iri = row.class.value
    const profile = profileOf(row.graph.value)
    if (!classes.has(iri)) classes.set(iri, new Map())
    classes.get(iri).set(profile, { concrete: isTrue(row.concrete), described: isTrue(row.described) })
    if (row.parent) {
      const key = `${profile} ${iri}`
      if (!parents.has(key)) parents.set(key, [])
      parents.get(key).push(row.parent.value)
    }
  }
  const mark = (iri, profile, seen) => {
    for (const parent of parents.get(`${profile} ${iri}`) ?? []) {
      if (seen.has(parent)) continue
      seen.add(parent)
      const entry = classes.get(parent)?.get(profile)
      if (entry) entry.described = true
      mark(parent, profile, seen)
    }
  }
  const described = [...classes].flatMap(([iri, profiles]) => [...profiles].filter(([, entry]) => entry.described).map(([profile]) => [iri, profile]))
  for (const [iri, profile] of described) mark(iri, profile, new Set())
  classes.parents = parents
  return classes
}

const children = new WeakMap()
// [impl->dsn~ui-types~4]
/** A class and all classes below it, from all profiles. */
export function withSubclasses(classes, type) {
  if (!children.has(classes)) {
    const below = new Map()
    for (const [key, parents] of classes.parents) for (const parent of parents) below.set(parent, [...below.get(parent) ?? [], key.slice(key.indexOf(' ') + 1)])
    children.set(classes, below)
  }
  const found = new Set([type])
  // The set grows during the loop. A circle in an incorrect file is not a problem.
  for (const item of found) for (const child of children.get(classes).get(item) ?? []) found.add(child)
  return [...found]
}

/** 0: the profile creates the objects. 1: the profile does not know the class. 2: the profile only describes the objects. */
export function rank(classes, type, graph) {
  const entry = classes.get(type)?.get(profileOf(graph))
  return !entry ? 1 : entry.concrete && !entry.described ? 0 : 2
}

/** The entries with a graph and a type that show where the objects are created. If there is none, all entries stay. */
export function homes(classes, entries) {
  const best = Math.min(...entries.map(({ type, graph }) => rank(classes, type, graph)))
  return entries.filter(({ type, graph }) => rank(classes, type, graph) === best)
}

/** The property for a fact of all objects, for example the name. Each CIM version has its own namespace. */
export function commonProperties(classes, name) {
  return [...classes.keys()].filter((iri) => localName(iri) === 'IdentifiedObject').map((iri) => `${iri}.${name}`)
}

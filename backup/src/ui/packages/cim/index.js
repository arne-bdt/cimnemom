/** The entry point. Other packages and the web interface use only these names. */
// [impl->dsn~view-packages~2]
export { available, explain, foundQuery, knownQuery, namesOf, readFound, readKnown } from './contract.js'
export { inGraphs, iri, names, namespaces, sourcesOf, text } from './queries.js'
export { CLASSES, PREFIXES, commonProperties, homes, localName, profileOf, rank, readClasses, withSubclasses } from './schema.js'

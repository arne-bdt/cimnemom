/** The entry point. The functions need no document. */
// [impl->dsn~view-packages~2]
export { default as contract } from './contract.json' with { type: 'json' }
export { diagramItemsQuery, diagramPointsQuery, diagramsQuery, placesQuery, readDiagram } from './diagram.js'
export { diagramIdentifier, diagramProfile, diagramQuery, diagramStatements, differences, readStatements } from './generate.js'
export { compareNames, drawGrid } from './layout.js'

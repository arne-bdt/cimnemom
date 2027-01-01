/** The entry point for programs without a document. The components are in Background.svelte and Source.svelte. */
// [impl->dsn~view-packages~2]
export { hasBackground } from './background.js'
export { default as contract } from './contract.json' with { type: 'json' }
export { degreeLines, locationsQuery, objectPositionsQuery, positionsQuery, project, readMap, readPositions } from './map.js'

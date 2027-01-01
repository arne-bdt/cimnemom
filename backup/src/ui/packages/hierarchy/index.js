/** The entry point. The package has no components, thus a program with Node.js can use it. */
// [impl->dsn~view-packages~2]
export { default as contract } from './contract.json' with { type: 'json' }
export { CONTAINERS, childCountsQuery, childrenQuery, contentQuery, isContainer, isEquipmentRoot, lostQuery, parentQuery, readChildren, readContent, regionPath, rootsQuery } from './hierarchy.js'

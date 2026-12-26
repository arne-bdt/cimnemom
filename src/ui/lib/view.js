import { available, explain, foundQuery, knownQuery, readFound, readKnown } from '@cimnemom/cim'
import { query, read } from './api.js'
import * as model from './model.js'
import { nameFrom } from './names.js'
import { namesQuery, readObjects, readTargets, targetsQuery } from './objects.js'

/** What the pages about objects need for their queries: the context, its graphs and the classes of the schemas. */
export async function openContext(data, selection, signal) {
  const parameters = model.contextParameters(model.withTime(selection, data.entries))
  const [report, classes] = await Promise.all([read(`${data.base}/context?${parameters}`, signal), data.schema()])
  const graphs = [...new Set(report.models.map((item) => item.graph))]
  return { report, classes, graphs, ask: (sparql) => query(data.base, parameters, sparql, signal) }
}

const BLOCK = 200
/** Small queries, thus one address or one time limit is not a problem. */
async function inBlocks(context, iris, sparql) {
  const blocks = []
  for (let start = 0; start < iris.length; start += BLOCK) blocks.push(iris.slice(start, start + BLOCK))
  return (await Promise.all(blocks.map((block) => context.ask(sparql(block, context.graphs, context.classes))))).flat()
}
// [impl->dsn~ui-names~1]
/** The names of many objects. An object without a name gets a label from the object to which it refers. */
export async function readNames(context, iris) {
  const found = readObjects(await inBlocks(context, iris, namesQuery), context.classes)
  const nameless = [...found.values()].filter((object) => !object.name)
  // A drawing or a report can contain thousands of them, and there the labels are not visible.
  if (nameless.length && nameless.length <= 2 * BLOCK) {
    const targets = readTargets(await inBlocks(context, nameless.map((object) => object.iri), targetsQuery))
    for (const object of nameless) if (targets.has(object.iri)) found.set(object.iri, { ...object, label: nameFrom(object.type, targets.get(object.iri)) })
  }
  return found
}

const schemas = new WeakMap()
/**
 * Which functions of the packages can operate with this context?
 * @param contracts for example { map: contract }. The result has the same keys.
 */
export async function readAvailable({ classes, graphs, ask }, contracts) {
  const all = Object.values(contracts)
  const names = all.map((contract) => contract.package).join()
  // The schemas do not change while a page is open. A change of the schemas makes new classes.
  if (!schemas.has(classes)) schemas.set(classes, new Map())
  const known = schemas.get(classes)
  if (!known.has(names)) known.set(names, classes.size ? readKnown(await ask(knownQuery(classes, all))) : new Map())
  const found = classes.size && graphs.length ? readFound(await ask(foundQuery(classes, graphs, all))) : new Set()
  return Object.fromEntries(Object.entries(contracts).map(([key, contract]) => [key, available(contract, known.get(names), found)]))
}
/** Why a function is not available. If the service left out data of the necessary profile, its reason is a part of the text. */
export const reasonOf = (item, report) => [explain(item), ...report.leftOut.filter(({ data }) => item.gaps.some(({ type, profiles }) => type === 'data' && profiles.includes(data.split(':')[2]))).slice(0, 1).map(({ reason }) => reason)].join(' ')

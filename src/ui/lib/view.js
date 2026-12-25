import { available, explain, foundQuery, knownQuery, readFound, readKnown } from '@cimnemom/cim'
import { query, read } from './api.js'
import * as model from './model.js'
import { namesQuery, readObjects } from './objects.js'

/** What the pages about objects need for their queries: the context, its graphs and the classes of the schemas. */
export async function openContext(data, selection, signal) {
  const parameters = model.contextParameters(model.withTime(selection, data.entries))
  const [report, classes] = await Promise.all([read(`${data.base}/context?${parameters}`, signal), data.schema()])
  const graphs = [...new Set(report.models.map((item) => item.graph))]
  return { report, classes, graphs, ask: (sparql) => query(data.base, parameters, sparql, signal) }
}

const BLOCK = 200
/** The names of many objects. The queries are small, thus one address or one time limit is not a problem. */
export async function readNames(context, iris) {
  const blocks = []
  for (let start = 0; start < iris.length; start += BLOCK) blocks.push(iris.slice(start, start + BLOCK))
  const rows = await Promise.all(blocks.map((block) => context.ask(namesQuery(block, context.graphs, context.classes))))
  return readObjects(rows.flat(), context.classes)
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

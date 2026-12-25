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

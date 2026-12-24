import { QueryEngine } from '@comunica/query-sparql-rdfjs-lite'
import { checkQuery } from './check-query.js'
import { selectDataset } from './dataset-clauses.js'
import { booleanResult, QUAD_COLUMNS, quadToRow, readRows, toPlain } from './result.js'

const engine = new QueryEngine()

/** Run a read query on the sample data. The default graph is empty: a query must name its graphs. */
export async function runSparql(text, store) {
  const selected = selectDataset(text, checkQuery(text), store)
  const query = await engine.query(selected.text, { sources: [selected.store] })
  if (query.resultType === 'boolean') return booleanResult(await query.execute())
  if (query.resultType === 'quads') {
    return { columns: QUAD_COLUMNS, ...await readRows(await query.execute(), quadToRow) }
  }
  const columns = (await query.metadata()).variables.map((variable) => variable.value)
  return { columns, ...await readRows(await query.execute(), (row) => columns.map((name) => toPlain(row.get(name)))) }
}

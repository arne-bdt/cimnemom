import { QueryEngine } from '@comunica/query-sparql-rdfjs-lite'
import { Parser, Store } from 'n3'
import { checkQuery } from './check-query.js'
import { booleanResult, QUAD_COLUMNS, quadToRow, readRows, toPlain } from './result.js'

const engine = new QueryEngine()

/** Run a read query on data in Turtle or TriG. */
export async function runSparql(text, data) {
  checkQuery(text)
  const store = new Store(new Parser().parse(data))
  const query = await engine.query(text, { sources: [store] })
  if (query.resultType === 'boolean') return booleanResult(await query.execute())
  if (query.resultType === 'quads') {
    return { columns: QUAD_COLUMNS, ...await readRows(await query.execute(), quadToRow) }
  }
  const columns = (await query.metadata()).variables.map((variable) => variable.value)
  return { columns, ...await readRows(await query.execute(), (row) => columns.map((name) => toPlain(row.get(name)))) }
}

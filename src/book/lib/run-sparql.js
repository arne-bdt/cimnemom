import { QueryEngine } from '@comunica/query-sparql-rdfjs-lite'
import { Parser as SparqlParser } from '@traqula/parser-sparql-1-2'
import { Parser as RdfParser, Store } from 'n3'
import { ExampleError } from './example.js'

export const MAX_ROWS = 100

const engine = new QueryEngine()

function containsService(node) {
  if (node === null || typeof node !== 'object') return false
  if (node.type === 'pattern' && node.subType === 'service') return true
  return Object.values(node).some(containsService)
}

function checkQuery(text) {
  let query
  try {
    query = new SparqlParser().parse(text)
  } catch (error) {
    throw new ExampleError('syntax', error.message)
  }
  if (query.type !== 'query') {
    throw new ExampleError('rejected', 'The book runs only read queries. It does not run SPARQL Update.')
  }
  if (containsService(query)) {
    throw new ExampleError('rejected', 'The book does not run SERVICE, because it can send data to a different address.')
  }
}

/** Convert an RDF term to a plain object that a worker can send. */
function toPlain(term) {
  if (!term) return null
  if (term.termType === 'Quad') {
    const parts = [term.subject, term.predicate, term.object].map((part) => toPlain(part).value)
    return { type: 'Quad', value: `<<( ${parts.join(' ')} )>>` }
  }
  const plain = { type: term.termType, value: term.value }
  if (term.termType === 'Literal') {
    plain.datatype = term.datatype.value
    if (term.language) plain.language = term.language
  }
  return plain
}

/** Read one item more than the maximum to find out if there are more. Then stop the query. */
async function readRows(stream, toRow) {
  const rows = []
  for await (const item of stream) {
    if (rows.length === MAX_ROWS) {
      stream.destroy()
      return { rows, more: true }
    }
    rows.push(toRow(item))
  }
  return { rows, more: false }
}

/** Run a read query on data in Turtle or TriG. */
// [impl->dsn~book-result-limit~1]
export async function runSparql(text, data) {
  checkQuery(text)
  const store = new Store(new RdfParser().parse(data))
  const query = await engine.query(text, { sources: [store] })
  if (query.resultType === 'boolean') {
    const value = String(await query.execute())
    return { columns: ['result'], rows: [[{ type: 'Literal', value }]], more: false }
  }
  if (query.resultType === 'quads') {
    const columns = ['subject', 'predicate', 'object']
    return { columns, ...await readRows(await query.execute(), (quad) => columns.map((c) => toPlain(quad[c]))) }
  }
  const columns = (await query.metadata()).variables.map((variable) => variable.value)
  return { columns, ...await readRows(await query.execute(), (row) => columns.map((c) => toPlain(row.get(c)))) }
}

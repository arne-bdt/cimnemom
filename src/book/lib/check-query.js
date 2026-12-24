import { Parser } from '@traqula/parser-sparql-1-2'
import { AstFactory } from '@traqula/rules-sparql-1-2'
import { ExampleError } from './example.js'

function containsService(node) {
  if (node === null || typeof node !== 'object') return false
  if (node.type === 'pattern' && node.subType === 'service') return true
  return Object.values(node).some(containsService)
}

const parser = new Parser({ lexerConfig: { positionTracking: 'full' } })
const astFactory = new AstFactory({ tracksSourceLocation: true })

/**
 * Accept only a read query that sends no data to a different address.
 * Return its form, for example `select`, the graphs in FROM and FROM NAMED, and the position of these clauses.
 */
export function checkQuery(text) {
  let query
  try {
    query = parser.parse(text, { astFactory })
  } catch (error) {
    throw new ExampleError('syntax', error.message)
  }
  if (query.type !== 'query') {
    throw new ExampleError('rejected', 'The book runs only read queries. It does not run SPARQL Update.')
  }
  if (containsService(query)) {
    throw new ExampleError('rejected', 'The book does not run SERVICE, because it can send data to a different address.')
  }
  const prefixes = new Map(query.context.filter((c) => c.subType === 'prefix').map((c) => [c.key, c.value.value]))
  const graphs = query.datasets.clauses.map(({ clauseType, value }) => (
    { named: clauseType === 'named', name: (prefixes.get(value.prefix) ?? '') + value.value }))
  return { form: query.subType, graphs, clauses: query.datasets.loc }
}

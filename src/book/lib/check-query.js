import { Parser } from '@traqula/parser-sparql-1-2'
import { ExampleError } from './example.js'

function containsService(node) {
  if (node === null || typeof node !== 'object') return false
  if (node.type === 'pattern' && node.subType === 'service') return true
  return Object.values(node).some(containsService)
}

/** Accept only a read query that sends no data to a different address. Return its form, for example `select`. */
export function checkQuery(text) {
  let query
  try {
    query = new Parser().parse(text)
  } catch (error) {
    throw new ExampleError('syntax', error.message)
  }
  if (query.type !== 'query') {
    throw new ExampleError('rejected', 'The book runs only read queries. It does not run SPARQL Update.')
  }
  if (containsService(query)) {
    throw new ExampleError('rejected', 'The book does not run SERVICE, because it can send data to a different address.')
  }
  return query.subType
}

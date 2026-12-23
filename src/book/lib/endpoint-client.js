import { Parser } from 'n3'
import { checkQuery } from './check-query.js'
import { ExampleError } from './example.js'
import { QUAD_COLUMNS, quadToRow, readRows } from './result.js'
import { readJson } from './sparql-json.js'

const ALL_DATA = 'CONSTRUCT { ?s ?p ?o } WHERE { ?s ?p ?o }'
const COUNT = 'SELECT (COUNT(*) AS ?n) WHERE { ?s ?p ?o }'

/** Send a query to the endpoint, and only there. A redirect is an error, because it has a different address. */
// [impl->dsn~book-endpoint-client~1]
async function send(endpoint, text, accept) {
  checkQuery(text)
  let response
  try {
    response = await fetch(endpoint, {
      method: 'POST',
      headers: { 'content-type': 'application/sparql-query', accept },
      body: text,
      credentials: 'omit',
      redirect: 'error',
      referrerPolicy: 'no-referrer',
    })
  } catch (error) {
    throw new ExampleError('connection', `${endpoint}: ${error.message}`)
  }
  const body = await response.text()
  if (!response.ok) throw new ExampleError('response', `${endpoint}: ${response.status} ${body.slice(0, 500)}`.trim())
  return body
}

async function parseBody(endpoint, parse) {
  try {
    return await parse()
  } catch (error) {
    throw new ExampleError('response', `${endpoint} did not send a SPARQL result: ${error.message}`)
  }
}

/** Run a read query on the endpoint of the reader. */
export async function queryEndpoint(endpoint, text) {
  const form = checkQuery(text)
  if (form === 'construct' || form === 'describe') {
    const body = await send(endpoint, text, 'application/n-triples')
    return { columns: QUAD_COLUMNS, ...await readRows(await parseBody(endpoint, () => new Parser().parse(body)), quadToRow) }
  }
  const body = await send(endpoint, text, 'application/sparql-results+json')
  return parseBody(endpoint, () => readJson(JSON.parse(body)))
}

/** Count the triples in the default graph of the endpoint. */
export async function countTriples(endpoint) {
  const { rows } = await queryEndpoint(endpoint, COUNT)
  return Number(rows[0][0].value)
}

/** Get the default graph of the endpoint as N-Triples. */
export const getAllData = (endpoint) => send(endpoint, ALL_DATA, 'application/n-triples')

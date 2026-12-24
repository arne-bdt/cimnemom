import { Parser } from 'n3'
import { checkQuery } from './check-query.js'
import { ExampleError } from './example.js'
import { QUAD_COLUMNS, quadToRow, readRows } from './result.js'
import { readJson } from './sparql-json.js'

/** The query uses the default graph if there are no names. */
function from(graphs) {
  const wrong = graphs.find((name) => !/^[a-z][a-z0-9+.-]*:[^\s<>"{}|\\^`]+$/i.test(name))
  if (wrong) throw new ExampleError('syntax', `"${wrong}" is not the full IRI of a graph.`)
  return graphs.map((name) => `FROM <${name}> `).join('')
}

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
  const { form } = checkQuery(text)
  if (form === 'construct' || form === 'describe') {
    const body = await send(endpoint, text, 'application/n-triples')
    return { columns: QUAD_COLUMNS, ...await readRows(await parseBody(endpoint, () => new Parser().parse(body)), quadToRow) }
  }
  const body = await send(endpoint, text, 'application/sparql-results+json')
  return parseBody(endpoint, () => readJson(JSON.parse(body)))
}

/** Count the triples in the graphs. */
export async function countTriples(endpoint, graphs) {
  const { rows } = await queryEndpoint(endpoint, `SELECT (COUNT(*) AS ?n) ${from(graphs)}WHERE { ?s ?p ?o }`)
  return Number(rows[0][0].value)
}

/** Get the graphs together as N-Triples. */
// [impl->dsn~book-endpoint-shacl~2]
export const getGraphs = async (endpoint, graphs) => (
  send(endpoint, `CONSTRUCT { ?s ?p ?o } ${from(graphs)}WHERE { ?s ?p ?o }`, 'application/n-triples'))

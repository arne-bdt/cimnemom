import { createServer } from 'node:http'
import { afterAll, beforeAll, beforeEach, describe, expect, it } from 'vitest'
import { countTriples, getGraphs, queryEndpoint } from '../../src/book/lib/endpoint-client.js'
import { runJob } from '../../src/book/lib/run-job.js'

let server, endpoint, reply
const requests = []
const select = (vars, bindings) => ({ body: JSON.stringify({ head: { vars }, results: { bindings } }) })

beforeAll(async () => {
  server = createServer((request, response) => {
    let body = ''
    request.on('data', (chunk) => { body += chunk })
    request.on('end', () => {
      requests.push({ method: request.method, headers: request.headers, body })
      response.writeHead(reply.status ?? 200, reply.headers)
      response.end(reply.body)
    })
  })
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve))
  endpoint = `http://127.0.0.1:${server.address().port}/ds`
})
afterAll(() => server.close())
beforeEach(() => { requests.length = 0 })

// [utest->dsn~book-endpoint-client~1]
describe('endpoint client', () => {
  it('sends the query and reads all types of terms', async () => {
    reply = select(['a', 'b'], [
      { a: { type: 'uri', value: 'urn:x' }, b: { type: 'literal', value: 'Netz', 'xml:lang': 'de' } },
      { a: { type: 'bnode', value: 'b0' } },
      { a: { type: 'literal', value: '1', datatype: 'urn:int' }, b: { type: 'literal', value: 's' } }])
    const text = 'SELECT ?a ?b WHERE { ?a ?p ?b }'
    expect(await queryEndpoint(endpoint, text)).toMatchObject({ columns: ['a', 'b'], more: false, rows: [
      [{ type: 'NamedNode', value: 'urn:x' }, { type: 'Literal', value: 'Netz', language: 'de' }],
      [{ type: 'BlankNode' }, null],
      [{ value: '1', datatype: 'urn:int' }, { value: 's', datatype: 'http://www.w3.org/2001/XMLSchema#string' }]] })
    expect(requests).toHaveLength(1)
    expect(requests[0]).toMatchObject({ method: 'POST', body: text, headers: { 'content-type': 'application/sparql-query' } })
    expect(requests[0].headers).not.toHaveProperty('authorization')
    expect(requests[0].headers).not.toHaveProperty('cookie')
  })

  it('reads ASK, CONSTRUCT and the number of triples', async () => {
    reply = { body: '{"head":{},"boolean":true}' }
    expect((await queryEndpoint(endpoint, 'ASK {}')).rows[0][0].value).toBe('true')
    reply = { body: '<urn:s> <urn:p> "o" .\n' }
    expect((await queryEndpoint(endpoint, 'CONSTRUCT WHERE { ?s ?p ?o }')).rows).toHaveLength(1)
    expect(await getGraphs(endpoint, ['cgmes:model:EQ', 'cgmes:model:SSH'])).toBe(reply.body)
    expect(requests.at(-1).body).toContain('FROM <cgmes:model:EQ> FROM <cgmes:model:SSH> WHERE')
    reply = select(['n'], [{ n: { type: 'literal', value: '42' } }])
    expect(await countTriples(endpoint, ['cgmes:model:EQ'])).toBe(42)
    expect(requests.at(-1).body).toContain('FROM <cgmes:model:EQ> WHERE')
  })

  it('shows a maximum of 100 rows', async () => {
    reply = select(['n'], Array.from({ length: 101 }, (_, i) => ({ n: { type: 'literal', value: `${i}` } })))
    const result = await queryEndpoint(endpoint, 'SELECT ?n WHERE { ?s ?p ?n }')
    expect([result.rows.length, result.more]).toEqual([100, true])
  })

  it.each(['DELETE WHERE { ?s ?p ?o }', 'SELECT * WHERE { SERVICE <http://example.org/s> { ?s ?p ?o } }'])(
    'sends no request for %s', async (text) => {
      await expect(queryEndpoint(endpoint, text)).rejects.toMatchObject({ type: 'rejected' })
      await expect(queryEndpoint(endpoint, 'SELECT')).rejects.toMatchObject({ type: 'syntax' })
      expect(requests).toEqual([])
    })

  it('sends no request for a graph name that is not an IRI', async () => {
    for (const name of ['EQ', 'urn:a>{}', '<urn:a>']) {
      await expect(countTriples(endpoint, [name])).rejects.toMatchObject({ type: 'syntax' })
    }
    expect(requests).toEqual([])
  })

  it('does not follow a redirect to a different address', async () => {
    reply = { status: 307, headers: { location: `${endpoint}/other` } }
    await expect(queryEndpoint(endpoint, 'ASK {}')).rejects.toMatchObject({ type: 'connection' })
    expect(requests).toHaveLength(1)
  })

  it('tells the difference between no connection and a bad response', async () => {
    await expect(queryEndpoint('http://127.0.0.1:1/ds', 'ASK {}')).rejects.toMatchObject({ type: 'connection' })
    reply = { status: 500, body: 'out of memory' }
    await expect(queryEndpoint(endpoint, 'ASK {}')).rejects.toMatchObject({ type: 'response', message: expect.stringContaining('500 out of memory') })
    reply = { body: '<html>' }
    await expect(queryEndpoint(endpoint, 'ASK {}')).rejects.toMatchObject({ type: 'response' })
  })

  it('validates the data of the endpoint', async () => {
    reply = { body: '<urn:a> <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <urn:T> .' }
    const text = 'PREFIX sh: <http://www.w3.org/ns/shacl#> <urn:S> a sh:NodeShape ; sh:targetClass <urn:T> ; sh:nodeKind sh:Literal .'
    expect((await runJob({ kind: 'shacl', text, graphs: ['cgmes:model:EQ'], endpoint })).rows).toHaveLength(1)
  })
})

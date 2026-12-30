import { afterAll, beforeEach, expect, it, vi } from 'vitest'
import '../../src/book/lib/run-shacl.js'
import '../../src/book/lib/run-sparql.js'

/** The code in the worker, with the real libraries and small data. The libraries load before "self" exists, because they use it to look for a page. */
const PREFIX = '@prefix e: <urn:e:> .\n'
const FILES = { '/a': `${PREFIX}e:g { e:a e:p 1, 2 . }`, '/b': `${PREFIX}e:g { e:b e:p 3 . }`, '/wrong': 'e:g {' }
let sent, asked
vi.stubGlobal('self', { postMessage: (message) => sent.push(message) })
vi.stubGlobal('fetch', async (url) => { asked.push(url); const path = url.split('?')[0]; return new Response(FILES[path] ?? '', { status: path in FILES ? 200 : 404 }) })
await import('../../src/book/lib/worker.js')
beforeEach(() => { asked = [] })
afterAll(() => vi.unstubAllGlobals())
const run = async (job) => { sent = []; await self.onmessage({ data: job }); return sent }
const QUERY = 'SELECT ?s ?o WHERE { GRAPH <urn:e:g> { ?s <urn:e:p> ?o } } ORDER BY ?o'
const SHAPES = `@prefix sh: <http://www.w3.org/ns/shacl#> . ${PREFIX} e:S a sh:NodeShape ; sh:targetSubjectsOf e:p ; sh:property [ sh:path e:p ; sh:maxCount 1 ] .`

// [utest->dsn~book-worker~2]
it('tells that the data is ready, and then sends the result', async () => {
  const [ready, { result }] = await run({ kind: 'sparql', text: QUERY, data: ['/a', '/b'] })
  // The time limit of the example starts here.
  expect(ready).toEqual({ ready: true })
  expect(result.rows.map((row) => row[1].value)).toEqual(['1', '2', '3'])
})

it('validates the selected graphs of the data', async () => {
  const [, { result }] = await run({ kind: 'shacl', text: SHAPES, data: ['/a', '/b'], graphs: ['urn:e:g'] })
  expect(result.rows).toHaveLength(1)
  expect(result.rows[0].map((term) => term?.value)).toContain('urn:e:a')
})

it('sends an error with its type, and the next example operates', async () => {
  expect(await run({ kind: 'sparql', text: 'SELECT', data: ['/a'] })).toMatchObject([{ ready: true }, { error: { type: 'syntax' } }])
  // The key lets the page show the message in its language.
  expect(await run({ kind: 'sparql', text: 'CLEAR ALL', data: ['/a'] })).toMatchObject([{ ready: true }, { error: { type: 'rejected', key: 'onlyRead' } }])
  // Without the data, the time limit of the example does not start.
  expect(await run({ kind: 'sparql', text: QUERY, data: ['/absent'] })).toEqual([{ error: { type: 'internal', message: '/absent: 404' } }])
  expect((await run({ kind: 'sparql', text: QUERY, data: ['/a'] }))[1].result.rows).toHaveLength(2)
})

// [utest->dsn~book-local-data~2]
it('loads the same data one time, and tries it again after a problem', async () => {
  for (const data of [['/a?new'], ['/a?new'], ['/wrong'], ['/wrong'], ['/a?new']]) await run({ kind: 'sparql', text: QUERY, data })
  expect(asked).toEqual(['/a?new', '/wrong', '/wrong'])
})

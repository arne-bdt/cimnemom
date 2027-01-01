// The module of Node.js for the checks of a workflow. A small server replaces the NMM service.
// [utest->dsn~example-modules~1]
import { once } from 'node:events'
import { createServer } from 'node:http'
import { text } from 'node:stream/consumers'
import { afterAll, beforeAll, beforeEach, expect, test, vi } from 'vitest'

const T1 = '2030-01-01T00:30:00Z'
const T2 = '2030-01-01T01:30:00Z'
const rows = (...names) => ({ results: { bindings: names.map((value) => ({ reason: { type: 'literal', value } })) } })

let service, address, requests, answers

/** A port that is free now. */
async function freePort() {
  const server = createServer().listen(0, '127.0.0.1')
  await once(server, 'listening')
  const { port } = server.address()
  server.close()
  return port
}

beforeAll(async () => {
  service = createServer(async (request, response) => {
    const url = new URL(request.url, 'http://service')
    requests.push({ path: url.pathname, parameters: [...url.searchParams], headers: request.headers, body: await text(request) })
    // The second query of a time has the view "files". Usually it finds no empty result.
    const time = url.searchParams.get('scenarioTime')
    const { status = 200, body } = url.searchParams.has('view') ? answers[`${time} files`] ?? { body: rows() } : answers[time]
    if (!status) return request.socket.destroy()
    response.writeHead(status).end(typeof body === 'string' ? body : JSON.stringify(body))
  }).listen(0, '127.0.0.1')
  await once(service, 'listening')
  const port = await freePort()
  address = `http://127.0.0.1:${port}`
  // The module reads its environment when it starts. In the process of the test, the coverage also contains it.
  vi.stubEnv('NMM_URL', `http://127.0.0.1:${service.address().port}`)
  vi.stubEnv('PORT', `${port}`)
  await import('../../src/checks/solution.mjs')
  await vi.waitFor(() => fetch(`${address}/description`), { timeout: 20000 })
}, 30000)

afterAll(() => {
  vi.unstubAllEnvs()
  service?.close()
})

beforeEach(() => {
  requests = []
  answers = {}
})

async function ask(task, path = '/checks') {
  const response = await fetch(address + path, { method: 'POST', body: typeof task === 'string' ? task : JSON.stringify(task) })
  return [response.status, await response.json()]
}

const task = (...scenarioTimes) => ({ dataset: 'My study', commit: 'c1', authorities: ['http://a', 'http://b'], scenarioTimes, parameters: {}, key: 'secret' })

test('all times have a result', async () => {
  answers = { [T1]: { body: rows() }, [T2]: { body: rows() } }
  const [status, answer] = await ask(task(T1, T2))
  expect(status).toBe(200)
  expect(answer).toEqual({
    answer: 'complete',
    text: '2 of 2 scenario times have a result that agrees with the present data.',
    values: [{ name: 'Scenario times', value: '2', unit: null }, { name: 'With a result', value: '2', unit: null },
      { name: 'With a result that does not name its SSH', value: '0', unit: null }],
  })
  expect(requests[0]).toMatchObject({
    path: '/My%20study/sparql',
    parameters: [['commit', 'c1'], ['scenarioTime', T1], ['mas', 'http://a'], ['mas', 'http://b']],
    headers: { 'content-type': 'application/sparql-query', accept: 'application/sparql-results+json', 'cimnemom-calculation': 'secret' },
  })
  expect(requests[0].body).toContain('nmm:uses+ ?ssh')
  expect(requests[1].parameters).toEqual([['commit', 'c1'], ['scenarioTime', T1], ['view', 'files'], ['mas', 'http://a'], ['mas', 'http://b']])
  expect(requests).toHaveLength(4)
})

test('one time has no result', async () => {
  answers = { [T1]: { body: rows() }, [T2]: { body: rows('missing') } }
  expect((await ask(task(T1, T2)))[1]).toMatchObject({ answer: 'missing', text: '1 of 2 scenario times have a result that agrees with the present data.' })
})

test('a result without a voltage is no result', async () => {
  answers = { [T1]: { body: rows() }, [`${T1} files`]: { body: rows('cgmes:file:SV:north') } }
  expect((await ask(task(T1)))[1]).toMatchObject({ answer: 'missing', text: '0 of 1 scenario times have a result that agrees with the present data.' })
  // This is also true for a result that names no SSH.
  answers[T1] = { body: rows('unnamed') }
  expect((await ask(task(T1)))[1].answer).toBe('missing')
})

test('a result that does not name its SSH', async () => {
  answers = { [T1]: { body: rows() }, [T2]: { body: rows('unnamed') } }
  expect((await ask(task(T1, T2)))[1]).toEqual({
    answer: 'unknown',
    text: '1 of 2 scenario times have a result that agrees with the present data. Scenario times with a result that does not name its SSH: 1. Nobody can tell if such a result agrees.',
    values: [{ name: 'Scenario times', value: '2', unit: null }, { name: 'With a result', value: '1', unit: null },
      { name: 'With a result that does not name its SSH', value: '1', unit: null }],
  })
  // A time without a result is more important.
  answers[T1] = { body: rows('missing') }
  expect((await ask(task(T1, T2)))[1].answer).toBe('missing')
  answers = { [T1]: { body: rows('unnamed', 'missing') } }
  expect((await ask(task(T1)))[1].answer).toBe('missing')
})

test('a study without a scenario time has no result', async () => {
  expect((await ask(task()))[1]).toMatchObject({ answer: 'missing', text: '0 of 0 scenario times have a result that agrees with the present data.' })
  expect((await ask({ dataset: 's', commit: 'c1' }))[1].answer).toBe('missing')
  expect(requests).toEqual([])
})

test('a person needs no key and no authorities', async () => {
  answers = { [T1]: { body: rows() } }
  expect((await ask({ dataset: 's', commit: 'c1', scenarioTimes: [T1] }))[0]).toBe(200)
  expect(requests[0].headers).not.toHaveProperty('cimnemom-calculation')
  expect(requests[0].parameters).toEqual([['commit', 'c1'], ['scenarioTime', T1]])
})

test('the module sends the errors of the service on', async () => {
  answers = { [T1]: { status: 403, body: { detail: 'The key permits only one commit.' } }, [T2]: { status: 502, body: '<html>' } }
  expect(await ask(task(T1))).toEqual([403, { detail: 'The key permits only one commit.' }])
  expect(await ask(task(T2))).toEqual([502, { detail: 'The query failed with the status 502.' }])
})

test('the service does not answer', async () => {
  answers = { [T1]: { status: 0 }, [T2]: { body: '<html>' } }
  for (const time of [T1, T2]) {
    const [status, { detail }] = await ask(task(time))
    expect([status, detail]).toEqual([503, expect.stringContaining('The NMM service does not answer: ')])
  }
})

test('an error in the module has a status and a line in the log', async () => {
  const log = vi.spyOn(console, 'error').mockImplementation(() => {})
  answers = { [T1]: { body: { results: {} } } }
  expect(await ask(task(T1))).toEqual([500, { detail: expect.stringContaining('The module has an error: TypeError: ') }])
  expect(log).toHaveBeenCalledWith(expect.any(TypeError))
  log.mockRestore()
})

test('incorrect requests', async () => {
  for (const incorrect of ['{', 'null', '[]', '5', '{"dataset":"s"}', '{"commit":"c1"}']) expect((await ask(incorrect))[0]).toBe(400)
  expect((await ask(task(), '/runs'))[0]).toBe(404)
  expect(await (await fetch(`${address}/description`)).json()).toEqual({ title: 'Result of a power flow', version: '1', functions: ['CHECK'], parameters: [] })
})

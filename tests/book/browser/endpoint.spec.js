import { readFileSync } from 'node:fs'
import { createServer } from 'node:http'
import { fileURLToPath } from 'node:url'
import { expect, test } from '@playwright/test'
import { runSparql } from '../../../src/book/lib/run-sparql.js'
import { parseData } from '../../../src/book/lib/sample-data.js'

// The real book has an HTTPS address. The browser rules for a local endpoint are different from those of an HTTP page.
const ORIGIN = 'https://book.example'
const file = (path) => fileURLToPath(new URL(`../../../dist/book/${path}`, import.meta.url))
const triples = '<urn:mine> a <http://iec.ch/TC57/CIM100#Breaker> ; <http://iec.ch/TC57/CIM100#IdentifiedObject.name> "My breaker" .'
const data = parseData([`<cgmes:model:EQ> { ${triples} }`])
let server, endpoint
const queries = []

/** Answer in the formats of a SPARQL server. */
async function answer(query) {
  const { columns, rows } = await runSparql(query, data)
  if (query.startsWith('CONSTRUCT')) return triples
  const type = { NamedNode: 'uri', Literal: 'literal' }
  const bindings = rows.map((row) => Object.fromEntries(row.flatMap((term, i) => (term ? [[columns[i], { type: type[term.type], value: term.value }]] : []))))
  return JSON.stringify({ head: { vars: columns }, results: { bindings } })
}

test.beforeAll(async () => {
  server = createServer(async (request, response) => {
    let body = ''
    for await (const chunk of request) body += chunk
    response.setHeader('access-control-allow-origin', ORIGIN)
    response.setHeader('access-control-allow-headers', 'content-type')
    if (request.method === 'OPTIONS') return response.end()
    queries.push(body)
    response.end(await answer(body))
  })
  await new Promise((resolve) => server.listen(0, 'localhost', resolve))
  endpoint = `http://localhost:${server.address().port}/ds`
})
test.afterAll(() => server.close())

const example = (page) => page.locator('cim-example').first()

async function open(context, page, name) {
  queries.length = 0
  // Chrome asks the reader for this permission. The other browsers do not know its name.
  if (context.browser().browserType().name() === 'chromium') {
    await context.grantPermissions(['local-network-access'], { origin: ORIGIN })
  }
  await context.route(`${ORIGIN}/**`, (route) => {
    const path = new URL(route.request().url()).pathname.replace('/cimnemom/', '')
    return route.fulfill({ path: file(path) })
  })
  await page.goto(`${ORIGIN}/cimnemom/${name}`)
  await expect(example(page).getByRole('button', { name: 'Run' })).toBeEnabled()
  await example(page).getByRole('button', { name: 'Use my endpoint' }).click()
  await example(page).getByLabel('Address of the SPARQL endpoint').fill(endpoint)
  await example(page).getByRole('button', { name: 'Use', exact: true }).click()
  await expect(example(page).locator('.source')).toHaveText(endpoint)
}

test.describe(() => {
  test.skip(({ browserName }) => browserName === 'webkit', 'Safari blocks a local HTTP endpoint')

  // [itest->req~book-endpoint-browsers~1]
  test('runs a query on a local endpoint and goes back to the sample data', async ({ context, page }) => {
    const other = []
    page.on('request', (request) => { if (!request.url().startsWith(ORIGIN) && !request.url().startsWith(endpoint)) other.push(request.url()) })
    await open(context, page, 'find-the-breakers.html')
    await example(page).locator('textarea').fill('SELECT ?n FROM <cgmes:model:EQ> WHERE { ?b <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?n }')
    await example(page).getByRole('button', { name: 'Run' }).click()
    await expect(example(page).locator('tbody tr')).toHaveText(['My breaker'])
    expect(queries).toHaveLength(1)
    expect(other.filter((url) => !/^(data|blob):/.test(url))).toEqual([])
    await example(page).getByRole('button', { name: 'Use sample data' }).click()
    await example(page).getByRole('button', { name: 'Reset' }).click()
    await example(page).getByRole('button', { name: 'Run' }).click()
    await expect(example(page).locator('tbody tr')).toHaveCount(10)
    expect(queries).toHaveLength(1)
  })

  test('warns before it gets the data for SHACL', async ({ context, page }) => {
    await open(context, page, 'validate-the-breakers.html')
    await example(page).getByRole('button', { name: 'Run' }).click()
    await expect(page.getByRole('alert')).toContainText('2 triples')
    expect(queries.filter((query) => query.startsWith('CONSTRUCT'))).toEqual([])
    await example(page).getByRole('button', { name: 'Get the data and validate' }).click()
    await expect(example(page).locator('tbody tr')).toContainText('urn:mine')
  })
})

test('explains the problem in Safari', async ({ browserName, context, page }) => {
  test.skip(browserName !== 'webkit', 'Only Safari blocks a local HTTP endpoint')
  await open(context, page, 'find-the-breakers.html')
  await example(page).getByRole('button', { name: 'Run' }).click()
  await expect(page.getByRole('alert')).toContainText('Use Chrome, Edge or Firefox')
  await expect(page.getByRole('alert')).toContainText(endpoint)
  expect(queries).toEqual([])
})

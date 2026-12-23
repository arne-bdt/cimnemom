import { expect, test } from '@playwright/test'

test.beforeEach(async ({ page }) => {
  await page.goto('find-the-breakers.html')
  await expect(page.getByRole('button', { name: 'Run' })).toBeEnabled()
})
const run = (page) => page.getByRole('button', { name: 'Run' }).click()
const rows = (page) => page.locator('cim-example tbody tr')

// [itest->req~book-browsers~1]
test('runs, changes and resets an example', async ({ page }) => {
  const editor = page.locator('cim-example textarea')
  const initial = await editor.inputValue()
  await run(page)
  await expect(rows(page)).toHaveText(['NorthBreaker 1false', 'NorthBreaker 2true', 'SouthBreaker 3–'])
  await editor.fill('SELECT ?s WHERE { ?s a <http://iec.ch/TC57/CIM100#Substation> } ORDER BY ?s')
  await run(page)
  await expect(rows(page)).toHaveText(['ex:north', 'ex:south'])
  await page.getByRole('button', { name: 'Reset' }).click()
  await expect(editor).toHaveValue(initial)
})

test('shows the cause of an error next to the example', async ({ page }) => {
  await page.locator('cim-example textarea').fill('SELECT ?s WHERE {')
  await run(page)
  await expect(page.locator('cim-example').getByRole('alert')).toContainText('syntax error')
})

test('does not overwrite text while an example loads', async ({ page }) => {
  await page.route('**/examples/*', async (route) => {
    await new Promise((done) => setTimeout(done, 1000))
    await route.continue()
  })
  await page.reload({ waitUntil: 'commit' })
  await page.locator('cim-example textarea').fill('SELECT ?s WHERE {')
  await expect(page.getByRole('button', { name: 'Run' })).toBeEnabled()
  await expect(page.locator('cim-example textarea')).toHaveValue('SELECT ?s WHERE {')
})

// [itest->req~book-time-limit~2]
test('stops a slow query and stays usable', async ({ page }) => {
  const triples = Array.from('abcdefgh', (v) => `?${v} ?${v}1 ?${v}2 .`).join(' ')
  await page.locator('cim-example textarea').fill(`SELECT (COUNT(*) AS ?n) WHERE { ${triples} }`)
  await run(page)
  await expect(page.locator('cim-example').getByRole('alert')).toContainText('5 seconds', { timeout: 10_000 })
  await page.getByRole('button', { name: 'Reset' }).click()
  await run(page)
  await expect(rows(page)).toHaveCount(3)
})

test('sends requests only to the address of the book', async ({ page, baseURL }) => {
  const requests = []
  page.on('request', (request) => requests.push(request.url()))
  await page.reload()
  await expect(page.getByRole('button', { name: 'Run' })).toBeEnabled()
  await run(page)
  await expect(rows(page)).toHaveCount(3)
  expect(requests.filter((url) => !url.startsWith(new URL(baseURL).origin) && !/^(data|blob):/.test(url))).toEqual([])
})

// [itest->req~book-browsers~1]
test('runs a SHACL example', async ({ page }) => {
  await page.goto('validate-the-breakers.html')
  await run(page)
  await expect(rows(page)).toHaveCount(1)
  await expect(rows(page)).toContainText('ex:breaker-3')
})

// [itest->req~book-shacl-time-limit~1]
test('stops a slow SHACL example after 30 seconds', async ({ page }) => {
  test.setTimeout(60_000)
  await page.goto('validate-the-breakers.html')
  const triples = Array.from('abcdefgh', (v) => `?${v} ?${v}1 ?${v}2 .`).join(' ')
  // The filter needs all variables, thus the engine cannot make the query simpler.
  const all = Array.from('abcdefgh', (v) => `STR(?${v})`).join(', ')
  await page.locator('cim-example textarea').fill(`PREFIX sh: <http://www.w3.org/ns/shacl#>
    <urn:s> a sh:NodeShape ; sh:targetClass <http://iec.ch/TC57/CIM100#Breaker> ;
    sh:sparql [ sh:select "SELECT $this WHERE { $this a ?t . ${triples} FILTER (CONCAT(${all}) = 'x') }" ] .`)
  const start = Date.now()
  await run(page)
  await expect(page.locator('cim-example').getByRole('alert')).toContainText('30 seconds', { timeout: 40_000 })
  expect(Date.now() - start).toBeGreaterThan(29_000)
})

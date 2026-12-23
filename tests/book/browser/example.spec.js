import { expect, test } from '@playwright/test'

test.beforeEach(async ({ page }) => {
  await page.goto('find-the-breakers.html')
  await expect(page.getByRole('button', { name: 'Run' })).toBeEnabled()
})
const run = (page) => page.getByRole('button', { name: 'Run' }).click()
const rows = (page) => page.locator('cim-example tbody tr')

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

import { expect, test } from '@playwright/test'

test.beforeEach(async ({ page }) => {
  await page.goto('find-the-breakers.html')
  await expect(button(page, 'Run')).toBeEnabled()
})
// A page can have more than one example. The tests use the example with this file.
const example = (page) => page.locator(page.url().includes('validate') ? '[src="breaker-shape.ttl"]' : '[src="breakers.rq"]')
const button = (page, name) => example(page).getByRole('button', { name })
const run = (page) => button(page, 'Run').click()
const rows = (page) => example(page).locator('tbody tr')

// [itest->req~book-browsers~1]
test('runs, changes and resets an example', async ({ page }) => {
  const editor = example(page).locator('textarea')
  const initial = await editor.inputValue()
  await expect(example(page).getByLabel('Graphs to validate')).toBeHidden()
  await run(page)
  await expect(rows(page)).toHaveCount(10)
  await expect(rows(page).last()).toHaveText('STORFORS AT131AT131_G1-Sfalse')
  await editor.fill('SELECT ?s FROM <cgmes:model:EQ> WHERE { ?s <http://iec.ch/TC57/CIM100#IdentifiedObject.name> "HAMMARVATTNET ST3" }')
  await run(page)
  await expect(rows(page)).toHaveText(['uuid:090b0ce5-64cc-4cd5-a0b6-e81bb3ba6ba5'])
  await button(page, 'Reset').click()
  await expect(editor).toHaveValue(initial)
})

test('shows the cause of an error next to the example', async ({ page }) => {
  await example(page).locator('textarea').fill('SELECT ?s WHERE {')
  await run(page)
  await expect(example(page).getByRole('alert')).toContainText('syntax error')
})

test('does not overwrite text while an example loads', async ({ page }) => {
  await page.route('**/examples/*', async (route) => {
    await new Promise((done) => setTimeout(done, 1000))
    await route.continue()
  })
  await page.reload({ waitUntil: 'commit' })
  await example(page).locator('textarea').fill('SELECT ?s WHERE {')
  await expect(button(page, 'Run')).toBeEnabled()
  await expect(example(page).locator('textarea')).toHaveValue('SELECT ?s WHERE {')
})

// [itest->req~book-time-limit~3]
test('stops a slow query and stays usable', async ({ page }) => {
  const triples = Array.from('abcdefgh', (v) => `?${v} ?${v}1 ?${v}2 .`).join(' ')
  await example(page).locator('textarea').fill(`SELECT (COUNT(*) AS ?n) FROM <cgmes:model:EQ> WHERE { ${triples} }`)
  await run(page)
  await expect(example(page).getByRole('alert')).toContainText('5 seconds')
  await button(page, 'Reset').click()
  await run(page)
  await expect(rows(page)).toHaveCount(10)
})

test('sends requests only to the address of the book', async ({ page, baseURL }) => {
  const requests = []
  page.on('request', (request) => requests.push(request.url()))
  await page.reload()
  await expect(button(page, 'Run')).toBeEnabled()
  await run(page)
  await expect(rows(page)).toHaveCount(10)
  expect(requests.filter((url) => !url.startsWith(new URL(baseURL).origin) && !/^(data|blob):/.test(url))).toEqual([])
})

// [itest->req~book-browsers~1]
test('runs a SHACL example', async ({ page }) => {
  await page.goto('validate-the-breakers.html')
  await run(page)
  await expect(example(page).locator('.conforms')).toBeVisible()
  await example(page).getByLabel('Graphs to validate').fill('cgmes:model:EQ')
  await run(page)
  await expect(rows(page)).toHaveCount(100)
  await expect(rows(page).first()).toContainText('cim:Switch.open')
})

// [itest->req~book-shacl-time-limit~2]
test('stops a slow SHACL example after 30 seconds', async ({ page }) => {
  test.setTimeout(120_000)
  await page.goto('validate-the-breakers.html')
  const triples = Array.from('abcdefgh', (v) => `?${v} ?${v}1 ?${v}2 .`).join(' ')
  // The filter needs all variables, thus the engine cannot make the query simpler.
  const all = Array.from('abcdefgh', (v) => `STR(?${v})`).join(', ')
  await example(page).locator('textarea').fill(`PREFIX sh: <http://www.w3.org/ns/shacl#>
    <urn:s> a sh:NodeShape ; sh:targetClass <http://iec.ch/TC57/CIM100#Breaker> ;
    sh:sparql [ sh:select "SELECT $this WHERE { $this a ?t . ${triples} FILTER (CONCAT(${all}) = 'x') }" ] .`)
  const start = Date.now()
  await run(page)
  await expect(example(page).getByRole('alert')).toContainText('30 seconds', { timeout: 60_000 })
  expect(Date.now() - start).toBeGreaterThan(29_000)
})

// Each part tests other pages, thus the browser tests them at the same time.
const PARTS = 6
for (let part = 0; part < PARTS; part++) {
  test(`runs each example of the book, part ${part + 1} of ${PARTS}`, async ({ page }) => {
    test.setTimeout(240_000)
    // On GitHub, each example must give its result before the limit of the book, which is 5 seconds. Other work on your computer must not stop it.
    if (!process.env.CI) {
      await page.addInitScript(() => {
        const start = window.setTimeout
        window.setTimeout = (action, time, ...values) => start(action, time === 5000 ? 25_000 : time, ...values)
      })
    }
    await page.goto('')
    const pages = await page.locator('.VPSidebar a').evaluateAll((links) => links.map((link) => link.href))
    expect(pages.length).toBeGreaterThan(20)
    for (const url of pages.filter((_, i) => i % PARTS === part)) {
      await page.goto(url)
      for (const item of await page.locator('cim-example').all()) {
        await item.getByRole('button', { name: 'Run' }).click()
        await expect(item.locator('table, .conforms, .count').first(), `${url} ${await item.getAttribute('src')}`).toBeVisible()
      }
    }
  })
}

test('shows the colors exactly below the text, also after a change and in a narrow window', async ({ page }) => {
  const editor = example(page).locator('textarea')
  const layer = example(page).locator('.editor pre')
  await expect(layer.locator('.keyword').first()).toHaveText('PREFIX')
  await editor.fill(`SELECT ?name\n${'# a long line '.repeat(30)}\n${'\n'.repeat(40)}ASK`)
  await expect(layer.locator('.keyword').last()).toHaveText('ASK')
  await page.setViewportSize({ width: 400, height: 700 })
  // At the end of the text, the scroll bars of the field have the largest effect.
  const { layer: found, field } = await example(page).locator('.editor').evaluate(async (editor) => {
    const [pre, text] = editor.children
    text.scrollTo(text.scrollWidth, text.scrollHeight)
    await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)))
    const font = (node) => ['fontSize', 'lineHeight', 'fontFamily', 'letterSpacing', 'tabSize', 'whiteSpace'].map((name) => getComputedStyle(node)[name])
    const [code, box] = [pre.firstElementChild, text].map((node) => node.getBoundingClientRect())
    return {
      layer: { left: Math.round(code.left), top: Math.round(code.top), font: font(pre.firstElementChild) },
      field: { left: Math.round(box.left + 16 - text.scrollLeft), top: Math.round(box.top + 16 - text.scrollTop), font: font(text), moved: [text.scrollLeft, text.scrollTop] },
    }
  })
  const { moved, ...expected } = field
  expect(Math.min(...moved)).toBeGreaterThan(100)
  expect(found).toEqual(expected)
})

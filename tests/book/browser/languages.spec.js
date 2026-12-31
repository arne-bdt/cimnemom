import { expect, test } from '@playwright/test'
import { LANGUAGES } from '../../../src/book/.vitepress/translations.js'
import { TEXTS } from '../../../src/book/lib/texts/index.js'

const SITE = 'https://arne-bdt.github.io/cimnemom/'
const menu = (page) => page.locator('.VPNavBarTranslations')
const issue = (address) => `https://github.com/arne-bdt/cimnemom/issues/new?title=${encodeURIComponent(`Book: ${SITE}${address}`)}`

// [itest->dsn~book-remarks~1]
test('changes the language and keeps the page and the position', async ({ page }) => {
  await page.setViewportSize({ width: 1400, height: 800 })
  await page.goto('terms.html#what-stays-in-english')
  await expect(page.locator('html')).toHaveAttribute('lang', 'en')
  await expect(page.locator('.translation-note')).toHaveCount(0)
  await expect(page.locator('.remark a')).toHaveAttribute('href', issue('terms.html'))
  let current = 'en'
  for (const language of LANGUAGES) {
    await menu(page).getByRole('button', { name: TEXTS[current].theme.langMenuLabel }).hover()
    await menu(page).getByRole('link', { name: TEXTS[language].label }).click()
    await expect(page).toHaveURL(new RegExp(`/cimnemom/${language}/terms\\.html#what-stays-in-english$`))
    await expect(page.locator('html')).toHaveAttribute('lang', language)
    await expect(page.locator('.VPSidebar')).toContainText(TEXTS[language].pages.terms)
    await expect(page.locator('.translation-note')).toContainText(TEXTS[language].note.translated)
    await expect(page.locator('.remark')).toHaveCount(0)
    await expect(page.locator('.translation-note a').last()).toHaveAttribute('href', issue(`${language}/terms.html`))
    await expect(page.locator('.VPNavBarSearch button')).toContainText(TEXTS[language].search.button.buttonText)
    current = language
  }
  await page.locator('.translation-note a').first().click()
  await expect(page).toHaveURL(/\/cimnemom\/terms\.html$/)
})

test('shows and filters the terms', async ({ page }) => {
  await page.goto('de/terms.html')
  const rows = page.locator('.term-table tbody tr')
  const all = await rows.count()
  expect(all).toBeGreaterThan(5)
  // The table is a part of the HTML file. The filter operates only after Vue started.
  await page.waitForFunction(() => document.querySelector('#app').__vue_app__)
  await page.getByLabel('Begriffe filtern').fill('trennschalter')
  await expect(rows.first()).toContainText(/trennschalter/i)
  expect(await rows.count()).toBeLessThan(all)
  await page.getByLabel('Begriffe filtern').fill('xyzxyz')
  await expect(page.locator('.term-table')).toContainText(TEXTS.de.termTable.none)
})

test('has no dead links in the sidebar of each language', async ({ page, request }) => {
  for (const language of LANGUAGES) {
    await page.goto(`${language}/terms.html`)
    const links = await page.locator('.VPSidebar a, .VPNavBarTitle a').evaluateAll((items) => items.map((item) => item.href))
    expect(links.length).toBeGreaterThan(20)
    for (const link of links) expect((await request.get(link)).status(), link).toBe(200)
  }
})

// [itest->req~book-browsers~1]
for (const language of LANGUAGES) {
  test(`runs an example in the language ${language}`, async ({ page }) => {
    await page.goto(`${language}/find-the-breakers.html`)
    const example = page.locator('[src="breakers.rq"]')
    await example.getByRole('button', { name: TEXTS[language].example.run }).click()
    await expect(example.locator('tbody tr')).toHaveCount(10)
    await expect(example.locator('.count')).toHaveText(TEXTS[language].example.rows.other.replace('{count}', '10'))
  })
}

const WORDS = { de: 'Leistungsschalter', nl: 'vermogensschakelaar', fr: 'disjoncteur' }

for (const language of LANGUAGES) {
  test(`searches only the pages of the language ${language}`, async ({ page }) => {
    await page.goto(`${language}/terms.html`)
    await page.locator('.VPNavBarSearch button').click()
    const search = page.locator('.VPLocalSearchBox')
    await search.locator('input').fill(WORDS[language])
    await expect(search.locator('.result').first()).toContainText(new RegExp(WORDS[language], 'i'))
    const links = await search.locator('a.result').evaluateAll((items) => items.map((item) => new URL(item.href).pathname))
    for (const link of links) expect(link).toContain(`/cimnemom/${language}/`)
    await search.locator('a.result').first().click()
    await expect(page).toHaveURL(new RegExp(`/cimnemom/${language}/`))
    await expect(search).toHaveCount(0)
    await page.locator('.VPNavBarSearch button').click()
    await search.locator('input').fill('xyzxyz')
    await expect(search).toContainText(TEXTS[language].search.modal.noResultsText)
  })

  test(`fits on a small screen in the language ${language}`, async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 })
    for (const name of ['', 'validity.html', 'terms.html', 'abbreviations.html', 'work-with-cimnemom.html']) {
      await page.goto(`${language}/${name}`)
      await expect(page.locator('.translation-note')).toBeVisible()
      expect(await page.evaluate(() => document.documentElement.scrollWidth), name).toBeLessThanOrEqual(390)
    }
  })
}

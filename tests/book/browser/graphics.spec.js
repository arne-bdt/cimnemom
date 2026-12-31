import { expect, test } from '@playwright/test'
import { CL1, HAMMARVATTNET, STORFORS } from '../../../src/book/lib/grid-facts.js'
import { counted, formatNumber, TEXTS } from '../../../src/book/lib/texts/index.js'

const addressOf = (language, page) => `${language === 'en' ? '' : `${language}/`}${page}.html`
const graphic = (page) => page.locator('.book-graphic')
const node = (page, name) => page.locator('.book-graphic li', { hasText: name })
const control = (page, name) => page.getByRole('button', { name: new RegExp(`^AT131_${name},`) })
/** The graphic is a part of the HTML file. It operates only after Vue started. */
async function openBusFinder(page, language = 'en') {
  await page.goto(addressOf(language, 'topology'))
  await page.waitForFunction(() => document.querySelector('#app').__vue_app__)
}

for (const language of Object.keys(TEXTS)) {
  const texts = TEXTS[language]
  const number = (value) => formatNumber(language, value)
  // Each page, its texts, and the texts that must be visible in the drawing.
  const GRAPHICS = [
    ['switch-state', texts.storfors, ['AL7-C130-F', `${number(STORFORS.voltage)} kV`, `${number(STORFORS.power)} MW`, texts.storfors.noVoltage]],
    ['topology', texts.busFinder, ['AT131_AC130-S', '$BUS_825', texts.busFinder.hint, texts.busFinder.reset]],
    ['terminals', texts.plugs, ['ST3_A10_HAMMARVA', '$BUS_1531', texts.plugs.terminal, texts.plugs.load]],
    ['exchange', texts.sheets, [`${number(HAMMARVATTNET.load)} MW`, texts.sheets.EQ.content, texts.sheets.SV.age]],
    ['power-flow', texts.downhill, [CL1.from, `${number(CL1.losses)} MW`, texts.downhill.zero]],
  ]
  // [itest->dsn~book-graphics~1]
  test(`shows each graphic in the language ${language}`, async ({ page }) => {
    for (const width of [1440, 768, 375]) {
      await page.setViewportSize({ width, height: 900 })
      for (const [name, { label, caption }, parts] of GRAPHICS) {
        await page.goto(addressOf(language, name))
        await expect(graphic(page)).toHaveCount(1)
        const drawing = graphic(page).locator('svg')
        const start = label.split('{')[0]
        expect((await drawing.getAttribute('aria-label')).slice(0, start.length)).toBe(start)
        expect(await drawing.getAttribute('aria-label')).not.toContain('{')
        await expect(graphic(page).locator('figcaption')).toContainText(caption.split(/[{<]/)[0].trim())
        const content = (await graphic(page).textContent()).replace(/\s+/g, ' ')
        for (const part of parts) expect(content, `${name} at ${width}`).toContain(part.replace('AT131_AC130-S', 'AC130-S').replace(/\s+/g, ' '))
        // Nothing is wider than the page, and no word is outside of its drawing.
        const { box, words } = await drawing.evaluate((svg) => {
          const place = (element) => { const { left, right, top, bottom } = element.getBoundingClientRect(); return { left, right, top, bottom } }
          return { box: place(svg), words: [...svg.querySelectorAll('text')].map((text) => ({ text: text.textContent, ...place(text) })) }
        })
        expect(box.left).toBeGreaterThanOrEqual(0)
        expect(box.right).toBeLessThanOrEqual(width)
        expect(words.filter((word) => word.left < box.left - 1 || word.right > box.right + 1 || word.top < box.top - 1 || word.bottom > box.bottom + 1), `${name} at ${width}`).toEqual([])
      }
    }
  })

  test(`moves nothing when the reader operates a switch in the language ${language}`, async ({ page }) => {
    await page.setViewportSize({ width: 375, height: 800 })
    await openBusFinder(page, language)
    const height = () => graphic(page).evaluate((element) => element.getBoundingClientRect().height)
    const before = await height()
    for (const [name, count] of [['AC130-S', 1], ['AL7-S', 2], ['AL7-F1', 3]]) {
      await control(page, name).click()
      await expect(graphic(page).locator('strong')).toContainText(counted(language, texts.busFinder.buses, count))
      expect(await height()).toBe(before)
    }
  })
}

// [itest->dsn~book-bus-finder~1]
test('finds the buses with the mouse and with the keyboard', async ({ page }) => {
  await openBusFinder(page)
  const result = graphic(page).locator('[aria-live]')
  await expect(result).toContainText('12 nodes, 2 buses')
  await expect(node(page, 'Bus 2')).toHaveText('Bus 2: AT131_C130_STORF')
  await expect(control(page, 'AC130-S')).toHaveAccessibleName('AT131_AC130-S, breaker, open')
  await control(page, 'AC130-S').click()
  await expect(result).toContainText('12 nodes, 1 bus')
  await expect(result).toContainText('AT131_AC130-S is closed.')
  await expect(control(page, 'AC130-S')).toHaveAccessibleName('AT131_AC130-S, breaker, closed')
  await expect(node(page, 'Bus 2')).toHaveCount(0)

  await control(page, 'AL7-S').focus()
  await page.keyboard.press('Enter')
  // Line AL7 still has its two other nodes, and no connection to the busbars.
  await expect(node(page, 'Bus 2')).toHaveText('Bus 2: $BUS_476, $BUS_155')
  await page.keyboard.press('Space')
  await expect(control(page, 'AL7-S')).toBeFocused()
  await expect(result).toContainText('AT131_AL7-S is closed.')
  await expect(result).toContainText('12 nodes, 1 bus')

  await graphic(page).getByRole('button', { name: 'Reset' }).click()
  await expect(result).toContainText('12 nodes, 2 buses')
  await expect(result).toContainText('Start with')
})

test('finds the buses with a finger, and needs no button on paper', async ({ browser, baseURL }) => {
  const context = await browser.newContext({ baseURL, hasTouch: true, viewport: { width: 375, height: 800 } })
  const page = await context.newPage()
  await openBusFinder(page)
  await control(page, 'AC130-S').tap()
  await expect(graphic(page).locator('strong')).toHaveText('12 nodes, 1 bus')
  await page.emulateMedia({ media: 'print' })
  await expect(graphic(page).getByRole('button', { name: 'Reset' })).toBeHidden()
  await expect(graphic(page).locator('svg')).toBeVisible()
  await context.close()
})

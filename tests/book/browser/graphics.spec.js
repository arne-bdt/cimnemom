import { expect, test } from '@playwright/test'
import { CL1, HAMMARVATTNET, STORFORS } from '../../../src/book/lib/grid-facts.js'
import { counted, formatNumber, TEXTS } from '../../../src/book/lib/texts/index.js'
import { busesOf, NODES, SWITCHES } from '../../../src/book/lib/topology.js'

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

  test(`keeps the values on the sheets away from the drawing in the language ${language}`, async ({ page }) => {
    for (const width of [1440, 768, 375]) {
      await page.setViewportSize({ width, height: 900 })
      await page.goto(addressOf(language, 'exchange'))
      const { values, collisions } = await graphic(page).locator('svg').evaluate((svg) => {
        /** The points of a line on the screen. */
        const pointsOf = (path) => Array.from({ length: 301 }, (_, i) => path.getPointAtLength((path.getTotalLength() * i) / 300).matrixTransform(path.getScreenCTM()))
        /** The place on the screen without the width of the outline. Firefox includes the outline in getBoundingClientRect. */
        const boxOf = (shape) => {
          const { x, y, width, height } = shape.getBBox()
          const [from, to] = [[x, y], [x + width, y + height]].map((point) => new DOMPoint(...point).matrixTransform(shape.getScreenCTM()))
          return { left: from.x, top: from.y, right: to.x, bottom: to.y, height: to.y - from.y }
        }
        const values = [...svg.querySelectorAll('text.value')]
        const collisions = []
        for (const value of values) {
          const box = boxOf(value)
          // The box of a text also contains the space for letters such as "g" and "É".
          const [top, bottom] = [box.top + box.height * 0.2, box.bottom - box.height * 0.2]
          const meets = (other) => other.left < box.right && other.right > box.left && other.top < bottom && other.bottom > top
          const crosses = (path) => pointsOf(path).some(({ x, y }) => x > box.left && x < box.right && y > top && y < bottom)
          const sheet = value.closest('g')
          const found = [
            ...[...values, ...sheet.querySelectorAll('rect, circle, .load')].filter((other) => other !== value && meets(boxOf(other))),
            ...[...sheet.querySelectorAll('.sheet, .bar, .flow'), ...svg.querySelectorAll('.needle')].filter(crosses),
          ]
          collisions.push(...found.map((other) => `${value.textContent}: ${other.getAttribute('class')} ${other.textContent}`))
        }
        return { values: values.length, collisions }
      })
      expect(values).toBe(5)
      expect(collisions, `at ${width}`).toEqual([])
      // The words beside the sheets do not leave the graphic.
      expect(await graphic(page).evaluate((element) => element.scrollWidth - element.clientWidth)).toBe(0)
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

// The drawing finds the place of a switch or a node only by its number in the list. Thus this test reads the lines of the drawing.
// [itest->dsn~book-graphics~1]
test('connects the switches of Storfors as the data does', async ({ page }) => {
  await openBusFinder(page)
  const drawn = await graphic(page).locator('svg').evaluate((svg) => {
    const NEAR = 3
    const near = (path, [x, y]) => {
      const length = path.getTotalLength()
      return Array.from({ length: Math.ceil(length) + 1 }, (_, i) => path.getPointAtLength(Math.min(i, length))).some((point) => Math.hypot(point.x - x, point.y - y) < NEAR)
    }
    const centerOf = (shape) => { const { x, y, width, height } = shape.getBBox(); return [x + width / 2, y + height / 2] }
    const symbols = [...svg.querySelectorAll('[role=button]')].map((group) => {
      const shape = group.querySelector('.open, .closed')
      return { name: group.getAttribute('aria-label').split(',')[0], text: group.querySelector('text').textContent, breaker: shape.tagName === 'rect', open: shape.matches('.open'), center: centerOf(shape) }
    })
    const wires = [...svg.querySelectorAll('.wire[data-node]')]
    const bars = [...svg.querySelectorAll('.bar')]
    const labels = [...svg.querySelectorAll(':scope > text')].map((text) => ({ text: text.textContent, box: text.getBBox() }))
    const windings = [...svg.querySelectorAll(':scope > .device')].map((shape) => ({ x: centerOf(shape)[0], top: shape.getBBox().y }))
    return {
      symbols: symbols.map(({ center, ...symbol }) => symbol),
      nodes: wires.map((wire) => {
        const { node } = wire.dataset
        const circle = [...svg.querySelectorAll('.node')].find((group) => group.querySelector('title').textContent === node)
        const center = centerOf(circle.querySelector('circle'))
        const bar = bars.find((path) => path.dataset.node === node)
        const box = wire.getBBox()
        // A line leaves the station at the left end of its wire, below busbar C130.
        const end = [box.x, box.y + box.height]
        const leaves = !bar && near(wire, end) && end[1] > bars[1].getBBox().y + 10
        return {
          node, bus: Number(circle.querySelector('text').textContent),
          switches: symbols.filter((symbol) => near(wire, symbol.center)).map(({ name }) => name).sort(),
          marked: near(bar ?? wire, center),
          // The end of the wire has the name of a line beside it, or a transformer below it.
          outside: leaves ? labels.find(({ box: text }) => text.x > end[0] && text.x < end[0] + 12 && Math.abs(text.y + text.height / 2 - end[1]) < 8)?.text
            ?? (windings.some(({ x, top }) => Math.abs(x - end[0]) < NEAR && Math.abs(top - end[1]) < NEAR) ? 'transformer' : 'nothing') : undefined,
          bar: bar && labels.find(({ text, box: { y, height } }) => Math.abs(y + height / 2 - bar.getBBox().y) < 25 && /^[AC]130$/.test(text))?.text,
        }
      }),
    }
  })
  const byName = (a, b) => a.name.localeCompare(b.name)
  expect(drawn.symbols.toSorted(byName)).toEqual(SWITCHES.map(({ name, breaker, open }) => ({ name, text: name.replace('AT131_', ''), breaker, open })).toSorted(byName))
  const buses = busesOf(NODES, SWITCHES)
  // tests/book/graphics.test.js compares the same equipment with the data.
  const outside = { $BUS_155: 'AL7', $BUS_157: 'AL8', $BUS_89: 'transformer' }
  const bars = { AT131_A130_STORF: 'A130', AT131_C130_STORF: 'C130' }
  expect(drawn.nodes).toEqual(NODES.map((name) => ({
    node: name, bus: buses.get(name), switches: SWITCHES.filter(({ nodes }) => nodes.includes(name)).map((item) => item.name).sort(), marked: true, outside: outside[name], bar: bars[name] })))
})

// [itest->dsn~book-bus-finder~1]
test('finds the buses with the mouse and with the keyboard', async ({ page }) => {
  await openBusFinder(page)
  const result = graphic(page).locator('[aria-live]')
  await expect(result).toContainText('12 nodes, 2 buses')
  await expect(node(page, 'Bus 2')).toHaveText('Bus 2: AT131_C130_STORF')
  await expect(control(page, 'AC130-S')).toHaveAccessibleName('AT131_AC130-S, breaker, open')
  await control(page, 'AC130-S').click()
  await expect(result).toContainText('12 nodes, 1 bus')
  await expect(result).toContainText(/(?<!_)AC130-S is closed\./)
  await expect(control(page, 'AC130-S')).toHaveAccessibleName('AT131_AC130-S, breaker, closed')
  await expect(node(page, 'Bus 2')).toHaveCount(0)

  await control(page, 'AL7-S').focus()
  await page.keyboard.press('Enter')
  // Line AL7 still has its two other nodes, and no connection to the busbars.
  await expect(node(page, 'Bus 2')).toHaveText('Bus 2: $BUS_476, $BUS_155')
  await page.keyboard.press('Space')
  await expect(control(page, 'AL7-S')).toBeFocused()
  await expect(result).toContainText(/(?<!_)AL7-S is closed\./)
  await expect(result).toContainText('12 nodes, 1 bus')

  // A held key operates the switch only once.
  for (let i = 0; i < 4; i++) await page.keyboard.down('Space')
  await page.keyboard.up('Space')
  await expect(result).toContainText('AL7-S is open.')
  for (let i = 0; i < 3; i++) await page.keyboard.down('Enter')
  await page.keyboard.up('Enter')
  await expect(result).toContainText('AL7-S is closed.')

  // Two quick clicks select no text.
  await control(page, 'AC130-S').locator('text').dblclick()
  expect(await page.evaluate(() => getSelection().toString())).toBe('')
  // A node shows its name under the mouse.
  const place = await graphic(page).locator('.node', { hasText: '$BUS_477' }).locator('circle').boundingBox()
  expect(await page.evaluate(([x, y]) => document.elementFromPoint(x, y).closest('.node')?.querySelector('title').textContent, [place.x + place.width / 2, place.y + place.height / 2])).toBe('$BUS_477')

  await graphic(page).getByRole('button', { name: 'Reset' }).click()
  await expect(result).toContainText('12 nodes, 2 buses')
  await expect(result).toContainText('Start with')
})

test('gives each of the first six buses a different color', async ({ page }) => {
  // The colors then change immediately.
  await page.emulateMedia({ reducedMotion: 'reduce' })
  await openBusFinder(page)
  for (const name of ['AL7-F1', 'AL7-S', 'AL8-S', 'G1-S', 'AC130-A-F', 'G1-F1']) await control(page, name).click()
  await expect(graphic(page).locator('strong')).toHaveText('12 nodes, 8 buses')
  const styles = await graphic(page).locator('.wire[data-node]').evaluateAll((wires) => [...new Set(wires.map((wire) => { const { stroke, strokeDasharray } = getComputedStyle(wire); return `${stroke} ${strokeDasharray}` }))])
  // The other buses have the same grey dots, and their numbers tell them apart.
  expect(styles).toHaveLength(7)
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

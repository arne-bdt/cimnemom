import { test as base, expect } from '@playwright/test'
import { person } from './person.js'

/** Each person has an own browser. A test fails if a page writes an error into its console. The pages tell the errors 400 and 409 to the person. */
export const test = base.extend({
  address: [async ({}, use) => use(process.env.CIMNEMOM), { option: true }],
  ada: async ({ address }, use) => use(person(address, 'Ada')),
  /** open(name, path, settings of the browser) */
  open: async ({ browser, address }, use) => {
    const contexts = []
    const errors = []
    await use(async (name, path = '', settings = {}) => {
      const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, ...settings })
      contexts.push(context)
      if (name) await context.addCookies([{ name: 'user', value: name, url: address }])
      const page = await context.newPage()
      page.on('console', (message) => { if (message.type() === 'error' && !/status of 4(00|09)/.test(message.text())) errors.push(`${message.text()} ${message.location().url}`) })
      page.on('pageerror', (error) => errors.push(error.message))
      await page.goto(`${address}/#/${path}`)
      return page
    })
    await Promise.all(contexts.map((context) => context.close()))
    expect(errors).toEqual([])
  },
})
export { expect }

/** Problems for people who need a keyboard, a screen reader or a good contrast. An empty list is correct. */
export const problems = (page) => page.evaluate(() => {
  const canvas = Object.assign(document.createElement('canvas'), { width: 1, height: 1 }).getContext('2d', { willReadFrequently: true })
  const rgba = (color) => { canvas.clearRect(0, 0, 1, 1); canvas.fillStyle = color; canvas.fillRect(0, 0, 1, 1); return [...canvas.getImageData(0, 0, 1, 1).data] }
  const over = ([r, g, b, a], back) => [r, g, b].map((part, i) => part * a / 255 + back[i] * (1 - a / 255))
  const light = (rgb) => rgb.map((part) => part / 255).map((part) => part <= 0.04045 ? part / 12.92 : ((part + 0.055) / 1.055) ** 2.4).reduce((sum, part, i) => sum + part * [0.2126, 0.7152, 0.0722][i], 0)
  const backOf = (element) => element ? over(rgba(getComputedStyle(element).backgroundColor), backOf(element.parentElement)) : [255, 255, 255]
  const isVisible = (element) => element.checkVisibility({ opacityProperty: true, visibilityProperty: true }) && !element.closest('.hidden, .hidden-heads, title, :disabled')
  const found = []

  for (const element of document.querySelectorAll('body *')) {
    const words = [...element.childNodes].filter(({ nodeType }) => nodeType === Node.TEXT_NODE).map(({ data }) => data.trim()).join('')
    if (!words || !isVisible(element)) continue
    const back = backOf(element)
    const style = getComputedStyle(element)
    const [low, high] = [light(back), light(over(rgba(element instanceof SVGElement ? style.fill : style.color), back))].sort((a, b) => a - b)
    const contrast = (high + 0.05) / (low + 0.05)
    if (contrast < 4.5) found.push(`The contrast of “${words}” is ${contrast.toFixed(1)}`)
  }
  for (const element of document.querySelectorAll('a, button, input, select')) {
    const name = element.getAttribute('aria-label') || element.textContent.trim() || [...element.labels ?? []].map((label) => label.textContent.trim()).join('')
    if (isVisible(element) && !name) found.push(`No name: ${element.outerHTML.slice(0, 120)}`)
  }
  const wide = document.documentElement.scrollWidth - document.documentElement.clientWidth
  if (wide > 0) found.push(`The page is ${wide} px wider than the screen`)
  if (document.querySelectorAll('h1, h2').length === 0) found.push('No heading')
  return found
})

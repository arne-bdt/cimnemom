import { readFileSync, readdirSync } from 'node:fs'
import { describe, expect, it } from 'vitest'

const root = new URL('../../src/ui/', import.meta.url)
const read = (path) => readFileSync(new URL(path, root), 'utf8')
const files = ['style.css', ...['parts', 'packages/drawing', 'packages/map'].flatMap((folder) => readdirSync(new URL(folder, root)).filter((name) => name.endsWith('.css')).map((name) => `${folder}/${name}`))]

const channels = (color) => (color.length === 4 ? [...color.slice(1)].map((digit) => digit + digit) : color.slice(1).match(/../g)).map((part) => Number.parseInt(part, 16))
const light = (rgb) => rgb.map((value) => value / 255).map((value) => value <= 0.04045 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4).reduce((sum, value, i) => sum + value * [0.2126, 0.7152, 0.0722][i], 0)
const contrast = (one, other) => { const [high, low] = [light(one), light(other)].sort((a, b) => b - a); return (high + 0.05) / (low + 0.05) }
const mix = (one, other, share) => one.map((value, i) => value * share + other[i] * (1 - share))

// [utest->dsn~ui-text~1]
describe('the text', () => {
  it('has only five sizes', () => {
    const sizes = files.flatMap((file) => [...read(file).matchAll(/font(?:-size)?:[^;}]*?([\d.]+(?:rem|em|px))/g)].map(([, size]) => size))
    expect(sizes.length).toBeGreaterThan(40)
    expect([...new Set(sizes)].sort()).toEqual(['.75rem', '.875rem', '1.25rem', '1.75rem', '1rem'])
  })

  const style = read('style.css')
  /** The value of a variable in the light and in the dark theme, from the application or from Carbon */
  const carbon = readFileSync(new URL('../../src/ui/node_modules/carbon-components-svelte/css/all.css', import.meta.url), 'utf8')
  const themeOf = (theme) => {
    const values = new Map()
    const take = (text, isWanted) => { for (const [, selector, body] of text.matchAll(/([^{}]+)\{([^{}]*)\}/g)) if (isWanted(selector)) for (const [, name, value] of body.matchAll(/(--[\w-]+):\s*(#[\da-f]{3,6})\b/gi)) values.set(name, value) }
    const wanted = (selector) => selector.split(',').some((part) => part.trim() === ':root' || new RegExp(`theme=['"]?${theme}\\b`).test(part))
    take(carbon, wanted)
    take(style.replace(/\/\*.*?\*\//gs, ''), wanted)
    return values
  }
  for (const theme of ['white', 'g100']) {
    it(`has a sufficient contrast in the theme ${theme}`, () => {
      const values = themeOf(theme)
      const color = (name) => { expect(values.get(name), name).toBeTruthy(); return channels(values.get(name)) }
      const [background, layer, hover, edited] = ['--cds-background', '--cds-layer-01', '--cds-layer-hover-01', '--edited'].map(color)
      const share = Number(/tr\.chosen[^}]*var\(--edited\) (\d+)%/.exec(style)[1]) / 100
      const chosen = mix(edited, layer, share)
      const pairs = { text: ['--cds-text-primary', background, layer, hover, chosen], quiet: ['--cds-text-secondary', background, layer, hover, chosen], link: ['--cds-link-primary', background, layer], 'link in a marked row': ['--cds-link-primary-hover', hover, chosen],
        edited: ['--edited', background, layer, hover], outdated: ['--outdated', background, layer, hover], missing: ['--missing', background, layer, hover] }
      const low = Object.entries(pairs).flatMap(([what, [name, ...places]]) => places.map((place, i) => [`${what} ${i}`, contrast(color(name), place)])).filter(([, value]) => value < 4.5)
      expect(low).toEqual([])
    })
  }
})

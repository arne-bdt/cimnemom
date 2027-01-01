import { readFileSync, readdirSync } from 'node:fs'
import { expect, it } from 'vitest'

const root = new URL('../../src/ui/', import.meta.url)
const read = (file) => readFileSync(new URL(file, root), 'utf8')
const files = ['pages', 'parts', 'lib', 'packages'].flatMap((folder) => readdirSync(new URL(folder, root), { recursive: true })
  .filter((name) => /\.(svelte|js)$/.test(name) && !name.includes('node_modules')).map((name) => `${folder}/${name}`))

// The styles of a part stay on all pages after the first visit of this part. They must not change a different page.
// [utest->dsn~ui-results-layout~1]
it('uses the styles of the page Results on no other page', () => {
  const others = files.filter((file) => !read(file).includes("import './results.css'"))
  const selectors = [...read('parts/results.css').replace(/\/\*[\s\S]*?\*\//g, '').matchAll(/([^{}]+)\{/g)].flatMap(([, text]) => text.split(/,(?![^(]*\))/))
  // A selector starts with the classes of one element, for example .drawing.small.
  const starts = new Set(selectors.map((text) => text.trim().match(/^(?:main )?\w*((?:\.[\w-]+)+)/)?.[1]).filter(Boolean))
  const elements = others.flatMap((file) => [...read(file).matchAll(/class(?:Name)?=(?:"([^"]*)"|\{([^\n]*?)\}[\s>])/g)].map(([, text, code]) => ({ file, words: (text ?? code).split(/[^\w-]+/) })))
  expect(starts).toContain('.results-band')
  expect(elements.some(({ words }) => words.includes('commit'))).toBe(true)
  const shared = [...starts].flatMap((start) => elements.filter(({ words }) => start.slice(1).split('.').every((name) => words.includes(name))).map(({ file }) => `${start}: ${file}`))
  expect(shared, shared.join()).toEqual([])
})

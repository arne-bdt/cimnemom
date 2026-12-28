import { readdirSync, readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import config from '../../src/book/.vitepress/config.js'
import { dataFile, isShacl, parseExample } from '../../src/book/lib/example.js'

const book = (path) => new URL(`../../src/book/${path}`, import.meta.url)
const read = (path) => readFileSync(book(path), 'utf8')
const files = readdirSync(book('public/examples'))
const examples = files.map((name) => ({ name, ...parseExample(read(`public/examples/${name}`)) }))
const LOGICAL = /^cgmes:(schema|profile|model|header|boundary|boundary-header|common|common-header|forward|reverse):[A-Z]+(:[\w-]+)*$/

// [utest->dsn~book-dataset-clauses~1]
it.each(examples)('$name names its graphs with logical names', ({ name, graphs, text }) => {
  const used = isShacl(name) ? graphs : [...text.matchAll(/\b(?:GRAPH|FROM(?: NAMED)?)\s+(\S+)/g)].map((match) => match[1])
  expect(used.length).toBeGreaterThan(0)
  for (const graph of used.filter((term) => !term.startsWith('?'))) expect(graph).toMatch(LOGICAL)
})

// [utest->dsn~book-sample-data~1]
describe('sample data', () => {
  const data = [...new Set(examples.flatMap((example) => example.data))]
  it.each(data)('%s names its origin and is on the page about the data', (name) => {
    expect(read(`public/${dataFile(name)}`).slice(0, 300)).toMatch(/ENTSO-E.*licence (CC BY-SA 4\.0|Apache 2\.0)\. See LICENSE\.txt/)
    expect(read('about-the-data.md')).toContain(`\`${name}\``)
    expect(read('public/data/LICENSE.txt')).toContain(name)
  })
})

// [utest->dsn~book-reading-order~1]
describe('reading order', () => {
  const parts = config.themeConfig.sidebar
  const pages = parts.flatMap((part) => part.items.map((item) => item.link.slice(1)))
  it('starts with the introduction and contains each page one time', () => {
    expect(parts.map((part) => part.text)).toEqual(
      ['Introduction', 'Ask questions', 'Inside a grid model', 'Exchange models', 'Check the rules', 'Reference'])
    const all = readdirSync(book('')).filter((name) => name.endsWith('.md') && name !== 'index.md')
    expect(pages.toSorted()).toEqual(all.map((name) => name.slice(0, -3)).toSorted())
  })
  it('links each page to the next one', () => {
    const chapters = parts.slice(0, -1).flatMap((part) => part.items.map((item) => item.link))
    chapters.slice(1).forEach((link, i) => expect(read(`${chapters[i]}.md`)).toMatch(new RegExp(`\\nNext: \\[.+\\]\\(\\.${link}\\)\\n$`)))
  })
  it('shows SHACL only after SPARQL, and each example at least one time', () => {
    const used = (page) => [...read(`${page}.md`).matchAll(/<cim-example src="(.+?)"/g)].map((match) => match[1])
    const before = parts.slice(0, 4).flatMap((part) => part.items.flatMap((item) => used(item.link)))
    expect(before.filter(isShacl)).toEqual([])
    expect([...new Set(pages.flatMap(used))].toSorted()).toEqual(files.toSorted())
  })
})

import { existsSync, mkdirSync, mkdtempSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { createMarkdownRenderer } from 'vitepress'
import config, { PARTS } from '../../src/book/.vitepress/config.js'
import { markdownInLanguages } from '../../src/book/.vitepress/markdown.js'
import { FIXED_TEXTS, themeTexts } from '../../src/book/.vitepress/theme-texts.js'
import { BOOK, LANGUAGES, pagesOf, partsOf, problemsOf, report, splitPath, stamp, stateOf } from '../../src/book/.vitepress/translations.js'
import { filterTerms } from '../../src/book/lib/terms.js'
import { counted, fill, TEXTS } from '../../src/book/lib/texts/index.js'

// VitePress makes only one Markdown program. Without a path, it changes nothing.
const md = await createMarkdownRenderer(BOOK, { config: markdownInLanguages }, '/cimnemom/')
const read = (path) => readFileSync(join(BOOK, path), 'utf8')

/** Each text with its place, for example `example.rows.one`. */
const flat = (texts, start = '') => Object.entries(texts).flatMap(([key, value]) => (typeof value === 'string' ? [[start + key, value]] : flat(value, `${start}${key}.`)))
const names = (text) => [...text.matchAll(/\{(\w+)\}/g)].map((match) => match[1]).toSorted()

// [utest->dsn~book-texts~1]
describe('the fixed texts', () => {
  it.each(LANGUAGES)('are complete in the language %s', (language) => {
    const [english, other] = [TEXTS.en, TEXTS[language]].map((texts) => flat(texts))
    expect(other.map(([key]) => key)).toEqual(english.map(([key]) => key))
    expect(other.filter(([, text]) => !text.trim())).toEqual([])
    expect(other.map(([key, text]) => [key, names(text)])).toEqual(english.map(([key, text]) => [key, names(text)]))
  })
  it('contain a title for each page', () => {
    expect(Object.keys(TEXTS.en.pages).toSorted()).toEqual(Object.values(PARTS).flat().toSorted())
  })
  it('use the plural and the numbers of the language', () => {
    expect(counted('en', TEXTS.en.example.rows, 0)).toBe('0 rows')
    expect(counted('fr', TEXTS.fr.example.rows, 0)).toBe('0 ligne')
    expect(counted('de', TEXTS.de.example.rows, 1234)).toBe('1.234 Zeilen')
    expect(fill('{a} {b}', { a: '{b}' })).toBe('{b} {b}')
  })
  it('replace the English texts that VitePress has no setting for', () => {
    const folder = fileURLToPath(new URL('../../node_modules/vitepress/dist/client/theme-default/components/', import.meta.url))
    for (const [name, [, label]] of Object.entries(FIXED_TEXTS)) {
      expect(themeTexts.transform(readFileSync(folder + name, 'utf8'), `/theme-default/components/${name}`).code).toContain(label)
      expect(Object.keys(TEXTS.en.page)).toContain(/'(\w+)'/.exec(label)[1])
    }
    const context = { error: (message) => { throw new Error(message) } }
    expect(() => themeTexts.transform.call(context, 'new', '/theme-default/components/VPSidebar.vue')).toThrow('VPSidebar.vue')
    expect(themeTexts.transform('x', '/theme-default/components/VPDoc.vue')).toBeUndefined()
  })
})

// [utest->dsn~book-translation-check~1]
describe('each translated page', () => {
  const pages = report(md)
  it('has an English original and records its version', () => {
    expect(pages.filter(({ state }) => state === 'orphan' || state === 'unmarked').map(({ language, page }) => `${language}/${page}`)).toEqual([])
  })
  // An outdated page is no error. "npm run book:languages" lists it, and the page itself tells it to the reader.
  it('has the same examples, links, anchors, code and names as the English page', () => {
    expect(pages.flatMap(({ language, page, problems }) => problems.map((problem) => `${language}/${page}: ${problem}`))).toEqual([])
  })
})

it('each internal link of the English book leads to a heading that exists', () => {
  const parts = new Map(pagesOf('en').map((page) => [page, partsOf(md, read(page))]))
  const broken = [...parts].flatMap(([page, { links }]) => links.filter((link) => {
    const [, name, anchor] = /^(?:\.\/([\w-]*))?(?:#(.+))?$/.exec(link) ?? []
    return anchor && !parts.get(name ? `${name}.md` : page)?.headings.some((heading) => heading.endsWith(` #${anchor}`))
  }).map((link) => `${page}: ${link}`))
  expect(broken).toEqual([])
})

// [utest->dsn~book-translation-check~1]
describe('the check of a translation', () => {
  const ENGLISH = '# Page\n\n<cim-example src="a.rq"></cim-example>\n\n## Who is it?\n\nA [link](./b#c) and `cim:Breaker`. <a href="./data/x.txt">x</a>\n\n```sparql\n# a comment\nASK {}\n```\n\n<StorforsDiagram />\n'
  const GERMAN = '---\noriginal: "0123456789ab"\n---\n\n# Seite\n\n<cim-example src="a.rq"></cim-example>\n\n## Wer ist das? {#who-is-it}\n\n`cim:Breaker` und ein [Link](./b#c). <a href="./data/x.txt">x</a>\n\n```sparql\n# ein Kommentar\nASK {}\n```\n\n<StorforsDiagram />\n'
  it('accepts other words and other comments', () => {
    expect(problemsOf(md, ENGLISH, GERMAN)).toEqual([])
  })
  it.each([
    ['a.rq', 'b.rq', 'examples and diagrams, in this sequence: missing: a.rq; not in English: b.rq'],
    [' {#who-is-it}', '', 'headings with their anchors, in this sequence: missing: h2 #who-is-it; not in English: h2 #wer-ist-das'],
    ['./b#c', './b', 'internal links: missing: ./b#c; not in English: ./b'],
    ['./data/x', './data/y', 'internal links: missing: ./data/x.txt; not in English: ./data/y.txt'],
    ['ASK {}', 'FRAGE {}', 'blocks of code: missing: sparql: ASK {}; not in English: sparql: FRAGE {}'],
    ['cim:Breaker', 'cim:Leistungsschalter', 'names in `code`: missing: cim:Breaker; not in English: cim:Leistungsschalter'],
    ['<StorforsDiagram />', '', 'examples and diagrams, in this sequence: missing: StorforsDiagram'],
  ])('finds the change from %s to %s', (from, to, problem) => {
    expect(problemsOf(md, ENGLISH, GERMAN.replace(from, to))).toEqual([problem])
  })
  it('finds a different sequence', () => {
    const [one, two] = ['## A {#a}\n\n## B {#b}\n', '## B {#b}\n\n## A {#a}\n']
    expect(problemsOf(md, one, two)).toEqual(['headings with their anchors, in this sequence: a different sequence'])
  })

  describe('with files', () => {
    let book
    const put = (path, text) => writeFileSync(join(book, path), text)
    beforeEach(() => { book = mkdtempSync(join(tmpdir(), 'book-')); mkdirSync(join(book, 'de')); put('page.md', ENGLISH) })
    afterEach(() => rmSync(book, { recursive: true }))
    it('knows the state of a page', () => {
      const state = () => stateOf('de', 'page.md', book)
      expect(state()).toBe('missing')
      put('de/page.md', GERMAN.replace(/^---[^]*?---\n/, ''))
      expect(state()).toBe('unmarked')
      stamp('de', 'page.md', book)
      expect(state()).toBe('current')
      put('page.md', ENGLISH.replaceAll('\n', '\r\n'))
      expect(state()).toBe('current')
      put('page.md', `${ENGLISH}\n## More\n`)
      expect(state()).toBe('outdated')
      // The structure of an outdated page belongs to the older original.
      expect(report(md, ['de'], book)).toEqual([{ language: 'de', page: 'page.md', state: 'outdated', problems: [] }])
      put('de/old.md', GERMAN)
      expect(stateOf('de', 'old.md', book)).toBe('orphan')
    })
    it('keeps the other lines of the front matter', () => {
      put('de/page.md', '---\ntitle: Seite\noriginal: "0123456789ab"\nouter: 1\n---\n\n# Seite\n')
      stamp('de', 'page.md', book)
      expect(readFileSync(join(book, 'de/page.md'), 'utf8')).toMatch(/^---\ntitle: Seite\noriginal: "[0-9a-f]{12}"\nouter: 1\n---\n\n# Seite\n$/)
      put('de/page.md', '---\ntitle: Seite\n---\n\n# Seite\n')
      stamp('de', 'page.md', book)
      expect(readFileSync(join(book, 'de/page.md'), 'utf8')).toMatch(/^---\noriginal: "[0-9a-f]{12}"\ntitle: Seite\n---\n\n# Seite\n$/)
    })
  })
})

// [utest->dsn~book-languages~1]
describe('a page in its language', () => {
  const render = (text, relativePath) => md.render(text, { relativePath, path: join(BOOK, relativePath) })
  it('gives the language to the examples, and finds the files of the book', () => {
    const text = '<cim-example src="a.rq"></cim-example>\n\nThe <a href="./data/x.txt">file</a>\n'
    expect(render(text, 'de/terms.md')).toMatch(/<cim-example lang="de" (about="de\/about-the-data\.html" )?src="a\.rq">[^]*href="\.\.\/data\/x\.txt"/)
    expect(render(text, 'terms.md')).toMatch(/<cim-example src="a\.rq">[^]*href="\.\/data\/x\.txt"/)
  })
  it('stays in the language if the page exists, and goes to the English page if not', () => {
    expect(render('[a](./terms#x)', 'de/terms.md')).toContain('href="./terms.html#x"')
    // As soon as all pages have a translation, there is nothing to examine here.
    const [language, page] = LANGUAGES.flatMap((language) => pagesOf('en').filter((page) => !existsSync(join(BOOK, language, page))).map((page) => [language, page]))[0] ?? []
    if (page && page !== 'index.md') expect(render(`[a](./${page.slice(0, -3)}#x)`, `${language}/terms.md`)).toContain(`href="/cimnemom/${page.slice(0, -3)}.html#x"`)
    expect(render('[a](./nowhere)', 'de/terms.md')).toContain('href="./nowhere.html"')
  })
  it('translates the texts of the headings and of the code', () => {
    const html = render('## Was? {#what}\n\n```sparql\nASK {}\n```\n', 'de/terms.md')
    expect(html).toContain('id="what"')
    expect(html).toContain('aria-label="Link zu „Was?“"')
    expect(html).toContain('title="Code kopieren"')
    expect(render('## What?', 'terms.md')).toContain('aria-label="Permalink to')
  })
  it('names the other languages of the page for search engines', () => {
    const pageData = { relativePath: 'de/terms.md' }
    Object.assign(pageData, config.transformPageData(pageData))
    expect(pageData).toMatchObject({ languages: ['en', 'de', 'nl', 'fr'], address: 'https://arne-bdt.github.io/cimnemom/de/terms.html', outdated: stateOf('de', 'terms.md') === 'outdated' })
    expect(config.transformHead({ pageData }).map(([, { hreflang, href }]) => `${hreflang} ${href.replace(/.*cimnemom\//, '')}`))
      .toEqual(['en terms.html', 'de de/terms.html', 'nl nl/terms.html', 'fr fr/terms.html', 'x-default terms.html'])
    expect(config.transformHead({ pageData: { relativePath: '404.md' } })).toEqual([])
    expect(config.transformPageData({ relativePath: 'index.md' }).address).toBe('https://arne-bdt.github.io/cimnemom/')
  })
  it('is in the sidebar of its language, and the English page takes the place of a missing one', () => {
    for (const language of LANGUAGES) {
      const links = config.locales[language].themeConfig.sidebar.flatMap((part) => part.items.map((item) => item.link.slice(1)))
      expect(links.map((link) => splitPath(link).page)).toEqual(Object.values(PARTS).flat())
      for (const link of links) expect(existsSync(join(BOOK, `${link}.md`))).toBe(true)
    }
  })
  it('uses the examples of the English book', () => {
    for (const language of LANGUAGES) expect(readdirSync(join(BOOK, language)).filter((name) => !name.endsWith('.md'))).toEqual([])
  })
})

// [utest->dsn~book-terms~1]
describe('the terms', () => {
  const terms = [
    { en: 'busbar', de: 'Sammelschiene', nl: 'rail', fr: 'jeu de barres', note: 'A conductor' },
    { en: 'substation', de: 'Umspannwerk', nl: 'station', fr: 'poste électrique', note: '' }]
  it.each([['', 2], ['SAMMEL', 1], ['poste electrique', 1], ['conductor bar', 1], ['rail poste', 0], ['  ', 2]])('match the filter "%s"', (filter, count) => {
    expect(filterTerms(terms, filter)).toHaveLength(count)
  })
  it.runIf(existsSync(join(BOOK, 'terms.json')))('are complete, and each source is a secure address', () => {
    const all = JSON.parse(read('terms.json'))
    expect(all.length).toBeGreaterThan(0)
    for (const term of all) {
      for (const language of Object.keys(TEXTS)) expect(term[language], JSON.stringify(term)).toMatch(/\S/)
      expect(Object.keys(TEXTS)).toEqual(expect.arrayContaining(Object.keys(term.moreSources ?? {})))
      for (const source of [term.source, ...Object.values(term.moreSources ?? {})].filter(Boolean)) expect(source).toMatch(/^https:\/\/\S+$/)
    }
  })
})

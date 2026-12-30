import { createHash } from 'node:crypto'
import { existsSync, readdirSync, readFileSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { TEXTS } from '../lib/texts/index.js'

/** The files of the translated pages. The English page `objects.md` has the German page `de/objects.md`. */
export const BOOK = fileURLToPath(new URL('..', import.meta.url))
export const LANGUAGES = Object.keys(TEXTS).filter((language) => language !== 'en')

/** Divide `de/objects.md` into the language and the name of the page. */
export function splitPath(path) {
  const [, language, page] = /^(?:(\w\w)\/)?(.*)$/.exec(path)
  return LANGUAGES.includes(language) ? { language, page } : { language: 'en', page: path }
}
export const pathOf = (language, page) => (language === 'en' ? page : `${language}/${page}`)
export const hasPage = (language, page, book = BOOK) => existsSync(join(book, pathOf(language, page)))

export function pagesOf(language, book = BOOK) {
  const folder = join(book, language === 'en' ? '' : language)
  return existsSync(folder) ? readdirSync(folder).filter((name) => name.endsWith('.md')).toSorted() : []
}

/** The version of an English page. The type of the line ends has no effect. */
export const versionOf = (text) => createHash('sha256').update(text.replaceAll('\r\n', '\n')).digest('hex').slice(0, 12)

const FRONT_MATTER = /^---\r?\n([^]*?)\r?\n---\r?\n/
const ORIGINAL = /^original: *"?([0-9a-f]{12})"? *$/m
const recorded = (text) => ORIGINAL.exec(FRONT_MATTER.exec(text)?.[1] ?? '')?.[1]

const read = (book, language, page) => readFileSync(join(book, pathOf(language, page)), 'utf8')

/** `current`, `outdated`, `missing`, `unmarked` (no version in the front matter) or `orphan` (no English page). */
// [impl->dsn~book-translation-check~1]
export function stateOf(language, page, book = BOOK) {
  if (!hasPage('en', page, book)) return 'orphan'
  if (!hasPage(language, page, book)) return 'missing'
  const version = recorded(read(book, language, page))
  if (!version) return 'unmarked'
  return version === versionOf(read(book, 'en', page)) ? 'current' : 'outdated'
}

/** Record that a page is a translation of the present English page. */
export function stamp(language, page, book = BOOK) {
  const line = `original: "${versionOf(read(book, 'en', page))}"`
  const text = read(book, language, page)
  const [all, content] = FRONT_MATTER.exec(text) ?? []
  const next = content === undefined ? `---\n${line}\n---\n\n${text}`
    : all.replace(content, () => (/^original:.*$/m.test(content) ? content.replace(/^original:.*$/m, line) : `${line}\n${content}`)) + text.slice(all.length)
  writeFileSync(join(book, pathOf(language, page)), next)
}

const EXAMPLE_OR_COMPONENT = /<cim-example [^>]*?src="([^"]+)"|<([A-Z]\w+)/g
const isInternal = (target) => !/^[a-z]+:/i.test(target)

/** The parts of a page that are the same in all languages. `md` is the Markdown program of VitePress. */
export function partsOf(md, text) {
  const parts = { examples: [], headings: [], links: [], code: [], names: new Set() }
  const visit = (token) => {
    if (token.type === 'heading_open' && token.tag !== 'h1') parts.headings.push(`${token.tag} #${token.attrGet('id')}`)
    if (token.type === 'link_open' && isInternal(token.attrGet('href')) && !/header-anchor/.test(token.attrGet('class'))) parts.links.push(token.attrGet('href'))
    if (token.type === 'code_inline') parts.names.add(token.content)
    if (token.type === 'fence') {
      // A comment can be in the other language.
      const lines = token.content.split('\n').filter((line) => !/^\s*#/.test(line)).map((line) => line.trimEnd())
      parts.code.push(token.info ? `${token.info}: ${lines.join('\n').trim()}` : 'a block without a language')
    }
    if (token.type === 'html_block' || token.type === 'html_inline') {
      for (const [, example, component] of token.content.matchAll(EXAMPLE_OR_COMPONENT)) parts.examples.push(example ?? component)
      for (const [, target] of token.content.matchAll(/<a [^>]*?href="([^"]+)"/g)) if (isInternal(target)) parts.links.push(target)
    }
    token.children?.forEach(visit)
  }
  md.parse(text.replace(FRONT_MATTER, ''), {}).forEach(visit)
  return { ...parts, links: parts.links.toSorted(), names: [...parts.names].toSorted() }
}

const LABELS = {
  examples: 'examples and diagrams, in this sequence', headings: 'headings with their anchors, in this sequence', links: 'internal links',
  code: 'blocks of code', names: 'names in `code`',
}

/** Compare a translated page with the English one. Return a text for each difference. */
// [impl->dsn~book-translation-check~1]
export function problemsOf(md, english, translated) {
  const [expected, found] = [english, translated].map((text) => partsOf(md, text))
  return Object.entries(LABELS).flatMap(([part, label]) => {
    if (JSON.stringify(expected[part]) === JSON.stringify(found[part])) return []
    const less = (from, others) => {
      const rest = [...others]
      return from.filter((item) => { const at = rest.indexOf(item); if (at >= 0) rest.splice(at, 1); return at < 0 })
    }
    const [missing, extra] = [less(expected[part], found[part]), less(found[part], expected[part])]
    const list = [['missing', missing], ['not in English', extra]].filter(([, items]) => items.length).map(([word, items]) => `${word}: ${items.join(' | ')}`)
    return [`${label}: ${list.join('; ') || 'a different sequence'}`]
  })
}

/** All translated pages and all missing ones, with their state and their problems. An outdated page has no problems: it belongs to an older original. */
export function report(md, languages = LANGUAGES, book = BOOK) {
  return languages.flatMap((language) => [...new Set([...pagesOf('en', book), ...pagesOf(language, book)])].map((page) => {
    const state = stateOf(language, page, book)
    return { language, page, state, problems: state === 'current' ? problemsOf(md, read(book, 'en', page), read(book, language, page)) : [] }
  }))
}

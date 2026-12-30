import { textsOf } from '../lib/texts/index.js'
import { hasPage, pathOf, splitPath, stateOf } from './translations.js'

/** A link to a page that does not exist in this language goes to the English page. */
function target(href, language, page) {
  const [, name, rest] = /^\.\/([\w-]*)((?:[?#].*)?)$/.exec(href) ?? []
  if (name === undefined || hasPage(language, `${name || 'index'}.md`)) return href
  if (hasPage('en', `${name || 'index'}.md`)) return `/${name}${rest}`
  // The English page is gone. Only an outdated translation can still have this link, and it must not stop the build.
  return stateOf(language, page) === 'outdated' ? '/' : href
}

/** The examples get the language, and the files of the book have only one place. */
function html(content, language) {
  const about = hasPage(language, 'about-the-data.md') ? ` about="${pathOf(language, 'about-the-data.html')}"` : ''
  return content.replaceAll('<cim-example ', `<cim-example lang="${language}"${about} `).replaceAll('href="./data/', 'href="../data/')
}

/** Adapt the pages of the book to their language. The authors write the same links and examples in each language. */
// [impl->dsn~book-languages~1]
export function markdownInLanguages(md) {
  md.core.ruler.push('languages', ({ tokens, env }) => {
    const { language, page } = splitPath(env.relativePath ?? '')
    if (language === 'en') return
    const { permalink } = textsOf(language).page
    const visit = (token) => {
      if (token.type === 'link_open') {
        token.attrSet('href', target(token.attrGet('href'), language, page))
        if (/header-anchor/.test(token.attrGet('class'))) {
          const title = /"(.*?)(?: \{#[\w-]+\})?"$/.exec(token.attrGet('aria-label'))[1]
          token.attrSet('aria-label', permalink.replace('{title}', () => title))
        }
      }
      if (token.type === 'html_block' || token.type === 'html_inline') token.content = html(token.content, language)
      token.children?.forEach(visit)
    }
    tokens.forEach(visit)
  })
  const { fence } = md.renderer.rules
  md.renderer.rules.fence = (tokens, index, options, env, self) => {
    const { copyCode } = textsOf(splitPath(env.relativePath ?? '').language).page
    return fence(tokens, index, options, env, self).replace(/<button title="[^"]*"/, `<button title="${copyCode}"`)
  }
}

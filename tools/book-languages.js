/**
 * The translated pages of the book.
 *
 *   npm run book:languages                       a summary, all outdated pages and all problems
 *   npm run book:languages -- de                 the same for one language, with the pages that are missing
 *   npm run book:languages -- stamp de/objects   record that this page is a translation of the present English page
 *
 * The exit code is 1 if a page has a problem. An outdated or a missing page is no problem.
 */
import { createMarkdownRenderer } from 'vitepress'
import { BOOK, hasPage, LANGUAGES, report, splitPath, stamp } from '../src/book/.vitepress/translations.js'

const PROBLEMS = {
  orphan: 'There is no English page with this name. Delete this page.',
  unmarked: 'The version of the original is absent. Use the command "stamp".',
}

function stampPages(paths) {
  for (const path of paths) {
    const { language, page } = splitPath(`${path.replace(/^(\.\/)?(src\/book\/)?/, '').replace(/\.md$/, '')}.md`)
    if (language === 'en' || !hasPage('en', page) || !hasPage(language, page)) {
      console.error(`${path} is not a translated page. Example: de/objects`)
      return 1
    }
    stamp(language, page)
    console.log(`${language}/${page}: recorded`)
  }
  return 0
}

async function show(languages) {
  const pages = report(await createMarkdownRenderer(BOOK), languages)
  for (const language of languages) {
    const count = (state) => pages.filter((page) => page.language === language && page.state === state).length
    console.log(`${language}: ${count('current')} current, ${count('outdated')} outdated, ${count('missing')} missing`)
  }
  const print = (title, items) => { if (items.length) console.log(`\n${title}\n${items.map((item) => `  ${item}`).join('\n')}`) }
  const names = (state) => pages.filter((page) => page.state === state).map(({ language, page }) => `${language}/${page}`)
  print('Outdated: the English page is newer', names('outdated'))
  if (languages.length === 1) print('Missing', names('missing'))
  const problems = pages.flatMap(({ language, page, state, problems }) => [...problems, ...(PROBLEMS[state] ? [PROBLEMS[state]] : [])].map((text) => `${language}/${page}: ${text}`))
  print('Problems', problems)
  return problems.length ? 1 : 0
}

const [command, ...paths] = process.argv.slice(2)
if (command === 'stamp' && paths.length) process.exitCode = stampPages(paths)
else if (command && !LANGUAGES.includes(command)) {
  console.error(`Unknown command "${command}". Use a language (${LANGUAGES.join(', ')}), or "stamp" with pages.`)
  process.exitCode = 2
} else process.exitCode = await show(command ? [command] : LANGUAGES)

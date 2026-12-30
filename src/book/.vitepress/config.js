import { fileURLToPath } from 'node:url'
import { TEXTS } from '../lib/texts/index.js'
import { markdownInLanguages } from './markdown.js'
import { themeAlias, themeTexts } from './theme-texts.js'
import { hasPage, LANGUAGES, pathOf, splitPath, stateOf } from './translations.js'

const root = (path) => fileURLToPath(new URL(`../../../${path}`, import.meta.url))
export const SITE = 'https://arne-bdt.github.io/cimnemom/'

/** The parts of the book with their pages. The titles are in `lib/texts`. */
// [impl->dsn~book-reading-order~1]
export const PARTS = {
  introduction: ['why-cim', 'meet-svedala', 'objects', 'terminals', 'exchange'],
  questions: ['what-is-rdf', 'find-the-breakers', 'count-and-add', 'identity', 'classes', 'dictionary'],
  inside: ['profiles', 'model-header', 'switch-state', 'topology', 'numbers', 'transformers', 'generators', 'power-flow'],
  exchange: ['boundaries', 'assembly', 'differences', 'parallel-plans'],
  rules: ['validate-the-breakers', 'validity'],
  reference: ['cookbook', 'own-data', 'work-with-cimnemom', 'abbreviations', 'terms', 'not-covered', 'about-the-data'],
}

const linkTo = (language, page) => (language !== 'en' && hasPage(language, `${page}.md`) ? `/${language}/${page}` : `/${page}`)

function themeConfig(language) {
  const { site, parts, pages, theme } = TEXTS[language]
  return {
    ...theme,
    siteTitle: site.shortTitle,
    sidebar: Object.entries(PARTS).map(([part, names]) => ({ text: parts[part], items: names.map((page) => ({ text: pages[page], link: linkTo(language, page) })) })),
  }
}

/** The address of a page as a reader sees it. */
const addressOf = (path) => SITE + path.replace(/(^|\/)index\.md$/, '$1').replace(/\.md$/, '.html')

export default {
  title: TEXTS.en.site.title,
  description: TEXTS.en.site.description,
  lang: 'en',
  base: '/cimnemom/',
  head: [['link', { rel: 'icon', type: 'image/svg+xml', href: '/cimnemom/icon.svg' }]],
  outDir: root('dist/book'),
  cacheDir: root('node_modules/.cache/vitepress'),
  // [impl->dsn~book-languages~1]
  locales: {
    root: { label: TEXTS.en.label, lang: 'en' },
    ...Object.fromEntries(LANGUAGES.map((language) => [language, {
      label: TEXTS[language].label,
      lang: language,
      link: hasPage(language, 'index.md') ? `/${language}/` : '/',
      title: TEXTS[language].site.title,
      description: TEXTS[language].site.description,
      themeConfig: themeConfig(language),
    }])),
  },
  themeConfig: {
    ...themeConfig('en'),
    logo: { src: '/logo.svg', alt: '' },
    search: { provider: 'local', options: { locales: Object.fromEntries(LANGUAGES.map((language) => [language, { translations: TEXTS[language].search }])) } },
    socialLinks: [{ icon: 'github', link: 'https://github.com/arne-bdt/cimnemom' }],
  },
  /** The theme shows the note, the language menu and the link for remarks from these values. */
  transformPageData({ relativePath }) {
    const { language, page } = splitPath(relativePath)
    return {
      address: addressOf(relativePath),
      languages: ['en', ...LANGUAGES].filter((other) => hasPage(other, page)),
      ...(language !== 'en' && { outdated: stateOf(language, page) !== 'current' }),
    }
  },
  transformHead({ pageData: { relativePath, languages = [] } }) {
    if (languages.length < 2) return []
    const { page } = splitPath(relativePath)
    const link = (hreflang, language) => ['link', { rel: 'alternate', hreflang, href: addressOf(pathOf(language, page)) }]
    return [...languages.map((language) => link(language, language)), link('x-default', 'en')]
  },
  markdown: { config: markdownInLanguages },
  vue: { template: { compilerOptions: { isCustomElement: (tag) => tag === 'cim-example' } } },
  vite: { worker: { format: 'es' }, plugins: [themeTexts], resolve: { alias: themeAlias } },
}

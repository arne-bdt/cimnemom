import { useData } from 'vitepress'
import { computed } from 'vue'

/**
 * The languages of the menu. VitePress supposes that each page exists in each language.
 * This function shows only the languages that have the page, and keeps the position on the page: the anchors are the same in all languages.
 */
// [impl->dsn~book-languages~1]
export function useLangs() {
  const { site, page, localeIndex, hash } = useData()
  const currentLang = computed(() => {
    const { label, link } = site.value.locales[localeIndex.value]
    return { label, link: link ?? '/' }
  })
  const localeLinks = computed(() => {
    const path = page.value.relativePath.replace(/^\w\w\//, '').replace(/(^|\/)index\.md$/, '$1').replace(/\.md$/, '.html')
    return Object.entries(site.value.locales)
      .filter(([key, { lang }]) => key !== localeIndex.value && page.value.languages?.includes(lang))
      .map(([key, { label }]) => ({ text: label, link: `${key === 'root' ? '/' : `/${key}/`}${path}${hash.value}` }))
  })
  return { localeLinks, currentLang }
}

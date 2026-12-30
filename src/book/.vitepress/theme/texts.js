import { useData } from 'vitepress'
import { computed } from 'vue'
import { textsOf } from '../../lib/texts/index.js'

/** The fixed texts in the language of the page. */
export function useTexts() {
  const { lang } = useData()
  return { lang, texts: computed(() => textsOf(lang.value)) }
}

/** GitHub opens a new issue with this title. The reader writes the text and sends it. */
// [impl->dsn~book-remarks~1]
export const issueAddress = (page) => `https://github.com/arne-bdt/cimnemom/issues/new?title=${encodeURIComponent(`Book: ${page}`)}`

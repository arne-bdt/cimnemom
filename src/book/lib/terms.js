const plain = (text) => text.normalize('NFKD').replace(/\p{M}/gu, '').toLowerCase()

/** The terms that contain each word of the filter, in one of the languages or in the note. Accents and capital letters have no effect. */
// [impl->dsn~book-terms~1]
export function filterTerms(terms, filter) {
  const words = plain(filter).split(/\s+/).filter(Boolean)
  return terms.filter(({ en, de, nl, fr, note }) => {
    const text = plain([en, de, nl, fr, note].filter(Boolean).join('\n'))
    return words.every((word) => text.includes(word))
  })
}

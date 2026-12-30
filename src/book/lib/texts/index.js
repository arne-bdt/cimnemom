import de from './de.js'
import en from './en.js'
import fr from './fr.js'
import nl from './nl.js'

/** The languages of the book. English is the original. */
// [impl->dsn~book-texts~1]
export const TEXTS = { en, de, nl, fr }

export const textsOf = (language) => TEXTS[language] ?? en

/** Put the values into a text: `{name}` becomes `values.name`. */
export const fill = (text, values = {}) => text.replace(/\{(\w+)\}/g, (all, name) => values[name] ?? all)

export const formatNumber = (language, value) => new Intl.NumberFormat(language).format(value)

/** Select the singular or the plural with the rules of the language. In French, 0 has the singular. */
export function counted(language, forms, count) {
  return fill(forms[new Intl.PluralRules(language).select(count)] ?? forms.other, { count: formatNumber(language, count) })
}

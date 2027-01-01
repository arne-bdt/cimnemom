/** Readable names, made from the names in the schemas. The program contains no list of them. */

const lastPart = (name) => name.slice(Math.max(name.lastIndexOf('.'), name.lastIndexOf('#')) + 1)

/** "ACLineSegment" becomes "AC line segment", and "Equipment.normallyInService" becomes "Normally in service". Symbols such as "r" and "bch" stay. */
export function readable(name) {
  const last = lastPart(name)
  if (last === 'mRID') return last
  const [first, ...rest] = last.replace(/([a-z\d])([A-Z])/g, '$1 $2').replace(/([A-Z]+)([A-Z][a-z])/g, '$1 $2').split(/[ _]+/)
    .map((word) => /^[A-Z][a-z]/.test(word) ? word.toLowerCase() : word)
  const isWord = /^[A-Z]/.test(last) || /[aeiou]/.test(first) && (first.length > 2 || first.length > 1 && rest.length)
  return [isWord ? first[0].toUpperCase() + first.slice(1) : first, ...rest].join(' ')
}

/** The authority is usually an address. Its host is sufficient, for example "svedala.sd". */
export const authorityName = (authority) => authority.replace(/^https?:\/\/([^/]+).*$/, '$1')

const UNITS = [['VAr', 'var'], ['ohm', 'Ω'], ['degC', '°C'], ['deg', '°']]
export const unitName = (unit) => unit ? UNITS.reduce((text, [from, to]) => text.replace(from, to), unit) : ''

/** One value as a text, for example in a sentence. "yes" and "no" come from the catalogue. */
export function valueName(value, yes = 'yes', no = 'no') {
  if (value.object) return value.object.includes('#') ? readable(value.text) : value.text
  return value.text === 'true' ? yes : value.text === 'false' ? no : value.text.replace(/^-(?=[\d.])/, '−')
}

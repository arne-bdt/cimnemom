/** Units and numbers. All functions use the text of the number in the data, thus the page never changes a value that it only shows. */

const SYMBOLS = { ohm: 'Ω', deg: '°', degC: '°C', VAr: 'var', VArh: 'varh', Vs: 'V·s', m2: 'm²', m3: 'm³', none: '' }
const MULTIPLIERS = { none: ['', 0], p: ['p', -12], n: ['n', -9], micro: ['µ', -6], m: ['m', -3], c: ['c', -2], d: ['d', -1], da: ['da', 1], h: ['h', 2], k: ['k', 3], M: ['M', 6], G: ['G', 9], T: ['T', 12] }
const PREFIXES = new Map([[-12, 'p'], [-9, 'n'], [-6, 'µ'], [-3, 'm'], [0, ''], [3, 'k'], [6, 'M'], [9, 'G']])
/** Units for which a different prefix is usual. */
const SCALABLE = new Set(['ohm', 'S', 'H', 'F', 'V', 'A', 'W', 'VA', 'VAr', 'Hz', 'Wh', 'VAh', 'VArh'])
/** These data types have no unit in the schemas, but their name tells it. */
const DATATYPES = { PerCent: '%', PU: 'pu' }

const symbolOf = (unit) => unit.split(/Per(?=[A-Za-z])/).map((part) => SYMBOLS[part] ?? part).join('/')

// [impl->dsn~ui-units~2]
/**
 * The unit of a property.
 * @param unit       the name in the schema, for example "VPerVAr"
 * @param multiplier the name in the schema, for example "k"
 * @param datatype   the local name of the data type, for example "PerCent"
 * @returns { text, symbol, exponent, canScale }, or null without a unit
 */
export function unitOf(unit = 'none', multiplier = 'none', datatype = '') {
  if (unit === 'none') return DATATYPES[datatype] ? { text: DATATYPES[datatype], symbol: DATATYPES[datatype], exponent: 0, canScale: false } : null
  const [prefix, exponent] = MULTIPLIERS[multiplier] ?? [multiplier, 0]
  return { text: `${prefix}${symbolOf(unit)}`, symbol: symbolOf(unit), exponent, canScale: SCALABLE.has(unit) && multiplier in MULTIPLIERS }
}

const isNumber = (value) => /^\s*[+-]?(\d+\.?\d*|\.\d+)([eE][+-]?\d+)?\s*$/.test(value)
const SUPERSCRIPT = '⁰¹²³⁴⁵⁶⁷⁸⁹'
/** Seven digits are the precision of the data type float. The complete number is always in the title. */
const DIGITS = 7

/** The number, multiplied by a power of ten. A small number becomes "6.5 · 10⁻⁵". */
export function showNumber(value, shift = 0) {
  if (!isNumber(value) || /^\s*[+-]?\d+\s*$/.test(value) && !shift) return value.trim()
  const [digits, exponent = '0'] = String(Number(Number(value).toPrecision(DIGITS))).split('e')
  const [mantissa, rest] = String(Number(`${digits}e${Number(exponent) + shift}`)).split('e')
  return rest ? `${mantissa} · 10${[...String(Number(rest))].map((character) => character === '-' ? '⁻' : SUPERSCRIPT[character]).join('')}` : mantissa
}

/**
 * The unit for some numbers of one property. Very small and very large numbers get a different prefix.
 * @returns { text, shift } The text is the unit, and the shift is the power of ten for showNumber.
 */
export function scaleOf(values, unit) {
  if (!unit) return { text: '', shift: 0 }
  const largest = Math.max(0, ...values.filter(isNumber).map((value) => Math.abs(Number(value))))
  if (!unit.canScale || !largest || largest >= 0.1 && largest < 1e5) return { text: unit.text, shift: 0 }
  const wanted = Math.floor((Math.log10(largest) + unit.exponent + 1e-9) / 3) * 3
  const exponent = Math.min(9, Math.max(-12, wanted))
  return { text: `${PREFIXES.get(exponent)}${unit.symbol}`, shift: unit.exponent - exponent }
}

const NUMBERS = /#(float|double|decimal|integer|int|long|short|byte|nonNegativeInteger|positiveInteger|unsigned\w+)$/
export const isNumeric = (datatype = '') => NUMBERS.test(datatype)

/** The same quantity with the unit that the tables show, or an empty text if this is the unit of the schema. The user can enter a decimal comma. */
export function otherUnit(input, unit) {
  const value = input.trim().replace(',', '.')
  return unit && scaleOf([value], unit).text !== unit.text ? showQuantity(value, unit) : ''
}

/** A value with its unit, for texts that are not a part of a page with elements. */
export function showQuantity(value, unit) {
  const scale = scaleOf([value], unit)
  return `${showNumber(value, scale.shift)}${scale.text ? ` ${scale.text}` : ''}`
}

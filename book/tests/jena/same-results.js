const XSD = 'http://www.w3.org/2001/XMLSchema#'
const NUMBERS = new Set(['integer', 'decimal', 'float', 'double'].map((name) => XSD + name))
const FLOATS = new Set(['float', 'double'].map((name) => XSD + name))
/** Tools add floats with a different precision. The absolute part is for a small difference of two large numbers. */
const tolerance = (datatype) => (FLOATS.has(datatype) ? { relative: 1e-6, absolute: 1e-4 } : { relative: 1e-9, absolute: 0 })

const INTEGER = /^[+-]?\d+$/

function sameNumber(a, b, datatype) {
  // An integer is exact, also if it has more digits than a number of JavaScript.
  if (datatype === `${XSD}integer` && INTEGER.test(a) && INTEGER.test(b)) return BigInt(a.replace('+', '')) === BigInt(b.replace('+', ''))
  const [x, y] = [a, b].map((text) => Number(text.replace('INF', 'Infinity')))
  if (Object.is(x, y) || x === y) return true
  // A tolerance relative to infinity accepts each number.
  if (!Number.isFinite(x) || !Number.isFinite(y)) return false
  const { relative, absolute } = tolerance(datatype)
  return Math.abs(x - y) <= Math.max(absolute, relative * Math.max(Math.abs(x), Math.abs(y)))
}

/** Return the new mapping of blank nodes if the terms are the same. Otherwise, return null. */
function matchTerm(a, b, mapping) {
  if (!a || !b) return a || b ? null : mapping
  if (a.type !== b.type || a.datatype !== b.datatype) return null
  if ((a.language ?? '').toLowerCase() !== (b.language ?? '').toLowerCase()) return null
  if (a.type === 'BlankNode') {
    if (mapping.has(a.value)) return mapping.get(a.value) === b.value ? mapping : null
    return [...mapping.values()].includes(b.value) ? null : new Map(mapping).set(a.value, b.value)
  }
  const same = NUMBERS.has(a.datatype) ? sameNumber(a.value, b.value, a.datatype) : a.value === b.value
  return same ? mapping : null
}

const matchRow = (a, b, mapping) => a.reduce((map, term, i) => map && matchTerm(term, b[i], map), mapping)

/** Find a mapping between the blank nodes that makes the rows equal. */
export function sameRows(a, b, ordered, mapping = new Map()) {
  if (a.length !== b.length) return false
  if (a.length === 0) return true
  const [first, ...rest] = a
  const candidates = ordered ? [0] : b.keys()
  for (const i of candidates) {
    const next = matchRow(first, b[i], mapping)
    if (next && sameRows(rest, b.toSpliced(i, 1), ordered, next)) return true
  }
  return false
}

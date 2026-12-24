const XSD = 'http://www.w3.org/2001/XMLSchema#'
const NUMBERS = new Set(['integer', 'decimal', 'float', 'double'].map((name) => XSD + name))
const TOLERANCE = 1e-9

function sameNumber(a, b) {
  const [x, y] = [a, b].map((text) => Number(text.replace('INF', 'Infinity')))
  return Object.is(x, y) || x === y || Math.abs(x - y) <= TOLERANCE * Math.max(Math.abs(x), Math.abs(y))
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
  const same = NUMBERS.has(a.datatype) ? sameNumber(a.value, b.value) : a.value === b.value
  return same ? mapping : null
}

const matchRow = (a, b, mapping) => a.reduce((map, term, i) => map && matchTerm(term, b[i], map), mapping)

/** Find a mapping between the blank nodes that makes the rows equal. */
// [impl->dsn~book-jena-comparison~2]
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

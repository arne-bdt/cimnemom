export const MAX_ROWS = 100
export const QUAD_COLUMNS = ['subject', 'predicate', 'object']

/** Convert an RDF term to a plain object that a worker can send. */
export function toPlain(term) {
  if (!term) return null
  if (term.termType === 'Quad') {
    const parts = QUAD_COLUMNS.map((name) => toPlain(term[name]).value)
    return { type: 'Quad', value: `<<( ${parts.join(' ')} )>>` }
  }
  const plain = { type: term.termType, value: term.value }
  if (term.termType === 'Literal') {
    plain.datatype = term.datatype.value
    if (term.language) plain.language = term.language
  }
  return plain
}

export const quadToRow = (quad) => QUAD_COLUMNS.map((name) => toPlain(quad[name]))

export const booleanResult = (value) => ({
  columns: ['result'],
  rows: [[{ type: 'Literal', value: String(value), datatype: 'http://www.w3.org/2001/XMLSchema#boolean' }]],
  more: false,
})

/** Read one item more than the maximum to find out if there are more. Then stop the source. */
// [impl->dsn~book-result-limit~1]
export async function readRows(source, toRow) {
  const rows = []
  for await (const item of source) {
    if (rows.length === MAX_ROWS) {
      source.destroy?.()
      return { rows, more: true }
    }
    rows.push(toRow(item))
  }
  return { rows, more: false }
}

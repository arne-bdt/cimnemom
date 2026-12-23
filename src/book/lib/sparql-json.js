import { booleanResult, QUAD_COLUMNS, readRows } from './result.js'

const TYPES = { uri: 'NamedNode', bnode: 'BlankNode', literal: 'Literal', 'typed-literal': 'Literal' }

function fromJson(term) {
  if (!term) return null
  if (term.type === 'triple') {
    return { type: 'Quad', value: `<<( ${QUAD_COLUMNS.map((name) => fromJson(term.value[name]).value).join(' ')} )>>` }
  }
  const plain = { type: TYPES[term.type], value: term.value }
  if (plain.type === 'Literal') {
    const language = term['xml:lang']
    plain.datatype = language ? 'http://www.w3.org/1999/02/22-rdf-syntax-ns#langString'
      : term.datatype ?? 'http://www.w3.org/2001/XMLSchema#string'
    if (language) plain.language = language
  }
  return plain
}

/** Read the format "SPARQL Query Results JSON". */
export async function readJson(json) {
  if (typeof json.boolean === 'boolean') return booleanResult(json.boolean)
  const columns = json.head.vars
  return { columns, ...await readRows(json.results.bindings, (row) => columns.map((name) => fromJson(row[name]))) }
}

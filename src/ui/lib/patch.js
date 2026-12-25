/** Read RDF Patch as the store writes it: one statement on each line. */

export const MAX_STATEMENTS = 20000
const TERM = /<([^>]*)>|"((?:[^"\\]|\\.)*)"(?:\^\^<([^>]*)>|@([A-Za-z0-9-]+(?:--[a-z]+)?))?|_:(\S+)|(true|false)(?= )|([+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?)(?= )/y
const XSD = 'http://www.w3.org/2001/XMLSchema#'
/** The store writes these values without quotation marks. */
const numberType = (value) => XSD + (/e/i.test(value) ? 'double' : value.includes('.') ? 'decimal' : 'integer')
const ESCAPES = { t: '\t', n: '\n', r: '\r', b: '\b', f: '\f' }
const unescape = (value) => value.replace(/\\(?:u([0-9A-Fa-f]{4})|U([0-9A-Fa-f]{8})|(.))/g, (_, short, long, character) => short || long
  ? String.fromCodePoint(Number.parseInt(short ?? long, 16)) : ESCAPES[character] ?? character)

/** The terms of a statement in the format N-Triples or N-Quads. */
export function readTerms(line, start = 0) {
  const terms = []
  let position = start
  while (position < line.length) {
    while (line[position] === ' ' || line[position] === '\t' || line[position] === '\r') position++
    if (line[position] === '.' || position >= line.length) break
    TERM.lastIndex = position
    const match = TERM.exec(line)
    if (!match) throw new Error(`This line is not readable: ${line}`)
    position = TERM.lastIndex
    terms.push(match[1] !== undefined ? { type: 'uri', value: unescape(match[1]) } : match[5] !== undefined ? { type: 'bnode', value: match[5] }
      : match[6] ? { type: 'literal', value: match[6], datatype: `${XSD}boolean` } : match[7] ? { type: 'literal', value: match[7], datatype: numberType(match[7]) }
      : { type: 'literal', value: unescape(match[2]), datatype: match[3], 'xml:lang': match[4] })
  }
  return terms
}

export function readPatch(text) {
  return text.split('\n').filter((line) => /^[AD] /.test(line)).map((line) => {
    const [subject, property, value, graph] = readTerms(line, 2)
    return { isAdded: line[0] === 'A', subject: subject.value, property: property.value, value, graph: graph?.value ?? '' }
  })
}

// [impl->dsn~ui-commit~1]
/** The changes for each object. The information of the server about working data is not a change of the user. */
export function changedObjects(changes) {
  const objects = new Map()
  for (const change of changes) {
    if (!/^cgmes:(model|boundary|common):/.test(change.graph)) continue
    const key = `${change.graph} ${change.subject}`
    if (!objects.has(key)) objects.set(key, { iri: change.subject, graph: change.graph, properties: new Map() })
    const { properties } = objects.get(key)
    if (!properties.has(change.property)) properties.set(change.property, { property: change.property, before: [], after: [] })
    properties.get(change.property)[change.isAdded ? 'after' : 'before'].push(change.value)
  }
  return [...objects.values()].map((object) => ({ ...object, properties: [...object.properties.values()] }))
}

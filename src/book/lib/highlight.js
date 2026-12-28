import { element } from './element.js'

const KEYWORDS = new Set(`a add all as asc ask base bind by clear construct copy create data default delete desc describe distinct drop exists filter from graph group
  having in insert into limit load minus move named not offset optional order prefix reduced select separator service silent to true false undef union using values
  where with`.split(/\s+/))
const FUNCTIONS = new Set(`abs avg bnode bound ceil coalesce concat contains count datatype day encode_for_uri floor group_concat hours if iri isblank isiri isliteral
  isnumeric isuri lang langmatches lcase max md5 min minutes month now rand regex replace round sameterm sample seconds sha1 sha256 sha384 sha512 str strafter
  strbefore strdt strends strlang strlen strstarts struuid substr sum timezone tz ucase uri uuid year`.split(/\s+/))
/** The sequence is important: "#" starts a comment, but not in an IRI or in a string. A string without an end stops at the end of its line. */
const PARTS = [
  ['iri', /<[^<>"{}|^`\\\s]*>/],
  ['string', /"""[^]*?(?:"""|$)|'''[^]*?(?:'''|$)|"(?:[^"\\\n]|\\.)*"?|'(?:[^'\\\n]|\\.)*'?/],
  ['comment', /#[^\n]*/],
  ['variable', /[?$][\p{L}\p{N}_]+/],
  ['keyword', /@[a-zA-Z]+(?:-[a-zA-Z0-9]+)*/],
  ['name', /(?:[\p{L}_](?:[\p{L}\p{N}_.-]*[\p{L}\p{N}_-])?)?:(?:[\p{L}\p{N}_:%](?:[\p{L}\p{N}_:%.-]*[\p{L}\p{N}_:%-])?)?/],
  ['number', /(?:\d+(?:\.\d+)?|\.\d+)(?:[eE][+-]?\d+)?/],
  ['word', /[\p{L}_][\p{L}\p{N}_]*/],
]
const PATTERN = new RegExp(PARTS.map(([, pattern]) => `(${pattern.source})`).join('|'), 'gu')
const QUERY_PROPERTY = /:(?:select|ask|construct|update)\s*$/

/**
 * Divide a query or a set of shapes into parts with a kind. A part without a meaning has the kind "". All parts together are the text.
 * This is no parser: it also operates while the reader writes. An unknown word gets no kind, thus the reader can see a typing error.
 */
// [impl->dsn~book-highlight~1]
export function partsOf(text) {
  const parts = []
  let end = 0
  for (const match of text.matchAll(PATTERN)) {
    if (match.index > end) parts.push(['', text.slice(end, match.index)])
    let kind = PARTS[match.slice(1).findIndex((group) => group !== undefined)][0]
    const [found] = match
    if (kind === 'word') kind = KEYWORDS.has(found.toLowerCase()) ? 'keyword' : FUNCTIONS.has(found.toLowerCase()) ? 'function' : ''
    // A shape can contain a query as a string.
    if (kind === 'string' && /^("""|''')[^]*\1$/.test(found) && found.length >= 6 && QUERY_PROPERTY.test(text.slice(0, match.index))) {
      parts.push(['string', found.slice(0, 3)], ...partsOf(found.slice(3, -3)), ['string', found.slice(-3)])
    } else parts.push([kind, found])
    end = match.index + found.length
  }
  if (end < text.length) parts.push(['', text.slice(end)])
  return parts
}

/** A layer with colors behind a text field. The text of the field itself is transparent, thus the field operates as before. */
export function highlighted(editor) {
  const code = element('code')
  const layer = element('pre', { ariaHidden: 'true' }, code)
  // The field can have scroll bars. Thus its text can move farther than the layer could scroll.
  const scroll = () => { code.style.transform = `translate(${-editor.scrollLeft}px, ${-editor.scrollTop}px)` }
  const show = () => {
    code.replaceChildren(...partsOf(editor.value).map(([kind, text]) => kind ? element('span', { className: kind }, text) : text))
    scroll()
  }
  editor.addEventListener('input', show)
  editor.addEventListener('scroll', scroll)
  return { field: element('div', { className: 'editor' }, layer, editor), show }
}

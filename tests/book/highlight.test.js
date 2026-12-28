// @vitest-environment happy-dom
import { readdirSync, readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import { element } from '../../src/book/lib/element.js'
import { highlighted, partsOf } from '../../src/book/lib/highlight.js'

const kinds = (text) => partsOf(text).filter(([kind]) => kind).map(([kind, part]) => `${kind} ${part}`)
const EXAMPLES = 'src/book/public/examples/'

// [utest->dsn~book-highlight~1]
describe('the colors of an example', () => {
  it('finds the parts of a query', () => {
    expect(kinds('select (COUNT(?b) AS ?n) { ?b a cim:Breaker ; cim:Switch.open true . # all\n FILTER(?x > 1.5e3) }')).toEqual(['keyword select', 'function COUNT', 'variable ?b',
      'keyword AS', 'variable ?n', 'variable ?b', 'keyword a', 'name cim:Breaker', 'name cim:Switch.open', 'keyword true', 'comment # all', 'keyword FILTER', 'variable ?x', 'number 1.5e3'])
  })
  it('knows that a number sign or a keyword can be a part of a different thing', () => {
    expect(kinds('<http://a#select> "# no \\" comment" ex:in ex:a.b. _:where')).toEqual(['iri <http://a#select>', 'string "# no \\" comment"', 'name ex:in', 'name ex:a.b', 'name _:where'])
    expect(kinds('?a < ?b && ?c > ?d')).toEqual(['variable ?a', 'variable ?b', 'variable ?c', 'variable ?d'])
  })
  it('gives an incorrect word no color', () => expect(kinds('SELCT ?a')).toEqual(['variable ?a']))
  it('ends an incomplete string at the end of its line', () => expect(kinds('"open\nSELECT')).toEqual(['string "open', 'keyword SELECT']))
  it('shows the query in a shape as a query', () => {
    expect(kinds('sh:select """SELECT $this""" ; sh:message """SELECT $this"""')).toEqual(['name sh:select', 'string """', 'keyword SELECT', 'variable $this', 'string """',
      'name sh:message', 'string """SELECT $this"""'])
  })
  it.each(readdirSync(EXAMPLES))('changes no character of %s, and knows all words', (file) => {
    const text = readFileSync(EXAMPLES + file, 'utf8')
    const parts = partsOf(text)
    expect(parts.map(([, part]) => part).join('')).toBe(text)
    expect(parts.filter(([kind, part]) => !kind && /\p{L}/u.test(part))).toEqual([])
  })
  it('follows the field, and text never becomes HTML', () => {
    const editor = element('textarea', { value: 'ASK' })
    const { field, show } = highlighted(editor)
    show()
    expect(field.querySelector('.keyword').textContent).toBe('ASK')
    editor.value = '"<img src=x>" ?a'
    editor.dispatchEvent(new Event('input'))
    expect(field.querySelector('pre').textContent).toBe('"<img src=x>" ?a')
    expect(field.querySelector('img')).toBeNull()
  })
})

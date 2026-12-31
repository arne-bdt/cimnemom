import { describe, expect, it, vi } from 'vitest'
import { hiddenSides, watchSides } from '../../src/ui/lib/widetable.js'
import { readClasses } from '@cimnemom/cim'
import * as table from '../../src/ui/lib/table.js'

const CIM = 'http://iec.ch/TC57/CIM100#'
const XSD = 'http://www.w3.org/2001/XMLSchema#'
const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
const uri = (value) => ({ type: 'uri', value })
const literal = (value, more = {}) => ({ type: 'literal', value, ...more })
const mark = (profile, name, marks) => ({ graph: uri(`cgmes:schema:${profile}`), class: uri(CIM + name), concrete: literal('true'), described: literal(`${marks}`) })
const classes = readClasses([mark('EQ', 'Breaker', false), mark('SSH', 'Breaker', true)])
const field = (name, kind, more = {}) => [CIM + name, { property: CIM + name, name, kind, datatype: kind === 'value' ? `${XSD}string` : '', range: '', isRequired: false, isMany: false, ...more }]
const fields = new Map([['EQ', new Map([field('IdentifiedObject.name', 'value'), field('IdentifiedObject.mRID', 'fixed'), field('Breaker.current', 'value', { datatype: `${XSD}float` }),
  field('Breaker.kind', 'choice', { range: `${CIM}Kind` }), field('Equipment.Container', 'link')])], ['SSH', new Map([field('IdentifiedObject.name', 'value'), field('Switch.open', 'value', { datatype: `${XSD}boolean` })])]])
const EQ = 'cgmes:model:EQ:north:x'
const SSH = 'cgmes:model:SSH:north:x'
const models = [{ graph: 'cgmes:model:EQ', data: EQ, mas: 'north' }, { graph: 'cgmes:model:SSH', data: SSH, mas: 'north' }]
const [A, B, C] = ['a', 'b', 'c'].map((digit) => `urn:uuid:${digit.repeat(8)}-0000-4000-8000-000000000000`)
const fact = (object, graph, property, value) => ({ object: uri(object), graph: uri(graph), property: uri(property === TYPE ? TYPE : CIM + property), value })
const facts = [A, B].flatMap((object) => [fact(object, EQ, TYPE, uri(`${CIM}Breaker`)), fact(object, EQ, 'IdentifiedObject.name', literal(object === A ? 'one' : '=two')), fact(object, EQ, 'Breaker.current', literal('1.0', { datatype: `${XSD}float` }))])
const rows = table.readRows(facts, { objects: [A, B, C], types: [`${CIM}Breaker`], homes: [EQ], models, fields: new Map([[`${CIM}Breaker`, fields]]), classes })
const columns = table.columnsOf(rows)
const choices = new Map([[`${CIM}Kind`, [`${CIM}Kind.oil`, `${CIM}Kind.air`]]])
const cell = (object, name) => `${object} ${CIM}${name}`
const short = (changes) => changes.map((c) => `${c.isAdded ? 'A' : 'D'} ${c.graph.split(':')[2]} ${c.property.split('#')[1].replace(/^.*\./, '')} ${c.value.value.replace(CIM, '')}`)

// [utest->dsn~ui-table~6]
describe('the table', () => {
  it('has one row for each object that exists, and the name first', () => {
    expect(rows.map(({ object }) => object)).toEqual([A, B])
    expect(columns.map(({ name }) => name).slice(0, 2)).toEqual(['IdentifiedObject.name', 'Breaker.current'])
    expect(columns).toHaveLength(6)
  })
  it('changes the same graphs as the form', () => {
    const { changes, problems } = table.tableChanges(rows, new Map([[cell(A, 'IdentifiedObject.name'), 'new'], [cell(A, 'Switch.open'), 'TRUE'], [cell(B, 'Breaker.kind'), 'oil'], [cell(B, 'Breaker.current'), '1.0']]), choices)
    expect(problems.size).toBe(0)
    expect(short(changes)).toEqual(['D EQ name one', 'A EQ name new', 'A SSH type Breaker', 'A SSH open true', 'A EQ kind Kind.oil'])
  })
  it('shows the problem of each cell', () => {
    const wrong = [['Breaker.current', '1,5', 'decimal point'], ['Breaker.kind', 'gas', 'does not contain'], ['Equipment.Container', 'North', 'identifier'], ['Equipment.Container', `${A} ${B}`, 'Only one'], ['IdentifiedObject.mRID', 'x', 'cannot change']]
    for (const [name, text, problem] of wrong) {
      const result = table.tableChanges(rows, new Map([[cell(A, name), text]]), choices)
      expect(result.problems.get(cell(A, name))).toContain(problem)
      expect(result.changes).toEqual([])
    }
  })
  it('accepts cells from a spreadsheet', () => {
    const cells = table.pasteCells('x\t2\r\ny\t3\r\nz\t4\r\n', rows, columns, 0, 0)
    expect([...cells.values()]).toEqual(['x', '2', 'y', '3'])
    expect(cells.get(cell(B, 'Breaker.current'))).toBe('3')
  })
})

// [utest->dsn~ui-wide-tables~2]
it('a wide table knows at which side more columns are', () => {
  const sides = (scrollLeft) => { const { left, right } = hiddenSides({ scrollLeft, scrollWidth: 900, clientWidth: 400 }); return [left, right] }
  expect([0, 200, 500].map(sides)).toEqual([[false, true], [true, true], [true, false]])
  // A browser can round the sizes.
  expect(hiddenSides({ scrollLeft: 0.6, scrollWidth: 401, clientWidth: 400 })).toEqual({ left: false, right: false })
})
it('a wide table tells only the changes of its sides, until the page closes', () => {
  const observer = { observe: vi.fn(), disconnect: vi.fn() }
  let resize
  vi.stubGlobal('ResizeObserver', function (look) { resize = look; return observer })
  const node = Object.assign(new EventTarget(), { scrollLeft: 0, scrollWidth: 900, clientWidth: 400, firstElementChild: 'content' })
  const tell = vi.fn()
  const stop = watchSides(node, tell)
  resize()
  const scroll = (to) => { node.scrollLeft = to; node.dispatchEvent(new Event('scroll')) }
  scroll(200)
  scroll(210)
  expect(tell.mock.calls).toEqual([[{ left: false, right: true }], [{ left: true, right: true }]])
  // The size of the content can change without a change of the table.
  expect(observer.observe.mock.calls.flat()).toEqual([node, 'content'])
  stop()
  scroll(500)
  expect([tell.mock.calls.length, observer.disconnect.mock.calls.length]).toEqual([2, 1])
  vi.unstubAllGlobals()
})

// [utest->dsn~ui-table~6]
// [utest->dsn~ui-csv~6]
it('tells why a table does not contain all objects', () => {
  const text = (shown, all, isSearch, isCut) => table.absentText({ shown, all, isSearch, isCut })
  expect([text(3, 3, false, false), text(3, 3, true, false)]).toEqual(['', ''])
  expect(text(50000, 50001, false, false)).toBe('The table and the export contain only 50,000 of them. Search for a name to select fewer objects.')
  // The search found more than the limit of the administrator permits.
  expect(text(10000, 10000, true, true)).toBe('The table and the export contain only 10,000 of them. Enter a longer part of the name to find fewer objects. An administrator can increase the setting nmm.ui.max-found.')
  expect(text(50000, 60000, true, false)).not.toContain('administrator')
})

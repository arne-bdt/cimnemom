import { describe, expect, it } from 'vitest'
import { hiddenSides } from '../../src/ui/lib/widetable.js'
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
const rows = table.readRows(facts, { objects: [A, B, C], types: [`${CIM}Breaker`], homes: [EQ], models, fields, classes })
const columns = table.columnsOf(rows)
const choices = new Map([[`${CIM}Kind`, [`${CIM}Kind.oil`, `${CIM}Kind.air`]]])
const cell = (object, name) => `${object} ${CIM}${name}`
const short = (changes) => changes.map((c) => `${c.isAdded ? 'A' : 'D'} ${c.graph.split(':')[2]} ${c.property.split('#')[1].replace(/^.*\./, '')} ${c.value.value.replace(CIM, '')}`)

// [utest->dsn~ui-table~3]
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

// [utest->dsn~ui-csv~2]
describe('a CSV file', () => {
  it('has all separators, quotation marks and line ends', () => {
    expect(table.readTable('\ufeffa;"b;1"\r\n"c ""d""";"e\nf"\r\n\r\n')).toEqual([['a', 'b;1'], ['c "d"', 'e\nf']])
    expect(table.readTable('a,b\nc,')).toEqual([['a', 'b'], ['c', '']])
    expect(table.readTable('a\tb"c')).toEqual([['a', 'b"c']])
  })
  it('causes no change if the user exports and imports it', () => {
    const text = table.writeTable(rows, columns)
    expect(text).toContain('"\'=two"')
    const { problems, objects, texts } = table.readCsv(text, columns)
    expect([problems, objects]).toEqual([[], [A, B]])
    expect(texts.get(cell(B, 'IdentifiedObject.name'))).toBe('=two')
    expect(table.tableChanges(rows, texts, choices)).toEqual({ changes: [], problems: new Map() })
  })
  it('must use UTF-8', () => {
    expect(table.decode(new TextEncoder().encode('Umspannwerk Süd'))).toBe('Umspannwerk Süd')
    expect(() => table.decode(new Uint8Array([0x53, 0xfc, 0x64]))).toThrow('CSV UTF-8')
  })
  it('deletes a value with an empty cell, but not with an absent cell', () => {
    const { texts } = table.readCsv(`Identifier,Breaker.current,IdentifiedObject.name\n${A},\n`, columns)
    expect(short(table.tableChanges(rows, texts, choices).changes)).toEqual(['D EQ current 1.0'])
  })
  it('reports incorrect lines and columns', () => {
    expect(table.readCsv('Name\nx', columns).problems[0]).toContain('Identifier')
    expect(table.readCsv(`Identifier,No.such\nx,1\n${A},1\n${A},2`, columns).problems).toEqual(['The objects of this type have no property "No.such".', 'Line 2 has no identifier.', 'Line 4 has the same identifier as a line before it.'])
  })
})

// [utest->dsn~ui-wide-tables~1]
it('a wide table knows at which side more columns are', () => {
  const sides = (scrollLeft) => { const { left, right } = hiddenSides({ scrollLeft, scrollWidth: 900, clientWidth: 400 }); return [left, right] }
  expect([0, 200, 500].map(sides)).toEqual([[false, true], [true, true], [true, false]])
  // A browser can round the sizes.
  expect(hiddenSides({ scrollLeft: 0.6, scrollWidth: 401, clientWidth: 400 })).toEqual({ left: false, right: false })
})

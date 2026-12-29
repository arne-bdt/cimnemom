import { describe, expect, it } from 'vitest'
import { readClasses } from '@cimnemom/cim'
import * as csv from '../../src/ui/lib/csv.js'
import { readFieldsOf, updateOf } from '../../src/ui/lib/edit.js'
import { columnsOf, newRow, readLines, readRows, readTable } from '../../src/ui/lib/table.js'
import { namedQuery } from '../../src/ui/lib/objects.js'

const CIM = 'http://iec.ch/TC57/CIM100#'
const XSD = 'http://www.w3.org/2001/XMLSchema#'
const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
const uri = (value) => ({ type: 'uri', value })
const literal = (value, datatype) => ({ type: 'literal', value, ...datatype && { datatype } })
const mark = (profile, name, marks, parent) => ({ graph: uri(`cgmes:schema:${profile}`), class: uri(CIM + name), concrete: literal(`${!parent}`), described: literal(`${marks}`) })
const child = (name, parent) => ({ graph: uri('cgmes:schema:EQ'), class: uri(CIM + name), concrete: literal('true'), described: literal('false'), parent: uri(CIM + parent) })
/** A load has one subtype, and "Equipment" creates no objects. */
const classes = readClasses([{ ...mark('EQ', 'Equipment', false), concrete: literal('false') }, child('Load', 'Equipment'), child('Farm', 'Load'), mark('EQ', 'Place', false), mark('SSH', 'Load', true), mark('SSH', 'Farm', true)])
const property = (type, name, more) => ({ class: uri(CIM + type), graph: uri(`cgmes:schema:${more.profile ?? 'EQ'}`), property: uri(CIM + name), multiplicity: literal(more.isRequired ? 'M:1' : 'M:0..1'),
  ...more.primitive && { datatype: uri(`${CIM}${more.primitive}`), isPrimitive: literal('true') }, ...more.range && { range: uri(CIM + more.range) }, isEnumeration: literal(`${more.isChoice ?? false}`) })
const shared = (type) => [property(type, 'IdentifiedObject.name', { primitive: 'String', isRequired: true }), property(type, 'IdentifiedObject.mRID', { primitive: 'String' }), property(type, 'Load.pfixed', { primitive: 'Float' }),
  property(type, 'Load.count', { primitive: 'Integer' }), property(type, 'Load.on', { primitive: 'Boolean' }), property(type, 'Load.kind', { range: 'Kind', isChoice: true }), property(type, 'Load.Place', { range: 'Place', isRequired: true }),
  property(type, 'Load.p', { primitive: 'Float', profile: 'SSH' })]
const [LOAD, FARM] = ['Load', 'Farm'].map((name) => CIM + name)
const fields = readFieldsOf([...shared('Load'), ...shared('Farm'), property('Farm', 'Farm.area', { primitive: 'Float' })], classes, [LOAD, FARM])
const [EQ, SSH, OTHER] = ['cgmes:model:EQ:north:x', 'cgmes:model:SSH:north:x', 'cgmes:model:EQ:south:x']
const models = [{ graph: 'cgmes:model:EQ', data: EQ, mas: 'north' }, { graph: 'cgmes:model:SSH', data: SSH, mas: 'north' }]
const id = (digit) => `urn:uuid:${`${digit}`.repeat(8)}-0000-4000-8000-000000000000`
const [A, B, P, Q] = ['a', 'b', 'c', 'd'].map(id)
const fact = (object, graph, name, value) => ({ object: uri(object), graph: uri(graph), property: uri(name === TYPE ? TYPE : CIM + name), value })
const float = (value) => literal(value, `${XSD}float`)
const facts = [A, B].flatMap((object) => [fact(object, EQ, TYPE, uri(object === A ? LOAD : FARM)), fact(object, EQ, 'IdentifiedObject.name', literal(object === A ? 'one' : '=two')), fact(object, EQ, 'IdentifiedObject.mRID', literal(object.slice(9))),
  fact(object, EQ, 'Load.pfixed', float('1.50')), fact(object, EQ, 'Load.on', literal('true', `${XSD}boolean`)), fact(object, EQ, 'Load.Place', uri(P)), fact(object, SSH, TYPE, uri(LOAD)), fact(object, SSH, 'Load.p', float('-7.0'))])
const settings = { types: [LOAD, FARM], homes: [EQ], models, fields, classes }
const rows = readRows(facts, { objects: [A, B], ...settings })
const patterns = new Map([LOAD, FARM].map((type) => [type, newRow(type, EQ, settings)]))
const columns = columnsOf([...patterns.values(), ...rows])
const named = new Map([['South', [{ iri: Q, type: `${CIM}Place` }, { iri: A, type: LOAD }]], ['Twice', [{ iri: P, type: `${CIM}Place` }, { iri: Q, type: `${CIM}Place` }]]])
const choices = new Map([[`${CIM}Kind`, [`${CIM}Kind.city`, `${CIM}Kind.farm`]]])

/** The complete import of a text */
function read(text, { type = LOAD, hasComma = false } = {}) {
  let number = 0
  const { entries, problems } = csv.readEntries(csv.readFile(text), { rows, patterns, type, columns, newIdentifier: () => id(++number) })
  const plan = csv.planOf(entries, { classes, fields, named, choices, hasComma })
  return { ...plan, entries, notes: csv.describe([...problems, ...plan.problems]) }
}
/** What the deletion of a load changes if some data comes from a calculation */
const deleteWith = (results) => {
  const { entries } = csv.readEntries(csv.readFile(`Identifier,Action\n${A},delete`), { rows, patterns, type: LOAD, columns, newIdentifier: () => '' })
  return csv.planOf(entries, { classes, fields, named, choices, hasComma: false, results: new Set(results) })
}
const short = (changes) => changes.map((c) => `${c.isAdded ? 'A' : 'D'} ${c.graph.split(':')[2]} ${c.subject.slice(9, 10)} ${c.property.split('#')[1].replace(/^.*\./, '')} ${c.value.value.replace(CIM, '')}`)
const equal = { added: 0, changed: 0, deleted: 0, equal: 2, values: 0 }

// [utest->dsn~ui-csv~6]
describe('a CSV file', () => {
  it('has all separators, quotation marks and line ends', () => {
    expect(readTable('\ufeffa;"b;1"\r\n"c ""d""";"e\nf"\r\n\r\n')).toEqual([['a', 'b;1'], ['c "d"', 'e\nf']])
    expect(readTable('a,b\nc,')).toEqual([['a', 'b'], ['c', '']])
    expect(readTable('a\tb"c')).toEqual([['a', 'b"c']])
    // The number of a line is the one of the spreadsheet.
    expect(readLines('a,b\n\n"c\nd",e\nf,g').map(({ line }) => line)).toEqual([1, 3, 4])
  })
  it('must use UTF-8', () => {
    expect(csv.decode(new TextEncoder().encode('Umspannwerk Süd'))).toBe('Umspannwerk Süd')
    expect(() => csv.decode(new Uint8Array([0x53, 0xfc, 0x64]))).toThrow('CSV UTF-8')
  })
  it('causes no change if the user exports and imports it', () => {
    for (const hasComma of [false, true]) for (const hasTypes of [false, true]) {
      const text = csv.writeCsv(rows, csv.usedColumns(rows, columns), { hasComma, hasTypes, nameOf: () => '=North', unitOf: () => 'MW' })
      expect(text).toContain('"\'=two"').toContain('"Name of Load.Place"').toContain(hasComma ? '"1,50"' : '"1.50"')
      const { changes, counts, notes } = read(text, { hasComma })
      expect([changes, counts, notes]).toEqual([[], equal, []])
    }
  })
  it('stays valid after a spreadsheet changed the form of the values', () => {
    expect(read(`Identifier;Load.pfixed;Load.on;Load.p\n${A};1,5;WAHR;-7\n${B};1,5;TRUE;-7\n;;;\n`, { hasComma: true })).toMatchObject({ changes: [], counts: equal, notes: [] })
  })
  it('stays valid in the old form, with a line for the units', () => {
    expect(short(read(`Identifier,IdentifiedObject.mRID,Load.pfixed\nUnit,,MW\n${A},${A.slice(9)},2\n`).changes)).toEqual(['D EQ a pfixed 1.50', 'A EQ a pfixed 2'])
  })
  it('contains the mRID only if it is different from the identifier', () => {
    const names = (list) => csv.usedColumns(list, columns).map(({ name }) => name)
    expect(names(rows)).not.toContain('IdentifiedObject.mRID')
    const other = readRows(facts.map((item) => item.property.value.endsWith('mRID') ? { ...item, value: literal('x') } : item), { objects: [A], ...settings })
    expect(csv.usedColumns(other, columnsOf(other)).map(({ name }) => name)).toContain('IdentifiedObject.mRID')
  })
  it('for the first objects has all columns, with the necessary ones first', () => {
    const text = csv.writeCsv([], csv.emptyColumns(columnsOf([...patterns.values()])), { hasTypes: true, hasComma: true })
    expect(readTable(text)).toEqual([['Identifier', 'Action', 'Type', 'IdentifiedObject.name', 'Load.Place', 'Farm.area', 'Load.count', 'Load.kind', 'Load.on', 'Load.p', 'Load.pfixed']])
    expect(read(text)).toMatchObject({ changes: [], counts: { ...equal, equal: 0 }, notes: [] })
  })
})

// [utest->dsn~ui-csv~6]
describe('the import of a CSV file', () => {
  it('makes a new object from a line without an identifier', () => {
    const { changes, counts, missing, notes } = read('Identifier,IdentifiedObject.name,Load.Place,Load.p,Load.kind\n,new,South,3,city\n,,,,\n,other,,,')
    expect(notes).toEqual([])
    expect(short(changes)).toEqual(['A EQ 1 type Load', 'A EQ 1 name new', 'A EQ 1 kind Kind.city', `A EQ 1 Place ${Q}`, 'A SSH 1 type Load', 'A SSH 1 p 3', `A EQ 1 mRID ${id(1).slice(9)}`,
      'A EQ 2 type Load', 'A EQ 2 name other', `A EQ 2 mRID ${id(2).slice(9)}`])
    expect(counts).toEqual({ ...equal, added: 2, equal: 0 })
    expect([...missing]).toEqual([[`${CIM}Load.Place`, 1]])
  })
  it('needs a type only if the type of the table creates no objects', () => {
    const text = 'Identifier,Type,Farm.area\n,Farm,1\n,,\n,,2'
    expect(read(text).notes).toEqual(['Line 4, column "Farm.area": An object of the type Load has no such property.'])
    expect(read(text, { type: `${CIM}Equipment` }).notes).toEqual(['Line 4, column "Type": Enter one of these types: Load, Farm.'])
    expect(read(`Identifier,Type\n${A},Farm`).notes[0]).toContain('The type of an object cannot change')
  })
  it('names the profile that the selected data does not have', () => {
    const south = newRow(LOAD, OTHER, { ...settings, models: [...models, { graph: 'cgmes:model:EQ', data: OTHER, mas: 'south' }] })
    const entry = { line: 2, row: { ...south, object: id(1) }, isDeleted: false, cells: [{ property: `${CIM}Load.p`, name: 'Load.p', text: '3' }] }
    expect(csv.planOf([entry], { classes, fields, named, choices, hasComma: false }).problems).toEqual([{ line: 2, column: 'Load.p', text: 'The data of this object has no model of the profile SSH, which contains this property.' }])
  })
  it('deletes an object in all profiles, but only with the word "delete"', () => {
    const { changes, counts } = read(`Identifier,Action,Load.pfixed\n${A},Delete,x`)
    expect(counts).toEqual({ ...equal, deleted: 1, equal: 0 })
    expect(changes).toHaveLength(8)
    expect(changes.every(({ isAdded, subject }) => !isAdded && subject === A)).toBe(true)
    expect(read(`Identifier,Action\n${A},remove\n,delete`).notes).toEqual(['Line 2, column "Action": Only the word "delete" is possible.', 'Line 3, column "Identifier": To delete an object, enter its identifier.'])
  })
  it('counts the values that an empty cell deletes, but an absent cell deletes nothing', () => {
    const { changes, counts } = read(`Identifier,Load.pfixed,Load.p\n${A},\n${B},,5`)
    expect(short(changes)).toEqual(['D EQ a pfixed 1.50', 'D EQ b pfixed 1.50', 'D SSH b p -7.0', 'A SSH b p 5'])
    expect(counts).toEqual({ ...equal, changed: 2, equal: 0, values: 2 })
  })
  it('does not guess the meaning of a number', () => {
    const problem = (text, hasComma) => read(`Identifier;Load.pfixed;Load.count\n${A};${text}`, { hasComma }).notes[0]
    expect(problem('1.500', true)).toContain('Line 2, column "Load.pfixed": The number has a point.')
    expect(problem('0,5', false)).toContain('select "Decimal comma"')
    expect(problem('1,500,5', true)).toContain('is not a number')
    expect(problem('0x10', false)).toContain('Enter a number')
    expect(problem(';1,5', true)).toContain('Line 2, column "Load.count": Enter a whole number.')
    expect(short(read(`Identifier;Load.pfixed\n${A};0,5`, { hasComma: true }).changes)).toContain('A EQ a pfixed 0.5')
  })
  it('accepts the name of an object only if it is unique', () => {
    const text = `Identifier,Load.Place,Name of Load.Place\n${A},Twice,x\n${B},North,x\n,South,x`
    expect(read(text).notes).toEqual(['Line 2, column "Load.Place": 2 objects have the name "Twice". Enter the identifier.', 'Line 3, column "Load.Place": No Place has the name "North".'])
    expect(csv.namesIn(read(text).entries)).toEqual(['Twice', 'North', 'South'])
    expect(namedQuery(['a"b'], ['cgmes:model:EQ'], classes)).toContain('VALUES ?name { "a\\"b" }')
  })
  it('names the line and the column of each problem, in their sequence', () => {
    expect(csv.readFile('Name\nx').problems[0].text).toContain('Identifier')
    expect(read(`Identifier,No.such,Load.on,Load.on,\nx,1\n${id(9)},1\n${A},1,maybe,,y\n${A},2`).notes).toEqual(['Line 1, column "No.such": The objects of this type have no such property.', 'Line 1: The column 5 has values, but no name.', 'Line 1, column "Load.on": Two columns have this name.',
      'Line 2, column "Identifier": "x" is not an identifier. Leave the cell empty to make a new object.', `Line 3, column "Identifier": This context has no Load with the identifier ${id(9)}.`, 'Line 5, column "Identifier": A line before this one has the same identifier.'])
    expect(read(`Identifier,Load.on,IdentifiedObject.mRID\n${A},maybe,x\n,,y`).notes).toEqual(['Line 2, column "IdentifiedObject.mRID": This page cannot change this property.', 'Line 2, column "Load.on": Select true or false.', 'Line 3, column "IdentifiedObject.mRID": Leave this cell empty for a new object. The page cannot set this property.'])
    expect(csv.describe(Array.from({ length: 25 }, (_, i) => ({ line: i, column: '', text: 'x' }))).at(-1)).toBe('and 5 more problems')
    expect(csv.readFile('Identifier,a\n,1\n,2\n,3', 2).problems[0]).toMatchObject({ line: 4, text: expect.stringContaining('at most 2 objects') })
  })
  it('warns if the new objects of a file possibly exist', () => {
    const alike = (text) => csv.alikeIn(read(text).entries, rows, { classes, named, hasComma: false })
    expect(alike('Identifier,IdentifiedObject.name\n,one\n,three')).toBe(1)
    // Many terminals have the name "T1". Only the same name of the same equipment is unusual.
    expect(alike(`Identifier,IdentifiedObject.name,Load.Place\n,one,${P}\n,one,South`)).toBe(1)
    expect(alike(`Identifier,Type,IdentifiedObject.name\n${A},,one\n,Farm,one`)).toBe(0)
    const values = new Map()
    const storage = { getItem: (key) => values.get(key) ?? null, setItem: (key, value) => values.set(key, value) }
    csv.rememberFile('grid main', 'text', storage)
    expect([csv.isKnownFile('grid main', 'text', storage), csv.isKnownFile('grid main', 'texT', storage), csv.isKnownFile('grid work', 'text', storage)]).toEqual([true, false, false])
    expect([csv.warningFor({ alike: 0, isKnown: false }), csv.warningFor({ alike: 1, isKnown: false }), csv.warningFor({ alike: 0, isKnown: true })]).toEqual(['', expect.stringContaining('1 new object possibly exists'), expect.stringContaining('before')])
    csv.writeComma(true, storage)
    expect(csv.readComma(storage)).toBe(true)
  })
  it('shows the names of the new objects in the preview', () => {
    const { entries } = read('Identifier,IdentifiedObject.name\n,new')
    const result = csv.withNewObjects({ names: new Map(), objects: [{ iri: id(1), graph: SSH, name: '', type: '', home: SSH }, { iri: A, name: 'one' }] }, entries)
    expect(result.objects).toEqual([{ iri: id(1), graph: SSH, name: 'new', type: LOAD, home: EQ, isPlanned: true }, { iri: A, name: 'one' }])
  })
  it('sends the statements of one object together', () => {
    const update = updateOf(read('Identifier,IdentifiedObject.name\n,new').changes)
    expect(update.split(id(1)).length).toBe(2)
    expect(newRow(LOAD, OTHER, { ...settings, models: [...models, { graph: 'cgmes:model:EQ', data: OTHER, mas: 'south' }] }).sections.map(({ graph }) => graph)).toEqual([OTHER])
  })
})

// [utest->dsn~ui-study-deletion~2]
describe('a deletion with a CSV file in a study', () => {
  it('does not change the results of a calculation', () => {
    const { changes, counts, problems } = deleteWith([SSH])
    expect([new Set(changes.map(({ graph }) => graph)), counts.deleted, problems]).toEqual([new Set([EQ]), 1, []])
    expect(new Set(deleteWith([]).changes.map(({ graph }) => graph))).toEqual(new Set([EQ, SSH]))
  })
  it('is an error if only results contain the object', () => {
    expect(csv.describe(deleteWith([EQ, SSH]).problems)).toEqual(['Line 2, column "Action": Only results of calculations contain this object. The deletion does not change them.'])
  })
})

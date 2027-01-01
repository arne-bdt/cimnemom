import { describe, expect, it, vi } from 'vitest'
import { lostObjects, newerOf, notesOf } from '../../src/ui/lib/view.js'
import { brokenLinksQuery, changesSince } from '../../src/ui/lib/changes.js'
import { describeImport, exportPath, importPath, loadPath, receiversOf, runSteps, startsOf, typeOf, describeFile, STUDY_FORMS, studyPath, viewPath } from '../../src/ui/lib/files.js'
import { findTypes } from '../../src/ui/lib/find.js'
import * as objects from '../../src/ui/lib/objects.js'
import { changedObjects, readPatch } from '../../src/ui/lib/patch.js'
import { iri, commonProperties, homes, rank, readClasses } from '@cimnemom/cim'

const CIM = 'http://iec.ch/TC57/CIM100#'
const uri = (value) => ({ type: 'uri', value })
const literal = (value, more = {}) => ({ type: 'literal', value, ...more })
const row = (profile, name, parent, stereotypes = '') => ({ graph: uri(`cgmes:schema:${profile}`), class: uri(CIM + name), ...(parent && { parent: uri(CIM + parent) }),
  concrete: literal(`${stereotypes.includes('concrete')}`), described: literal(`${stereotypes.includes('Description')}`) })
const classes = readClasses([
  row('EQ', 'IdentifiedObject'), row('EQ', 'Equipment', 'IdentifiedObject'), row('EQ', 'Breaker', 'Equipment', 'concrete'), row('EQ', 'Line', 'IdentifiedObject', 'concrete'),
  row('EQBD', 'Line', 'IdentifiedObject', 'concrete'), row('SSH', 'Equipment', 'IdentifiedObject', 'concrete'), row('SSH', 'Breaker', 'Equipment', 'concrete Description'),
  row('TP', 'TopologicalNode', 'IdentifiedObject', 'concrete'), row('OP', 'Analog', 'IdentifiedObject', 'concrete')])
const EQ = 'cgmes:model:EQ'
const SSH = 'cgmes:model:SSH'
const TP = 'cgmes:model:TP'
const NAME = `${CIM}IdentifiedObject.name`
const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'

// [utest->dsn~ui-home-profile~1]
describe('the profile that creates an object', () => {
  it('has the class as concrete and not as a description', () => {
    expect(rank(classes, `${CIM}Breaker`, EQ)).toBe(0)
    expect(rank(classes, `${CIM}Breaker`, SSH)).toBe(2)
    expect(homes(classes, [{ type: `${CIM}Breaker`, graph: SSH }, { type: `${CIM}Breaker`, graph: EQ }])).toEqual([{ type: `${CIM}Breaker`, graph: EQ }])
  })
  it('is not a profile that describes a subclass', () => {
    expect(rank(classes, `${CIM}Equipment`, SSH)).toBe(2)
  })
  it('can be unknown, for example if one file contains more than one profile', () => {
    expect(rank(classes, `${CIM}Analog`, EQ)).toBe(1)
    expect(homes(classes, [{ type: `${CIM}Equipment`, graph: SSH }])).toHaveLength(1)
  })
})

// [utest->dsn~ui-types~4]
it('counts each object one time, although more than one profile contains it', () => {
  const count = (graph, type, number) => ({ graph: uri(graph), type: uri(CIM + type), count: literal(`${number}`) })
  const types = objects.readTypes([count(SSH, 'Breaker', 7), count(EQ, 'Breaker', 7), count(SSH, 'Equipment', 3), count(EQ, 'Line', 2), count('cgmes:boundary:EQ', 'Line', 4)], classes)
  expect(types.map(({ name, graphs, count, isCreated }) => [name, graphs, count, isCreated])).toEqual([
    ['Breaker', [EQ], 7, true], ['Equipment', [SSH], 3, false], ['Line', [EQ, 'cgmes:boundary:EQ'], 6, true]])
  // The list contains each concrete class, also without objects. A class that a profile only describes needs an object.
  expect(objects.allTypes(types.filter(({ name }) => name !== 'Line'), classes).map(({ name, count, creators, describers, isCreated }) => [name, count, creators, describers, isCreated])).toEqual([
    ['Analog', 0, ['OP'], [], true], ['Breaker', 7, ['EQ'], ['SSH'], true], ['Equipment', 3, ['SSH'], ['SSH'], false], ['Line', 0, ['EQ', 'EQBD'], [], true], ['TopologicalNode', 0, ['TP'], [], true]])
  expect(objects.allTypes([], classes).map(({ name }) => name)).not.toContain('Equipment')
})

describe('a type with subtypes', () => {
  // This schema has no class of CIM. The rules must operate for each RDFS file.
  const own = (name, parent, isConcrete = true) => row('X', name, parent, isConcrete ? 'concrete' : '')
  const schema = readClasses([own('Thing', null, false), own('Tool', 'Thing'), own('Saw', 'Tool'), own('Chain', 'Saw'), own('Plan', 'Thing')])
  const type = (name, count, graph = 'cgmes:model:X') => ({ type: CIM + name, name, graphs: count ? [graph] : [], count, isCreated: true, creators: ['X'], describers: [] })
  const types = objects.withSubtypes([type('Tool', 0), type('Saw', 2), type('Chain', 3, 'cgmes:common:X'), type('Plan', 9)], schema)
  const find = (name) => types.find((item) => item.name === name)
  // [utest->dsn~ui-types~4]
  it('also counts the objects of its subtypes', () => {
    expect(types.map(({ name, total, parts }) => [name, total, parts.map((part) => part.name)])).toEqual([['Chain', 3, []], ['Plan', 9, []], ['Saw', 5, ['Chain']], ['Thing', 14, ['Plan', 'Chain', 'Saw']], ['Tool', 5, ['Chain', 'Saw']]])
    expect([find('Thing').isGeneral, find('Tool').isGeneral]).toEqual([true, undefined])
    expect(objects.membersOf(find('Tool'))).toEqual({ types: ['Chain', 'Saw'].map((name) => CIM + name), graphs: ['cgmes:common:X', 'cgmes:model:X'] })
    expect(objects.membersOf(type('Plan', 0) && { ...type('Plan', 0), parts: [] }).types).toEqual([`${CIM}Plan`])
  })
  it('does not count an object two times if a profile describes it with a more general class', () => {
    const count = (graph, name, number) => ({ graph: uri(graph), type: uri(CIM + name), count: literal(`${number}`) })
    const found = objects.withSubtypes(objects.allTypes(objects.readTypes([count(EQ, 'Breaker', 7), count(SSH, 'Equipment', 7)], classes), classes), classes)
    expect(found.find(({ name }) => name === 'Equipment')).toMatchObject({ total: 7, isGeneral: true })
  })
  // [utest->dsn~ui-usual-types~1]
  it('gives the usual types', () => {
    expect(objects.usualTypes(types, schema).map(({ name }) => name)).toEqual(['Plan', 'Saw', 'Tool', 'Chain'])
    const grid = readClasses([row('EQ', 'Equipment'), row('EQ', 'Switch', 'Equipment', 'concrete'), row('EQ', 'Breaker', 'Switch', 'concrete'), row('EQ', 'Load', 'Equipment', 'concrete'), row('EQ', 'Substation', null, 'concrete'), row('EQ', 'Terminal', null, 'concrete')])
    const list = objects.withSubtypes([type('Switch', 1), type('Breaker', 5), type('Load', 3), type('Substation', 2), type('Terminal', 50)], grid)
    expect(objects.usualTypes(list, grid).map(({ name, total }) => [name, total])).toEqual([['Substation', 2], ['Switch', 6], ['Load', 3]])
  })
  // [utest->dsn~ui-proposals~1]
  it('is a proposal of the search', () => {
    const named = (name, total, isGeneral) => ({ type: CIM + name, name, total, isGeneral })
    const list = [named('LinearShuntCompensator', 46), named('ACLineSegment', 107), named('Line', 105), named('DCLine', 0), named('Conductor', 107, true), named('ConformLoad', 75)]
    const names = (text) => findTypes(list, text).map(({ name }) => name)
    expect(names('line*')).toEqual(['Line', 'ACLineSegment', 'LinearShuntCompensator'])
    expect([names('ac line'), names('ACLineS'), names('con'), names('xyz'), names('*')]).toEqual([['ACLineSegment'], ['ACLineSegment'], ['ConformLoad', 'Conductor'], [], []])
  })
})

// [utest->dsn~ui-profiles~1]
it('names the profile that supplies the values of each property', () => {
  const cell = (graph, property) => ({ graph: uri(graph), object: uri('urn:a'), property: uri(CIM + property), value: literal('1') })
  const fields = new Map([['EQ', new Map([[`${CIM}x`, {}], [`${CIM}name`, {}]])], ['SC', new Map([[`${CIM}x`, {}]])]])
  const sources = objects.readSources([cell(EQ, 'name'), cell(SSH, 'name'), cell(SSH, 'open')], [EQ], fields)
  expect([...sources].map(([property, profiles]) => [property.slice(CIM.length), [...profiles]])).toEqual([['name', ['EQ']], ['open', ['SSH']], ['x', ['EQ', 'SC']]])
})

it('shows no HTML in a description', () => {
  expect(objects.readComment('Open: &lt;ul&gt; &lt;li&gt;a &lt; b&lt;/li&gt; &lt;/ul&gt;')).toBe('Open: • a < b')
})

// [utest->dsn~ui-search~2]
describe('the search', () => {
  it('supports wildcards and does not permit other queries', () => {
    expect(objects.nameFilter('Ab')).toBe('CONTAINS(LCASE(STR(?name)), "ab")')
    expect(objects.nameFilter('T.1*')).toBe('REGEX(STR(?name), "^T\\\\.1.*$", "i")')
    expect(objects.nameFilter('") } DELETE \\')).toBe('CONTAINS(LCASE(STR(?name)), "\\") } delete \\\\")')
    expect(iri('urn:x> } #')).toBe('<urn:x%3E%20%7D%20#>')
  })
  it('knows the forms of an identifier', () => {
    const uuid = '5a8f1f5c-3c3b-4b0e-9d2a-0a4f3a1b2c3d'
    for (const form of [uuid, `_${uuid}`, `#_${uuid}`, `urn:uuid:${uuid.toUpperCase()}`]) expect(objects.identifier(form)).toBe(`urn:uuid:${uuid}`)
    expect(objects.identifier('http://example.org/a')).toBe('http://example.org/a')
    expect(objects.identifier('Breaker 1')).toBeNull()
  })
  it('takes the name from the profile that creates the object', () => {
    const found = (graph, name) => ({ graph: uri(graph), object: uri('urn:b'), type: uri(`${CIM}Breaker`), name: literal(name) })
    expect(objects.readSearch([found(SSH, 'old'), found(EQ, 'new')], classes, 10)).toEqual({ isComplete: true, objects: [{ iri: 'urn:b', type: `${CIM}Breaker`, graph: EQ, name: 'new' }] })
    expect(commonProperties(classes, 'name')).toEqual([NAME])
  })
  it('tells if there are more objects than the limit', () => {
    const rows = ['a', 'b', 'c'].map((name) => ({ graph: uri(EQ), object: uri(`urn:${name}`), type: uri(`${CIM}Breaker`), name: literal(name) }))
    expect(objects.readSearch(rows, classes, 3)).toMatchObject({ isComplete: true, objects: [{}, {}, {}] })
    const cut = objects.readSearch(rows, classes, 2)
    expect([cut.isComplete, cut.objects.length]).toEqual([false, 2])
    // One more row shows that there are more objects.
    expect(objects.searchQuery('a', [EQ], classes, '', 2)).toMatch(/LIMIT 3$/)
  })
  it('never sends the name of a graph with gaps, but the exact name of a stored graph', () => {
    const query = objects.namesQuery(['urn:b'], [EQ, 'cgmes:model:EQ:north:20260101T000000Z'], classes)
    expect(query).toContain('VALUES ?graphName { "cgmes:model:EQ" }').toContain('GRAPH <cgmes:model:EQ:north:20260101T000000Z>')
    expect(query).not.toContain('<cgmes:model:EQ>')
  })
})

// [utest->dsn~ui-object~2]
describe('the facts of an object', () => {
  const fact = (graph, property, value) => ({ graph: uri(graph), property: uri(property), value })
  const breaker = [fact(SSH, TYPE, uri(`${CIM}Breaker`)), fact(EQ, TYPE, uri(`${CIM}Breaker`)), fact(SSH, `${CIM}Switch.open`, literal('true')), fact(EQ, NAME, literal('B1')), fact(SSH, NAME, literal('B1'))]
  it('show each property one time and start with the profile that creates the object', () => {
    const result = objects.readFacts(breaker, classes)
    expect(result).toMatchObject({ type: `${CIM}Breaker`, name: 'B1', isCreated: true, contradictions: [] })
    expect(result.groups.map(({ profile, isHome, properties }) => [profile, isHome, properties.map(({ name }) => name)])).toEqual([
      ['EQ', true, ['IdentifiedObject.name']], ['SSH', false, ['Switch.open']]])
  })
  it('show a contradiction between two profiles', () => {
    const { contradictions } = objects.readFacts([...breaker, fact(TP, NAME, literal('B2'))], classes)
    expect(contradictions).toMatchObject([{ name: 'IdentifiedObject.name', graph: TP, firstGraph: EQ }])
  })
  it('tell if no profile creates the object', () => {
    const result = objects.readFacts([fact(SSH, TYPE, uri(`${CIM}Equipment`)), fact(SSH, `${CIM}Equipment.inService`, literal('true'))], classes)
    expect(result).toMatchObject({ isCreated: false, groups: [{ profile: 'SSH', isHome: false }] })
    expect(objects.readFacts([fact(EQ, NAME, literal('x'))], classes)).toMatchObject({ type: '', isCreated: false, name: 'x' })
  })
  it('have units from the schema', () => {
    const RDF = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#'
    const property = (name, more) => ({ item: uri(CIM + name), kind: uri(`${RDF}Property`), graph: uri('cgmes:schema:EQ'), ...more })
    const result = objects.readTerms([property('p', { part: literal('unit'), fixed: literal('W') }), property('p', { part: literal('multiplier'), fixed: literal('M') }), property('r', { part: literal('unit'), fixed: literal('ohm') }), property('n', { part: literal('unit'), fixed: literal('none'), comment: literal('&lt;EU&gt;') }), property('n', { graph: uri('cgmes:schema:DY') }), property('c', { datatype: uri(`${CIM}PerCent`) }), { item: uri(`${CIM}Kind.a`), kind: uri(`${CIM}Kind`), graph: uri('cgmes:schema:EQ') }])
    expect([...result.values()].map(({ unit }) => unit?.text)).toEqual(['MW', 'Ω', undefined, '%', undefined])
    expect(result.get(`${CIM}n`).profiles).toEqual(['DY', 'EQ'])
    expect(result.get(`${CIM}Kind.a`).kind).toBe('value')
    expect(result.get(`${CIM}n`).comment).toBe('<EU>')
  })
  it('keep the description of each profile', () => {
    const name = (profile, text) => ({ item: uri(NAME), kind: uri('http://www.w3.org/1999/02/22-rdf-syntax-ns#Property'), graph: uri(`cgmes:schema:${profile}`), ...text && { comment: literal(text) } })
    const term = objects.readTerms([name('TSM', 'The name of the series.'), name('SSH', 'Any text.'), name('EQ', 'Any text.'), name('TP')]).get(NAME)
    expect(term.descriptions).toEqual([{ text: 'Any text.', profiles: ['EQ', 'SSH'] }, { text: 'The name of the series.', profiles: ['TSM'] }])
    expect(['EQ', 'TSM', 'TP'].map((profile) => objects.describe(term, profile))).toEqual(['Any text.', 'The name of the series.', 'Any text.'])
    expect(objects.describe(undefined, 'EQ')).toBe('')
  })
})

// [utest->dsn~ui-changes~4]
describe('the page with the changes', () => {
  it('reads the changes since the common commit, and leaves out the information of the server', async () => {
    const patch = `D <urn:a> <${NAME}> "x" <${EQ}:north:t> .\nA <urn:a> <${NAME}> "y" <${EQ}:north:t> .\nA <urn:i> <urn:p> 1 <cgmes:model-info:EQ:north:t> .\n`
    const paths = []
    vi.stubGlobal('fetch', async (path) => { paths.push(path); return new Response(patch, { headers: { ETag: '"two"', 'SPARQL-VC-Bases': 'one' } }) })
    const { changes, commit, common } = await changesSince('/g', 'temporary-1', 'main')
    vi.unstubAllGlobals()
    expect(paths).toEqual(['/g/version/changes?branch=temporary-1&since=main'])
    expect([commit, common, changes.map(({ value }) => value.value)]).toEqual(['two', 'one', ['x', 'y']])
  })
  it('finds the links to objects that do not exist', () => {
    expect(brokenLinksQuery(['urn:x'], [EQ])).toContain('VALUES ?target { <urn:x> }').toContain('?s ?property ?target')
  })
})

// [utest->dsn~ui-commit~3]
describe('the changes of a commit', () => {
  it('are readable from RDF Patch', () => {
    const [first, second] = readPatch('H id <urn:x> .\nTX .\nD <urn:b> <urn:p> "a \\"b\\" \\u00e9\\n"^^<urn:t> <cgmes:model:EQ:n> .\nA _:x <urn:p> "hallo"@de <cgmes:model:EQ:n> .\nTC .\n')
    expect(first).toEqual({ isAdded: false, subject: 'urn:b', property: 'urn:p', graph: 'cgmes:model:EQ:n', value: { type: 'literal', value: 'a "b" é\n', datatype: 'urn:t', 'xml:lang': undefined } })
    expect(second).toMatchObject({ isAdded: true, subject: 'x', value: { value: 'hallo', 'xml:lang': 'de' } })
    const values = ['true', '7', '-1.5', '1.0E-3'].map((value) => readPatch(`A <urn:a> <urn:p> ${value} <urn:g> .`)[0])
    expect(values.map(({ value, graph }) => [value.value, value.datatype.split('#')[1], graph])).toEqual([
      ['true', 'boolean', 'urn:g'], ['7', 'integer', 'urn:g'], ['-1.5', 'decimal', 'urn:g'], ['1.0E-3', 'double', 'urn:g']])
    expect(() => readPatch('A <urn:a> ? <urn:b> .')).toThrow('not readable')
  })
  it('are one entry for each object, without the information of the server', () => {
    const change = (isAdded, graph, value) => ({ isAdded, subject: 'urn:b', property: NAME, value: literal(value), graph })
    expect(changedObjects([change(false, 'cgmes:model:EQ:n', 'old'), change(true, 'cgmes:model:EQ:n', 'new'), change(true, 'cgmes:model-info:EQ:n', 'x')])).toEqual([
      { iri: 'urn:b', graph: 'cgmes:model:EQ:n', properties: [{ property: NAME, before: [literal('old')], after: [literal('new')] }] }])
  })
})

// [utest->dsn~ui-files~4]
describe('the files', () => {
  it('have the addresses of the service', () => {
    expect([typeOf('a.ZIP'), typeOf('a.xml'), typeOf('a.rdf')]).toEqual(['application/zip', 'application/xml', 'application/xml'])
    expect(importPath('/g', 'my branch', 'common')).toBe('/g/cimxml?branch=my+branch&kind=common')
    expect(exportPath('/g', new URLSearchParams({ mas: 'a' }), true)).toBe('/g/cimxml?mas=a&difference=true')
    expect(exportPath('/g', new URLSearchParams({ mas: 'a' }), true, [], '12')).toBe('/g/cimxml?mas=a&difference=true&exchange=12')
    expect(exportPath('/g', new URLSearchParams({ mas: 'a' }), false, [], '', '', [], '2026-01-01T00:00:00Z')).toBe('/g/cimxml?mas=a&scenarioTime=2026-01-01T00%3A00%3A00Z')
    // [utest->dsn~receivers~1]
    expect(exportPath('/g', new URLSearchParams(), true, [], '', ' Centre A ')).toBe('/g/cimxml?difference=true&receiver=Centre+A')
    expect(receiversOf([{ receiver: 'B' }, { receiver: null }, { receiver: 'A' }, { receiver: 'B' }])).toEqual(['A', 'B'])
    expect(exportPath('/g', new URLSearchParams({ mas: 'a', scenarioTime: 'x', start: 'SV' }), false, ['1', '2', '3'])).toBe('/g/cimxml?mas=a&scenarioTime=1&until=3')
  })
  // [utest->dsn~ui-export~7]
  it('can start from an earlier exchange', () => {
    const entry = (type, result, number) => ({ id: number, time: '2026-01-01T00:00:00Z', type, result, models: Array.from({ length: number }, (_, index) => `m${index}`) })
    const starts = startsOf([entry('EXPORT', 'DONE', 1), entry('EXPORT', 'FAILED', 1), entry('IMPORT', 'DONE', 2), entry('EXPORT', 'DONE', 101), entry('IMPORT', 'NO_CHANGE', 0)])
    expect(starts.map(({ id, text }) => [id, text.replace(/of .* \(/, 'of … (')])).toEqual([[1, 'the export 1 of … (1 model)'], [2, 'the import 2 of … (2 models)'], [101, 'the export 101 of … (101 models)']])
  })
  // [utest->dsn~ui-export~7]
  it('have an address for each type of export', () => {
    expect(viewPath('/g', new URLSearchParams({ mas: 'a' }), 'jelly')).toBe('/g/context/data?mas=a&format=jelly')
    expect(STUDY_FORMS.map(([form]) => studyPath('a b', { branch: 'x' }, form)))
      .toEqual(['', '&difference=true&from=first', '&difference=true'].map((parameters) => `/a%20b/study/cimxml?branch=x${parameters}`))
    // An authority can start later. Its first time is then not the first time of the study.
    expect(STUDY_FORMS.find(([form]) => form === 'first')[2]).toContain('need the first time of the same authority')
    expect(describeFile({ name: 'a.zip', content: { size: 1500 } })).toBe('a.zip, 2 kB')
    expect(describeFile({ name: 'a.zip', content: { size: 1 }, leftOut: 1 })).toContain('1 model is not in the file')
  })
  it('stop after an error, and tell which files did not start', async () => {
    const results = await runSteps([['a', async () => 'done'], ['b', async () => { throw new Error('incorrect') }], ['c', async () => 'done']], () => {})
    expect(results.map(({ text, isDone, detail }) => [text, isDone, detail])).toEqual([['a', true, 'done'], ['b', false, 'incorrect'], ['c', false, 'This step did not start.']])
  })
})

// [utest->dsn~ui-import-saving~3]
it('describes the result of an import', () => {
  expect(describeImport({ id: '01234567-89ab-7def-8123-456789abcdef', message: 'Import a.xml' })).toBe('Commit 89abcdef: Import a.xml')
  expect(describeImport(null)).toBe('There was nothing to change.')
})

// [utest->dsn~context-report~3]
it('names newer data that a link hides', () => {
  const item = (profile, newer) => ({ profile, mas: 'http://example.org/north', newer })
  expect(newerOf({ leftOut: [item('EQ', true), item('EQ', true), item('SV')] })).toBe('There is newer data, but other data refers to the older data: EQ of example.org/north.')
  expect(newerOf({ leftOut: [item('SV')] })).toBe('')
})

// [utest->dsn~ui-load-branches~2]
it('loads and unloads a branch', () => {
  expect(loadPath('a b', 'main', true)).toBe('/datasets/a%20b/unload?branch=main')
  expect(loadPath('g', 'x', false)).toBe('/datasets/g/load?branch=x')
})

// [utest->dsn~ui-context~4]
describe('a different version of a boundary', () => {
  const [EQ, OLD, NEW] = ['cgmes:model:EQ:example.org_north:1', 'cgmes:boundary:EQ:example.org_border:1', 'cgmes:boundary:EQ:example.org_border:2']
  const entries = [[EQ, 'north'], [OLD, 'border'], [NEW, 'border']].map(([data, name]) => ({ data: { data, profile: 'EQ', mas: `http://example.org/${name}`, scenarioTime: null } }))
  it('is a note', () => {
    const texts = (named, used) => notesOf({ notes: [{ neededBy: EQ, named, used }] }, entries).map(({ data, named: name, text }) => `${data}|${name}|${text}`)
    expect(texts(OLD, [NEW])).toEqual(['EQ of example.org/north|EQ (boundary) of example.org/border|The context contains EQ (boundary) of example.org/border.'])
    expect(texts('urn:uuid:1', [NEW])[0]).toContain('|the unknown model urn:uuid:1|')
    expect(texts(NEW, [NEW])[0]).toContain('with an earlier content')
    expect(texts(OLD, [])[0]).toContain('You cannot read')
    expect(notesOf({}, entries)).toEqual([])
  })
  it('is a problem only if objects are missing', () => {
    const missingObjects = Array.from({ length: 12 }, (_, i) => ({ object: `urn:${i}`, neededBy: EQ, model: 'urn:uuid:9', named: OLD }))
    const [item, ...others] = lostObjects({ missingObjects }, entries)
    expect(others).toEqual([])
    expect(item).toMatchObject({ data: 'EQ of example.org/north', model: 'urn:uuid:9', named: [OLD], more: 2 })
    expect(item.objects).toHaveLength(10)
    expect(lostObjects({}, entries)).toEqual([])
  })
})

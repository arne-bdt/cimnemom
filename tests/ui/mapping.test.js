import { describe, expect, it } from 'vitest'
import { readClasses } from '@cimnemom/cim'
import { relatedGraphs } from '../../src/ui/lib/changes.js'
import { nameOf } from '../../src/ui/lib/changetable.js'
import * as edit from '../../src/ui/lib/edit.js'
import { firstInformation, withFirstData } from '../../src/ui/lib/firstdata.js'
import { readTargets, targetsQuery } from '../../src/ui/lib/objects.js'
import { markFields, optionsFor, propertyIn, propertyName, readMarks, readProperties } from '../../src/ui/lib/references.js'
import { inputOf, textOf } from '../../src/ui/lib/table.js'

/** A profile whose data refers to objects and to properties of other profiles. All names are examples. */
const [NS, MAP, OWN] = ['http://example.org/cim#', 'http://example.org/map#', 'https://arne-bdt.github.io/cimnemom/vocabulary#']
const uri = (value) => ({ type: 'uri', value })
const literal = (value) => ({ type: 'literal', value })
const marked = (profile, name, parent, marks = '') => ({ graph: uri(`cgmes:schema:${profile}`), class: uri(name), ...(parent && { parent: uri(parent) }), concrete: literal(`${marks.includes('concrete')}`), described: literal(`${marks.includes('Description')}`) })
const schemas = [{ name: 'EQ', graph: 'cgmes:schema:EQ', versions: ['urn:eq'] }, { name: 'SSH', graph: 'cgmes:schema:SSH', versions: ['urn:ssh'] }, { name: 'SV', graph: 'cgmes:schema:SV', versions: ['urn:sv'], isResult: true },
  { name: 'MAP', graph: 'cgmes:schema:MAP', versions: ['urn:map'], isIndependent: true }]
const mark = (item, kind, value) => ({ item: uri(MAP + item), kind: uri(OWN + kind), value: value.startsWith('T.') ? uri(MAP + value) : literal(value) })
const marks = readMarks([mark('T.property', 'isPropertyOf', 'T.object'), mark('T.profile', 'isProfileOf', 'T.property'), mark('Number', 'refersTo', 'numbers'), mark('Boolean', 'refersTo', 'booleans')])
const classes = Object.assign(readClasses([marked('EQ', `${NS}IdentifiedObject`), marked('EQ', `${NS}Substation`, `${NS}IdentifiedObject`, 'concrete'), marked('EQ', `${NS}Switch`, `${NS}IdentifiedObject`, 'concrete'), marked('EQ', `${NS}Load`, `${NS}IdentifiedObject`, 'concrete'),
  marked('EQ', `${NS}Farm`, `${NS}Load`, 'concrete'), marked('SSH', `${NS}Load`, null, 'concrete Description'), marked('SV', `${NS}Flow`, null, 'concrete'), marked('MAP', `${MAP}T`), marked('MAP', `${MAP}Number`, `${MAP}T`, 'concrete'), marked('MAP', `${MAP}Boolean`, `${MAP}T`, 'concrete')]), { marks, schemas })
const property = (profile, name, domain, datatype, more = {}) => ({ graph: uri(`cgmes:schema:${profile}`), property: uri(name), domain: uri(domain), datatype: uri(NS + datatype), isPrimitive: literal('true'), ...more })
const properties = readProperties([property('EQ', `${NS}Load.rated`, `${NS}Load`, 'Power', { isPrimitive: literal('false'), primitive: uri(`${NS}Float`) }), property('SSH', `${NS}Load.p`, `${NS}Load`, 'Float'), property('SSH', `${NS}Load.on`, `${NS}Load`, 'Boolean'),
  property('EQ', `${NS}Load.note`, `${NS}Load`, 'String'), property('EQ', `${NS}Switch.level`, `${NS}Switch`, 'Integer'), property('SSH', `${NS}Switch.level`, `${NS}Switch`, 'Integer'), property('SSH', 'http://example.org/other#Switch.level', `${NS}Switch`, 'Integer'),
  property('SV', `${NS}Flow.p`, `${NS}Flow`, 'Float'), property('SV', `${NS}Load.p`, `${NS}Load`, 'Float'), property('MAP', `${MAP}Number.share`, `${MAP}Number`, 'Decimal'), property('FH', `${NS}Header.version`, `${NS}Header`, 'Integer')], classes)
const fieldOf = (type, name, more = {}) => {
  const field = { property: MAP + name, name, kind: 'link', datatype: '', range: 'urn:reference', isMany: false }
  markFields(new Map([['MAP', new Map([[field.property, field]])]]), classes, MAP + type, properties)
  return { before: [], ...field, ...more }
}

// [utest->dsn~ui-property-input~1]
describe('the input for a property', () => {
  it('offers the numbers and the booleans that a user can enter', () => {
    expect(properties.map(({ property: name, kind, profiles }) => [name.replace(NS, ''), kind, profiles.join()])).toEqual([
      ['Load.on', 'booleans', 'SSH'], ['Load.p', 'numbers', 'SSH'], ['Load.rated', 'numbers', 'EQ'], ['Switch.level', 'numbers', 'EQ,SSH'], ['http://example.org/other#Switch.level', 'numbers', 'SSH']])
    const names = (type) => optionsFor(fieldOf(type, 'T.property').options, classes, `${NS}Farm`).map(({ short }) => short)
    expect(names('Number')).toEqual(['Load.p', 'Load.rated'])
    expect(names('Boolean')).toEqual(['Load.on'])
  })
  it('knows which object and which profile belong to the property', () => {
    expect(fieldOf('Number', 'T.property')).toMatchObject({ kind: 'property', of: `${MAP}T.object`, accepts: 'numbers' })
    expect(fieldOf('Number', 'T.profile')).toMatchObject({ kind: 'link', profileFor: `${MAP}T.property` })
    // Without the marks, nothing changes.
    const plain = new Map([['MAP', new Map([['x', { kind: 'link' }]])]])
    expect(markFields(plain, readClasses([]), 'x').get('MAP').get('x')).toEqual({ kind: 'link' })
  })
  it('writes the address of the property', () => {
    expect(edit.termsOf(fieldOf('Number', 'T.property'), `${NS}Load.p`)).toEqual([uri(`${NS}Load.p`)])
    expect(edit.termsOf(fieldOf('Number', 'T.property'), '')).toEqual([])
    expect(propertyName(`${NS}EnergyConsumer.activePower`)).toBe('Active power (Energy consumer)')
    expect(propertyName(`${NS}EnergyConsumer.p`, 'cim')).toBe('EnergyConsumer.p')
  })
  // [utest->dsn~ui-property-input~1]
  it('accepts the short name in a table and in a CSV file if the schemas contain it one time', () => {
    const field = fieldOf('Number', 'T.property', { before: [uri(`${NS}Load.p`)] })
    expect(textOf(field)).toBe('Load.p')
    expect(textOf({ ...field, before: [uri(`${NS}Switch.level`)] })).toBe(`${NS}Switch.level`)
    expect(inputOf('Load.rated', field)).toEqual({ input: `${NS}Load.rated` })
    expect(inputOf(`${NS}Switch.level`, field)).toEqual({ input: `${NS}Switch.level` })
    expect(inputOf('', field)).toEqual({ input: '' })
    expect(inputOf('Switch.level', field).problem).toContain('More than one property')
    // The last part of the name is not sufficient, because many classes have a property "p".
    for (const text of ['p', 'Load.on', 'Flow.p']) expect(propertyIn(text, field).problem).toContain('no number')
  })
})

const model = (profile, mas, time) => ({ graph: `cgmes:model:${profile}`, data: ['cgmes:model', profile, mas.replace('http://', ''), ...time ? [time] : []].join(':'), mas })
// [utest->dsn~ui-first-data~1]
describe('the first data of an independent profile', () => {
  const [north, ssh, south, border] = [model('EQ', 'http://north', '20260101T000000Z'), model('SSH', 'http://north', '20260101T000000Z'), model('EQ', 'http://south', '20260101T000000Z'), { graph: 'cgmes:boundary:EQ', data: 'cgmes:boundary:EQ:border', mas: 'http://border' }]
  it('has a place for each authority of a grid without such data', () => {
    const [, , , , ...places] = withFirstData([north, ssh, south, border], [], classes)
    expect(places.map(({ data, isFirst, profileIri }) => [data, isFirst, profileIri])).toEqual([['cgmes:model:MAP:north', true, 'urn:map'], ['cgmes:model:MAP:south', true, 'urn:map']])
    expect(edit.targetsFor(withFirstData([north, ssh], [], classes), classes, `${MAP}Number`)).toHaveLength(1)
  })
  it('never offers a second mapping', () => {
    const known = model('MAP', 'http://north')
    expect(withFirstData([north, known], [], classes)).toEqual([north, known])
    // The context can leave the data out, for example because a user selected other models.
    expect(withFirstData([north], [{ data: known }], classes)).toEqual([north])
    expect(withFirstData([north], [], readClasses([]))).toEqual([north])
  })
  const row = (p, o) => ({ s: uri('cgmes:model:EQ:north:x'), p: uri(p), o })
  const place = { graph: 'cgmes:model:MAP', data: 'cgmes:model:MAP:north', profileIri: 'urn:map' }
  const RDF = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
  it('gets the authority of the grid, but no time and no link', () => {
    const MD = 'http://iec.ch/TC57/61970-552/ModelDescription/1#'
    const changes = firstInformation([row(RDF, uri(`${MD}FullModel`)), row(`${MD}Model.scenarioTime`, literal('2026-01-01T00:00:00Z')), row(`${MD}Model.modelingAuthoritySet`, literal('http://north')), row(`${MD}Model.description`, literal('x')),
      row(`${MD}Model.profile`, literal('urn:eq')), row(`${MD}Model.profile`, literal('urn:eq2')), row(`${OWN}uses`, uri('cgmes:model:X:north'))], place)
    expect(changes.map(({ graph, subject, property: name, value }) => [graph, subject, name.split('#')[1], value.value])).toEqual([['type', `${MD}FullModel`], ['Model.modelingAuthoritySet', 'http://north'], ['Model.profile', 'urn:map']]
      .map((item) => ['cgmes:model-info:MAP:north', 'cgmes:model:MAP:north', ...item]))
  })
  it('has the form of the header of the grid', () => {
    const [DCAT, TERMS] = ['http://www.w3.org/ns/dcat#', 'http://purl.org/dc/terms/']
    const changes = firstInformation([row(RDF, uri(`${DCAT}Dataset`)), row(`${DCAT}keyword`, literal('EQ')), row(`${DCAT}startDate`, literal('2026-01-01T00:00:00Z')), row(`${DCAT}isVersionOf`, uri('http://north')), row(`${TERMS}conformsTo`, uri('urn:eq'))], place)
    expect(changes.map(({ property: name, value }) => [name, value])).toEqual([[RDF, uri(`${DCAT}Dataset`)], [`${DCAT}isVersionOf`, uri('http://north')], [`${TERMS}conformsTo`, uri('urn:map')], [`${DCAT}keyword`, literal('MAP')]])
  })
})

// [utest->dsn~ui-names~2]
describe('the names of objects without a name', () => {
  const row = (name, more) => ({ object: uri('urn:t'), property: uri(MAP + name), ...more })
  it('contain the object, the property and the other names', () => {
    const rows = [row('T.series', { name: literal('PLAN.1') }), row('T.object', { name: literal('Load 1') }), row('T.property', { reference: uri(`${NS}Load.p`) })]
    expect(readTargets(rows, classes)).toEqual(new Map([['urn:t', 'Load 1 (p, PLAN.1)']]))
    // The object is not in the context.
    expect(readTargets(rows.toSpliced(1, 1), classes)).toEqual(new Map([['urn:t', 'p, PLAN.1']]))
    expect(readTargets(rows.slice(0, 2), classes)).toEqual(new Map([['urn:t', 'Load 1']]))
    expect(targetsQuery(['urn:t'], ['cgmes:model:MAP'], classes)).toContain(`${MAP}T.property`)
    expect(targetsQuery(['urn:t'], ['cgmes:model:MAP'], readClasses([]))).not.toContain('VALUES ?property')
    expect(nameOf({ name: '', label: 'Number of Load 1', iri: 'urn:t' })).toBe('Number of Load 1')
  })
  it('come from the newest data of the authority, if the changed data has no time', () => {
    const entry = (profile, mas, scenarioTime, more) => ({ kind: 'grid', period: false, result: false, data: { ...model(profile, mas, scenarioTime), profile, scenarioTime, uses: [] }, ...more })
    const entries = [entry('MAP', 'http://north', null), entry('EQ', 'http://north', '2026-01-01'), entry('EQ', 'http://north', '2026-01-02'), entry('SV', 'http://north', '2026-01-02', { result: true }), entry('EQ', 'http://south', '2026-01-02')]
    expect(relatedGraphs(['cgmes:model:MAP:north'], entries)).toEqual(['cgmes:model:EQ:north:2026-01-02'])
  })
})

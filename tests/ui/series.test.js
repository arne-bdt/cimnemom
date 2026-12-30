import { describe, expect, it } from 'vitest'
import { readClasses } from '@cimnemom/cim'
import { runSparql } from '../../src/book/lib/run-sparql.js'
import { parseData } from '../../src/book/lib/sample-data.js'
import { givenInputs, readGiven } from '../../src/ui/lib/edit.js'
import { withFirstData } from '../../src/ui/lib/firstdata.js'
import { readMarks, readProperties } from '../../src/ui/lib/references.js'
import { ROWS, checkMapping, connectTo, gapsQuery, isWhole, keyOf, readGaps, readMapping, readOwners, readRows, readSeriesOf, withMappings } from '../../src/ui/lib/series.js'
import { SERIES_PROFILE, TSM } from '../../src/ui/lib/seriesnames.js'
import { menuFor } from '../../src/ui/lib/views.js'

const [NS, OWN] = ['http://example.org/cim#', 'https://arne-bdt.github.io/cimnemom/vocabulary#']
const uri = (value) => ({ type: 'uri', value })
const literal = (value) => ({ type: 'literal', value })
const classRow = (profile, name, parent, marks = '') => ({ graph: uri(`cgmes:schema:${profile}`), class: uri(name.includes(':') ? name : NS + name), ...(parent && { parent: uri(NS + parent) }), concrete: literal(`${marks.includes('concrete')}`), described: literal(`${marks.includes('Description')}`) })
const schemas = [{ name: 'EQ', graph: 'cgmes:schema:EQ', versions: ['urn:eq'] }, { name: 'SSH', graph: 'cgmes:schema:SSH', versions: ['urn:ssh'] }, { name: 'TSM', graph: 'cgmes:schema:TSM', versions: [`${SERIES_PROFILE}1.0`], isIndependent: true }]
const marks = readMarks([{ item: uri(TSM.propertyOf), kind: uri(`${OWN}isPropertyOf`), value: uri(TSM.objectOf) }])
const equipment = ['Load', 'Machine', 'Motor']
const classes = Object.assign(readClasses([classRow('EQ', 'IdentifiedObject'), classRow('EQ', 'Equipment', 'IdentifiedObject'), ...['Substation', 'VoltageLevel', 'Region'].map((name) => classRow('EQ', name, 'IdentifiedObject', 'concrete')),
  ...equipment.map((name) => classRow('EQ', name, 'Equipment', 'concrete')), ...equipment.map((name) => classRow('SSH', name, 'Equipment', 'concrete Description')), classRow('SSH', 'Equipment'),
  ...[TSM.provider, TSM.series, TSM.numberTarget, TSM.booleanTarget].map((name) => classRow('TSM', name, null, 'concrete'))]), { marks, schemas })
const propertyRow = (name, domain, datatype) => ({ graph: uri('cgmes:schema:SSH'), property: uri(NS + name), domain: uri(NS + domain), datatype: uri(NS + datatype), isPrimitive: literal('true') })
const properties = readProperties([propertyRow('Load.p', 'Load', 'Float'), propertyRow('Machine.p', 'Machine', 'Float'), propertyRow('Equipment.inService', 'Equipment', 'Boolean')], classes)
const models = [['EQ', 'north'], ['SSH', 'north'], ['TSM', 'north'], ['EQ', 'south'], ['SSH', 'south']].map(([profile, name]) => ({ graph: `cgmes:model:${profile}`, data: `cgmes:model:${profile}:${name}`, mas: `http://${name}` }))

const SCHEMA = `PREFIX c: <${NS}> PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>`
const object = (id, type, level) => `<urn:${id}> a c:${type} ; c:IdentifiedObject.name "${id}" ${level ? `; c:Equipment.EquipmentContainer <urn:${level}>` : ''} .`
const place = (level, station, region) => `<urn:${level}> a c:VoltageLevel ; c:VoltageLevel.Substation <urn:${station}> . <urn:${station}> a c:Substation ; c:Substation.Region <urn:${region}> . <urn:${region}> a c:Region ; c:IdentifiedObject.name "${region}" .`
const value = (id, type, power, on = true) => `<urn:${id}> a c:${type} ; c:${type}.p "${power}"^^<http://www.w3.org/2001/XMLSchema#float> ; c:Equipment.inService ${on} .`
const GRID = `${SCHEMA}
<cgmes:model:EQ:north> { ${place('V1', 'S1', 'R1')} ${place('V2', 'S2', 'R2')} ${object('L1', 'Load', 'V1')} ${object('L2', 'Load', 'V1')} ${object('L3', 'Load', 'V2')} ${object('L4', 'Load', 'V2')} ${object('L5', 'Load', 'S2')} ${object('L6', 'Load')}
  ${object('G1', 'Machine', 'V1')} ${object('G2', 'Machine', 'V2')} ${object('M1', 'Motor', 'V2')} ${object('L9', 'Load', 'V1')} ${object('L8', 'Load', 'V1')} }
<cgmes:model:SSH:north> { ${value('L1', 'Load', 10)} ${value('L2', 'Load', 20)} ${value('L3', 'Load', 30)} ${value('L4', 'Load', 40)} ${value('L5', 'Load', 0, false)} ${value('L6', 'Load', 5)} ${value('G1', 'Machine', -100)} ${value('G2', 'Machine', -60)}
  <urn:L8> a c:Load ; c:Equipment.inService true . <urn:M1> a c:Motor ; c:Equipment.inService true . }
<cgmes:model:EQ:south> { ${place('V3', 'S3', 'R3')} ${object('L7', 'Load', 'V3')} }
<cgmes:model:SSH:south> { ${value('L7', 'Load', 7)} }`

const provider = (id, name, group) => `<urn:${id}> a <${TSM.provider}> ; <${NS}IdentifiedObject.name> "${name}" ; <${TSM.group}> "${group}" .`
const series = (id, of = 'P', name = id) => `<urn:${id}> a <${TSM.series}> ; <${NS}IdentifiedObject.name> "${name}" ; <${TSM.providerOf}> <urn:${of}> .`
/** A correct target. A member of "more" replaces a value, and null removes it. */
function target(id, from, to, more = {}) {
  const values = { seriesOf: `<urn:${from}>`, objectOf: `<urn:${to}>`, propertyOf: `<${NS}Load.p>`, profileOf: '"SSH"', rule: '<urn:mean>', share: '1.0', unit: '"MW"', factor: '1.0', ...more }
  return `<urn:${id}> a <${TSM[more.conversion ? 'booleanTarget' : 'numberTarget']}> ${Object.entries(values).filter(([, text]) => text).map(([name, text]) => `; <${TSM[name]}> ${text}`).join(' ')} .`
}
const sourceOf = (mapping, more = '') => {
  const store = parseData([`${GRID} <cgmes:model:TSM:north> { ${mapping} } ${more}`])
  const queries = []
  const ask = async (text) => {
    queries.push(text)
    const { columns, rows, more: isCut } = await runSparql(text, store)
    expect(isCut).toBe(false)
    return rows.map((row) => Object.fromEntries(row.flatMap((term, i) => term ? [[columns[i], { type: term.type === 'NamedNode' ? 'uri' : 'literal', value: term.value, datatype: term.datatype }]] : [])))
  }
  return { ask, classes, models, properties, queries }
}
async function check(mapping) {
  const source = sourceOf(mapping)
  const found = await readMapping(source)
  const owners = await readOwners(source, found)
  return { source, ...owners, ...checkMapping(found, owners, source) }
}
const P = provider('P', 'PLANS', 'forecast')
const machine = { propertyOf: `<${NS}Machine.p>` }
/** Three loads have a series without an error. L4 has an incorrect factor, and L7 is in the data of the south. */
const EXAMPLE = `${P} ${['A', 'B', 'C', 'D', 'E'].map((id) => series(id)).join(' ')} ${target('t1', 'A', 'L1', { share: '0.4' })} ${target('t2', 'A', 'L2', { share: '0.6' })} ${target('t3', 'B', 'L3', { share: '0.5' })}
  ${target('t4', 'C', 'L4', { factor: '0.0' })} ${target('t5', 'D', 'G1', machine)} ${target('t6', 'E', 'L7')}`

// [utest->dsn~ui-series-problems~1]
describe('the problems of the mapping', () => {
  const problemsOf = async (mapping) => (await check(`${P} ${series('A')} ${mapping}`)).problems.map(({ iri, text }) => [iri.slice(4), text])
  it('are empty for a correct mapping', async () => {
    const { problems, targets, groups } = await check(`${P} ${series('A')} ${target('t', 'A', 'L1')}`)
    expect(problems).toEqual([])
    expect(groups).toEqual(['forecast'])
    expect(targets).toEqual([{ iri: 'urn:t', isNumber: true, object: 'urn:L1', property: `${NS}Load.p`, profile: 'SSH', series: 'urn:A', group: 'forecast', isValid: true }])
  })
  it.each([
    ['an absent object', { objectOf: null }, 'The target must have one object.'],
    ['two shares', { share: '0.5, 0.6' }, 'The target must have one share.'],
    ['a factor of zero', { factor: '0.0' }, 'The factor must not be 0.'],
    ['a share above 1', { share: '1.2' }, 'The share must be more than 0 and not more than 1.'],
    ['an unknown object', { objectOf: '<urn:X>' }, 'The selected data does not contain the object.'],
    ['an object of a different authority', { objectOf: '<urn:L7>' }, 'The object is in the data of a different authority.'],
    ['an object without an entry', { objectOf: '<urn:L9>' }, 'The object has no entry in the data SSH of its authority at this time.'],
    ['an unknown property', { propertyOf: `<${NS}Load.x>` }, 'The schemas contain no value Load.x that a user can enter.'],
    ['a property of a different type', { propertyOf: `<${NS}Machine.p>` }, 'The type Load does not have the property p (Machine).'],
    ['a boolean property', { propertyOf: `<${NS}Equipment.inService>` }, 'The property is not a number.'],
    ['a profile without the property', { profileOf: '"EQ"' }, 'The profile EQ does not contain the property.'],
    ['an incorrect number of parts', { parts: '2' }, 'The property has 1 target, but this target tells the number 2.'],
  ])('contain %s', async (_, more, text) => {
    const { problems, targets } = await check(`${P} ${series('A')} ${target('t', 'A', 'L1', more)}`)
    expect(problems.filter(({ isWarning }) => !isWarning).map((item) => [item.iri, item.text])).toContainEqual(['urn:t', text])
    expect(targets[0].isValid).toBe(false)
  })
  it('contain the sum of the shares one time for each series', async () => {
    const { problems, targets } = await check(`${P} ${series('A')} ${series('B')} ${target('t1', 'A', 'L1', { share: '0.7' })} ${target('t2', 'A', 'L2', { share: '0.7' })} ${target('t3', 'B', 'L3', { share: '0.95' })}`)
    expect(problems).toEqual([{ iri: 'urn:A', label: 'A', group: 'forecast', isWarning: false, text: 'The sum of the shares for p (Load) is 140 %. A part counts two times.' },
      { iri: 'urn:B', label: 'B', group: 'forecast', isWarning: true, text: 'The sum of the shares for p (Load) is 95 %. A part is missing.' }])
    // A warning does not stop the values.
    expect(targets.map(({ isValid }) => isValid)).toEqual([false, false, true])
    expect([0.9996, 1.0004, 0.9994, 1.0006].map(isWhole)).toEqual([true, true, false, false])
  })
  it('contain targets that belong together but do not agree', async () => {
    const pair = (a, b) => problemsOf(`${series('B')} ${target('t1', 'A', 'L1', { parts: '2', ...a })} ${target('t2', 'B', 'L1', { parts: '2', ...b })}`)
    expect(await pair({}, {})).toEqual([])
    expect(await pair({}, { rule: '<urn:last>' })).toEqual(['t1', 't2'].map((id) => [id, 'All targets of one property in the same group must have the same rule.']))
    expect(await pair({ share: '0.5' }, { seriesOf: '<urn:A>', share: '0.5' })).toEqual(['t1', 't2'].map((id) => [id, 'A different target connects the same time series with the same property.']))
    expect(await problemsOf(`${target('t1', 'A', 'L1', { share: '0.5' })} ${target('t2', 'A', 'L2', { share: '0.5', unit: '"kW"' })}`)).toEqual([['A', 'The targets of this time series have different units. One of the factors is incorrect.']])
  })
  it('contain the provider and the series of a target', async () => {
    expect(await problemsOf(`${series('B', 'P', 'A')} ${series('C', 'none')}`)).toEqual([['C', 'A time series must have one provider.'], ['A', 'The provider has two objects for this time series.'], ['B', 'The provider has two objects for this time series.']])
    const { targets } = await check(`${P} ${series('A')} ${series('B', 'P', 'A')} ${target('t', 'A', 'L1')}`)
    expect(targets[0].isValid).toBe(false)
  })
  it('permit the same property in two groups', async () => {
    expect(await problemsOf(`${provider('Q', 'METERS', 'actual')} ${series('B', 'Q')} ${target('t1', 'A', 'L1')} ${target('t2', 'B', 'L1')}`)).toEqual([])
  })
})

// [utest->dsn~ui-series-coverage~1]
describe('the coverage', () => {
  const rowsOf = async (mapping, hasOthers = false, group = 'forecast') => {
    const found = await check(mapping)
    return { ...found, rows: await readRows(found.source, found, group, hasOthers) }
  }
  const short = (rows) => rows.map((row) => [row.type.replace(NS, ''), row.property.replace(NS, ''), row.connected.size, row.total, row.sum, row.rest])
  it('counts the similar objects and adds their absolute values', async () => {
    // Loads: 10 + 20 + 30 + 40 + 0 + 5 + 7 = 112, and 112 - 10 - 20 - 30 = 52. Machines: 100 + 60 = 160.
    expect(short((await rowsOf(EXAMPLE)).rows)).toEqual([['Load', 'Load.p', 3, 7, 112, 52], ['Machine', 'Machine.p', 1, 2, 160, 60]])
  })
  it('counts only the targets of the selected group', async () => {
    const more = `${EXAMPLE} ${provider('Q', 'METERS', 'actual')} ${series('Z', 'Q')} ${target('t9', 'Z', 'L4')}`
    expect(short((await rowsOf(more, false, 'actual')).rows)).toEqual([['Load', 'Load.p', 1, 7, 112, 72]])
  })
  it('counts an object with an entry but without a value only if it has a series', async () => {
    expect(short((await rowsOf(`${P} ${series('A')} ${target('t', 'A', 'L8')}`)).rows)).toEqual([['Load', 'Load.p', 1, 8, 112, 112]])
  })
  it('shows other types only on request, and has no sum for true and false', async () => {
    const mapping = `${P} ${series('A')} ${target('t', 'A', 'L1', { propertyOf: `<${NS}Equipment.inService>`, conversion: '<urn:same>', rule: null, share: null, unit: null, factor: null })}`
    const { rows, problems } = await rowsOf(mapping)
    expect(problems).toEqual([])
    expect(short(rows)).toEqual([['Load', 'Equipment.inService', 1, 8, 0, 0]])
    expect(short((await rowsOf(mapping, true)).rows)).toEqual([['Load', 'Equipment.inService', 1, 8, 0, 0], ['Machine', 'Equipment.inService', 0, 2, 0, 0], ['Motor', 'Equipment.inService', 0, 1, 0, 0]])
  })
  it('does not need a query for each object', async () => {
    const { source } = await rowsOf(EXAMPLE)
    expect(source.queries).toHaveLength(7)
  })
})

// [utest->dsn~ui-series-gaps~1]
describe('the objects without a series', () => {
  const gapsOf = async (filter = {}, mapping = EXAMPLE) => {
    const found = await check(mapping)
    const row = (await readRows(found.source, found, 'forecast', false)).find(({ type }) => type === `${NS}Load`)
    return { row, source: found.source, gaps: await readGaps(found.source, row, filter) }
  }
  const names = (gaps) => gaps.objects.map(({ name, value: number }) => [name, Number(number)])
  it('start with the largest value', async () => {
    const { gaps, row } = await gapsOf()
    expect(names(gaps)).toEqual([['L4', 40], ['L7', 7], ['L6', 5], ['L5', 0]])
    expect(gaps.count).toBe(row.total - row.connected.size)
    expect(gaps.objects.map(({ region, isOut }) => [region, isOut])).toEqual([['urn:R2', false], ['urn:R3', false], ['', false], ['urn:R2', true]])
  })
  it('have groups for the regions', async () => {
    expect((await gapsOf()).gaps.regions).toEqual([{ region: 'urn:R2', total: 3, connected: 1, rest: 40 }, { region: 'urn:R3', total: 1, connected: 0, rest: 7 }, { region: '', total: 1, connected: 0, rest: 5 }, { region: 'urn:R1', total: 2, connected: 2, rest: 0 }])
    const [one, none] = [await gapsOf({ region: 'urn:R2' }), await gapsOf({ region: 'none' })]
    expect([names(one.gaps), one.gaps.count, names(none.gaps), none.gaps.count]).toEqual([[['L4', 40], ['L5', 0]], 2, [['L6', 5]], 1])
  })
  it('can leave out the objects that are out of service', async () => {
    const { gaps } = await gapsOf({ isInService: true })
    expect([names(gaps).map(([name]) => name), gaps.count, gaps.regions[0]]).toEqual([['L4', 'L7', 'L6'], 3, { region: 'urn:R2', total: 2, connected: 1, rest: 40 }])
  })
  it('have a limit that contains the connected objects', async () => {
    const { source, row } = await gapsOf()
    expect(source.queries.some((text) => text.endsWith(`LIMIT ${ROWS + 3}`))).toBe(true)
    expect(gapsQuery(source, row, {}, 5)).toContain('ORDER BY DESC(')
    expect((await gapsOf({ page: 1 })).gaps.objects).toEqual([])
  })
})

// [utest->dsn~ui-series-connect~1]
describe('the form of a new target', () => {
  it('gets the object, the property, the profile and the mapping of the authority', () => {
    const row = { property: `${NS}Load.p`, profile: 'SSH', isNumber: true }
    const known = withMappings(withFirstData(models, [], classes), classes)
    const north = connectTo({ iri: 'urn:L4', graph: 'cgmes:model:EQ:north' }, row, known)
    expect([north.type, north.graph]).toEqual([TSM.numberTarget, 'cgmes:model:TSM:north'])
    // The south has no mapping yet. The first target makes it.
    expect(connectTo({ iri: 'urn:L7', graph: 'cgmes:model:EQ:south' }, { ...row, isNumber: false }, known)).toMatchObject({ type: TSM.booleanTarget, graph: 'cgmes:model:TSM:south' })
    const fields = [{ property: TSM.objectOf, kind: 'link' }, { property: TSM.propertyOf, kind: 'property' }, { property: TSM.profileOf, kind: 'value' }]
    expect(givenInputs(readGiven(north.with), { graph: 'g', fields })).toEqual([[`g ${TSM.objectOf}`, ['urn:L4']], [`g ${TSM.propertyOf}`, `${NS}Load.p`], [`g ${TSM.profileOf}`, 'SSH']])
    expect([givenInputs(readGiven(''), { graph: 'g', fields }), givenInputs(readGiven('x y'), { graph: 'g', fields }), givenInputs(readGiven('x y'), undefined)]).toEqual([[], [], []])
  })
})

// [utest->dsn~ui-series-object~1]
describe('the series of an object', () => {
  const context = (mapping) => ({ ...sourceOf('', `<cgmes:model:TSM> { ${mapping} }`), graphs: ['cgmes:model:EQ', 'cgmes:model:TSM'] })
  it('have the share and the sum of all shares', async () => {
    expect(await readSeriesOf(context(EXAMPLE), 'urn:L1')).toEqual([{ target: 'urn:t1', series: 'urn:A', name: 'A', group: 'forecast', property: `${NS}Load.p`, profile: 'SSH', share: 40, sum: 100 }])
    expect(await readSeriesOf(context(EXAMPLE), 'urn:L3')).toMatchObject([{ share: 50, sum: 50 }])
    expect(await readSeriesOf(context(EXAMPLE), 'urn:L6')).toEqual([])
  })
  it('need no query without the profile', async () => {
    const source = { ...context(EXAMPLE), classes: readClasses([]) }
    expect([await readSeriesOf(source, 'urn:L1'), source.queries]).toEqual([[], []])
  })
})

// [utest->dsn~ui-menu~5]
it('the menu contains the page only for a dataset with the profile', () => {
  const has = (profiles, view = 'start') => menuFor(['READ'], view, profiles).flatMap(([, views]) => views).includes('series')
  expect([has([]), has(['urn:eq']), has(['urn:eq', `${SERIES_PROFILE}1.0`]), has([], 'series')]).toEqual([false, false, true, true])
  expect(keyOf({ type: 'a', property: 'b', profile: 'c' })).not.toBe(keyOf({ type: 'a', property: 'c', profile: 'b' }))
})

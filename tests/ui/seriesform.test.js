import { QueryEngine } from '@comunica/query-sparql-rdfjs-lite'
import { afterEach, describe, expect, it } from 'vitest'
import { readClasses } from '@cimnemom/cim'
import { runSparql } from '../../src/book/lib/run-sparql.js'
import { parseData } from '../../src/book/lib/sample-data.js'
import { setSession } from '../../src/ui/lib/access.js'
import { objectForm, readFieldsOf, sections, updateOf } from '../../src/ui/lib/edit.js'
import { firstInformation, withFirstData } from '../../src/ui/lib/firstdata.js'
import { readMarks, readProperties } from '../../src/ui/lib/references.js'
import { NO_EDIT, allTargetTypes, mappingsIn, readTargetFacts, removalOf, seriesForm, targetFactsQuery, targetTypes } from '../../src/ui/lib/seriesform.js'
import { SERIES_PROFILE, TSM } from '../../src/ui/lib/seriesnames.js'

const [NS, OWN, XSD] = ['http://example.org/cim#', 'https://arne-bdt.github.io/cimnemom/vocabulary#', 'http://www.w3.org/2001/XMLSchema#']
const uri = (value) => ({ type: 'uri', value })
const literal = (value) => ({ type: 'literal', value })
const classRow = (profile, name, parent, marks = '') => ({ graph: uri(`cgmes:schema:${profile}`), class: uri(name.includes(':') ? name : NS + name), ...(parent && { parent: uri(NS + parent) }), concrete: literal(`${marks.includes('concrete')}`), described: literal(`${marks.includes('Description')}`) })
const schemas = [{ name: 'EQ', graph: 'cgmes:schema:EQ', versions: ['urn:eq'] }, { name: 'SSH', graph: 'cgmes:schema:SSH', versions: ['urn:ssh'] }, { name: 'TSM', graph: 'cgmes:schema:TSM', versions: [`${SERIES_PROFILE}1.0`], isIndependent: true }]
const marks = readMarks([[TSM.propertyOf, 'isPropertyOf', uri(TSM.objectOf)], [TSM.profileOf, 'isProfileOf', uri(TSM.propertyOf)], [TSM.numberTarget, 'refersTo', literal('numbers')], [TSM.booleanTarget, 'refersTo', literal('booleans')]]
  .map(([item, kind, value]) => ({ item: uri(item), kind: uri(OWN + kind), value })))
const classes = Object.assign(readClasses([classRow('EQ', 'Substation', null, 'concrete'), classRow('EQ', 'Load', null, 'concrete'), classRow('EQ', 'Switch', null, 'concrete'), classRow('SSH', 'Load', null, 'concrete Description'),
  ...[TSM.provider, TSM.series, TSM.numberTarget, TSM.booleanTarget].map((name) => classRow('TSM', name, null, 'concrete'))]), { marks, schemas })
const properties = readProperties([['Load.p', 'Load', 'Float'], ['Load.on', 'Load', 'Boolean'], ['Switch.open', 'Switch', 'Boolean']]
  .map(([name, domain, datatype]) => ({ graph: uri('cgmes:schema:SSH'), property: uri(NS + name), domain: uri(NS + domain), datatype: uri(NS + datatype), isPrimitive: literal('true') })), classes)

const field = (type, property, more) => ({ graph: uri(`cgmes:schema:${type.startsWith(NS) ? 'EQ' : 'TSM'}`), class: uri(type), property: uri(property), multiplicity: literal('M:1..1'), ...more })
const value = (datatype) => ({ datatype: uri(NS + datatype), isPrimitive: literal('true') })
const link = (range) => ({ range: uri(range), used: literal('Yes') })
const shared = (type) => [field(type, TSM.seriesOf, link(TSM.series)), field(type, TSM.objectOf, link(`${NS}Load`)), field(type, TSM.propertyOf, link('urn:reference')), field(type, TSM.profileOf, value('String'))]
const choice = { range: uri('urn:choices'), isEnumeration: literal('true') }
const LOAD = `${NS}Load`
const fields = readFieldsOf([field(LOAD, `${NS}Load.name`, value('String')), ...shared(TSM.numberTarget), ...shared(TSM.booleanTarget), field(TSM.numberTarget, TSM.rule, choice), field(TSM.numberTarget, TSM.share, value('Decimal')), field(TSM.numberTarget, TSM.unit, value('String')),
  field(TSM.numberTarget, TSM.factor, value('Decimal')), field(TSM.numberTarget, TSM.parts, { ...value('Integer'), multiplicity: literal('M:0..1') }), field(TSM.booleanTarget, TSM.conversion, choice)], classes, [LOAD, ...allTargetTypes(classes)], properties)

const model = (profile, name) => ({ graph: `cgmes:model:${profile}`, data: `cgmes:model:${profile}:${name}`, mas: `http://${name}` })
const models = [model('EQ', 'north'), model('SSH', 'north'), model('TSM', 'north'), model('EQ', 'south'), model('SSH', 'south')]
const [EQ, MAP, SOUTH] = ['cgmes:model:EQ:north', 'cgmes:model:TSM:north', 'cgmes:model:TSM:south']
const target = (id, object, share) => `<urn:${id}> a <${TSM.numberTarget}> ; <${TSM.seriesOf}> <urn:A> ; <${TSM.objectOf}> <urn:${object}> ; <${TSM.propertyOf}> <${NS}Load.p> ; <${TSM.profileOf}> "SSH" ; <${TSM.rule}> <urn:mean> ; <${TSM.share}> ${share} ; <${TSM.unit}> "MW" ; <${TSM.factor}> 1.0 .`
const DATA = `<${EQ}> { <urn:L1> a <${LOAD}> ; <${NS}Load.name> "Load 1" . <urn:L2> a <${LOAD}> ; <${NS}Load.name> "Load 2" . }
  <${MAP}> { ${target('t1', 'L1', '0.4')} ${target('t2', 'L2', '0.6')} } <cgmes:model:EQ:south> { <urn:L3> a <${LOAD}> . }`

const engine = new QueryEngine()
/** The data, a function for queries, and a function that makes one update */
function storeOf() {
  const store = parseData([DATA])
  const ask = async (text) => { const { columns, rows } = await runSparql(text, store); return rows.map((row) => Object.fromEntries(row.flatMap((term, i) => term ? [[columns[i], { type: term.type === 'NamedNode' ? 'uri' : 'literal', value: term.value, ...term.type !== 'NamedNode' && { datatype: term.datatype } }]] : []))) }
  const facts = async () => (await ask('SELECT ?g ?s ?p ?o WHERE { GRAPH ?g { ?s ?p ?o } }')).map((row) => ['g', 's', 'p', 'o'].map((name) => row[name].value).join(' ')).sort()
  const update = async (changes) => {
    const before = await facts()
    await engine.queryVoid(updateOf(changes), { sources: [store], destination: store })
    const after = await facts()
    return { removed: before.filter((fact) => !after.includes(fact)), added: after.filter((fact) => !before.includes(fact)) }
  }
  return { ask, update }
}
const targetsOf = async (ask, object) => readTargetFacts(await ask(targetFactsQuery(object, mappingsIn(models, classes))))
const formFor = (object, targets, edits = [], more = {}) => seriesForm({ object, type: LOAD, home: EQ, edits: new Map(edits), types: targetTypes(properties, classes, LOAD), targets, fields, models: withFirstData(models, [], classes), classes, ...more })
const entered = (graph, values) => new Map(Object.entries(values).map(([name, input]) => [`${graph} ${TSM[name]}`, input]))
const VALUES = { seriesOf: ['urn:A'], propertyOf: `${NS}Load.p`, profileOf: 'SSH', rule: 'urn:mean', share: '0.5', unit: 'MW', factor: '-1' }
afterEach(() => setSession(null))

// [utest->dsn~ui-series-form~1]
describe('the series in the form of an object', () => {
  it('are possible only for a type with a number, or with a value with true or false', () => {
    expect([LOAD, `${NS}Switch`, `${NS}Substation`, TSM.series].map((type) => targetTypes(properties, classes, type))).toEqual([[TSM.numberTarget, TSM.booleanTarget], [TSM.booleanTarget], [], []])
    expect(targetTypes(properties, readClasses([]), LOAD)).toEqual([])
    expect(formFor('urn:S', [], [], { types: [] }).isVisible).toBe(false)
    expect(formFor('urn:L1', [])).toMatchObject({ isVisible: true, isLocked: false, isFirst: false, profile: 'TSM', graph: MAP, changes: [] })
    // The selected data does not contain the mapping, or the object has no authority with a grid.
    expect(formFor('urn:L1', [], [], { models: models.filter(({ data }) => data !== MAP) }).isVisible).toBe(false)
  })
  it('contain only the targets of this object, without the object itself', async () => {
    const [first, ...others] = formFor('urn:L1', await targetsOf(storeOf().ask, 'urn:L1')).targets
    expect([first.object, others]).toEqual(['urn:t1', []])
    expect(first.shown.map(({ property }) => property)).toEqual([TSM.seriesOf, TSM.propertyOf, TSM.profileOf, TSM.rule, TSM.share, TSM.unit, TSM.factor, TSM.parts])
    expect(first.shown.map((item) => [first.inputOf(first.section, item)].flat()[0] ?? '')).toEqual(['urn:A', `${NS}Load.p`, 'SSH', 'urn:mean', '0.4', 'MW', '1.0', ''])
  })
  it('change with the object in one update of the two graphs', async () => {
    const { ask, update } = storeOf()
    const targets = await targetsOf(ask, 'urn:L1')
    const facts = [{ graph: EQ, property: 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type', value: uri(LOAD) }, { graph: EQ, property: `${NS}Load.name`, value: literal('Load 1') }]
    const list = sections({ type: LOAD, home: EQ, models, facts, fields: fields.get(LOAD), classes, isEditing: true })
    const object = objectForm({ object: 'urn:L1', isNew: false, list, entered: new Map([[`${EQ} ${NS}Load.name`, 'Load X']]), facts, classes, typeOf: () => LOAD })
    const series = formFor('urn:L1', targets, [['urn:t1', { ...NO_EDIT, entered: entered(MAP, { share: '0.3' }) }], ['urn:new', { isNew: true, isRemoved: false, type: TSM.numberTarget, graph: MAP, entered: entered(MAP, VALUES) }]])
    expect([series.changed, series.problemCount, series.targets.map(({ missing }) => missing.length)]).toEqual([2, 0, [0, 0]])
    const { removed, added } = await update([...object.changes, ...series.changes])
    expect(removed).toEqual([`${EQ} urn:L1 ${NS}Load.name Load 1`, `${MAP} urn:t1 ${TSM.share} 0.4`])
    expect(added.filter((fact) => !fact.includes('urn:new'))).toEqual([`${EQ} urn:L1 ${NS}Load.name Load X`, `${MAP} urn:t1 ${TSM.share} 0.3`])
    expect(added.filter((fact) => fact.includes('urn:new'))).toHaveLength(9)
    expect(added).toContain(`${MAP} urn:new ${TSM.objectOf} urn:L1`)
    const [, second] = (await targetsOf(ask, 'urn:L1')).toSorted((a) => a.object === 'urn:new' ? 1 : -1)
    expect(second.facts.find(({ property }) => property === TSM.factor).value).toEqual({ type: 'literal', value: '-1', datatype: `${XSD}decimal` })
  })
  it('disappear with the removal of a target, and the others stay', async () => {
    const { ask, update } = storeOf()
    const targets = await targetsOf(ask, 'urn:L1')
    // An incorrect input of a target that the user removes has no effect.
    const edit = { ...NO_EDIT, isRemoved: true, entered: entered(MAP, { share: 'x' }) }
    const { changes, problemCount } = formFor('urn:L1', targets, [['urn:t1', edit]])
    expect([changes, problemCount]).toEqual([targets.flatMap(removalOf), 0])
    const { removed, added } = await update(changes)
    expect([removed.length, removed.every((fact) => fact.startsWith(`${MAP} urn:t1 `)), added]).toEqual([9, true, []])
    expect([await targetsOf(ask, 'urn:L1'), (await targetsOf(ask, 'urn:L2')).length]).toEqual([[], 1])
  })
  it('make the first mapping of the authority in the same update', async () => {
    const edits = [['urn:new', { isNew: true, isRemoved: false, type: TSM.numberTarget, graph: SOUTH, entered: entered(SOUTH, { propertyOf: `${NS}Load.p` }) }]]
    const form = formFor('urn:L3', [], edits, { home: 'cgmes:model:EQ:south' })
    expect(form).toMatchObject({ isFirst: true, graph: SOUTH })
    // An absent value does not stop the user. This is the same as in the form of a target.
    expect(form.targets[0].missing.map(({ property }) => property)).toContain(TSM.seriesOf)
    const place = withFirstData(models, [], classes).find(({ data }) => data === SOUTH)
    const MD = 'http://iec.ch/TC57/61970-552/ModelDescription/1#Model.'
    const information = firstInformation([[`${MD}modelingAuthoritySet`, 'http://south'], [`${MD}profile`, 'urn:eq']].map(([name, text]) => ({ s: uri(place.like), p: uri(name), o: literal(text) })), place)
    const { added } = await storeOf().update([...information, ...form.changes])
    expect(added).toContain(`cgmes:model-info:TSM:south ${SOUTH} ${MD}modelingAuthoritySet http://south`)
    expect(added).toContain(`${SOUTH} urn:new ${TSM.objectOf} urn:L3`)
  })
  it('have the rules for values from the form of a target', async () => {
    const targets = await targetsOf(storeOf().ask, 'urn:L1')
    const problems = (type, values) => [...formFor('urn:L1', [], [['urn:n', { isNew: true, isRemoved: false, type, graph: MAP, entered: entered(MAP, values) }]]).targets[0].problems.keys()]
    expect(problems(TSM.numberTarget, { ...VALUES, share: 'half', parts: '1.5' }).sort()).toEqual([`${MAP} ${TSM.parts}`, `${MAP} ${TSM.share}`])
    expect(problems(TSM.numberTarget, { propertyOf: `${NS}Switch.open` })).toEqual([`${MAP} ${TSM.propertyOf}`])
    expect(problems(TSM.numberTarget, VALUES)).toEqual([])
    expect(formFor('urn:L1', targets, [['urn:t1', { ...NO_EDIT, entered: entered(MAP, { factor: '1,5' }) }]]).problemCount).toBe(1)
  })
  it('are only for reading without a permission that names the internal profile', async () => {
    const targets = await targetsOf(storeOf().ask, 'urn:L1')
    const grant = (profile) => ({ profile, operations: ['READ', 'UPDATE'] })
    setSession({ login: true, rights: ['READ', 'EDIT'], protectedBranches: [], internalProfiles: ['TSM'], grants: [grant('*')] })
    const form = formFor('urn:L1', targets)
    expect([form.isVisible, form.isLocked, form.targets[0].shown.every(({ kind }) => kind === 'fixed')]).toEqual([true, true, true])
    // The parts have no value.
    expect(form.targets[0].shown.map(({ property }) => property)).not.toContain(TSM.parts)
    setSession({ login: true, rights: ['READ', 'EDIT'], protectedBranches: [], internalProfiles: ['TSM'], grants: [grant('*'), grant('TSM')] })
    expect(formFor('urn:L1', targets).isLocked).toBe(false)
  })
})

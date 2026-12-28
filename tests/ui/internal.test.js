import { afterEach, expect, test } from 'vitest'
import { readClasses } from '@cimnemom/cim'
import * as access from '../../src/ui/lib/access.js'
import * as edit from '../../src/ui/lib/edit.js'
import { describeFile, exportPath, scenarioPath, viewPath } from '../../src/ui/lib/files.js'
import { inputsOf, internalInputsOf, otherTimesOf } from '../../src/ui/lib/parts.js'

const ALL = ['CREATE', 'READ', 'UPDATE', 'DELETE']
const grant = (profile, operations = ALL) => ({ subject: 'user:anna', dataset: '*', mas: '*', profile, operations })
const signIn = (...grants) => access.setSession({ login: true, user: 'anna', rights: ['READ', 'EDIT'], roles: [], grants, protectedBranches: [], internalProfiles: ['OP', 'TS'] })
afterEach(() => access.setSession(null))

// [utest->dsn~internal-profiles~1]
// [utest->dsn~ui-permissions~6]
test('an entry for all profiles does not permit changes of internal data', () => {
  signIn(grant('*'), grant('TS', ['READ']))
  expect(['EQ', 'OP', 'TS'].map(access.mayChangeProfile)).toEqual([true, false, false])
  expect(access.internalOf(['TS', 'EQ', 'OP', 'OP'])).toEqual(['OP', 'TS'])
  expect(access.whoChangesProfile(['OP'])).toMatch(/OP is an internal profile.*administrator/)
  expect(access.unchangeable([grant('*'), grant('OP')])).toEqual(['TS'])
  expect([grant('*'), grant('OP'), grant('*', ['READ'])].map(access.isLimited)).toEqual([true, false, false])
  signIn(grant('*'), grant('OP'))
  expect(access.mayChangeProfile('OP')).toBe(true)
})
test('without a login or without internal profiles, nothing is different', () => {
  access.setSession({ login: false, grants: [], rights: [], protectedBranches: [], internalProfiles: ['OP'] })
  expect(access.mayChangeProfile('OP')).toBe(true)
  access.setSession(null)
  expect([access.isInternal('OP'), access.internalOf(['OP']), access.isLimited(grant('*'))]).toEqual([false, [], false])
})

// [utest->dsn~ui-export~6]
test('an export contains internal profiles only after a selection', () => {
  const context = new URLSearchParams({ mas: 'a' })
  expect(exportPath('/g', context, false, [], '', '', ['OP', 'TS'])).toBe('/g/cimxml?mas=a&internal=OP&internal=TS')
  expect(viewPath('/g', context, 'jelly', ['OP'])).toBe('/g/context/data?mas=a&format=jelly&internal=OP')
  expect(scenarioPath('s', {}, 'full', ['OP'])).toBe('/s/scenario/cimxml?internal=OP')
  expect(describeFile({ name: 'a.zip', content: { size: 1 }, leftOut: 2, internal: ['OP'] })).toBe('a.zip, 1 kB. 2 models are not in the file: outside the period, or not in agreement with the other data. The file does not contain the internal profile OP.')
})

// [utest->dsn~ui-copy~3]
test('a copy of an object contains no internal data', () => {
  signIn(grant('*'), grant('OP'))
  const [eq, ssh, op, op2] = ['cgmes:model:EQ:a:1', 'cgmes:model:SSH:a:1', 'cgmes:model:OP:a:1', 'cgmes:model:OP:a:2']
  const entries = [eq, ssh, op, op2].map((data) => ({ kind: 'grid', result: false, data: { data, mas: 'a' } }))
  expect(inputsOf(entries, [eq, ssh, op], eq)).toEqual([eq, ssh])
  expect(otherTimesOf(entries, [eq, ssh, op], eq)).toEqual([])
  expect(internalInputsOf(entries, eq)).toEqual([op, op2])
  // The user copies an object of the internal profile. This is an explicit selection.
  expect(inputsOf(entries, [eq, ssh, op], op)).toEqual([eq, ssh, op])
  expect(internalInputsOf(entries, op)).toEqual([])
})

const [CIM, TYPE, EQ, OP] = ['http://iec.ch/TC57/CIM100#', 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type', 'cgmes:model:EQ:a:1', 'cgmes:model:OP:a:1']
const uri = (value) => ({ type: 'uri', value })
const classes = readClasses(['EQ', 'OP'].map((profile) => ({ graph: uri(`cgmes:schema:${profile}`), class: uri(`${CIM}Breaker`), concrete: { value: 'true' }, described: { value: `${profile === 'OP'}` } })))
const models = [EQ, OP].map((data) => ({ graph: data.slice(0, 14), data, mas: 'a' }))
const field = (profile, name) => ({ graph: uri(`cgmes:schema:${profile}`), property: uri(CIM + name), multiplicity: uri('x#M:0..1'), datatype: uri(`${CIM}String`), isPrimitive: { value: 'true' } })
const fields = edit.readFields([field('EQ', 'name'), field('OP', 'name'), field('OP', 'price')])
const fact = (graph, property, value) => ({ graph, property, value })
const facts = [fact(EQ, TYPE, uri(`${CIM}Breaker`)), fact(EQ, `${CIM}name`, { type: 'literal', value: 'B' }), fact(OP, TYPE, uri(`${CIM}Breaker`)), fact(OP, `${CIM}name`, { type: 'literal', value: 'B' }), fact(OP, `${CIM}price`, { type: 'literal', value: '1' })]

// [utest->dsn~ui-form~2]
test('without the permission, the form only shows internal data', () => {
  const sectionsOf = (isEditing) => edit.sections({ type: `${CIM}Breaker`, home: EQ, models, facts, fields, classes, isEditing })
  const entered = new Map([[`${EQ} ${CIM}name`, 'C']])
  signIn(grant('*'))
  const [eq, op] = sectionsOf(true)
  expect([eq.isLocked, op.isLocked, op.fields.map(({ name, kind }) => [name, kind])]).toEqual([false, true, [['price', 'fixed']]])
  expect(edit.formChanges('b', [eq, op], entered, facts).map(({ graph, value }) => [graph, value.value])).toEqual([[EQ, 'B'], [EQ, 'C']])
  expect(edit.changeable(models).map(({ data }) => data)).toEqual([EQ])
  expect(sectionsOf(false)[1].isLocked).toBe(false)
  signIn(grant('*'), grant('OP'))
  expect(sectionsOf(true)[1].fields[0].kind).toBe('value')
  expect(new Set(edit.formChanges('b', sectionsOf(true), entered, facts).map(({ graph }) => graph))).toEqual(new Set([EQ, OP]))
  expect(edit.changeable(models)).toHaveLength(2)
})

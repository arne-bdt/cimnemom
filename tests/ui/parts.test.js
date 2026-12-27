import { expect, test } from 'vitest'
import { copyOf, findParts, inputsOf, newName, openTerminals, otherTimesOf, possibleParts, selectedParts, topologyOf } from '../../src/ui/lib/parts.js'

const CIM = 'http://iec.ch/TC57/CIM100#'
const link = (name, domain, range) => ({ property: CIM + name, domain: CIM + domain, range: CIM + range })
const LINKS = [link('Terminal.ConductingEquipment', 'Terminal', 'ConductingEquipment'), link('RegulatingControl.Terminal', 'RegulatingControl', 'Terminal'), link('TransformerEnd.Terminal', 'TransformerEnd', 'Terminal')]
const data = [
  ['t1', 'Terminal.ConductingEquipment', 'machine'], ['t2', 'Terminal.ConductingEquipment', 'other'], ['rc', 'RegulatingControl.Terminal', 't1'],
  ['machine', 'RegulatingCondEq.RegulatingControl', 'rc'], ['other', 'RegulatingCondEq.RegulatingControl', 'rc'], ['machine', 'Equipment.EquipmentContainer', 'level'],
]
const row = (values) => Object.fromEntries(Object.entries(values).map(([key, value]) => [key, { value }]))
const ask = async (sparql) => data.filter(([, , target]) => sparql.includes(`<${target}>`)).map(([part, property, target]) => row({ graph: 'eq', part, property: CIM + property, target }))

// [utest->dsn~ui-copy~1]
test('a part needs the object, and a shared part is known', async () => {
  const parts = await findParts(ask, 'machine', LINKS, ['eq'], 'eq')
  expect(parts).toEqual([{ iri: 'machine', needs: [], isShared: false }, { iri: 't1', needs: ['machine'], isShared: false }, { iri: 'rc', needs: ['t1'], isShared: true }])
  expect(selectedParts(parts, ['t1']).map(({ iri }) => iri)).toEqual(['machine'])
  expect(selectedParts(parts, ['rc']).map(({ iri }) => iri)).toEqual(['machine', 't1'])
})
test('the copy has new identifiers and names, and links to its own parts', () => {
  const statements = [
    { graph: 'eq', object: 'machine', property: `${CIM}IdentifiedObject.name`, value: { type: 'literal', value: 'G1' } },
    { graph: 'eq', object: 'machine', property: `${CIM}Equipment.EquipmentContainer`, value: { type: 'uri', value: 'level' } },
    { graph: 'eq', object: 't1', property: `${CIM}IdentifiedObject.name`, value: { type: 'literal', value: 'G1_T1' } },
    { graph: 'eq', object: 't1', property: `${CIM}IdentifiedObject.mRID`, value: { type: 'literal', value: 'old' } },
    { graph: 'ssh', object: 't1', property: `${CIM}Terminal.ConductingEquipment`, value: { type: 'uri', value: 'machine' } },
    { graph: 'eq', object: 'rc', property: `${CIM}IdentifiedObject.name`, value: { type: 'literal', value: 'G1' } }]
  let count = 0
  const { object, changes } = copyOf(statements, [{ iri: 'machine' }, { iri: 't1' }], { before: 'G1', after: 'G2', identifier: () => `urn:uuid:${++count}` })
  expect(object).toBe('urn:uuid:1')
  expect(changes.map(({ graph, subject, value }) => [graph, subject, value.value])).toEqual([['eq', 'urn:uuid:1', 'G2'], ['eq', 'urn:uuid:1', 'level'], ['eq', 'urn:uuid:2', 'G2_T1'], ['eq', 'urn:uuid:2', '2'], ['ssh', 'urn:uuid:2', 'urn:uuid:1']])
  expect([newName('T1', 'G1', 'G2'), newName('a$b', 'a', '$&')]).toEqual(['T1', '$&$b'])
})
test('a copy contains no results and no data of other authorities', () => {
  const entry = (data, mas, kind = 'grid', result = false) => ({ kind, result, data: { data, mas } })
  expect(inputsOf([entry('eq', 'a'), entry('ssh', 'a'), entry('sv', 'a', 'grid', true), entry('eq2', 'b'), entry('border', 'a', 'boundary')], ['eq', 'ssh', 'sv', 'eq2', 'border'], 'eq')).toEqual(['eq', 'ssh'])
})
test('without connectivity nodes, a copy needs the topology', () => {
  const entry = (data, result = false) => ({ kind: 'grid', result, data: { data, mas: 'a' } })
  const [eq, tp, tp2] = ['cgmes:model:EQ:a:1', 'cgmes:model:TP:a:1', 'cgmes:model:TP:a:2']
  expect(inputsOf([entry(eq), entry(tp, true)], [eq, tp], eq, true)).toEqual([tp])
  expect(otherTimesOf([entry(eq), entry(tp, true), entry(tp2, true)], [eq, tp], eq, true)).toEqual([tp2])
  const node = (graph, object, name) => ({ graph, object, property: CIM + name, value: { type: 'uri', value: 'n' } })
  const results = [node(tp, 't1', 'Terminal.TopologicalNode'), node(tp, 't2', 'Terminal.TopologicalNode'), node(tp, 'other', 'ConnectivityNode.TopologicalNode')]
  expect(openTerminals([node(eq, 't1', 'Terminal.ConductingEquipment'), node(eq, 't2', 'Terminal.ConductingEquipment'), results[1]])).toEqual(['t1'])
  expect(topologyOf([node(eq, 't1', 'Terminal.ConnectivityNode')], results).map(({ object }) => object)).toEqual(['t2'])
})
test('the copy of an object without a name gets the entered name', () => {
  const { changes } = copyOf([{ graph: 'eq', object: 'line', property: `${CIM}Conductor.length`, value: { type: 'literal', value: '1' } }], [{ iri: 'line' }],
    { before: '', after: 'L2', identifier: () => 'new', nameIn: { graph: 'eq', property: `${CIM}IdentifiedObject.name` } })
  expect(changes[1]).toEqual({ isAdded: true, graph: 'eq', subject: 'new', property: `${CIM}IdentifiedObject.name`, value: { type: 'literal', value: 'L2' } })
})
test('a copy can also have the values of the other times', () => {
  const entry = (data, mas = 'a', result = false) => ({ kind: 'grid', result, data: { data, mas } })
  const [eq, eq2, ssh1, ssh2] = ['cgmes:model:EQ:a:1', 'cgmes:model:EQ:a:2', 'cgmes:model:SSH:a:1', 'cgmes:model:SSH:a:2']
  expect(otherTimesOf([entry(eq), entry(eq2), entry(ssh1), entry(ssh2), entry('cgmes:model:SSH:b:2', 'b'), entry('cgmes:model:SV:a:2', 'a', true)], [eq, ssh1], eq)).toEqual([ssh2])
})
test('the schemas tell which parts an object can get', () => {
  const eq = (concrete = true) => new Map([['EQ', { concrete, described: false }]])
  const classes = new Map([[`${CIM}Terminal`, eq()], [`${CIM}ACLineSegment`, eq()], [`${CIM}ConductingEquipment`, eq(false)], [`${CIM}PowerTransformerEnd`, eq()], [`${CIM}TransformerEnd`, eq(false)]])
  classes.parents = new Map([[`EQ ${CIM}ACLineSegment`, [`${CIM}ConductingEquipment`]], [`EQ ${CIM}PowerTransformerEnd`, [`${CIM}TransformerEnd`]]])
  const models = [{ graph: 'cgmes:model:EQ', data: 'eq' }]
  expect(possibleParts(LINKS, models, classes, `${CIM}ACLineSegment`)).toEqual([{ type: `${CIM}Terminal`, property: `${CIM}Terminal.ConductingEquipment` }])
  expect(possibleParts(LINKS, models, classes, `${CIM}Terminal`).map(({ type }) => type)).toEqual([`${CIM}PowerTransformerEnd`])
})

import { expect, it } from 'vitest'
import { findBaseVoltage, needsVoltage, perUnit } from '../../src/ui/lib/perunit.js'
import { unitOf } from '../../src/ui/lib/units.js'

const CIM = 'http://iec.ch/TC57/CIM100#'
const link = (property, value) => ({ property: { value: CIM + property }, value: { type: 'uri', value } })
const type = (name) => ({ property: { value: 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type' }, value: { type: 'uri', value: CIM + name } })

// [utest->dsn~ui-per-unit~1]
it('calculates values in per unit', () => {
  // 400 kV and 100 MVA: the base impedance is 1600 Ω, and the base current is 144.34 A.
  const texts = [['16', unitOf('ohm')], ['0.000625', unitOf('S')], ['420', unitOf('V', 'k')], ['-50', unitOf('W', 'M')], ['25', unitOf('VAr', 'M')], ['1443.4', unitOf('A')]].map(([value, unit]) => perUnit(value, unit, 100, 400))
  expect(texts).toEqual(['0.01 pu', '1 pu', '1.05 pu', '-0.5 pu', '0.25 pu', '10 pu'])
  expect(perUnit('50', unitOf('W', 'M'), 100, null)).toBe('0.5 pu')
  // No base voltage, no base power, no unit, a different unit, and no number.
  expect([perUnit('1', unitOf('ohm'), 100, null), perUnit('1', unitOf('ohm'), 0, 400), perUnit('1', null, 100, 400), perUnit('1', unitOf('Hz'), 100, 400), perUnit('', unitOf('ohm'), 100, 400)]).toEqual(['', '', '', '', ''])
  expect([needsVoltage(unitOf('ohm')), needsVoltage(unitOf('W')), needsVoltage(undefined)]).toEqual([true, false, false])
})

// [utest->dsn~ui-per-unit~1]
it('finds the base voltage through other objects', async () => {
  const facts = { 'urn:level': [type('VoltageLevel'), link('VoltageLevel.BaseVoltage', 'urn:base'), link('VoltageLevel.Substation', 'urn:station')], 'urn:base': [{ property: { value: `${CIM}BaseVoltage.nominalVoltage` }, value: { value: '130' } }],
    'urn:station': [type('Substation')], 'urn:transformer': [type('PowerTransformer'), link('Equipment.EquipmentContainer', 'urn:level')], 'urn:loop': [link('Bay.VoltageLevel', 'urn:loop')] }
  const ask = async (query) => facts[Object.keys(facts).find((name) => query.includes(`<${name}>`))] ?? []
  const find = (...rows) => findBaseVoltage(rows, ask, ['cgmes:model:EQ'])
  expect(await find(type('Breaker'), link('Equipment.EquipmentContainer', 'urn:level'))).toBe(130)
  expect(await find(link('Equipment.EquipmentContainer', 'urn:station'), link('ConductingEquipment.BaseVoltage', 'urn:base'))).toBe(130)
  expect(await find(link('Terminal.ConductingEquipment', 'urn:transformer'))).toBeNull()
  expect(await find(link('Equipment.EquipmentContainer', 'urn:station'))).toBeNull()
  expect(await find(link('Bay.VoltageLevel', 'urn:loop'))).toBeNull()
})

import { localName } from '@cimnemom/cim'
import { factsQuery } from './objects.js'
import { showNumber } from './units.js'

/** Values in per unit: the relation of a value to a base value. The bases come from one power and the base voltage of the object. */

const POWERS = ['W', 'VA', 'var']
const bases = { V: (_, voltage) => voltage, 'Ω': (power, voltage) => voltage ** 2 / power, S: (power, voltage) => power / voltage ** 2, A: (power, voltage) => power / (Math.sqrt(3) * voltage) }

// [impl->dsn~ui-per-unit~1]
/** Test if a value with this unit needs the base voltage. */
export const needsVoltage = (unit) => Boolean(unit) && Object.hasOwn(bases, unit.symbol)

/**
 * @param unit    the unit of the property in the schema
 * @param power   the base power in MVA. With 0, the user wants no values in per unit.
 * @param voltage the base voltage in kV, or null if the object has none
 * @returns the text, or an empty text if there is no value in per unit
 */
export function perUnit(value, unit, power, voltage) {
  const number = Number(value)
  if (!unit || !power || !String(value).trim() || !Number.isFinite(number)) return ''
  const base = POWERS.includes(unit.symbol) ? power * 1e6 : needsVoltage(unit) && voltage ? bases[unit.symbol](power * 1e6, voltage * 1e3) : 0
  return base ? `${showNumber(String(Number((number * 10 ** unit.exponent / base).toPrecision(5))))} pu` : ''
}

/** The links that lead to the base voltage. The first one of the list applies. */
const LINKS = ['ConductingEquipment.BaseVoltage', 'TransformerEnd.BaseVoltage', 'TopologicalNode.BaseVoltage', 'VoltageLevel.BaseVoltage', 'Bay.VoltageLevel', 'SvVoltage.TopologicalNode',
  'Equipment.EquipmentContainer', 'OperationalLimit.OperationalLimitSet', 'OperationalLimitSet.Terminal', 'OperationalLimitSet.Equipment', 'Terminal.ConductingEquipment']

/**
 * The base voltage of an object in kV, or null.
 * @param rows the statements of the object, from the function factsQuery
 */
export async function findBaseVoltage(rows, ask, graphs) {
  let facts = rows
  for (let step = 0; step < 6; step++) {
    const valueOf = (name) => facts.find((row) => localName(row.property.value) === name)?.value.value
    const voltage = Number(valueOf('BaseVoltage.nominalVoltage'))
    if (voltage > 0) return voltage
    // The windings of a transformer have different voltages.
    if (localName(valueOf('type') ?? '') === 'PowerTransformer') return null
    const next = LINKS.map(valueOf).find(Boolean)
    if (!next) return null
    facts = await ask(factsQuery(next, graphs))
  }
  return null
}

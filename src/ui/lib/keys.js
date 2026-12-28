import { localName } from '@cimnemom/cim'

/**
 * The properties that most users want to see first, and the way from an object to the object that contains it.
 * This is only a proposal: the schema decides which properties exist, and the user can select others.
 */

// [impl->dsn~ui-columns~1]
const FIRST = ['ConductingEquipment.BaseVoltage', 'VoltageLevel.BaseVoltage', 'BaseVoltage.nominalVoltage', 'VoltageLevel.Substation', 'Substation.Region', 'SubGeographicalRegion.Region',
  'PowerTransformerEnd.PowerTransformer', 'TransformerEnd.endNumber', 'PowerTransformerEnd.ratedU', 'PowerTransformerEnd.ratedS', 'PowerTransformerEnd.r', 'PowerTransformerEnd.x', 'PowerTransformerEnd.connectionKind',
  'ACLineSegment.r', 'ACLineSegment.x', 'ACLineSegment.bch', 'Conductor.length', 'Switch.open', 'Switch.normalOpen', 'Switch.ratedCurrent',
  'EnergyConsumer.p', 'EnergyConsumer.q', 'RotatingMachine.p', 'RotatingMachine.q', 'RotatingMachine.ratedS', 'RotatingMachine.ratedU', 'RotatingMachine.GeneratingUnit',
  'GeneratingUnit.minOperatingP', 'GeneratingUnit.maxOperatingP', 'GeneratingUnit.nominalP', 'EquivalentInjection.p', 'EquivalentInjection.q', 'ExternalNetworkInjection.p', 'ExternalNetworkInjection.q',
  'ShuntCompensator.nomU', 'ShuntCompensator.sections', 'ShuntCompensator.maximumSections', 'LinearShuntCompensator.bPerSection', 'StaticVarCompensator.q', 'SeriesCompensator.r', 'SeriesCompensator.x',
  'TapChanger.step', 'TapChanger.lowStep', 'TapChanger.highStep', 'TapChanger.neutralU', 'RegulatingControl.mode', 'RegulatingControl.targetValue', 'RegulatingControl.enabled',
  'Terminal.ConductingEquipment', 'ACDCTerminal.sequenceNumber', 'ACDCTerminal.connected', 'Terminal.ConnectivityNode', 'Terminal.TopologicalNode', 'ConnectivityNode.ConnectivityNodeContainer', 'TopologicalNode.BaseVoltage', 'TopologicalNode.ConnectivityNodeContainer',
  'CurrentLimit.value', 'CurrentLimit.normalValue', 'VoltageLimit.value', 'VoltageLimit.normalValue', 'ActivePowerLimit.value', 'ApparentPowerLimit.value', 'OperationalLimit.OperationalLimitType', 'OperationalLimit.OperationalLimitSet', 'OperationalLimitSet.Terminal',
  'SvVoltage.TopologicalNode', 'SvVoltage.v', 'SvVoltage.angle', 'SvPowerFlow.Terminal', 'SvPowerFlow.p', 'SvPowerFlow.q', 'SvTapStep.TapChanger', 'SvTapStep.position', 'SvStatus.ConductingEquipment', 'SvStatus.inService', 'SvInjection.TopologicalNode', 'SvInjection.pInjection', 'SvInjection.qInjection',
  'ControlArea.netInterchange', 'ControlArea.pTolerance', 'Line.Region', 'Equipment.EquipmentContainer', 'Equipment.inService']
const RANK = new Map(FIRST.map((name, i) => [name, i]))
const MOST = 6

/** The first columns for a type. Without a known property, they are the first ones with a value. */
export function keyProperties(properties, most = MOST) {
  const known = properties.filter((iri) => RANK.has(localName(iri))).sort((a, b) => RANK.get(localName(a)) - RANK.get(localName(b)))
  const list = known.length ? known : properties.filter((iri) => !/^IdentifiedObject\./.test(localName(iri)))
  return list.slice(0, most)
}

// [impl->dsn~ui-series-gaps~1]
/** The property that tells if an object is in service. Without it in the schemas, no page has a filter for such objects. */
export const serviceOf = (properties) => properties.find(({ property, kind }) => kind === 'booleans' && localName(property) === 'Equipment.inService')

// [impl->dsn~ui-path~1]
/** The properties that lead from an object to the object that contains it. The first one that exists applies. */
const CONTAINERS = ['Equipment.EquipmentContainer', 'VoltageLevel.Substation', 'Bay.VoltageLevel', 'Substation.Region', 'SubGeographicalRegion.Region', 'Line.Region', 'PowerTransformerEnd.PowerTransformer', 'RatioTapChanger.TransformerEnd',
  'PhaseTapChanger.TransformerEnd', 'Terminal.ConductingEquipment', 'ConnectivityNode.ConnectivityNodeContainer', 'TopologicalNode.ConnectivityNodeContainer', 'OperationalLimit.OperationalLimitSet', 'OperationalLimitSet.Terminal', 'RegulatingControl.Terminal',
  'SvVoltage.TopologicalNode', 'SvPowerFlow.Terminal', 'SvTapStep.TapChanger', 'SvStatus.ConductingEquipment', 'SvInjection.TopologicalNode', 'DiagramObject.Diagram', 'Location.PowerSystemResources', 'PositionPoint.Location']
export const containerOf = (facts) => CONTAINERS.map((name) => facts.find(({ property, value }) => localName(property) === name && value.type === 'uri')).find(Boolean)?.value.value ?? null

/** The symbols of the equipment. We drew them for this project in the usual form of electrical diagrams. The size is 1, and the center is 0. */

const circle = (x, y, r) => `M${x - r} ${y}a${r} ${r} 0 1 0 ${2 * r} 0a${r} ${r} 0 1 0 ${-2 * r} 0Z`
const box = (x, y, width, height) => `M${x} ${y}h${width}v${height}h${-width}Z`
const ENDS = 'M0-.5V-.3M0 .3V.5'
const MACHINE = `M0-.5V-.34${circle(0, 0, 0.34)}`
const PLATES = 'M0-.5V-.07M-.28-.07H.28M-.28 .07H.28'

/** "line" has only a border, and "full" is filled. */
const SYMBOLS = {
  station: { line: box(-0.4, -0.4, 0.8, 0.8), full: box(-0.18, -0.18, 0.36, 0.36) },
  line: { line: 'M-.5 .28L.5-.28', full: circle(-0.4, 0.22, 0.09) + circle(0.4, -0.22, 0.09) },
  transformer: { line: `${circle(0, -0.18, 0.28)}${circle(0, 0.18, 0.28)}M0-.5V-.46M0 .46V.5` },
  machine: { line: `${MACHINE}M-.2 .02C-.12-.2-.06-.2 0 .02S.12 .24 .2 .02` },
  hydro: { line: `${MACHINE}M-.2-.1C-.12-.18-.08-.02 0-.1S.12-.02 .2-.1M-.2 .08C-.12 0-.08 .16 0 .08S.12 .16 .2 .08` },
  load: { line: 'M0-.5V.1', full: 'M-.22 .1H.22L0 .45Z' },
  source: { line: `${MACHINE}M0 .18V-.18M-.12-.06L0-.18L.12-.06` },
  capacitor: { line: `${PLATES}M0 .07V.22M-.18 .22H.18M-.11 .32H.11M-.05 .42H.05` },
  breaker: { line: ENDS + box(-0.3, -0.3, 0.6, 0.6) },
  disconnector: { line: `${ENDS}M0 .3L-.26-.24M-.16-.3H.16` },
  switch: { line: `${ENDS}M0 .3L-.26-.24` },
  busbar: { full: box(-0.5, -0.07, 1, 0.14) },
  other: { line: circle(0, 0, 0.16) },
}

/** The sequence is also the sequence of the types on the page. */
const CLASSES = {
  Substation: 'station', ACLineSegment: 'line', DCLineSegment: 'line', EquivalentBranch: 'line', PowerTransformer: 'transformer', SynchronousMachine: 'machine', AsynchronousMachine: 'machine',
  HydroGeneratingUnit: 'hydro', ThermalGeneratingUnit: 'machine', WindGeneratingUnit: 'machine', SolarGeneratingUnit: 'machine', NuclearGeneratingUnit: 'machine', GeneratingUnit: 'machine',
  PowerElectronicsConnection: 'source', ExternalNetworkInjection: 'source', EnergySource: 'source', EquivalentInjection: 'source', EnergyConsumer: 'load', ConformLoad: 'load', NonConformLoad: 'load', StationSupply: 'load',
  LinearShuntCompensator: 'capacitor', NonlinearShuntCompensator: 'capacitor', StaticVarCompensator: 'capacitor', SeriesCompensator: 'capacitor',
  Breaker: 'breaker', LoadBreakSwitch: 'switch', Disconnector: 'disconnector', GroundDisconnector: 'disconnector', Switch: 'switch', BusbarSection: 'busbar',
}
const ORDER = Object.keys(CLASSES)

export const symbolOf = (type) => SYMBOLS[CLASSES[type] ?? 'other']

export const isEquipment = (type) => type in CLASSES

/** First the equipment in its usual sequence, and then the types without an own symbol. */
export function sortTypes(types) {
  const place = ({ type }) => ORDER.indexOf(type) + 1 || ORDER.length + 1
  const sorted = types.toSorted((a, b) => place(a) - place(b) || a.type.localeCompare(b.type))
  return { equipment: sorted.filter(({ type }) => isEquipment(type)), others: sorted.filter(({ type }) => !isEquipment(type)) }
}

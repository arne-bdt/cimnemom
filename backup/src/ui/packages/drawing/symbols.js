import { localName } from '@cimnemom/cim'

/**
 * The symbols of the diagrams. We drew them for this project. They follow the usual form of electrical diagrams, and they are not copies from a standard.
 * A symbol has the size 1. Its connections are at the top (0, -0.5) and at the bottom (0, 0.5), or only at the top.
 */

const circle = (x, y, r) => `M${x - r} ${y}a${r} ${r} 0 1 0 ${2 * r} 0a${r} ${r} 0 1 0 ${-2 * r} 0Z`
const box = (x, y, width, height) => `M${x} ${y}h${width}v${height}h${-width}Z`
const TOP = 'M0-.5V-.3'
const ENDS = 'M0-.5V-.3M0 .3V.5'
const EARTH = 'M-.25 .1H.25M-.16 .22H.16M-.07 .34H.07'
const WAVE = 'M-.2 .02C-.12-.2-.06-.2 0 .02S.12 .24 .2 .02'
const COIL = 'M0-.3A.1 .1 0 0 1 0-.1A.1 .1 0 0 1 0 .1A.1 .1 0 0 1 0 .3'
const PLATES = 'M0-.5V-.07M-.28-.07H.28M-.28 .07H.28'

/** One part of a symbol. "isFull" fills it with the color of the line. "winding" gives it the color of this winding of a transformer. */
const line = (d) => ({ d })
const full = (d) => ({ d, isFull: true })
const area = (d) => ({ d, isArea: true })
const winding = (number, d) => ({ d, winding: number })
const machine = (...inner) => [line('M0-.5V-.34'), area(circle(0, 0, 0.34)), ...inner]

/** A switch has two drawings: closed and open. In the open drawing, the current path has a gap. */
const contact = (more = [], openMore = more) => [[line('M0-.5V.5'), ...more], [line(ENDS), line('M0 .3L-.26-.24'), ...openMore]]

// [impl->dsn~ui-symbols~1]
export const SYMBOLS = {
  breaker: [[line(ENDS), full(box(-0.3, -0.3, 0.6, 0.6))], [line(ENDS), area(box(-0.3, -0.3, 0.6, 0.6))]],
  disconnector: contact([line('M-.16-.3H.16')]),
  loadBreakSwitch: contact([line('M-.16-.3H.16'), area(circle(0, -0.2, 0.09))]),
  fuse: [[area(box(-0.13, -0.3, 0.26, 0.6)), line('M0-.5V.5')], [line(ENDS), area(box(-0.13, -0.3, 0.26, 0.6)), line('M-.13 .3L.13-.3')]],
  groundDisconnector: [[line('M0-.5V.1'), line('M-.16-.3H.16'), line(EARTH)], [line('M0-.5V-.3M-.16-.3H.16'), line('M0 .1L-.24-.24'), line(EARTH)]],
  jumper: [[line('M0-.5V-.25M0 .25V.5'), line('M0-.25A.25 .25 0 0 1 0 .25'), full(circle(0, -0.25, 0.06)), full(circle(0, 0.25, 0.06))], [line(ENDS), area(circle(0, -0.25, 0.06)), area(circle(0, 0.25, 0.06))]],
  switch: contact([full(circle(0, -0.3, 0.06)), full(circle(0, 0.3, 0.06))]),
  transformer2: [winding(1, circle(0, -0.18, 0.28)), winding(2, circle(0, 0.18, 0.28)), winding(1, 'M0-.5V-.46'), winding(2, 'M0 .46V.5')],
  transformer3: [winding(1, circle(0, -0.2, 0.25)), winding(2, circle(-0.17, 0.12, 0.25)), winding(3, circle(0.17, 0.12, 0.25)), winding(1, 'M0-.5V-.45')],
  phaseShifter: [winding(1, circle(0, -0.18, 0.28)), winding(2, circle(0, 0.18, 0.28)), winding(1, 'M0-.5V-.46'), winding(2, 'M0 .46V.5'), line('M-.42 .4L.4-.38M.4-.38L.2-.32M.4-.38L.33-.18')],
  synchronous: machine(line(WAVE)),
  asynchronous: machine(line('M-.14 .16V-.14L0 .02L.14-.14V.16')),
  thermal: machine(line('M0 .2C-.2 .1-.14-.04-.04-.2C-.02-.08 .06-.1 .08-.02C.18 .06 .12 .2 0 .2Z')),
  nuclear: machine(full(circle(0, 0, 0.05)), line('M-.07-.12L-.12-.2A.23 .23 0 0 1 .12-.2L.07-.12M.14 0H.23A.23 .23 0 0 1 .12 .2L.07 .12M-.14 0H-.23A.23 .23 0 0 0-.12 .2L-.07 .12')),
  hydro: machine(line('M-.2-.1C-.12-.18-.08-.02 0-.1S.12-.02 .2-.1M-.2 .08C-.12 0-.08 .16 0 .08S.12 .16 .2 .08')),
  wind: machine(line('M0 .24V0M0 0L0-.22M0 0L.19 .1M0 0L-.19 .1'), full(circle(0, 0, 0.035))),
  solar: machine(area(circle(0, 0, 0.09)), line('M0-.14V-.22M0 .14V.22M-.14 0H-.22M.14 0H.22M-.1-.1L-.16-.16M.1-.1L.16-.16M-.1 .1L-.16 .16M.1 .1L.16 .16')),
  battery: [line('M0-.5V-.16M-.26-.16H.26'), line('M-.13-.04H.13'), line('M-.26 .08H.26'), line('M-.13 .2H.13M0 .2V.36')],
  inverter: [line(TOP), area(box(-0.3, -0.3, 0.6, 0.6)), line('M-.3 .3L.3-.3M-.22-.16H-.04M-.22-.1H-.04'), line('M.02 .14C.06 .04 .1 .04 .13 .14S.2 .24 .24 .14')],
  load: [line('M0-.5V.1'), full('M-.22 .1H.22L0 .45Z')],
  stationLoad: [line('M0-.5V.1'), full('M-.22 .1H.22L0 .45Z'), line('M-.22-.05H.22')],
  network: [line(TOP), area(box(-0.35, -0.3, 0.7, 0.6)), line('M-.35-.3L-.05 .3M-.05-.3L.25 .3M.25-.3L.35-.1M.35-.3L.05 .3M.05-.3L-.25 .3M-.25-.3L-.35-.1')],
  source: machine(line('M0-.18V.18M-.12-.06L0-.18L.12-.06')),
  equivalent: [line(TOP), area(box(-0.3, -0.3, 0.6, 0.6)), line('M0 .18V-.18M-.12-.06L0-.18L.12-.06')],
  capacitor: [line(PLATES), line('M0 .07V.22'), line('M-.18 .22H.18M-.11 .32H.11M-.05 .42H.05')],
  reactor: [line('M0-.5V-.3'), line(COIL), line('M-.18 .3H.18M-.11 .38H.11M-.05 .46H.05')],
  series: [line(PLATES), line('M0 .07V.5')],
  staticVar: [line(TOP), area(box(-0.3, -0.3, 0.6, 0.6)), line('M0-.24V-.06M-.16-.06H.16M-.16 .04H.16M0 .04V.24M-.2 .22L.2-.2M.2-.2L.08-.18M.2-.2L.18-.08')],
  currentConverter: [line(ENDS), area(box(-0.3, -0.3, 0.6, 0.6)), line('M0-.24V.24M-.14-.1H.14L0 .1ZM-.14 .1H.14')],
  voltageConverter: [line(ENDS), area(box(-0.3, -0.3, 0.6, 0.6)), line('M-.2 0H-.08M-.08-.16V.16M-.02-.16V.16M-.02-.06L.16-.2M-.02 .06L.16 .2M.16 .2L.05 .19M.16 .2L.13 .09')],
  ground: [line('M0-.5V.1'), line(EARTH)],
  petersenCoil: [line('M0-.5V-.3'), line(COIL), line('M0 .3V.32M-.18 .32H.18M-.11 .4H.11M-.05 .48H.05'), line('M-.24 .2L.24-.2M.24-.2L.12-.18M.24-.2L.21-.08')],
  groundImpedance: [line(TOP), area(box(-0.12, -0.3, 0.24, 0.5)), line('M0 .2V.28M-.18 .28H.18M-.11 .36H.11M-.05 .44H.05')],
  currentTransformer: [line('M0-.5V.5'), line(circle(0, 0, 0.2)), line('M.2 0H.38M.26-.06L.3 .06M.32-.06L.36 .06')],
  potentialTransformer: [line('M0-.5V-.34'), area(circle(0, -0.16, 0.18)), line(circle(0, 0.1, 0.18))],
  arrester: [line(TOP), area(box(-0.13, -0.3, 0.26, 0.5)), line('M0-.24V.06M-.07-.04L0 .06L.07-.04M0 .2V.28M-.18 .28H.18M-.11 .36H.11M-.05 .44H.05')],
  busbar: [full(box(-0.5, -0.06, 1, 0.12))],
  station: [area(box(-0.4, -0.4, 0.8, 0.8)), full(box(-0.2, -0.2, 0.4, 0.4))],
  circle: [area(circle(0, 0, 0.3))],
}
const HAS_STATE = new Set(['breaker', 'disconnector', 'loadBreakSwitch', 'fuse', 'groundDisconnector', 'jumper', 'switch'])
/** Parts with the same color become one part, because a large diagram has thousands of symbols. The filled areas are below the lines. */
const merge = (parts) => [
  ...[['isArea', (part) => part.isArea], ['isFull', (part) => part.isFull], ['isLine', (part) => !part.isArea && !part.isFull && !part.winding]]
    .map(([kind, test]) => ({ [kind]: true, d: parts.filter(test).map((part) => part.d).join('') })).filter((part) => part.d), ...parts.filter((part) => part.winding)]
const ready = new Map(Object.entries(SYMBOLS).map(([symbol, parts]) => [symbol, HAS_STATE.has(symbol) ? parts.map(merge) : merge(parts)]))
export const partsOf = (symbol, isOpen) => HAS_STATE.has(symbol) ? ready.get(symbol)[isOpen ? 1 : 0] : ready.get(symbol) ?? ready.get('circle')
export const hasState = (symbol) => HAS_STATE.has(symbol)

/** The classes with a symbol. A class that is not in this list uses its superclass. "dot" and "text" are not symbols of equipment. */
export const CLASSES = {
  Breaker: 'breaker', Disconnector: 'disconnector', LoadBreakSwitch: 'loadBreakSwitch', Fuse: 'fuse', GroundDisconnector: 'groundDisconnector', Jumper: 'jumper', Cut: 'jumper', Switch: 'switch',
  DCBreaker: 'breaker', DCDisconnector: 'disconnector', DCSwitch: 'switch', PowerTransformer: 'transformer2', SynchronousMachine: 'synchronous', AsynchronousMachine: 'asynchronous', RotatingMachine: 'synchronous',
  ThermalGeneratingUnit: 'thermal', HydroGeneratingUnit: 'hydro', WindGeneratingUnit: 'wind', SolarGeneratingUnit: 'solar', NuclearGeneratingUnit: 'nuclear', GeneratingUnit: 'synchronous',
  PhotoVoltaicUnit: 'solar', PowerElectronicsWindUnit: 'wind', BatteryUnit: 'battery', PowerElectronicsConnection: 'inverter', StationSupply: 'stationLoad', EnergyConsumer: 'load', EnergySource: 'source',
  ExternalNetworkInjection: 'network', EquivalentInjection: 'equivalent', ShuntCompensator: 'capacitor', EquivalentShunt: 'capacitor', SeriesCompensator: 'series', StaticVarCompensator: 'staticVar', DCSeriesDevice: 'series', DCShunt: 'capacitor',
  CsConverter: 'currentConverter', VsConverter: 'voltageConverter', ACDCConverter: 'voltageConverter', Ground: 'ground', DCGround: 'ground', PetersenCoil: 'petersenCoil', GroundingImpedance: 'groundImpedance',
  CurrentTransformer: 'currentTransformer', PotentialTransformer: 'potentialTransformer', SurgeArrester: 'arrester', BusbarSection: 'busbar', DCBusbar: 'busbar', Substation: 'station', DCConverterUnit: 'station',
  ACDCTerminal: 'dot', ConnectivityNode: 'dot', TopologicalNode: 'dot', DCNode: 'dot', DCTopologicalNode: 'dot',
}
/** The symbol of the class or of its nearest superclass in the schemas. */
export function symbolOf(classes, type) {
  const queue = [type]
  for (const item of queue) {
    const symbol = CLASSES[localName(item)]
    if (symbol) return symbol
    for (const profile of classes.get(item)?.keys() ?? []) for (const parent of classes.parents.get(`${profile} ${item}`) ?? []) if (!queue.includes(parent)) queue.push(parent)
  }
  return 'circle'
}

/**
 * The symbol of one object. Its class is not always sufficient: the number of windings, the type of the generating unit and the susceptance
 * are in other statements.
 *
 * @param detail { windings, isPhaseShifter, unit, b }: "unit" is the class of the generating unit, "b" is the susceptance
 */
export function symbolFor(classes, type, detail = {}) {
  const symbol = symbolOf(classes, type)
  if (symbol === 'transformer2') return detail.windings > 2 ? 'transformer3' : detail.isPhaseShifter ? 'phaseShifter' : symbol
  if ((symbol === 'synchronous' || symbol === 'inverter') && detail.unit) {
    const unit = symbolOf(classes, detail.unit)
    return unit === 'circle' || unit === 'synchronous' ? symbol : unit
  }
  return symbol === 'capacitor' && detail.b < 0 ? 'reactor' : symbol
}

const SOURCES = new Set(['thermal', 'nuclear', 'hydro', 'wind', 'solar', 'battery', 'synchronous', 'source', 'network', 'equivalent', 'inverter', 'currentConverter', 'voltageConverter'])
/** Can equipment with this symbol supply energy? */
export const isSource = (symbol) => SOURCES.has(symbol)

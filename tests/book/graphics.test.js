import { readFileSync } from 'node:fs'
import { beforeAll, describe, expect, it } from 'vitest'
import { CL1, HAMMARVATTNET, PLUGS, STORFORS } from '../../src/book/lib/grid-facts.js'
import { runSparql } from '../../src/book/lib/run-sparql.js'
import { parseData } from '../../src/book/lib/sample-data.js'
import { TEXTS } from '../../src/book/lib/texts/index.js'
import { busesOf, NODES, SWITCHES } from '../../src/book/lib/topology.js'

const read = (path) => readFileSync(new URL(`../../src/book/${path}`, import.meta.url), 'utf8')
const PREFIXES = 'PREFIX cgmes: <cgmes:> PREFIX cim: <http://iec.ch/TC57/CIM100#>'
const ALL = ['EQ', 'SSH', 'TP', 'SV'].map((profile) => `FROM cgmes:model:${profile}`).join(' ')
let store
beforeAll(() => { store = parseData([read('public/data/svedala.trig.txt')]) })
/** The rows of a query on the merged profiles, with short names for the classes. */
async function ask(columns, pattern) {
  const { rows } = await runSparql(`${PREFIXES} SELECT DISTINCT ${columns} ${ALL} WHERE { ${pattern} }`, store)
  return rows.map((row) => row.map((term) => term?.value.replace(/^.*#/, '')))
}
const atLevel = (level) => `?level cim:IdentifiedObject.name "${level}" . ?n cim:ConnectivityNode.ConnectivityNodeContainer ?level ; cim:IdentifiedObject.name ?node .
  ?t cim:Terminal.ConnectivityNode ?n ; cim:ACDCTerminal.sequenceNumber ?side ; cim:Terminal.ConductingEquipment ?e . ?e cim:IdentifiedObject.name ?name .`
const round = (value, digits) => Number(Number(value).toFixed(digits))
/** The sets of nodes that are one bus. */
const groupsOf = (pairs) => Object.values(Object.groupBy(pairs, ([, bus]) => bus)).map((group) => group.map(([node]) => node).toSorted().join(' ')).toSorted()
const positions = (changed) => SWITCHES.map((item) => (changed.includes(item.name) ? { ...item, open: !item.open } : item))

// [utest->dsn~book-bus-finder~1]
describe('the buses of Storfors', () => {
  it('has the switches, nodes and positions of the data', async () => {
    const rows = await ask('?name ?class ?open ?node', `${atLevel('STORFORS_1_AT131')} ?e a ?class ; cim:Switch.open ?open . FILTER (?class IN (cim:Breaker, cim:Disconnector))`)
    const found = Object.entries(Object.groupBy(rows, ([name]) => name)).map(([name, sides]) => ({
      name, breaker: sides[0][1] === 'Breaker', open: sides[0][2] === 'true', nodes: sides.map(([, , , node]) => node).toSorted() }))
    const byName = (list) => list.toSorted((a, b) => a.name.localeCompare(b.name))
    expect(byName(found)).toEqual(byName(SWITCHES.map((item) => ({ ...item, nodes: item.nodes.toSorted() }))))
    expect((await ask('?node', atLevel('STORFORS_1_AT131'))).flat().toSorted()).toEqual(NODES.toSorted())
  })
  it('agrees with the topological nodes of the data', async () => {
    const data = await ask('?node ?bus', `${atLevel('STORFORS_1_AT131')} ?n cim:ConnectivityNode.TopologicalNode ?bus .`)
    expect(groupsOf([...busesOf(NODES, SWITCHES)])).toEqual(groupsOf(data))
  })
  it.each([
    ['nothing', [], 2, 2],
    ['the coupler', ['AT131_AC130-S'], 1, 1],
    ['a second way between the busbars', ['AT131_AC130-S', 'AT131_AL7-C130-F'], 1, 1],
    ['one breaker of a line', ['AT131_AL7-S'], 3, 2],
    ['the two sides of a node', ['AT131_G1-S', 'AT131_G1-A-F'], 4, 2],
    ['all closed switches', SWITCHES.filter(({ open }) => !open).map(({ name }) => name), 12, 2],
  ])('counts the buses after a change of %s', (_, changed, count, lower) => {
    const buses = busesOf(NODES, positions(changed))
    expect(Math.max(...buses.values())).toBe(count)
    // The numbers have no gap, and the busbars keep the lowest ones.
    expect(new Set(buses.values()).size).toBe(count)
    expect([buses.get('AT131_A130_STORF'), buses.get('AT131_C130_STORF')]).toEqual([1, lower])
  })
  it('joins also groups that have more than one node', () => {
    const [a, b, c, d] = 'abcd'
    const closed = (...nodes) => ({ nodes, open: false })
    expect([...busesOf([a, b, c, d], [closed(d, c), closed(a, b), closed(b, d)]).values()]).toEqual([1, 1, 1, 1])
    expect([...busesOf([a, b, c, d], [closed(d, a), { nodes: [a, b], open: true }]).values()]).toEqual([1, 2, 3, 1])
  })
})

// [utest->dsn~book-graphics~1]
describe('the graphics agree with the data', () => {
  it('shows the lines, the generator and the voltage of Storfors', async () => {
    const outside = await ask('?name ?node', `${atLevel('STORFORS_1_AT131')} ?e a ?class . FILTER (?class IN (cim:ACLineSegment, cim:PowerTransformer))`)
    expect(outside.toSorted()).toEqual([['AL7', '$BUS_155'], ['AL8', '$BUS_157'], ['STORFORS_G1_TRAFO', '$BUS_89']])
    expect((await ask('?name', atLevel('STORFORS_G1_SWY'))).flat().toSorted()).toEqual(['STORFORS_G1', 'STORFORS_G1_TRAFO'])
    const voltages = await ask('?node ?v', `${atLevel('STORFORS_1_AT131')} ?e a cim:BusbarSection . ?n cim:ConnectivityNode.TopologicalNode ?b . OPTIONAL { ?s cim:SvVoltage.TopologicalNode ?b ; cim:SvVoltage.v ?v }`)
    expect(voltages.toSorted().map(([node, v]) => [node, v && round(v, 1)])).toEqual([['AT131_A130_STORF', STORFORS.voltage], ['AT131_C130_STORF', undefined]])
    const [[power]] = await ask('?p', '?e cim:IdentifiedObject.name "STORFORS_G1" ; cim:RotatingMachine.p ?p .')
    expect(round(-power, 1)).toBe(STORFORS.power)
  })
  it('has a plug for each terminal on the 10 kV side of Hammarvattnet', async () => {
    const plugs = [[PLUGS.busbar, '1', PLUGS.busbar], ...PLUGS.breakers.flatMap(({ name, node, equipment, side }) => [
      [`FS10-ST3_${name}`, '1', PLUGS.busbar], [`FS10-ST3_${name}`, '2', node], [equipment, String(side), node]])]
    expect((await ask('?name ?side ?node', atLevel('HAMMARVATT_G_ST3'))).toSorted()).toEqual(plugs.toSorted())
  })
  it('shows the values of Hammarvattnet, and one bus on each side', async () => {
    const [[generation]] = await ask('?p', '?e cim:IdentifiedObject.name "HAMMARVATTNET_G1" ; cim:RotatingMachine.p ?p .')
    const [[load]] = await ask('?p', '?e cim:IdentifiedObject.name "ST3_T1_LAST" ; cim:EnergyConsumer.p ?p .')
    const [[flow]] = await ask('?p', `${atLevel('HAMMARVATT_G_ST3')} ?e cim:IdentifiedObject.name "ST3_T1" . ?f cim:SvPowerFlow.Terminal ?t ; cim:SvPowerFlow.p ?p .`)
    const voltages = await Promise.all(['HAMMARVATT_5_ST3', 'HAMMARVATT_G_ST3'].map((level) => ask('?b ?v', `${atLevel(level)} ?n cim:ConnectivityNode.TopologicalNode ?b . ?s cim:SvVoltage.TopologicalNode ?b ; cim:SvVoltage.v ?v .`)))
    expect(voltages.map((rows) => rows.length)).toEqual([1, 1])
    const [high, low] = voltages.map(([[, v]]) => round(v, 1))
    // The power goes from the 10 kV busbar into the transformer, thus it is positive there.
    expect({ generation: round(-generation, 1), load: round(load, 2), flow: round(flow, 1), high, low }).toEqual(HAMMARVATTNET)
    const open = await ask('?name ?class ?open', `${atLevel('HAMMARVATT_5_ST3').replace('"HAMMARVATT_5_ST3"', '?l')} FILTER (?l IN ("HAMMARVATT_5_ST3", "HAMMARVATT_G_ST3")) ?e a ?class ; cim:Switch.open ?open .`)
    expect(open.filter(([, type]) => type === 'Breaker')).toHaveLength(6)
    expect(open.filter(([, , state]) => state !== 'false')).toEqual([])
  })
  it('puts the needle through a terminal that is in the four profiles', async () => {
    const { rows } = await runSparql(`${PREFIXES} SELECT DISTINCT ?g WHERE { GRAPH cgmes:model:EQ { ?e cim:IdentifiedObject.name "ST3_T1_LAST" . ?t cim:Terminal.ConductingEquipment ?e }
      { GRAPH ?g { ?t ?p ?o } } UNION { GRAPH ?g { ?s ?q ?t } } }`, store)
    expect(rows.map(([graph]) => graph.value).toSorted()).toEqual(['EQ', 'SSH', 'SV', 'TP'].map((profile) => `cgmes:model:${profile}`))
  })
  it('shows the angles, the power and the losses of CL1', async () => {
    const rows = await ask('?side ?station ?angle ?p', `?l a cim:ACLineSegment ; cim:IdentifiedObject.name "CL1" . ?t cim:Terminal.ConductingEquipment ?l ; cim:ACDCTerminal.sequenceNumber ?side ; cim:Terminal.ConnectivityNode ?n ; cim:Terminal.TopologicalNode ?b .
      ?n cim:ConnectivityNode.ConnectivityNodeContainer/cim:VoltageLevel.Substation/cim:IdentifiedObject.name ?station . ?v cim:SvVoltage.TopologicalNode ?b ; cim:SvVoltage.angle ?angle . ?f cim:SvPowerFlow.Terminal ?t ; cim:SvPowerFlow.p ?p .`)
    const ends = rows.toSorted()
    expect(ends.map(([side]) => side)).toEqual(['1', '2'])
    expect(ends.map(([, station]) => station.split(' ')[0])).toEqual([CL1.from, CL1.to].map((name) => name.toUpperCase()))
    expect(ends.map(([, , angle]) => Number(angle))).toEqual(CL1.angles)
    expect(ends.map(([, , , p]) => Number(p))).toEqual(CL1.power)
    expect(round(CL1.power[0] + CL1.power[1], 3)).toBe(CL1.losses)
  })
  // A value that a text repeats would not follow the data.
  it.each(Object.keys(TEXTS))('take their values from the data in the language %s', (language) => {
    const { storfors, plugs, sheets, busFinder, downhill } = TEXTS[language]
    const texts = [storfors.label, plugs.label, sheets.label, sheets.caption, busFinder.label, busFinder.result, downhill.label, downhill.caption].join(' ')
    expect(texts.match(/\d+[.,]\d+/g)).toBeNull()
  })
})

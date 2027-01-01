import { describe, expect, it } from 'vitest'
import { readClasses } from '@cimnemom/cim'
import { readStructure } from '@cimnemom/drawing'
import { drawSubstations, findDiagrams, rankDiagrams, substationsOf } from '../../src/ui/lib/drawings.js'

const CIM = 'http://iec.ch/TC57/CIM100#'
const uri = (value) => ({ type: 'uri', value })
const literal = (value) => ({ type: 'literal', value: `${value}` })
const mark = (profile, name) => ({ graph: uri(`cgmes:schema:${profile}`), class: uri(CIM + name), concrete: literal(true), described: literal(false) })
/** Two substations with a busbar and a load, and a line between them. */
const FACTS = ['one', 'two'].flatMap((station, i) => [[`level${i}`, 'VoltageLevel.Substation', station], [`level${i}`, 'VoltageLevel.BaseVoltage', 'base'], [`node${i}`, 'ConnectivityNode.ConnectivityNodeContainer', `level${i}`],
  [`busbar${i}`, 'Equipment.EquipmentContainer', `level${i}`], [`load${i}`, 'Equipment.EquipmentContainer', `level${i}`], [`tb${i}`, 'Terminal.ConductingEquipment', `busbar${i}`], [`tb${i}`, 'Terminal.ConnectivityNode', `node${i}`],
  [`to${i}`, 'Terminal.ConductingEquipment', `load${i}`], [`to${i}`, 'Terminal.ConnectivityNode', `node${i}`], [`tl${i}`, 'Terminal.ConductingEquipment', 'line'], [`tl${i}`, 'Terminal.ConnectivityNode', `node${i}`], [`tl${i}`, 'ACDCTerminal.sequenceNumber', i + 1]])
const structure = readStructure([['base', 'BaseVoltage.nominalVoltage', 110], ...FACTS].map(([s, p, o]) => ({ s: uri(s), p: uri(CIM + p), o: literal(o) })))
const TYPES = { one: 'Substation', two: 'Substation', level0: 'VoltageLevel', level1: 'VoltageLevel', busbar0: 'BusbarSection', busbar1: 'BusbarSection', load0: 'EnergyConsumer', load1: 'EnergyConsumer', line: 'ACLineSegment' }

// [utest->dsn~ui-find-drawing~1]
describe('the drawing of an object', () => {
  const diagram = (id, name, count) => ({ diagram: uri(id), name: literal(name), count: literal(count) })
  it('is the diagram with the most details', () => {
    const all = [diagram('g', 'Grid', 900), diagram('s', 'Station', 40), diagram('o', 'Other', 5)]
    expect(rankDiagrams(all, [{ diagram: uri('g') }, { diagram: uri('s') }]).map(({ name }) => name)).toEqual(['Station', 'Grid'])
    expect(rankDiagrams(all, []).length).toBe(0)
    // Without an object, the complete grid is the most useful one.
    expect(rankDiagrams(all, null)[0].name).toBe('Grid')
  })
  it('needs no query without the profile for diagrams', async () => {
    expect(await findDiagrams({ classes: readClasses([mark('EQ', 'Substation')]), graphs: ['cgmes:model:EQ:a'], ask: () => { throw new Error('no query') } }, 'line')).toEqual([])
  })
  it('knows the substations of equipment, of a voltage level and of a line', () => {
    expect(['load0', 'level1', 'two', 'line', 'unknown'].map((object) => substationsOf(structure, object))).toEqual([['one'], ['two'], ['two'], ['one', 'two'], []])
  })
  it('comes from the data if no diagram contains the object', async () => {
    const context = { classes: readClasses(Object.values(TYPES).map((name) => mark('EQ', name))), graphs: ['cgmes:model:EQ:a'],
      ask: async (sparql) => Object.entries(TYPES).filter(([id]) => sparql.includes(`<${id}>`)).map(([id, type]) => ({ graph: uri('cgmes:model:EQ:a'), object: uri(id), type: uri(CIM + type), name: literal(`Name ${id}`) })) }
    const drawn = await drawSubstations(context, structure, ['one'])
    const objects = drawn.items.map(({ object }) => object)
    expect(drawn.title).toBe('Name one')
    expect(['busbar0', 'load0', 'line'].every((object) => objects.includes(object))).toBe(true)
    expect(objects).not.toContain('load1')
    expect(new Set(drawn.items.map(({ id }) => id)).size).toBe(drawn.items.length)
    expect((await drawSubstations(context, structure, null)).items.map(({ object }) => object).sort()).toEqual(['line', 'one', 'two'])
  })
})

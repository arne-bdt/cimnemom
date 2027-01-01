import { describe, expect, it } from 'vitest'
import { readClasses } from '@cimnemom/cim'
import { MAX_POINTS } from '@cimnemom/drawing'
import * as drawing from '../../src/ui/lib/griddrawing.js'

const NS = 'http://iec.ch/TC57/CIM100#'
const uri = (value) => ({ value })
const classes = readClasses([['EQ', 'OperationalLimitSet'], ['EQ', 'Terminal'], ['EQ', 'VoltageLevel'], ['EQ', 'Substation'], ['TP', 'TopologicalNode'], ['DL', 'Diagram'], ['GL', 'Location'], ['GL', 'PositionPoint']].map(([profile, name]) => ({ graph: uri(`cgmes:schema:${profile}`), class: uri(NS + name), concrete: uri('true'), described: uri('false') })))
/** Three substations in a row with a line between them, and a transformer in the first one. */
const TABLES = { ends: [['a1', 'n1', 'va'], ['a2', 'n2', 'bay'], ['b1', 'n2', 'vb'], ['b2', 'n3', 'vc'], ['t1', 'n1', 'va'], ['t2', 'n4', 'va2'], ['x', 'n9', '']],
  terminals: [['a1', 'ab'], ['a2', 'ab'], ['b1', 'bc'], ['b2', 'bc'], ['t1', 'trafo'], ['t2', 'trafo']],
  containers: [['g', 'va', `${NS}VoltageLevel.Substation`, 'A'], ['g', 'va2', `${NS}VoltageLevel.Substation`, 'A'], ['g', 'vb', `${NS}VoltageLevel.Substation`, 'B'], ['g', 'vc', `${NS}VoltageLevel.Substation`, 'C'], ['g', 'bay', `${NS}Bay.VoltageLevel`, 'vb']] }

// [utest->dsn~ui-results-drawing~1]
describe('the places of the objects', () => {
  const places = drawing.readPlaces(TABLES)
  it('are the substations at their ends, also through a bay', () => {
    expect(places.substations).toEqual(['A', 'B', 'C'])
    expect([places.stationsOf('ab'), places.stationsOf('trafo'), places.stationsOf('vb'), places.stationsOf('other')]).toEqual([['A', 'B'], ['A'], ['B'], []])
  })
  it('give a calculated drawing with the lines and without the transformer', () => {
    const items = drawing.calculatedItems(places)
    const objects = items.map(({ object }) => object).filter(Boolean)
    for (const name of ['A', 'B', 'C', 'ab', 'bc']) expect(objects).toContain(name)
    expect(objects).not.toContain('trafo')
    expect(items.every(({ points }) => points.flat().every(Number.isFinite))).toBe(true)
  })
  it('give only the substations of a problem and those next to them in a large grid', () => {
    const objects = drawing.calculatedItems(places, new Set(['C'])).map(({ object }) => object)
    expect(objects).toEqual(expect.arrayContaining(['B', 'C', 'bc']))
    expect(objects).not.toContain('A')
    expect([...drawing.substationsWith(places, ['bc', 'ab'], 2)]).toEqual(['B', 'C'])
  })
})

// [utest->dsn~ui-results-drawing~1]
describe('the parts of the drawing', () => {
  const base = { places: drawing.readPlaces(TABLES), items: [{ object: 'A', points: [[0, 0]] }, { object: 'B', points: [[100, 0]] }, { object: 'ab', points: [[0, 0], [100, 0]] }] }
  it('have a line or a ring for each problem, and a list of those without a place', () => {
    const { spots, absent, route, marks } = drawing.partsOfDrawing(base, [{ object: 'ab' }, { object: 'trafo' }, { object: 'va' }, { object: 'vc' }], 1)
    expect(spots.map(({ object, d, x, y }) => [object, d, x, y])).toEqual([['ab', 'M0 0L100 0', undefined, undefined], ['trafo', '', 0, 0], ['va', '', 0, 0]])
    expect(absent.map(({ object }) => object)).toEqual(['vc'])
    expect(route).toBe('M0 0L100 0')
    expect(marks.match(/Z/g)).toHaveLength(2)
    // Two objects in one substation have one ring.
    expect(drawing.ringsOf(spots).map(({ object, all }) => [object, all.length])).toEqual([['trafo', 2]])
  })
})

// [utest->dsn~ui-results-drawing~1]
describe('the source of the drawing', () => {
  const sparqlRow = (row) => Object.fromEntries(Object.entries(row).map(([key, value]) => [key, { value: String(value) }]))
  /** A service with the given diagrams. Each query has its own answer. */
  function context({ diagrams = [], map = [], containers = TABLES.containers, points = [] } = {}) {
    const asked = []
    return { asked, classes, graphs: ['cgmes:model:EQ', 'cgmes:model:TP', 'cgmes:model:DL', 'cgmes:model:GL'],
      table: async (sparql) => { asked.push(sparql); return sparql.includes('COUNT(DISTINCT ?object)') ? diagrams : sparql.includes('VoltageLevel.Substation') ? containers : sparql.includes('ConnectivityNodeContainer') ? sparql.includes('Terminal.ConnectivityNode') ? TABLES.ends : [] : TABLES.terminals },
      ask: async (sparql) => { asked.push(sparql); return (sparql.includes('PositionPoint') || sparql.includes('Location') ? map : points).map(sparqlRow) } }
  }
  const find = (from, options = {}) => drawing.findDrawing(from, { objects: ['ab', 'bc', 'trafo'], most: 1000, ...options })
  it('is the diagram with the most objects that have a limit, or the selected one', async () => {
    const diagrams = [['d1', 'Small', '2'], ['d2', 'Large', '9'], ['d3', 'Empty', '0']]
    expect(await find(context({ diagrams }))).toMatchObject({ kind: 'diagram', id: 'd2', title: 'Large', others: [{ id: 'd2' }, { id: 'd1' }] })
    expect(await find(context({ diagrams }), { wanted: 'd1' })).toMatchObject({ kind: 'diagram', id: 'd1' })
    expect(await find(context({ diagrams }), { wanted: 'gone' })).toMatchObject({ id: 'd2' })
  })
  it('is not a diagram with too many points', async () => {
    const points = new Array(MAX_POINTS + 1).fill({})
    expect(await find(context({ diagrams: [['d1', 'Large', '9']], points }))).toMatchObject({ kind: 'calculated' })
  })
  it('is a calculated drawing without a diagram and without a map', async () => {
    const found = await find(context())
    expect(found).toMatchObject({ kind: 'calculated', title: 'Grid', others: [] })
    expect(found.items.length).toBeGreaterThan(4)
  })
  it('waits for the problems if the grid is too large', async () => {
    expect(await find(context(), { most: 2 })).toMatchObject({ kind: 'calculated', title: 'Substations with a problem', items: null })
  })
  it('is absent without a substation or without a limit', async () => {
    expect(await find(context({ containers: [] }))).toBeNull()
    expect(await find({ ...context(), graphs: ['cgmes:model:DL'] })).toBeNull()
  })
  it('tells at which times the large page can show it', async () => {
    const from = context({ diagrams: [['d1', 'One', '1']] })
    const found = await find(from)
    expect(found.graphs.length).toBeGreaterThan(0)
    expect(drawing.hasDiagram(from)).toBe(true)
    expect(drawing.isDrawnIn(found, from)).toBe(true)
    const later = { ...from, graphs: from.graphs.filter((graph) => !found.graphs.includes(graph)) }
    expect(drawing.hasDiagram(later)).toBe(false)
    expect(drawing.isDrawnIn(found, later)).toBe(false)
    expect(drawing.isDrawnIn(await find(context()), later)).toBe(true)
  })
  it('never puts an address into a query without a check', async () => {
    const from = context({ diagrams: [['d1', 'One', '1']] })
    await find(from, { wanted: 'x> } DROP ALL #' })
    expect(from.asked.some((sparql) => sparql.includes('DROP'))).toBe(false)
  })
})

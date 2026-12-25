import { createHash } from 'node:crypto'
import { describe, expect, it } from 'vitest'
import { readStructure } from '@cimnemom/drawing'
import * as generate from '@cimnemom/diagrams'
import * as layout from '../../src/ui/packages/diagrams/layout.js'
import * as targets from '../../src/ui/lib/target.js'
import { readClasses } from '@cimnemom/cim'
import { namedIdentifier, sha1 } from '../../src/ui/packages/diagrams/uuid.js'

const CIM = 'http://iec.ch/TC57/CIM100#'
const uri = (value) => ({ type: 'uri', value })
const literal = (value) => ({ type: 'literal', value: `${value}` })

/** Make a grid in a short form. A terminal is [object, node of the first terminal, node of the second terminal, …]. */
function grid({ levels, nodes, equipment }) {
  const facts = []
  const names = new Map()
  for (const [level, substation, voltage] of levels) {
    facts.push([level, 'VoltageLevel.Substation', substation], [level, 'VoltageLevel.BaseVoltage', `base-${level}`], [`base-${level}`, 'BaseVoltage.nominalVoltage', voltage])
    for (const id of [level, substation]) names.set(id, { name: id, symbol: 'station' })
  }
  for (const [node, container] of nodes) { facts.push([node, 'ConnectivityNode.ConnectivityNodeContainer', container]); names.set(node, { name: node, symbol: 'dot' }) }
  for (const [object, symbol, ...ends] of equipment) {
    names.set(object, { name: object, symbol })
    ends.forEach((node, i) => facts.push([`${object}-${i + 1}`, 'Terminal.ConductingEquipment', object], [`${object}-${i + 1}`, 'ACDCTerminal.sequenceNumber', i + 1], ...node ? [[`${object}-${i + 1}`, 'Terminal.ConnectivityNode', node]] : []))
  }
  const rows = facts.map(([s, p, o]) => ({ s: uri(s), p: uri(CIM + p), o: literal(o) }))
  return { draw: (options = {}, change = (list) => list) => layout.drawGrid(readStructure(change(rows)), (id) => names.get(id) ?? { name: '', symbol: 'circle' }, { isDetailed: true, ...options }) }
}
/** One substation with two voltage levels and a double busbar, a second substation, and a line to a node outside. */
const GRID = grid({
  levels: [['low', 'S1', 110], ['high', 'S1', 380], ['far', 'S2', 380]],
  nodes: [['A', 'high'], ['B', 'high'], ['n1', 'high'], ['n2', 'high'], ['n3', 'high'], ['L', 'low'], ['F', 'far'], ['border', 'somewhere']],
  equipment: [['busbar A', 'busbar', 'A'], ['busbar B', 'busbar', 'B'], ['busbar L', 'busbar', 'L'], ['busbar F', 'busbar', 'F'],
    ['switch 10', 'disconnector', 'A', 'n1'], ['switch 2', 'disconnector', 'B', 'n1'], ['breaker', 'breaker', 'n1', 'n2'], ['transformer', 'transformer2', 'n2', 'L'], ['coupler', 'breaker', 'A', 'B'],
    ['generator', 'hydro', 'A'], ['load', 'load', 'A'], ['load 10', 'load', 'L'], ['load 9', 'load', 'L'], ['line', 'circle', 'A', 'F'], ['tie', 'circle', 'B', 'border']],
})
const at = (items, object) => items.find((item) => item.object === object && !item.text)?.points
const place = (items, object) => at(items, object)[0]

// [utest->dsn~diagram-order~1]
const MD = 'http://iec.ch/TC57/61970-552/ModelDescription/1#'

describe('the order in a generated diagram', () => {
  it('is the voltage, then the group, then the name with its numbers', () => {
    const items = GRID.draw()
    expect(at(items, 'busbar A')[0][1]).toBeLessThan(at(items, 'busbar L')[0][1])
    const x = (object) => place(items, object)[0]
    const sequence = ['transformer', 'coupler', 'load', 'generator'].map(x)
    expect(sequence).toEqual([...sequence].sort((a, b) => a - b))
    expect(x('load 9')).toBeLessThan(x('load 10'))
    expect(['transformer3', 'jumper', 'stationLoad', 'solar', 'reactor', 'line'].map(layout.groupOf)).toEqual([0, 1, 2, 3, 4, 5])
  })
  it('compares names without the language of the computer', () => {
    expect(['b 10', 'B 2', 'a', 'b 02', ''].sort(layout.compareNames)).toEqual(['', 'a', 'B 2', 'b 02', 'b 10'])
  })
  it('does not depend on the sequence of the data', () => {
    const [first, second] = [GRID.draw(), GRID.draw({}, (rows) => rows.toReversed())]
    expect(new Set(second.map((item) => JSON.stringify(item)))).toEqual(new Set(first.map((item) => JSON.stringify(item))))
  })
})

// [utest->dsn~substation-diagram~1]
describe('the diagram of a substation', () => {
  it('contains all equipment and one connection for each terminal', () => {
    const items = GRID.draw({ substations: ['S1'] })
    const drawn = items.map((item) => item.object)
    for (const object of ['busbar A', 'busbar B', 'busbar L', 'switch 10', 'switch 2', 'breaker', 'transformer', 'coupler', 'generator', 'load', 'load 9', 'load 10', 'line', 'tie']) expect(drawn, object).toContain(object)
    for (const object of ['switch 10', 'switch 2', 'breaker', 'transformer', 'coupler']) for (const end of [1, 2]) expect(drawn.filter((item) => item === `${object}-${end}`), `${object}-${end}`).toHaveLength(1)
    expect(drawn).not.toContain('busbar F')
    const symbols = items.filter((item) => item.points.length === 1 && !item.text).map((item) => item.points[0].join())
    expect(new Set(symbols).size).toBe(symbols.length)
  })
  it('connects the ends at the same places', () => {
    const items = GRID.draw({ substations: ['S1'] })
    const last = (object) => at(items, object).at(-1)
    // The two disconnectors of the double busbar meet above the breaker.
    expect([last('switch 10-2'), last('switch 2-2')]).toEqual([last('breaker-1'), last('breaker-1')])
    expect(last('switch 10-1')[1]).toBe(at(items, 'busbar A')[0][1])
    expect(last('switch 2-1')[1]).toBe(at(items, 'busbar B')[0][1])
    expect(last('transformer-2')[1]).toBe(at(items, 'busbar L')[0][1])
  })
  it('puts two breakers of one bay next to each other', () => {
    const items = grid({ levels: [['V', 'S', 400]], nodes: ['A', 'B', 'a', 'b', 'c'].map((node) => [node, 'V']),
      equipment: [['bus A', 'busbar', 'A'], ['bus B', 'busbar', 'B'], ['breaker A', 'breaker', 'A', 'a'], ['open A', 'disconnector', 'a', 'c'], ['breaker B', 'breaker', 'B', 'b'], ['open B', 'disconnector', 'b', 'c'], ['unit', 'thermal', 'c']] }).draw()
    expect(place(items, 'breaker B')).toEqual([place(items, 'breaker A')[0] + 10, place(items, 'breaker A')[1]])
    expect(place(items, 'open B')[0]).toBe(place(items, 'breaker B')[0])
    expect(at(items, 'breaker B-1').at(-1)[1]).toBe(at(items, 'bus B')[0][1])
  })
  it('makes a line for a node without a busbar, and also shows equipment without nodes', () => {
    const plain = (nodes, ends) => grid({ levels: [['V', 'S', 20]], nodes, equipment: [['one', 'load', ...ends], ['two', 'load', ...ends]] }).draw()
    expect(at(plain([['N', 'V']], ['N']), 'N')).toHaveLength(2)
    expect(plain([], []).filter((item) => !item.text)).toEqual([])
  })
})

// [utest->dsn~grid-diagram~1]
describe('the diagram of a grid', () => {
  it('connects the substations, also to a node outside', () => {
    const items = GRID.draw({ isDetailed: false })
    expect(items.map(({ object }) => object).sort()).toEqual(['S1', 'S2', 'border', 'line', 'tie'])
    expect(at(items, 'line')).toEqual([place(items, 'S1'), place(items, 'S2')])
    const both = GRID.draw()
    expect(at(both, 'line').length).toBeGreaterThan(2)
    for (const [x, y] of both.flatMap((item) => item.points)) expect(Number.isFinite(x) && Number.isFinite(y)).toBe(true)
  })
  it('uses the known positions', () => {
    const items = GRID.draw({ isDetailed: false, positions: new Map([['S1', [20, -50]], ['S2', [10, -60]]]) })
    expect(place(items, 'S2')[0]).toBeLessThan(place(items, 'S1')[0])
    expect(place(items, 'S2')[1]).toBeLessThan(place(items, 'S1')[1])
  })
  it('gives each substation its own place', () => {
    const edges = Array.from({ length: 80 }, (_, i) => [i, (i * 7 + 1) % 80])
    const cells = layout.toCells(layout.spread(80, edges))
    expect(new Set(cells.map(({ column, row }) => `${column} ${row}`)).size).toBe(80)
    expect(layout.spread(80, edges)).toEqual(layout.spread(80, edges))
    expect([layout.toCells([]), layout.toCells([[3, 3]])]).toEqual([[], [{ column: 0, row: 0 }]])
  })
})

// [utest->dsn~diagram-identifiers~1]
describe('the identifiers', () => {
  it('come from the name, as a UUID with version 5', () => {
    for (const text of ['', 'abc', 'x'.repeat(55), 'x'.repeat(200)]) expect(Buffer.from(sha1([...Buffer.from(text)])).toString('hex')).toBe(createHash('sha1').update(text).digest('hex'))
    expect(namedIdentifier('a')).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-5[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/)
  })
  it('depend on the selection, but not on its sequence', () => {
    const id = (substations, isDetailed = true) => generate.diagramIdentifier({ graph: 'g', substations, isDetailed })
    expect(id(['a', 'b'])).toBe(id(['b', 'a']))
    expect(new Set([id(['a']), id(['a', 'b']), id(null), id(null, false)]).size).toBe(4)
  })
})

// [utest->dsn~diagram-data~2]
describe('the data of a generated diagram', () => {
  const make = (name) => generate.diagramStatements(GRID.draw({ substations: ['S1'] }), { id: 'urn:uuid:d', name, namespace: CIM, nameOf: (id) => id })
  it('changes nothing if the grid and the name are the same', () => {
    expect(generate.differences('g', make('one'), make('one'))).toEqual([])
    expect(generate.differences('g', make('one'), make('two')).map(({ isAdded, value }) => [isAdded, value.value])).toEqual([[false, 'one'], [true, 'two']])
    expect(generate.differences('g', [], make('one')).every(({ isAdded, graph }) => isAdded && graph === 'g')).toBe(true)
  })
  it('contains the mandatory properties of each part', () => {
    const statements = make('one')
    const of = (type) => statements.filter(({ property, value }) => property.endsWith('#type') && value.value === CIM + type).map(({ subject }) => subject)
    const has = (subject, name) => statements.filter((item) => item.subject === subject && item.property === CIM + name).length
    for (const object of of('DiagramObject')) expect([has(object, 'IdentifiedObject.mRID'), has(object, 'IdentifiedObject.name'), has(object, 'DiagramObject.Diagram')]).toEqual([1, 1, 1])
    for (const point of of('DiagramObjectPoint')) expect([has(point, 'DiagramObjectPoint.xPosition'), has(point, 'DiagramObjectPoint.yPosition'), has(point, 'DiagramObjectPoint.DiagramObject')]).toEqual([1, 1, 1])
    expect(of('TextDiagramObject')).toHaveLength(3)
  })
  it('gets the authority and the time from the grid', () => {
    const row = (p, o) => ({ s: uri('cgmes:model:EQ:a:1'), p: uri(p), o })
    const rows = [row(`${MD}Model.modelingAuthoritySet`, literal('http://a')), row(`${MD}Model.profile`, literal('eq-1')), row(`${MD}Model.profile`, literal('eq-2')), row(`${MD}Model.description`, literal('text')), row('https://arne-bdt.github.io/cimnemom/vocabulary#revision', uri('r'))]
    const statements = targets.informationStatements(rows, { grid: 'cgmes:model:EQ:a:1', graph: 'cgmes:model:DL:a:1', profile: 'DL', profileIri: 'dl' })
    expect(new Set(statements.map(({ graph, subject }) => `${graph} ${subject}`))).toEqual(new Set(['cgmes:model-info:DL:a:1 cgmes:model:DL:a:1']))
    expect(statements.map(({ property, value }) => [property.split(/[#.]/).at(-1), value.value])).toEqual([['modelingAuthoritySet', 'http://a'], ['profile', 'dl'], ['uses', 'cgmes:model:EQ:a:1']])
  })
  it('goes to the data of the same authority', () => {
    const grid = { data: 'cgmes:model:EQ:a:1', graph: 'cgmes:model:EQ', mas: 'http://a' }
    expect(targets.targetOf([grid], grid, 'DL')).toEqual({ graph: 'cgmes:model:DL:a:1', isNew: true })
    expect(targets.targetOf([grid, { data: 'cgmes:model:DL:a:0', graph: 'cgmes:model:DL', mas: 'http://a' }], grid, 'DL')).toEqual({ graph: 'cgmes:model:DL:a:0', isNew: false })
  })
  it('needs a schema that creates diagrams', () => {
    const mark = (profile, concrete) => ({ graph: uri(`cgmes:schema:${profile}`), class: uri(`${CIM}Diagram`), concrete: literal(concrete), described: literal(false) })
    expect(generate.diagramProfile(readClasses([mark('DL', true)]))).toEqual({ profile: 'DL', namespace: CIM })
    expect(generate.diagramProfile(readClasses([]))).toBeNull()
  })
})

// [utest->dsn~shared-diagrams~1]
describe('a diagram of more than one authority', () => {
  const north = { data: 'cgmes:model:EQ:a:20260101T003000Z', mas: 'http://a' }
  const south = { data: 'cgmes:model:EQ:b:20260101T013000Z', mas: 'http://b' }
  const owners = new Map([['s', north.data], ['t', south.data], ['u', south.data]])
  const row = (p, o) => ({ s: uri(south.data), p: uri(p), o })
  it('has the authorities of its substations', () => {
    expect(targets.sourcesOfDiagram(owners, [north, south], new Set(['s', 't', 'u'])).authorities).toEqual(['http://a', 'http://b'])
    expect(targets.sourcesOfDiagram(owners, [north, south], new Set(['t', 'u']))).toEqual({ grids: [south], authorities: ['http://b'] })
  })
  it('is common data with the time of the last grid', () => {
    expect(targets.sharedTargetOf('http://example.org/the region/', [north, south], 'DL')).toEqual({ graph: 'cgmes:common:DL:example.org_the_region:20260101T013000Z', model: south })
    expect(targets.sharedTargetOf('http://c', [{ data: 'cgmes:model:EQ:a' }], 'DL').graph).toBe('cgmes:common:DL:c')
  })
  it('gets a proposal only from common data, and never the authority of a grid', () => {
    const models = [north, { data: 'cgmes:boundary:EQ:x', mas: 'http://x' }, { data: 'cgmes:common:EQ:y', mas: 'http://y' }, { data: 'cgmes:common:DL:z', mas: 'http://z' }]
    expect(targets.commonAuthorities(models, 'DL')).toEqual(['http://z', 'http://y'])
    expect(targets.commonAuthorities([north, south], 'DL')).toEqual([])
    const problem = (value) => targets.problemOfAuthority(value, ['http://a', 'http://b'])
    for (const value of ['', 'region', 'http://', 'http://a/', 'https://b']) expect(problem(value), value).not.toBe('')
    expect(problem('http://example.org/region')).toBe('')
  })
  it('links to all grids, and has no texts of one grid', () => {
    const graph = 'cgmes:common:DL:c:20260101T013000Z'
    const rows = [row('http://www.w3.org/1999/02/22-rdf-syntax-ns#type', uri(`${MD}FullModel`)), row(`${MD}Model.scenarioTime`, literal('2026-01-01T01:30:00Z')), row(`${MD}Model.modelingAuthoritySet`, literal('http://b')),
      row(`${MD}Model.profile`, literal('eq')), row(`${MD}Model.description`, literal('text'))]
    const result = targets.sharedInformation(rows, { graph, grids: [north, south], authority: 'http://c', profile: 'DL', profileIri: 'dl' })
    expect(result.map(({ property, value }) => [property.split(/[#.]/).at(-1), value.value])).toEqual([['type', `${MD}FullModel`], ['scenarioTime', '2026-01-01T01:30:00Z'], ['modelingAuthoritySet', 'http://c'], ['profile', 'dl'], ['uses', north.data], ['uses', south.data]])
    expect(new Set(result.map((item) => item.graph))).toEqual(new Set(['cgmes:common-info:DL:c:20260101T013000Z']))
    const known = [row('https://arne-bdt.github.io/cimnemom/vocabulary#uses', uri(`${north.data}#commit`))]
    expect([targets.isOwnedBy(rows, 'http://b'), targets.isOwnedBy(rows, 'http://b/'), targets.isOwnedBy([], 'http://b')]).toEqual([true, false, true])
    expect(targets.linkStatements(known, { graph, grids: [north, south] }).map(({ value }) => value.value)).toEqual([south.data])
  })
  it('has the keyword of common data in a Dataset', () => {
    const rows = [row('http://www.w3.org/1999/02/22-rdf-syntax-ns#type', uri('http://www.w3.org/ns/dcat#Dataset')), row('http://purl.org/dc/terms/conformsTo', uri('eq')), row('http://www.w3.org/ns/dcat#isVersionOf', uri('http://b')), row('http://www.w3.org/ns/dcat#keyword', literal('EQ'))]
    const result = targets.sharedInformation(rows, { graph: 'cgmes:common:DL:c', grids: [south], authority: 'http://c', profile: 'DL', profileIri: 'dl' })
    expect(result.filter(({ property }) => property.endsWith('keyword')).map(({ value }) => value.value)).toEqual(['DL', 'CD'])
    expect(result.find(({ property }) => property.endsWith('isVersionOf')).value).toEqual(uri('http://c'))
  })
})

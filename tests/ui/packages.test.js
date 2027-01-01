import { existsSync, readFileSync, readdirSync } from 'node:fs'
import { dirname, join, relative, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { describe, expect, it } from 'vitest'
import { available, explain, foundQuery, knownQuery, namesOf, readClasses, readFound, readKnown } from '@cimnemom/cim'
import * as diagrams from '@cimnemom/diagrams'
import * as drawing from '@cimnemom/drawing'
import * as hierarchy from '@cimnemom/hierarchy'
import * as maps from '@cimnemom/map'
import { CLASSES } from '../../src/ui/packages/drawing/symbols.js'

const UI = fileURLToPath(new URL('../../src/ui/', import.meta.url))
const PACKAGES = join(UI, 'packages')
const json = (file) => JSON.parse(readFileSync(file, 'utf8'))
const files = (folder) => readdirSync(folder, { withFileTypes: true }).flatMap((entry) => ['node_modules', 'packages'].includes(entry.name) ? []
  : entry.isDirectory() ? files(join(folder, entry.name)) : /\.(js|svelte)$/.test(entry.name) ? [join(folder, entry.name)] : [])
const importsOf = (code) => [...code.matchAll(/^\s*(?:import\s*(?:[\w*{][^'"]*?\sfrom\s*)?|export\s*[*{][^'"]*?\sfrom\s*)['"]([^'"\n]+)['"]|\bimport\(\s*['"]([^'"\n]+)['"]/gm)].map(([, name, late]) => (name ?? late).replace(/\?.*$/, ''))
const packageOf = (name) => name.split('/').slice(0, name.startsWith('@') ? 2 : 1).join('/')
const names = readdirSync(PACKAGES)

/** The reasons why an import is not correct. A folder may use its own files and the entry points of the packages that it names. */
function problems(folder, code, file) {
  const { dependencies = {}, peerDependencies = {}, devDependencies = {} } = json(join(folder, 'package.json'))
  const known = { ...dependencies, ...peerDependencies, ...folder === resolve(UI) && devDependencies }
  return importsOf(code).flatMap((name) => {
    if (name.startsWith('.')) {
      const path = relative(folder, resolve(dirname(file), name))
      return path.startsWith('..') || path.startsWith('packages') ? [`${name} is a file of a different part`] : []
    }
    const other = packageOf(name)
    if (!name.startsWith('node:') && !known[other]) return [`${other} is not in package.json`]
    if (!other.startsWith('@cimnemom/')) return []
    const entry = `.${name.slice(other.length)}`
    return json(join(PACKAGES, other.slice('@cimnemom/'.length), 'package.json')).exports[entry] ? [] : [`${name} is not an entry point`]
  })
}

// [utest->dsn~view-packages~2]
describe('the packages of the web interface', () => {
  it('use only their own files and the entry points of their dependencies', () => {
    for (const name of names) for (const file of files(join(PACKAGES, name))) expect(problems(join(PACKAGES, name), readFileSync(file, 'utf8'), file), file).toEqual([])
  })
  it('are visible for the pages only through their entry points', () => {
    for (const file of files(UI)) if (!file.endsWith('vite.config.js')) expect(problems(resolve(UI), readFileSync(file, 'utf8'), file), file).toEqual([])
  })
  it('finds each form of an import', () => {
    expect(importsOf("import 'a'\nimport b from 'b'\nimport {\n  c\n} from 'c?raw'\nexport { d } from 'd'\nexport * from 'e'\nexport const x = 'no'\nconst f = await import('f')")).toEqual(['a', 'b', 'c', 'd', 'e', 'f'])
  })
  it('would fail with an incorrect import', () => {
    const wrong = (folder, code) => problems(folder, code, join(folder, 'a.js'))
    expect(wrong(join(PACKAGES, 'map'), "import { a } from '../../lib/model.js'")).toHaveLength(1)
    expect(wrong(join(PACKAGES, 'map'), "import { a } from '../drawing/paint.js'")).toHaveLength(1)
    expect(wrong(join(PACKAGES, 'map'), "import { a } from '@cimnemom/diagrams'")).toEqual(['@cimnemom/diagrams is not in package.json'])
    expect(wrong(resolve(UI), "const a = import('@cimnemom/map/map.js')")).toEqual(['@cimnemom/map/map.js is not an entry point'])
    expect(wrong(resolve(UI), "import a from './packages/map/map.js'")).toHaveLength(1)
  })
  it('have entry points that exist', () => {
    for (const name of names) for (const file of Object.values(json(join(PACKAGES, name, 'package.json')).exports)) expect(existsSync(join(PACKAGES, name, file)), file).toBe(true)
  })
})

const NS = 'http://test/cim#'
const uri = (value) => ({ type: 'uri', value })
const classesOf = (...items) => readClasses(items.map(([profile, name]) => ({ graph: uri(`cgmes:schema:${profile}`), class: uri(NS + name), concrete: { value: 'true' }, described: { value: 'false' } })))
const classes = classesOf(['DL', 'Diagram'], ['GL', 'Location'], ['EQ', 'Substation'])
const PARTS = { drawing, diagrams, map: maps, hierarchy }

// [utest->dsn~package-contracts~1]
describe('the contract of a package', () => {
  const used = (query) => [...new Set([...query.matchAll(/<http:\/\/test\/cim#([^>]+)>/g)].map(([, name]) => name))]
  const source = { namespace: NS, graphs: ['cgmes:model:X'] }
  /** How to call each query. A new query without an entry here is an error. */
  const CALLS = { structureQuery: [classes, ['cgmes:model:X']], equipmentQuery: [classes, ['cgmes:model:X']], changedLimitsQuery: [classes, ['cgmes:model:X']], terminalsQuery: [source], nodesQuery: [source], usedNodesQuery: [source], doubleNodesQuery: [source], valuesQuery: [classes, ['cgmes:model:X'], ['VoltageLevel.Substation', 'Bay.VoltageLevel']], containersQuery: [source], borderQuery: [source, ['cgmes:boundary:X']],
    flowsQuery: [source, ['cgmes:file:X:a']], voltagesQuery: [source, ['cgmes:file:X:a']], resultsQuery: [classes, ['cgmes:model:X']], diagramsQuery: [source], diagramItemsQuery: [source, 'urn:d'], diagramPointsQuery: [source, 'urn:d'],
    placesQuery: [source, 'urn:o'], diagramQuery: [{ namespace: NS, graph: 'cgmes:model:DL:a', id: 'urn:d' }], locationsQuery: [source], positionsQuery: [source], objectPositionsQuery: [source],
    rootsQuery: [classes, ['cgmes:model:X']], lostQuery: [classes, ['cgmes:model:X']], childrenQuery: [classes, ['cgmes:model:X'], 'urn:o'], childCountsQuery: [classes, ['cgmes:model:X'], ['urn:o']], parentQuery: [classes, ['cgmes:model:X'], 'urn:o'], contentQuery: [classes, ['cgmes:model:X'], 'urn:o', 10] }
  it('contains all names of all queries', () => {
    const done = []
    for (const [name, part] of Object.entries(PARTS)) for (const [key, value] of Object.entries(part)) if (key.endsWith('Query')) {
      expect(CALLS[key], `the arguments of ${key}`).toBeDefined()
      const found = used(value(...CALLS[key]))
      expect(found.length, key).toBeGreaterThan(0)
      expect(found.filter((item) => !namesOf(part.contract).includes(item)), `${name}: ${key}`).toEqual([])
      done.push(key)
    }
    expect(done.sort()).toEqual(Object.keys(CALLS).sort())
  })
  it('contains the classes that have a symbol, and no others', () => {
    expect(namesOf(drawing.contract).filter((name) => !name.includes('.')).sort()).toEqual(Object.keys(CLASSES).sort())
  })
  it('contains all names that a new diagram uses', () => {
    const statements = diagrams.diagramStatements([{ object: 'urn:o', points: [[1, 2]], rotation: 90 }, { object: 'urn:o', text: 'a', points: [[1, 2]] }], { id: 'urn:uuid:d', name: 'n', namespace: NS, nameOf: () => 'o' })
    const written = [...new Set(statements.flatMap(({ property, value }) => [property, value.value]).filter((item) => `${item}`.startsWith(NS)).map((item) => item.slice(NS.length)))]
    expect(diagrams.contract.functions.make.writes.flatMap((group) => group.names).sort()).toEqual(written.sort())
  })
  it('names the profiles that contain the classes and properties in CGMES 3.0', () => {
    const FILES = { EQ: 'Equipment', SSH: 'SteadyStateHypothesis', TP: 'Topology', SV: 'StateVariables', DL: 'DiagramLayout', GL: 'GeographicalLocation' }
    const folder = fileURLToPath(new URL('../nmm/resources/schemas/cgmes-3.0/', import.meta.url))
    const known = Object.fromEntries(Object.entries(FILES).map(([profile, file]) => [profile, new Set([...readFileSync(`${folder}61970-600-2_${file}-AP-Voc-RDFS2020.rdf`, 'utf8').matchAll(/rdf:about="[^"]*#([^"]+)"/g)].map(([, name]) => name))]))
    // Only CGMES 2.4.15 contains this name.
    const OLD = ['OperationalLimitType.limitType']
    for (const { contract } of Object.values(PARTS)) for (const { needs, uses, writes = [] } of Object.values(contract.functions))
      for (const { names: list, any = list, profiles } of [...needs, ...uses, ...writes]) for (const name of any) if (!OLD.includes(name)) expect(profiles.some((profile) => known[profile].has(name)), `${name} in ${profiles}`).toBe(true)
  })
})

// [utest->dsn~package-contracts~1]
describe('the comparison of a contract with the data', () => {
  const contract = { functions: { show: { title: 'Show', needs: [{ any: ['A.x', 'A.y'], profiles: ['EQ'] }], uses: [] }, make: { title: 'Make', needs: [], uses: [], writes: [{ profiles: ['DL'], names: ['Diagram', 'B.z'] }] } } }
  const known = readKnown([{ graph: uri('cgmes:schema:Own'), name: uri(`${NS}A.y`) }, { graph: uri('cgmes:schema:DL'), name: uri(`${NS}Diagram`) }])
  it('finds what is absent in the schemas and in the data', () => {
    const { show, make } = available(contract, known, new Set())
    expect(show).toEqual({ title: 'Show', isAvailable: false, gaps: [{ type: 'data', names: ['A.y'], profiles: ['Own'] }] })
    expect(explain(show)).toBe('This context contains no data of the profile Own with A.y.')
    expect(explain(make)).toBe('The dataset has no schema with B.z. It is usually in the profile DL.')
    expect(explain(available(contract, new Map(), new Set()).show)).toContain('A.x or A.y')
    expect(available(contract, known, readFound([{ name: uri(`${NS}A.x`) }])).show.isAvailable).toBe(true)
  })
  it('asks for each version of CIM, and only for the necessary data', () => {
    const more = classesOf(['EQ', 'Substation'])
    more.set("http://other#Substation", new Map())
    expect(knownQuery(more, [contract])).toContain('<http://test/cim#B.z> <http://other#A.x>')
    expect(foundQuery(more, ['cgmes:model:EQ'], [contract])).not.toContain('B.z')
  })
})

// [utest->dsn~ui-structure~1]
describe('the structure of a grid', () => {
  const row = (id, type, name) => ({ object: uri(id), type: uri(NS + type), ...name && { name: { type: 'literal', value: name } } })
  it('sorts the containers from the top to the bottom, and then by name', () => {
    const children = hierarchy.readChildren([row('l', 'Line', 'A'), row('x', 'Unknown', 'A'), row('s10', 'Substation', 'S10'), row('s2', 'Substation', 'S2'), {}], [{ object: uri('s2'), count: { value: '3' } }])
    expect(children.map(({ iri, count }) => [iri, count])).toEqual([['s2', 3], ['s10', 0], ['l', 0], ['x', 0]])
  })
  it('knows the containers of each version of CIM', () => {
    expect(hierarchy.isContainer('http://other#VoltageLevel')).toBe(true)
    expect(hierarchy.isContainer(`${NS}Breaker`)).toBe(false)
    expect(hierarchy.isContainer(undefined)).toBe(false)
  })
  it('shows the equipment with its container', () => {
    const [item] = hierarchy.readContent([{ ...row('b', 'Breaker', 'B'), graph: uri('cgmes:model:EQ'), container: uri('v'), containerName: { value: 'V' } }, {}])
    expect(item).toEqual({ iri: 'b', type: `${NS}Breaker`, name: 'B', graph: 'cgmes:model:EQ', container: { iri: 'v', type: '', name: 'V' } })
  })
  it('tells why it is not available', () => {
    const showWith = (known, found = []) => available(hierarchy.contract, readKnown(known.map((name) => ({ graph: uri('cgmes:schema:EQ'), name: uri(NS + name) }))), new Set(found)).show
    expect(explain(showWith([]))).toBe('The dataset has no schema with GeographicalRegion, Substation or Line. It is usually in the profile EQ.')
    expect(explain(showWith(['Substation']))).toBe('This context contains no data of the profile EQ with Substation.')
    // A grid without regions has a structure, too.
    expect(showWith(['Substation'], ['Substation']).isAvailable).toBe(true)
  })
})

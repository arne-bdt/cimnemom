import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { readClasses } from '@cimnemom/cim'
import { runSparql } from '../../src/book/lib/run-sparql.js'
import { parseData } from '../../src/book/lib/sample-data.js'
import { findProposals, readContext } from '../../src/ui/lib/find.js'
import { withInformation } from '../../src/ui/lib/firstdata.js'
import { loadProperties, readMarks } from '../../src/ui/lib/references.js'
import { readCovered } from '../../src/ui/lib/seriesdata.js'
import { SERIES_PROFILE, TSM } from '../../src/ui/lib/seriesnames.js'
import { openContext, readAvailable, readNamed, readNames, readProfileNames, reasonOf } from '../../src/ui/lib/view.js'

/** What the pages read about a context. The queries are the real ones, and a SPARQL engine executes them on this grid. */
const NS = 'http://example.org/cim#'
const id = (number) => `urn:uuid:00000000-0000-4000-8000-${`${number}`.padStart(12, '0')}`
const uri = (value) => ({ type: 'uri', value })
const literal = (value) => ({ type: 'literal', value })
const classRow = (profile, name, parent, isConcrete = true) => ({ graph: uri(`cgmes:schema:${profile}`), class: uri(name.includes(':') ? name : NS + name), ...parent && { parent: uri(NS + parent) }, concrete: literal(`${isConcrete}`), described: literal('false') })
const makeClasses = () => Object.assign(readClasses([classRow('EQ', 'IdentifiedObject', null, false), ...['Line', 'Terminal', 'Region'].map((name) => classRow('EQ', name, 'IdentifiedObject')), classRow('TSM', TSM.series)]),
  { schemas: [{ name: 'EQ', graph: 'cgmes:schema:EQ', versions: ['urn:eq'] }, { name: 'TSM', graph: 'cgmes:schema:TSM', versions: [`${SERIES_PROFILE}1.0`], isIndependent: true }] })
const object = (number, type, name) => `<${id(number)}> a <${NS}${type}> ${name ? `; <${NS}IdentifiedObject.name> "${name}"` : ''} .`
const store = parseData([`GRAPH <cgmes:model:EQ> { ${object(1, 'Line', 'North 1')} ${object(2, 'Line', 'Old north')} ${object(3, 'Terminal')} ${object(4, 'Region', 'North')} ${object(5, 'Line', 'North 1')}
  <${id(3)}> <${NS}Terminal.Line> <${id(1)}> . <${id(1)}> <${NS}Line.r> 1.5 . }
  GRAPH <cgmes:model-info:EQ:north> { <cgmes:model:EQ:north> a <urn:Model> ; <urn:md#Model.modelingAuthoritySet> "http://north" ; <urn:md#Model.profile> <urn:eq> ; <urn:md#Model.version> 3 . }`])

let paths, problem, models
beforeEach(() => {
  [paths, problem] = [[], null]
  models = [{ graph: 'cgmes:model:EQ', data: 'cgmes:model:EQ:north', mas: 'http://north' }]
  vi.stubGlobal('fetch', async (path, { body } = {}) => {
    paths.push(path)
    if (problem && path.includes(problem)) { problem = null; return new Response('{"detail":"The service has a problem."}', { status: 503 }) }
    if (path.includes('/context?')) return new Response(JSON.stringify({ models, leftOut: [] }))
    if (path.includes('/schemas?')) return new Response(JSON.stringify([{ name: 'EQ', title: 'Core Equipment Profile' }, { name: 'X' }]))
    const { columns, rows } = await runSparql(body, store)
    return new Response(JSON.stringify({ results: { bindings: rows.map((row) => Object.fromEntries(row.flatMap((term, i) => term ? [[columns[i], { type: term.type === 'NamedNode' ? 'uri' : 'literal', value: term.value }]] : []))) } }))
  })
})
afterEach(() => vi.unstubAllGlobals())
const selection = { at: 'branch=work', mas: [], scenarioTime: '', start: '', version: '', type: '' }
const make = () => { const classes = makeClasses(); return { base: '/g', entries: [], schema: async () => classes } }
const count = (text) => paths.filter((path) => path.includes(text)).length

// [utest->dsn~ui-proposals~1]
describe('the proposals', () => {
  const find = async (text, more = {}, data = make()) => (await findProposals(data, { ...selection, ...more }, text, new AbortController().signal))
    .map(({ type, object: found }) => type ? type.type.replace(NS, 'type ') : `${found.name || found.label} ${Number(found.iri.slice(-3))}`)
  it('are the types, and then the objects whose name starts with the text', async () => {
    expect(await find('north')).toEqual(['North 4', 'North 1 1', 'North 1 5', 'Old north 2'])
    expect(await find('line')).toEqual(['type Line'])
  })
  it('are only objects of the selected type', async () => {
    expect(await find('north', { type: `${NS}Line` })).toEqual(['North 1 1', 'North 1 5', 'Old north 2'])
    expect(await find('line', { type: `${NS}Line` })).toEqual([])
  })
  it('find an object by its identifier, also without a name', async () => {
    expect(await find(`_${id(2).slice(9)}`)).toEqual(['Old north 2'])
    expect(await find(id(3))).toEqual(['Terminal of North 1 3'])
    expect(await find(id(99))).toEqual([])
  })
  it('are empty in a context without data', async () => {
    models = []
    expect(await find('north')).toEqual([])
    expect(count('/sparql')).toBe(0)
  })
})

describe('the context', () => {
  it('needs one request for all parts of the page', async () => {
    const data = make()
    const [one, two] = await Promise.all([readContext(data, selection), readContext(data, selection)])
    expect(one).toBe(two)
    expect([count('/context?'), paths[0]]).toEqual([1, '/g/context?branch=work'])
    await readContext(data, { ...selection, mas: ['http://north'] })
    expect(count('/context?')).toBe(2)
  })
  it.each(['/context?', '/sparql'])('is available again after a problem with %s', async (part) => {
    const data = make()
    problem = part
    await expect(readContext(data, selection)).rejects.toThrow('has a problem')
    expect((await readContext(data, selection)).types.filter(({ total }) => total).map(({ type, total }) => [type.replace(NS, ''), total])).toEqual([['IdentifiedObject', 5], ['Line', 3], ['Region', 1], ['Terminal', 1]])
  })
})

// [utest->dsn~ui-names~2]
describe('the names of many objects', () => {
  it('come in small queries, and an object without a name gets one from its target', async () => {
    const context = await openContext(make(), selection)
    paths = []
    const names = await readNames(context, [...Array.from({ length: 401 }, (_, i) => id(i + 1))])
    expect([names.size, names.get(id(1)).name, names.get(id(3))]).toMatchObject([5, 'North 1', { name: '', label: expect.stringContaining('North 1') }])
    expect(count('/sparql')).toBe(4)
  })
  it('are never a part of the result: a failed query is a problem', async () => {
    const context = await openContext(make(), selection)
    problem = '/sparql'
    await expect(readNames(context, [id(1)])).rejects.toThrow('has a problem')
  })
  // [utest->dsn~ui-csv~5]
  it('can belong to more than one object', async () => {
    const found = await readNamed(await openContext(make(), selection), ['North 1', 'Old north', 'nobody'])
    expect([...found].map(([name, objects]) => [name, objects.length]).sort()).toEqual([['North 1', 2], ['Old north', 1]])
  })
})

// [utest->dsn~ui-object~2]
it('the titles of the profiles are not necessary for the page', async () => {
  const data = make()
  expect([...await readProfileNames(data, selection)]).toEqual([['EQ', 'Core Equipment']])
  await readProfileNames(data, selection)
  expect(paths).toEqual(['/g/schemas?branch=work'])
  problem = '/schemas'
  expect((await readProfileNames(make(), selection)).size).toBe(0)
})

// [utest->dsn~package-contracts~1]
it('a function is available only with its data, and the page tells the reason', async () => {
  const contract = (any) => ({ package: any, functions: { show: { title: 'Show', needs: [{ any: [any], profiles: ['EQ'] }], uses: [] } } })
  const context = await openContext(make(), selection)
  // The sample data contains no schema, thus the reason for an absent function is the schema.
  const found = await readAvailable(context, { lines: contract('Line.r'), maps: contract('Position.x') })
  expect([found.lines.show.isAvailable, found.maps.show.isAvailable]).toEqual([true, false])
  expect(reasonOf(found.maps.show, { leftOut: [] })).toContain('no schema with Position.x')
  const gap = { gaps: [{ type: 'data', names: ['Line.r'], profiles: ['EQ'] }] }
  const leftOut = [{ data: 'cgmes:model:SV:north', reason: 'other' }, { data: 'cgmes:model:EQ:north', reason: 'It is outdated.' }]
  expect(reasonOf(gap, { leftOut })).toBe('This context contains no data of the profile EQ with Line.r. It is outdated.')
  expect((await readAvailable({ ...context, graphs: [] }, { lines: contract('Line.r') })).lines.show.isAvailable).toBe(false)
})

// [utest->dsn~ui-first-data~1]
it('the first data of a profile gets its information together with the first change', async () => {
  const place = { graph: 'cgmes:model:TSM', data: 'cgmes:model:TSM:north', mas: 'http://north', isFirst: true, profileIri: 'urn:tsm', like: 'cgmes:model:EQ:north' }
  const add = { isAdded: true, graph: place.data, subject: 'urn:a', property: 'urn:p', value: literal('1') }
  const all = await withInformation('/g', 'branch=work', [add], [place, { ...place, data: 'cgmes:model:TSM:south' }])
  expect(all.map(({ graph, subject, property, value }) => [graph, subject, property.split('#').at(-1), value.value])).toEqual([
    ['cgmes:model-info:TSM:north', place.data, 'type', 'urn:Model'], ['cgmes:model-info:TSM:north', place.data, 'Model.modelingAuthoritySet', 'http://north'],
    ['cgmes:model-info:TSM:north', place.data, 'Model.profile', 'urn:tsm'], [place.data, 'urn:a', 'urn:p', '1']])
  // Without an added statement, and for data that exists, nothing more is necessary.
  paths = []
  expect(await withInformation('/g', '', [{ ...add, isAdded: false }], [place])).toHaveLength(1)
  expect(await withInformation('/g', '', [add], [{ ...place, isFirst: undefined }])).toEqual([add])
  expect(paths).toEqual([])
})

// [utest->dsn~ui-series-coverage~1]
describe('the mapping of the page', () => {
  it('is absent without its data', async () => {
    const data = make()
    expect(await readCovered(data, selection)).toMatchObject({ mapping: null, checked: null, report: { models } })
    expect(count('/sparql')).toBe(0)
    expect(await readCovered(data, selection)).toBe(await readCovered(data, selection))
    expect(count('/context?')).toBe(1)
  })
  it('contains the checks, and a problem does not stay', async () => {
    models = [...models, { graph: 'cgmes:model:TSM', data: 'cgmes:model:TSM:north', mas: 'http://north' }]
    const data = make()
    problem = '/sparql'
    await expect(readCovered(data, selection)).rejects.toThrow('has a problem')
    const { mapping, checked } = await readCovered(data, selection)
    expect([mapping.series.size, mapping.isComplete, checked.objects.size]).toEqual([0, true, 0])
  })
})

it('the properties of the schemas load again after a problem', async () => {
  const marks = readMarks([{ item: uri('urn:link'), kind: uri('https://arne-bdt.github.io/cimnemom/vocabulary#isPropertyOf'), value: uri('urn:object') }])
  const classes = Object.assign(makeClasses(), { marks })
  problem = '/sparql'
  await expect(loadProperties('/g', '', classes)).rejects.toThrow('has a problem')
  expect(await loadProperties('/g', '', classes)).toEqual([])
  await loadProperties('/g', '', classes)
  expect(paths).toHaveLength(2)
  // Without a mark, no page needs them.
  expect(await loadProperties('/g', '', makeClasses())).toEqual([])
  expect(paths).toHaveLength(2)
})

import { afterEach, describe, expect, it, vi } from 'vitest'
import { readClasses } from '@cimnemom/cim'
import { setSession } from '../../src/ui/lib/access.js'
import * as calculations from '../../src/ui/lib/calculations.js'
import * as changes from '../../src/ui/lib/changes.js'
import * as table from '../../src/ui/lib/changetable.js'
import { NO_FILTER, readSelection, showPeriod, writeSelection } from '../../src/ui/lib/model.js'
import { change } from '../../src/ui/lib/api.js'
import { isOnlySettings, linesOfSummary, nounOf, summaryOf, titleOf } from '../../src/ui/lib/places.js'
import * as undo from '../../src/ui/lib/undo.js'
import { unitOf } from '../../src/ui/lib/units.js'
import { readBrokenLinks } from '../../src/ui/lib/view.js'

const CIM = 'http://iec.ch/TC57/CIM100#'
const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
const FLOAT = 'http://www.w3.org/2001/XMLSchema#float'
const [LOAD, BREAKER, LINE] = ['EnergyConsumer', 'Breaker', 'ACLineSegment'].map((name) => CIM + name)
const [P, Q, NAME, R] = ['EnergyConsumer.p', 'EnergyConsumer.q', 'IdentifiedObject.name', 'ACLineSegment.r'].map((name) => CIM + name)
const uri = (value) => ({ type: 'uri', value })
const number = (value) => ({ type: 'literal', value: `${value}`, datatype: FLOAT })
const text = (value) => ({ type: 'literal', value })
const ssh = (hour) => `cgmes:model:SSH:north:20260101T${hour}0000Z`
const EQ = 'cgmes:model:EQ:north:20260101T000000Z'
const entry = (graph, profile, more = {}) => ({ kind: 'grid', period: false, data: { data: graph, profile, mas: 'http://North', scenarioTime: '', uses: [], ...more.data }, ...more.applies && { applies: more.applies }, ...more.period && { period: true } })
const entries = [entry(EQ, 'EQ', { period: true, applies: {} }), ...['10', '11', '12'].map((hour) => entry(ssh(hour), 'SSH', { data: { uses: [{ data: EQ }], scenarioTime: `2026-01-01T${hour}:00:00Z` }, applies: { from: `2026-01-01T${hour}:00:00Z`, until: `2026-01-01T${Number(hour) + 1}:00:00Z` } }))]
const terms = new Map([[P, { unit: unitOf('W', 'M') }], [Q, { unit: unitOf('VAr', 'M') }], [R, { unit: unitOf('ohm') }]])
const termOf = (property) => terms.get(property) ?? null
const count = (graph, type, added, changed, deleted) => ({ graph, ...type && { type }, added, changed, deleted })
const commit = (objects, more = {}) => ({ id: 'c', parents: ['p'], message: '', graphs: [...new Set(objects?.map(({ graph }) => graph))], additions: 7, deletions: 5, ...objects && { objects }, ...more })
afterEach(() => { vi.unstubAllGlobals(); setSession(null) })

/** An object as describeChanges returns it */
const object = (iri, graph, type, properties, state = 'changed') => ({ iri, graph, home: graph, type, name: iri.toUpperCase(), state, side: 'after', key: `${graph} ${iri}`, properties: properties.map(([property, before, after]) => ({ property, before, after })) })
const loads = [object('a', ssh('10'), LOAD, [[P, [number(4.2)], [number(4.62)]], [Q, [number(1)], [number(1.1)]]]), object('b', ssh('10'), LOAD, [[P, [number(12.6)], [number(13.86)]]]),
  object('c', ssh('11'), LOAD, [[P, [], [number(2)]], [TYPE, [], [uri(LOAD)]]], 'new'), object('d', EQ, LINE, [[NAME, [text('x')], [text('y')]], [R, [number(1.5)], [number(1)]]])]
const places = new Map([...entries].map((item) => [item.data.data, { graph: item.data.data, kind: 'grid', profile: item.data.profile, authority: 'North', applies: item.applies }]))

// [utest->dsn~ui-history-titles~1]
describe('the title of a commit', () => {
  const titled = (message, ...graphs) => titleOf(commit(null, { message, graphs }), entries)
  it('tells which data an import changed', () => {
    expect(titled('Import urn:uuid:1', EQ, 'cgmes:model-info:EQ:north')).toBe('Import EQ of North')
    expect(titled('Import 4 models', 'cgmes:boundary:EQ:border', EQ, ssh('10'), ssh('11'))).toBe('Import EQ and SSH of North; EQ (boundary) of border')
    expect(titled('Import 9 models', ...['a', 'b', 'c', 'd'].map((owner) => `cgmes:model:EQ:${owner}`))).toBe('Import EQ of a; EQ of b; and data of 2 other authorities')
    expect(titled('Import 9 models', ...['EQ', 'SSH', 'SV', 'TP', 'DL'].map((profile) => `cgmes:model:${profile}:a`))).toBe('Import DL, EQ and 3 more of a')
  })
  it('stays if a user wrote it, or if the data is not visible', () => {
    expect(titled('Import urn:uuid:1 again', EQ)).toBe('Import urn:uuid:1 again')
    expect(titled('Import urn:uuid:1')).toBe('Import urn:uuid:1')
  })
  it('tells which schema or rule changed', () => {
    expect(titled('Load the schemas', 'cgmes:schema:EQ')).toBe('Load the schema of EQ')
    expect(titled('Load the schemas', 'cgmes:schema:EQ', 'cgmes:schema:SSH')).toBe('Load the schemas of EQ and SSH')
    expect(titled('Replace the graph cgmes:shapes:demo', 'cgmes:shapes:demo')).toBe('Replace: Rules')
    expect(titled(`Replace the graph ${EQ}`, EQ)).toBe('Replace: EQ of North')
  })
  it('knows the commits without grid data', () => {
    const isHidden = (more) => isOnlySettings(commit(null, more))
    expect([{ graphs: ['cgmes:schema:EQ'] }, { graphs: [], parents: [] }].map(isHidden)).toEqual([true, true])
    // A merge without a change, grid data, information about grid data, and data that the user cannot see
    expect([{ graphs: [] }, { graphs: ['cgmes:schema:EQ', EQ] }, { graphs: ['cgmes:model-info:EQ:a'] }, { graphs: ['cgmes:schema:EQ'], additions: undefined }].map(isHidden)).toEqual([false, false, false, false])
  })
  it('contains the name of an imported file', async () => {
    const fetch = vi.fn(async () => new Response(''))
    vi.stubGlobal('fetch', fetch)
    const file = new File(['x'], 'Größe.zip')
    await change('/a', { body: file })
    await change('/a', { body: file, message: 'My text' })
    await change('/a', { body: 'text' })
    expect(fetch.mock.calls.map(([, { headers }]) => new Headers(headers).get('SPARQL-VC-Message'))).toEqual([encodeURIComponent('Import the file Größe.zip'), 'My%20text', null])
  })
})

// [utest->dsn~ui-change-table~1]
describe('the table of the changes', () => {
  const measures = table.measuresOf(loads, termOf)
  const filter = (part) => table.filterOf(readSelection(writeSelection({ ...readSelection(''), ...part })))
  it('has a row for each changed property, and one row for a new object', () => {
    expect(table.rowsOf(loads).map(({ object: { iri }, property }) => [iri, property])).toEqual([['a', P], ['a', Q], ['b', P], ['c', ''], ['d', NAME], ['d', R]])
    // With a selected property, a new object shows its value.
    expect(table.rowsOf(loads.slice(1, 3), P).map(({ before, after }) => [before.length, after[0].value])).toEqual([[1, '13.86'], [0, '2']])
    expect(table.valuesOf(loads[2]).map(({ property }) => property)).toEqual([P])
  })
  it('knows new values of an object that a different profile creates', () => {
    expect(table.stateText(loads[2])).toBe('New object')
    expect(table.stateText({ ...loads[2], home: EQ })).toBe('New values')
    expect(table.stateText({ ...loads[2], state: 'deleted' })).toBe('Deleted object')
  })
  it('has the unit in the headers if it is the same for all rows', () => {
    expect(table.columnsOf(table.rowsOf(loads.slice(0, 3), P), measures)).toEqual({ unit: 'MW', hasUnits: false, isNumber: true, hasDifference: true, canSort: true })
    expect(table.columnsOf(table.rowsOf(loads.slice(0, 2)), measures)).toMatchObject({ unit: '', hasUnits: true, isNumber: true, canSort: false })
    expect(table.columnsOf(table.rowsOf(loads, NAME), measures)).toMatchObject({ unit: '', hasUnits: false, isNumber: false, hasDifference: false })
  })
  it('shows the difference only for numbers', () => {
    expect(table.differenceOf({ before: [number(12.6)], after: [number(13.86)] })).toBeCloseTo(1.26)
    expect([table.differenceOf({ before: [], after: [number(1)] }), table.differenceOf({ before: [text('x')], after: [text('y')] }), table.differenceOf({ before: [text('')], after: [number(1)] })]).toEqual([null, null, null])
  })
  it('sorts by the size of the difference, and an empty value is always at the end', () => {
    const rows = table.rowsOf([...loads.slice(0, 3), object('e', ssh('10'), LOAD, [[P, [number(30)], [number(10)]]])], P)
    const names = (part) => table.sortRows(rows, filter(part), (property) => property, true).map((row) => row.object.iri).join('')
    expect([names({}), names({ sort: '-object' }), names({ sort: '-difference' }), names({ sort: 'difference' }), names({ sort: '-after' })]).toEqual(['abce', 'ecba', 'ebac', 'abec', 'beac'])
    // Values with different units have no sequence.
    expect(table.sortRows(rows, filter({ sort: '-after' }), (property) => property, false).map((row) => row.object.iri).join('')).toBe('ecba')
  })
  it('follows the filter in the address', () => {
    const found = (part) => table.filterObjects(loads, filter(part)).map(({ iri }) => iri).join('')
    expect([found({}), found({ graph: EQ }), found({ type: LOAD }), found({ property: Q }), found({ state: 'new' }), found({ search: ' B' })]).toEqual(['abcd', 'd', 'abc', 'a', 'c', 'b'])
    expect(table.isFiltered(filter({ sort: '-object', page: '2' }))).toBe(false)
    expect(filter({ sort: '-object', page: '2' })).toMatchObject({ sort: 'object', isDown: true, page: 2 })
    // The filter does not change what the page reads.
    expect(writeSelection({ ...readSelection('?view=commit&commit=x&type=T&property=P&state=new&search=a&sort=type&page=1&graph=g'), ...NO_FILTER })).toBe('?view=commit&commit=x')
  })
  it('has totals only for powers, and only for one graph', () => {
    const totals = table.totalsOf([...loads, object('e', ssh('11'), LOAD, [[P, [number(3)], []]], 'deleted')], measures)
    expect(totals.map(({ graph, property }) => [graph, property])).toEqual([[ssh('10'), P], [ssh('11'), P]])
    expect(table.spanText(totals[0], measures.get(P))).toBe('16.8 to 18.48 MW')
    expect([totals[0].largest.object.iri, table.spanText(totals[0].largest, measures.get(P))]).toEqual(['b', '12.6 to 13.86 MW'])
    // A new object counts only after the change, and a deleted one only before it.
    expect(totals[1]).toMatchObject({ before: 3, after: 2, largest: null })
  })
  it('tells for which times the data applies', () => {
    const period = (from, until) => showPeriod({ from, until }, 'Europe/Brussels')
    expect(period('2026-01-01T10:00:00Z', '2026-01-01T11:00:00Z')).toBe('from 2026-01-01 11:00 to 12:00')
    expect(period('2025-12-31T23:00:00Z', '2026-01-01T23:00:00Z')).toBe('from 2026-01-01 00:00 to 2026-01-02 00:00')
    // The offset changes in this hour.
    expect(period('2026-10-25T00:00:00Z', '2026-10-25T01:00:00Z')).toBe('from 2026-10-25 02:00 +02:00 to 02:00 +01:00')
    expect([period(), period('2026-01-01T10:00:00Z', '2026-01-01T10:00:00Z'), period('2026-01-01T10:00:00Z')]).toEqual(['for all times', 'only at 2026-01-01 11:00', 'from 2026-01-01 11:00'])
    expect(table.linesOf(loads, places).map(({ data, text: line }) => `${data}: ${line}`)).toEqual(['SSH of North: 1 new energy consumer, 2 energy consumers changed', 'EQ of North: 1 AC line segment changed'])
    expect(table.linesOf(loads, places)[1].period).toBe('for all times')
    expect(table.linesOf(loads, places)[0].period).toMatch(/^at 2 times from /)
  })
  it('offers only the choices of the changes', () => {
    const { types, properties, states } = table.choicesOf(loads, places)
    expect([types, properties, states].map((list) => list.map((item) => item.text))).toEqual([['AC line segment', 'Energy consumer'], ['Name', 'p', 'q', 'r'], ['Changed', 'New']])
  })
})

// [utest->dsn~ui-change-limits~1]
describe('the limits of the table', () => {
  const schema = async () => readClasses([])
  const change = (i, isAdded = true) => ({ isAdded, graph: ssh('10'), subject: `urn:uuid:${i}`, property: P, value: number(i) })
  it('are 50,000 statements, because a shorter list could hide a change', async () => {
    expect(await changes.describeChanges({ base: '/g', entries, schema }, Array.from({ length: changes.MAX_STATEMENTS + 1 }, (_, i) => change(i)), {})).toBeNull()
    expect(await changes.describeChanges({ base: '/g', entries, schema }, null, {})).toBeNull()
  })
  it('ask for the names of 1,000 objects in one query, first in the version after the change', async () => {
    const asked = []
    vi.stubGlobal('fetch', async (path, { body }) => {
      const objects = [...body.matchAll(/<urn:uuid:(\d+)>/g)].map(([, id]) => Number(id))
      asked.push([path, objects.length, body.includes(`<${EQ}>`)])
      // The objects with an odd number exist only before the change.
      const bindings = objects.filter((id) => path.includes('old') || id % 2 === 0).map((id) => ({ object: uri(`urn:uuid:${id}`), graph: uri(EQ), type: uri(LOAD), name: text(`Load ${id}`) }))
      return new Response(JSON.stringify({ results: { bindings } }))
    })
    const result = await changes.describeChanges({ base: '/g', entries, schema }, Array.from({ length: 1500 }, (_, i) => change(i)), { before: 'old', after: 'new' })
    // SSH contains no names. Its model tells which EQ contains them.
    expect(asked).toEqual([['/g/sparql?commit=new', 1000, true], ['/g/sparql?commit=new', 500, true], ['/g/sparql?commit=old', 750, true]])
    expect(result.objects.slice(0, 2)).toMatchObject([{ name: 'Load 0', side: 'after', state: 'changed', home: EQ }, { name: 'Load 1', side: 'before' }])
    expect(result.places.get(ssh('10'))).toMatchObject({ profile: 'SSH', authority: 'North' })
  })
  it('show the numbers of the summary instead of the table', () => {
    expect(linesOfSummary(commit([count(EQ, LOAD, 12000, 0, 0), count(EQ, BREAKER, 30000, 0, 1), count('cgmes:model-info:EQ:north:x', '', 1, 0, 0)]), entries)).toEqual(['EQ of North: 30,000 new breakers, 1 breaker deleted', 'EQ of North: 12,000 new energy consumers'])
  })
})

// [utest->dsn~ui-changes~4]
describe('the state of a changed object', () => {
  it('comes from its class, the same as in the summary of the service', () => {
    const states = [[[TYPE, [], [uri(LOAD)]]], [[TYPE, [uri(LOAD)], []]], [[TYPE, [uri(LOAD)], [uri(BREAKER)]]], [[P, [], [number(1)]]]]
    expect(states.map((properties) => changes.stateOf(object('x', EQ, '', properties)))).toEqual(['new', 'deleted', 'changed', 'changed'])
  })
  it('has the links that become incorrect', async () => {
    const target = 'urn:uuid:1'
    const del = [{ isAdded: false, graph: EQ, subject: target, property: TYPE, value: uri(LOAD) }, { isAdded: false, graph: EQ, subject: 'urn:uuid:3', property: 'urn:link', value: uri(target) }]
    const context = (graphs) => ({ classes: readClasses([]), graphs, ask: async (query) => query.includes('?target') && !query.includes('?np') ? ['2', '3'].map((id) => ({ s: uri(`urn:uuid:${id}`), property: uri('urn:link'), target: uri(target) }))
      : graphs.map((graph) => ({ object: uri(query.includes('urn:uuid:2') ? 'urn:uuid:2' : target), graph: uri(graph), type: uri(LOAD), name: text('N') })) })
    // The changes also delete the link of the object 3.
    expect(await readBrokenLinks(context(['cgmes:model:EQ']), [target], del)).toMatchObject({ links: [{ object: { iri: 'urn:uuid:2', name: 'N' }, target }], rests: [] })
    // The object stays in a different profile.
    expect(await readBrokenLinks(context(['cgmes:model:EQ', 'cgmes:model:SSH']), [target], del)).toEqual({ links: [], rests: [] })
    // SSH only describes the objects of EQ. Its values stay without an object.
    const classes = new Map([[LOAD, new Map([['EQ', { concrete: true }], ['SSH', { concrete: true, described: true }]])]])
    expect(await readBrokenLinks({ ...context(['cgmes:model:EQ', 'cgmes:model:SSH']), classes }, [target], del)).toMatchObject({ links: [{ target }], rests: [{ object: { iri: target, name: 'N' }, profiles: ['SSH'] }] })
    expect(await readBrokenLinks({ ...context(['cgmes:model:EQ', 'cgmes:model:SSH']), classes }, [target], del.map((change) => ({ ...change, graph: 'cgmes:model:SSH' })))).toEqual({ links: [], rests: [] })
    expect(changes.possibleGaps(Array.from({ length: 201 }, (_, i) => ({ iri: `${i}`, state: 'deleted' })), [])).toMatchObject({ hasMore: true, targets: { length: 200 } })
  })
})

describe('the changes of a version', () => {
  const patch = (...lines) => answer(lines.map((line) => `${line} .\n`).join(''), 200, { ETag: '"c2"', 'SPARQL-VC-Bases': 'c1' })
  const statement = (id, graph, sign = 'A') => `${sign} <${id}> <${P}> 1 <${graph}>`
  // [utest->dsn~ui-own-edits~2]
  it('count each object one time, and do not hide that only other data changed', async () => {
    const counted = async (response) => { vi.stubGlobal('fetch', vi.fn(async () => response)); return changes.countChanges('/g', { branch: 'temporary-1', into: 'main' }) }
    expect(await counted(patch(statement('a', EQ), statement('a', EQ, 'D'), statement('b', EQ), statement('c', 'cgmes:model-info:EQ:north')))).toBe(2)
    expect(fetch.mock.calls[0][0]).toBe('/g/version/changes?branch=temporary-1&since=main')
    expect(await counted(patch())).toBe(0)
    expect(await counted(patch(statement('a', 'cgmes:shapes:demo')))).toBeNull()
    expect(await counted(answer('x'.repeat(16 * 1024 * 1024 + 1), 200, { ETag: '"c2"' }))).toBeNull()
  })
  it('contain the names of the changed graphs that are not grid data', async () => {
    vi.stubGlobal('fetch', async () => patch(statement('a', EQ), statement('b', 'cgmes:shapes:demo'), statement('c', 'cgmes:schema:EQ'), statement('d', 'cgmes:shapes:demo'), statement('e', 'cgmes:model-info:EQ:north')))
    expect(await changes.changesOf('/g', [['tag', 'v1']], 'c1')).toMatchObject({ commit: 'c2', common: 'c1', changes: [{ subject: 'a' }], others: ['cgmes:schema:EQ', 'cgmes:shapes:demo'] })
  })
  // [utest->dsn~ui-edit~1]
  it('go to the service only if there are some, and not on top of a different version', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => answer({ id: 'c3' })))
    expect(await changes.sendChanges('/g', 'temporary-1', [])).toBeNull()
    expect(fetch).not.toHaveBeenCalled()
    const all = [{ isAdded: false, graph: EQ, subject: 'urn:a', property: P, value: number(1) }, { isAdded: true, graph: EQ, subject: 'urn:a', property: P, value: number(2) }]
    expect(await changes.sendChanges('/g', 'temporary-1', all, { expected: 'c2' })).toEqual({ id: 'c3' })
    const [path, { headers, body }] = fetch.mock.calls[0]
    expect([path, headers['If-Match'], headers['Content-Type']]).toEqual(['/g/update?branch=temporary-1', '"c2"', 'application/sparql-update'])
    expect(body.indexOf('DELETE')).toBeLessThan(body.indexOf('INSERT'))
  })
  it('can make a gap with a new link, but not with a deleted link or a value of a list', () => {
    const link = (value, isAdded = true, graph = EQ) => ({ isAdded, graph, subject: 'urn:a', property: 'urn:link', value: uri(value) })
    const [one, two, three] = ['1', '2', '3'].map((id) => `urn:uuid:${id}`)
    expect(changes.possibleGaps([{ iri: one, state: 'deleted' }, { iri: 'urn:uuid:4', state: 'changed' }], [link(one), link(two), link(three, false), link(three, true, 'cgmes:shapes:x'), link(`${CIM}PhaseCode.ABC`)])).toEqual({ targets: [one, two], hasMore: false })
  })
  // [utest->dsn~ui-names~2]
  it('show the names behind the visible values, also of an object that only the old version has', async () => {
    const [target, gone] = ['urn:uuid:1', 'urn:uuid:2']
    vi.stubGlobal('fetch', vi.fn(async (path, { body }) => {
      const known = path.includes('new') ? [target] : [target, gone]
      return answer({ results: { bindings: body.includes('?target') ? [] : known.filter((iri) => body.includes(`<${iri}>`)).map((iri) => ({ object: uri(iri), graph: uri(EQ), type: uri(LINE), name: text(`Line ${iri.at(-1)}`) })) } })
    }))
    const now = { base: '/g', names: new Map([['urn:uuid:9', { iri: 'urn:uuid:9', name: 'known' }]]), sides: [{ side: 'after', commit: 'new' }, { side: 'before', commit: 'old' }], classes: readClasses([]), graphs: [EQ] }
    const found = await changes.readVisible(now, [uri(target), uri(gone), uri('urn:uuid:9'), number(1), uri(target)], [])
    expect([...found.values()].map(({ name, side }) => [name, side])).toEqual([['Line 1', 'after'], ['Line 2', 'before']])
    expect(fetch.mock.calls.map(([, { body }]) => body.includes('urn:uuid:9'))).toEqual([false, false])
    expect(fetch.mock.calls[1][1].body).not.toContain(target)
  })
  it('of deleted data have the names and the places from the version that still contains the data', async () => {
    const [NAMED, NAMELESS] = ['urn:uuid:1', 'urn:uuid:2']
    vi.stubGlobal('fetch', vi.fn(async (path, { body } = {}) => {
      if (path.includes('/models')) return answer(path.includes('old') ? [entry(EQ, 'EQ')] : [])
      if (path.includes('new')) return answer({ results: { bindings: [] } })
      return answer({ results: { bindings: body.includes('?target') ? [{ object: uri(NAMELESS), property: uri(`${CIM}Terminal.ConductingEquipment`), name: text('Line 1') }]
        : [{ object: uri(NAMED), graph: uri(EQ), type: uri(LINE), name: text('Line 1') }, { object: uri(NAMELESS), graph: uri(EQ), type: uri(`${CIM}Terminal`) }] } })
    }))
    const all = [NAMED, NAMELESS].map((subject) => ({ isAdded: false, graph: EQ, subject, property: TYPE, value: uri(LINE) }))
    const result = await changes.describeChanges({ base: '/g', entries: [], schema: async () => readClasses([]) }, all, { before: 'old', after: 'new', first: 'before' })
    expect(result.objects.map(({ name, label, state, side }) => [name, label, state, side])).toEqual([['Line 1', '', 'deleted', 'before'], ['', 'Terminal of Line 1', 'deleted', 'before']])
    expect(result.places.get(EQ)).toMatchObject({ profile: 'EQ', authority: 'North' })
    // The first version knows all graphs, thus the page does not read the second one.
    expect(fetch.mock.calls.map(([path]) => path).filter((path) => path.includes('/models'))).toEqual(['/g/models?commit=old'])
  })
  it('go into a different branch with a merge', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => answer({ code: 'merge_conflict', conflicts: [{ graph: EQ }] }, 409)))
    await expect(changes.merge('/g', 'main', 'temporary-1', { message: 'x' })).rejects.toMatchObject({ code: 'merge_conflict', conflicts: [{ graph: EQ }] })
    expect([fetch.mock.calls[0][0], JSON.parse(fetch.mock.calls[0][1].body)]).toEqual(['/g/version/merge', { into: 'main', from: 'temporary-1' }])
  })
  it('are not visible with a part of the names if a query fails', async () => {
    vi.stubGlobal('fetch', async () => answer({ detail: 'The query needs too much time.' }, 503))
    const now = { base: '/g', entries, schema: async () => readClasses([]) }
    await expect(changes.describeChanges(now, [{ isAdded: true, graph: EQ, subject: 'urn:uuid:1', property: P, value: number(1) }], { after: 'new' })).rejects.toThrow('too much time')
  })
})

// [utest->dsn~ui-history-summary~1]
describe('the text in the history', () => {
  const at = (hours, type, numbers) => hours.map((hour, i) => count(ssh(hour), type, 0, [numbers].flat()[i] ?? [numbers].flat()[0], 0))
  const show = (objects, more) => summaryOf(commit(objects, more), entries)
  it('names the objects and the data', () => {
    expect(show(at(['10'], LOAD, 7))).toBe('7 energy consumers changed, SSH of North')
    expect(show([count(EQ, LINE, 0, 1, 0), count(EQ, BREAKER, 1, 0, 2)])).toBe('1 AC line segment changed, 1 new breaker, 2 breakers deleted, EQ of North')
  })
  it('does not add the objects of more than one time', () => {
    expect(show(at(['10', '11', '12'], LOAD, 7))).toBe('7 energy consumers changed, SSH of North at 3 times')
    expect(show(at(['10', '11', '12'], LOAD, [7, 5, 6]))).toBe('5 to 7 energy consumers changed, SSH of North at 3 times')
  })
  it('is short', () => {
    expect(show(['A', 'B', 'C', 'D'].map((name) => count(EQ, CIM + name, 0, 4, 0)))).toBe('16 objects of 4 types changed, EQ of North')
    expect(show(['A', 'B', 'C'].map((name) => count(EQ, CIM + name, 2, 1, 0)))).toBe('6 new objects, 3 objects changed, of 3 types, EQ of North')
    const many = ['EQ', 'SSH', 'TP', 'SV', 'DL'].map((profile, i) => count(`cgmes:model:${profile}:x:t`, '', 0, 9 - i, 0))
    expect(show(many)).toBe('9 objects changed, EQ of x; 8 objects changed, SSH of x; and 3 more')
  })
  it('tells what other graphs are', () => {
    expect(show([count('cgmes:schema:EQ', '', 5, 0, 0), count('cgmes:shapes:a', '', 5, 0, 0), count('cgmes:rule-sets', '', 1, 0, 0)])).toBe('Schema of EQ; Rules')
    expect(show([count('cgmes:model-info:EQ:north:t', '', 0, 1, 0)])).toBe('Information about the models')
    expect(show([count('cgmes:boundary:EQ:entsoe:t', LINE, 1, 0, 0)])).toBe('1 new AC line segment, EQ (boundary) of entsoe')
  })
  it('contains the number of the statements if there is no summary', () => {
    expect(show(undefined, { graphs: [EQ, 'cgmes:model-info:EQ:north:t'], additions: 1200, deletions: 3 })).toBe('1,200 new and 3 deleted statements in EQ of North')
    expect(show(undefined, { graphs: [EQ], additions: undefined, deletions: undefined })).toBe('Changes in EQ of North')
  })
  it('has the correct plural', () => {
    expect(['Breaker', 'Switch', 'Battery', 'Bay', 'BusbarSection', 'SvStatus'].map((name) => nounOf(CIM + name, 2))).toEqual(['breakers', 'switches', 'batteries', 'bays', 'busbar sections', 'sv statuses'])
    expect(nounOf(LOAD, 2, 'cim')).toBe('EnergyConsumer')
  })
  it('marks an undone commit, also if its undo is not in the list', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => answer([{ commit: 'a', by: 'b' }])))
    expect([...await undo.readUndone('/g', 'branch=work', 'oldest')]).toEqual([['a', 'b']])
    expect(fetch.mock.calls[0][0]).toBe('/g/version/reverts?branch=work&since=oldest')
  })
})

const answer = (body, status = 200, headers = {}) => new Response(typeof body === 'string' ? body : JSON.stringify(body), { status, headers })
// [utest->dsn~ui-undo~2]
describe('the undo of a saved commit', () => {
  const saved = commit([], { graphs: [EQ], message: 'New values' })
  it('is not possible for each commit', () => {
    const at = (at, more) => ({ at, into: '', date: '', ...more })
    expect(undo.reasonAgainst(saved, at(''))).toBe('')
    expect(undo.reasonAgainst(saved, at('branch=temporary-1', { into: 'main' }))).toBe('')
    const reasons = [undo.reasonAgainst({ ...saved, parents: [] }, at('')), undo.reasonAgainst({ ...saved, graphs: ['cgmes:study'] }, at('')), undo.reasonAgainst({ ...saved, additions: undefined }, at('')), undo.reasonAgainst(saved, at('tag=v1')), undo.reasonAgainst(saved, at('branch=work'), false)]
    expect(reasons.map((reason) => reason.split('.')[0])).toEqual(['This is the first commit', 'This commit contains the start of the study', 'The commit contains data that you cannot see', 'You see a fixed version', 'The branch work does not contain this commit'])
    // Nobody can change a calculated grid or a result.
    expect(undo.reasonAgainst(saved, at('branch=temporary-1', { date: '2031-01-01' }))).toContain('Open the project to change it.')
    expect(undo.reasonAgainst(saved, at('branch=temporary-1'))).toContain('calculated version')
    setSession({ rights: ['READ'], protectedBranches: [], grants: [] })
    expect(undo.reasonAgainst(saved, at(''))).toContain('right')
  })
  it('proposes a message that the service accepts', () => {
    expect(undo.messageFor(saved)).toBe('Undo: New values')
    expect(undo.messageFor({ id: '0123456789', message: '' })).toBe('Undo: the commit 23456789')
    expect(undo.messageFor({ message: 'x'.repeat(5000) })).toHaveLength(5000)
  })
  it('calculates the preview for the newest commit of the branch', async () => {
    const answers = [answer({ commit: 'h1' }), answer({ code: 'precondition_failed' }, 412), answer({ commit: 'h2' }), answer('A <urn:a> <urn:b> 1 <urn:g> .\n', 200, { 'Cimnemom-Kept-Headers': '2' })]
    vi.stubGlobal('fetch', vi.fn(async () => answers.shift()))
    const result = await undo.preview('/g', { branch: 'main', commit: 'c', choices: [] })
    expect(result).toMatchObject({ head: 'h2', conflicts: null, kept: 2 })
    expect(fetch.mock.calls.map(([path, options]) => [path, options.headers['If-Match']])).toEqual([['/g/version/branches/main', undefined], ['/g/version/revert?trial=true', '"h1"'], ['/g/version/branches/main', undefined], ['/g/version/revert?trial=true', '"h2"']])
  })
  it('expects the commit of the preview', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => answer({ id: 'n' }, 201)))
    await undo.saveUndo('/g', { branch: 'main', commit: 'c', choices: [] }, { expected: 'h', message: 'Undo: é' })
    const [path, { headers, body }] = fetch.mock.calls[0]
    expect([path, headers['If-Match'], headers['SPARQL-VC-Message'], JSON.parse(body).commit]).toEqual(['/g/version/revert', '"h"', 'Undo%3A%20%C3%A9', 'c'])
  })
})

// [utest->dsn~ui-undo-conflicts~2]
describe('the decisions for an undo', () => {
  const property = { graph: EQ, subject: 'a', predicate: R }
  it('come from the conflicts of the service', async () => {
    vi.stubGlobal('fetch', vi.fn(async (path) => path.includes('branches') ? answer({ commit: 'h' }) : answer({ code: 'merge_conflict', conflicts: [property] }, 409)))
    expect(await undo.preview('/g', { branch: 'main', commit: 'c', choices: [] })).toEqual({ head: 'h', conflicts: [property] })
  })
  it('go to the service together with the earlier ones', () => {
    const first = undo.withDecisions([], [property, { graph: EQ, subject: 'b', predicate: null }], { [undo.keyOf(property)]: 'NOW', [undo.keyOf({ graph: EQ, subject: 'b' })]: 'BEFORE' })
    expect(first).toEqual([{ ...property, keep: 'NOW' }, { graph: EQ, subject: 'b', keep: 'BEFORE' }])
    // A decision about the complete data replaces the decisions about its parts.
    expect(undo.withDecisions(first, [{ graph: EQ }], { [EQ]: 'NOW' })).toEqual([{ graph: EQ, keep: 'NOW' }])
    expect(undo.withDecisions(first, [{ graph: EQ, subject: 'a' }], { [undo.keyOf({ graph: EQ, subject: 'a' })]: 'NOW' })).toEqual([first[1], { graph: EQ, subject: 'a', keep: 'NOW' }])
  })
  it('stay after a change of different data', async () => {
    const choices = [{ ...property, keep: 'NOW' }, { graph: EQ, subject: 'b', keep: 'NOW' }, { graph: ssh('10'), keep: 'NOW' }]
    const fact = (object, name, value) => ({ object: uri(object), graph: uri(EQ), property: uri(name), value })
    const asked = []
    vi.stubGlobal('fetch', async (path) => {
      asked.push(path)
      if (path.includes('/version/commits')) return answer(path.includes('commit=new') ? [{ graphs: [EQ] }] : [])
      const isNew = path.includes('commit=new')
      return answer({ results: { bindings: [fact('a', R, number(1)), fact('a', NAME, text(isNew ? 'x' : 'y')), ...isNew ? [] : [fact('b', NAME, text('x'))]] } })
    })
    expect(await undo.validChoices('/g', 'old', 'new', choices)).toEqual([choices[0], choices[2]])
    expect(await undo.validChoices('/g', 'old', 'new', [{ graph: EQ, subject: 'a', predicate: null }, { graph: EQ }])).toEqual([])
    // A decision about data that no new commit contains needs no query.
    asked.length = 0
    expect(await undo.validChoices('/g', 'old', 'new', [choices[2]])).toEqual([choices[2]])
    expect(asked).toHaveLength(2)
    asked.length = 0
    expect(await undo.validChoices('/g', 'old', 'new', [])).toEqual([])
    // A new load of the same version needs no request.
    expect(await undo.validChoices('/g', 'old', 'old', choices)).toBe(choices)
    expect(asked).toEqual([])
  })
  it('do not stay for data with blank nodes, because their names are different in each answer', async () => {
    const choices = [{ ...property, keep: 'NOW' }, { graph: EQ, subject: 'a', predicate: NAME, keep: 'NOW' }]
    const facts = [[R, { type: 'bnode', value: 'b0' }], [NAME, text('x')]].map(([name, value]) => ({ object: uri('a'), graph: uri(EQ), property: uri(name), value }))
    vi.stubGlobal('fetch', async (path) => answer(path.includes('/version/commits') ? [{ graphs: [EQ] }] : { results: { bindings: facts } }))
    expect(await undo.validChoices('/g', 'old', 'new', choices)).toEqual([choices[1]])
  })
  it('stay after a very large change, and small queries compare many objects', async () => {
    const choices = Array.from({ length: 450 }, (_, i) => ({ graph: EQ, subject: `o${i}`, predicate: R, keep: 'NOW' }))
    let queries = 0
    vi.stubGlobal('fetch', async (path, { body } = {}) => {
      if (path.includes('/version/commits')) return answer([{ graphs: [EQ], additions: 10_000_000 }])
      queries++
      return answer({ results: { bindings: [...body.matchAll(/<(o\d+)>/g)].map(([, name]) => ({ object: uri(name), graph: uri(EQ), property: uri(R), value: number(name === 'o7' && path.includes('new') ? 2 : 1) })) } })
    })
    expect((await undo.validChoices('/g', 'old', 'new', choices)).map(({ subject }) => subject)).toEqual(choices.map(({ subject }) => subject).filter((name) => name !== 'o7'))
    expect(queries).toBe(6)
    vi.stubGlobal('fetch', async (path) => path.includes('/version/commits') ? answer([{ graphs: [EQ] }]) : answer({}, 500))
    await expect(undo.validChoices('/g', 'old', 'new', choices)).rejects.toThrow('500')
  })
  it('disappear only with a message', () => {
    expect(undo.lostText(3, 3)).toBe('')
    expect(undo.lostText(3, 2)).toContain('1 decision of you. The preview asks for it again')
    expect(undo.lostText(3, 1)).toContain('2 decisions of you. The preview asks for them again')
    expect(undo.lostText(3, 0, false)).toContain('asks for all of them')
  })
  it('show the values from the two versions', async () => {
    const facts = { now: [[R, number(3)], [TYPE, uri(LINE)]], old: [[R, number(1.5)], [NAME, text('x')], [TYPE, uri(LINE)]] }
    vi.stubGlobal('fetch', async (path, { body }) => {
      const side = path.includes('now') ? 'now' : 'old'
      return answer({ results: { bindings: body.includes('COUNT') ? side === 'old' ? [{ graph: uri(ssh('10')), count: text('12') }] : [] : facts[side].map(([name, value]) => ({ object: uri('a'), graph: uri(EQ), property: uri(name), value })) } })
    })
    const sides = await undo.readSides({ base: '/g', now: 'now', before: 'old' }, [property, { graph: EQ, subject: 'a' }, { graph: EQ, subject: 'b' }, { graph: ssh('10') }])
    expect([...sides.values()].map(({ now, before }) => [now.count, before.count])).toEqual([[1, 1], [1, 2], [0, 0], [0, 12]])
    expect(sides.get(undo.keyOf(property)).before.values).toEqual([number(1.5)])
    expect(sides.get(undo.keyOf({ graph: EQ, subject: 'b' })).now.exists).toBe(false)
  })
})

// [utest->dsn~ui-undo-step~1]
describe('the undo of a step', () => {
  const step = (id, ...parents) => ({ id, parents })
  it('also undoes all later steps, but not the steps of a different branch', () => {
    // The step c merged the branch with the commit x.
    const steps = [step('d', 'c'), step('c', 'b', 'x'), step('x', 'saved'), step('b', 'saved')]
    const found = undo.stepsFrom(steps, 'd')
    expect([...found].map(([id, list]) => [id, list.map((item) => item.id).join('')])).toEqual([['d', 'd'], ['c', 'dc'], ['b', 'dcb']])
    expect(undo.stepsFrom([], 'saved').size).toBe(0)
  })
  it('contains the newest commit that the user sees', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => answer({ commits: ['b'] })))
    await undo.deleteSteps('/g', 'temporary-1', 'b', 'd')
    expect(fetch.mock.calls[0]).toMatchObject(['/g/version/branches/temporary-1/commits/b', { method: 'DELETE', headers: { 'If-Match': '"d"' } }])
  })
  // [utest->dsn~delete-steps~1]
  it('stays after the user adopts the result of a calculation', async () => {
    vi.stubGlobal('fetch', vi.fn(async (path) => answer({ contains: path.includes('branch=work') || path.includes('anyBranch=true') && isSaved })))
    let isSaved = true
    const reason = (from, target) => calculations.reasonAgainstAdopt('/g', { from, commit: 'c' }, target)
    expect(await reason('main', 'main')).toBe('')
    expect(fetch).not.toHaveBeenCalled()
    expect(await reason('temporary-1', 'temporary-1')).toContain('do not exist any more')
    // After a save, a usual branch contains the step.
    fetch.mockClear()
    expect(await reason('temporary-1', null)).toBe('')
    // The number of the branches is not important.
    expect(fetch).toHaveBeenCalledTimes(1)
    isSaved = false
    expect(await reason('temporary-1', null)).toContain('Calculate again')
  })
})

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { getSession, setSession } from '../../src/ui/lib/access.js'
import { questions, readConflicts, resolution } from '../../src/ui/lib/conflict.js'
import * as edit from '../../src/ui/lib/edit.js'
import { readClasses, withSubclasses } from '@cimnemom/cim'
import * as session from '../../src/ui/lib/session.js'

const CIM = 'http://iec.ch/TC57/CIM100#'
const XSD = 'http://www.w3.org/2001/XMLSchema#'
const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
const uri = (value) => ({ type: 'uri', value })
const literal = (value, more = {}) => ({ type: 'literal', value, ...more })
const row = (profile, name, parent, marks = '') => ({ graph: uri(`cgmes:schema:${profile}`), class: uri(CIM + name), ...(parent && { parent: uri(CIM + parent) }),
  concrete: literal(`${marks.includes('concrete')}`), described: literal(`${marks.includes('Description')}`) })
const classes = readClasses([row('EQ', 'IdentifiedObject'), row('EQ', 'Equipment', 'IdentifiedObject'), row('EQ', 'Breaker', 'Equipment', 'concrete'), row('EQ', 'ACLineSegment', 'Equipment', 'concrete'),
  row('EQ', 'Substation', 'IdentifiedObject', 'concrete'), row('SSH', 'Equipment', 'IdentifiedObject', 'concrete'), row('SSH', 'Breaker', 'Equipment', 'concrete Description')])
const M = 'http://iec.ch/TC57/1999/rdf-schema-extensions-19990926#M:'
const field = (profile, name, multiplicity, more) => ({ graph: uri(`cgmes:schema:${profile}`), property: uri(CIM + name), multiplicity: uri(M + multiplicity), ...more })
const primitive = (name) => ({ datatype: uri(CIM + name), isPrimitive: literal('true') })
const fields = edit.readFields([
  field('EQ', 'IdentifiedObject.name', '1..1', primitive('String')), field('EQ', 'IdentifiedObject.mRID', '1..1', primitive('String')),
  field('EQ', 'Breaker.ratedCurrent', '0..1', { datatype: uri(`${CIM}CurrentFlow`), isPrimitive: literal('false'), primitive: uri(`${CIM}Float`) }),
  field('EQ', 'Equipment.EquipmentContainer', '0..1', { range: uri(`${CIM}EquipmentContainer`), used: literal('Yes') }),
  field('EQ', 'Equipment.Terminals', '0..n', { range: uri(`${CIM}Terminal`), used: literal('No') }),
  field('EQ', 'Breaker.kind', '1', { range: uri(`${CIM}Kind`), isEnumeration: literal('true') }),
  field('SSH', 'IdentifiedObject.name', '1..1', primitive('String')), field('SSH', 'Switch.open', '1..1', primitive('Boolean'))])
const EQ = 'cgmes:model:EQ:north:20260101T000000Z'
const SSH = 'cgmes:model:SSH:north:20260101T000000Z'
const models = [{ graph: 'cgmes:model:EQ', data: EQ, mas: 'north' }, { graph: 'cgmes:model:SSH', data: SSH, mas: 'north' }, { graph: 'cgmes:model:SSH', data: 'cgmes:model:SSH:south:x', mas: 'south' }]
const fact = (graph, property, value) => ({ graph, property: property === TYPE ? TYPE : CIM + property, value })
const facts = [fact(EQ, TYPE, uri(`${CIM}Breaker`)), fact(EQ, 'IdentifiedObject.name', literal('B1')), fact(EQ, 'Breaker.ratedCurrent', literal('1.50', { datatype: `${XSD}float` })), fact(EQ, 'Old.value', literal('x')),
  fact(SSH, TYPE, uri(`${CIM}Breaker`)), fact(SSH, 'IdentifiedObject.name', literal('B1'))]
const form = (more = {}) => edit.sections({ type: `${CIM}Breaker`, home: EQ, models, facts, fields, classes, ...more })
const short = (changes) => changes.map((c) => `${c.isAdded ? 'A' : 'D'} ${c.graph.split(':')[2]} ${c.property.split('#')[1]} ${c.value.value.replace(CIM, '')}`)

// [utest->dsn~ui-form~2]
describe('the form', () => {
  it('has the fields of the schema', () => {
    const all = Object.fromEntries([...fields.get('EQ').values()].map((item) => [item.name, item]))
    expect(all['IdentifiedObject.name']).toMatchObject({ kind: 'value', datatype: `${XSD}string`, isRequired: true, isMany: false })
    expect(all['IdentifiedObject.mRID'].kind).toBe('fixed')
    expect(all['Breaker.ratedCurrent']).toMatchObject({ datatype: `${XSD}float`, isRequired: false })
    expect(all['Breaker.kind']).toMatchObject({ kind: 'choice', isRequired: true })
    expect(all['Equipment.EquipmentContainer'].kind).toBe('link')
    expect(all['Equipment.Terminals']).toBeUndefined()
  })
  it('shows each property one time and starts with the profile that creates the object', () => {
    const [eq, ssh, ...more] = form()
    expect(more).toEqual([])
    expect([eq.profile, eq.isHome, ssh.profile, ssh.fields.map(({ name }) => name)]).toEqual(['EQ', true, 'SSH', ['Switch.open']])
    // The schema does not know this property. The user sees it, but the form does not change it.
    expect(eq.fields.find(({ name }) => name === 'Old.value').kind).toBe('fixed')
  })
  it('uses the general class if a profile has no class for the object', () => {
    expect(edit.classIn(classes, `${CIM}ACLineSegment`, 'SSH')).toBe(`${CIM}Equipment`)
    expect(edit.classIn(classes, `${CIM}Substation`, 'SSH')).toBe('')
    expect(form({ type: `${CIM}ACLineSegment`, facts: [] }).map(({ profile, type }) => [profile, type])).toEqual([['EQ', `${CIM}ACLineSegment`], ['SSH', `${CIM}Equipment`]])
    expect(form({ type: `${CIM}Substation`, facts: [] })).toHaveLength(1)
  })
  it('has the properties of the general class', () => {
    expect(edit.classesOf(classes, `${CIM}ACLineSegment`)).toEqual([`${CIM}ACLineSegment`, `${CIM}Equipment`])
    expect(edit.fieldsQuery([`${CIM}ACLineSegment`, `${CIM}Equipment`])).toContain(`VALUES ?class { <${CIM}ACLineSegment> <${CIM}Equipment> }`)
  })
  it('proposes a graph for a new object only if there is one grid', () => {
    const common = { graph: 'cgmes:common:EQ', data: 'cgmes:common:EQ:a:x' }
    expect([[common, models[0]], [common], [models[0], { ...models[0], data: 'cgmes:model:EQ:south:x' }]].map(edit.defaultTarget)).toEqual([EQ, common.data, ''])
  })
  it('knows the classes that the user can create or select', () => {
    expect(edit.creatable(models, classes)).toEqual(['ACLineSegment', 'Breaker', 'Substation'].map((name) => CIM + name))
    expect(withSubclasses(classes, `${CIM}Equipment`).toSorted()).toEqual(['ACLineSegment', 'Breaker', 'Equipment'].map((name) => CIM + name))
  })
  it.each([['float', '1,5', false], ['float', '-1.5e3', true], ['integer', '1.5', false], ['boolean', 'yes', false], ['dateTime', '2026-01-01T00:00:00', false], ['dateTime', '2026-01-01T00:00:00Z', true],
    ['date', '2026-13-01', false], ['string', 'all', true]])('tests a value with the datatype %s: %s', (type, value, isCorrect) => {
    expect(edit.problemOf(value, XSD + type) === '').toBe(isCorrect)
  })
})

// [utest->dsn~ui-form-changes~3]
describe('the changes of a form', () => {
  const change = (entered, more) => edit.formChanges('urn:b', form(more), new Map(Object.entries(entered).map(([key, value]) => [key.replace(/^(\w+) /, (_, p) => `${p === 'EQ' ? EQ : SSH} ${CIM}`), value])), more?.facts ?? facts)
  it('are empty if the user changed nothing', () => {
    expect(change({ 'EQ IdentifiedObject.name': 'B1', 'EQ Breaker.ratedCurrent': '1.50' })).toEqual([])
  })
  it('go to the profile that creates the object, and to each copy of the old value', () => {
    expect(short(change({ 'EQ IdentifiedObject.name': 'B2' }))).toEqual(['D EQ IdentifiedObject.name B1', 'A EQ IdentifiedObject.name B2', 'D SSH IdentifiedObject.name B1', 'A SSH IdentifiedObject.name B2'])
  })
  it('do not change a different value in a different profile', () => {
    const other = facts.with(5, fact(SSH, 'IdentifiedObject.name', literal('other')))
    expect(short(change({ 'EQ IdentifiedObject.name': 'B2' }, { facts: other }))).toEqual(['D EQ IdentifiedObject.name B1', 'A EQ IdentifiedObject.name B2'])
  })
  it('contain the class if the graph did not contain the object', () => {
    const entered = { 'EQ IdentifiedObject.name': 'L', 'EQ Equipment.EquipmentContainer': ['urn:c'] }
    const more = { type: `${CIM}ACLineSegment`, facts: [] }
    expect(short(change(entered, more)).toSorted()).toEqual(['A EQ Equipment.EquipmentContainer urn:c', 'A EQ IdentifiedObject.name L', 'A EQ type ACLineSegment'])
    expect(short(change({ ...entered, 'SSH Switch.open': 'true' }, more)).filter((item) => item.includes('SSH'))).toEqual(['A SSH type Equipment', 'A SSH Switch.open true'])
  })
  it('become a safe SPARQL update', () => {
    const changes = change({ 'EQ Breaker.ratedCurrent': '2', 'EQ IdentifiedObject.name': 'a" } ; DROP ALL #' }).filter(({ graph }) => graph === EQ)
    const update = edit.updateOf(changes)
    expect(update).toContain('"1.50"^^n0:float').toContain('"2"^^n0:float').toContain(`PREFIX n0: <${XSD}>`).toContain('"a\\" } ; DROP ALL #"').toMatch(/^(PREFIX .*\n)+DELETE DATA \{[\s\S]*\} ;\nINSERT DATA \{/)
    expect(edit.updateOf(edit.inverse(edit.inverse(changes)))).toBe(update)
    expect(() => edit.updateOf([{ ...changes[0], value: { type: 'bnode', value: 'b0' } }])).toThrow('blank node')
  })
})

// [utest->dsn~ui-conflicts~3]
describe('a conflict', () => {
  const make = (kind, property, value) => ({ isAdded: kind === 'A', graph: EQ, subject: 'urn:b', property: property === 'type' ? TYPE : CIM + property, value: literal(value) })
  const apply = (state, changes) => {
    const result = new Set(state)
    for (const c of changes) {
      const key = `${c.property.split('#')[1]}=${c.value.value}`
      expect(result.has(key), `${c.isAdded ? 'add' : 'delete'} ${key}`).toBe(!c.isAdded)
      if (c.isAdded) result.add(key)
      else result.delete(key)
    }
    return result
  }
  const base = ['type=T', 'name=old', 'r=1', 'x=1', 'y=1']
  const mine = [make('D', 'name', 'old'), make('A', 'name', 'mine'), make('D', 'r', '1'), make('A', 'r', '2'), make('D', 'y', '1')]
  const theirs = [make('D', 'name', 'old'), make('A', 'name', 'theirs'), make('D', 'x', '1'), make('A', 'x', '3'), make('D', 'y', '1')]
  const conflict = (predicate) => ({ graph: EQ, subject: 'urn:b', predicate: predicate === 'type' ? TYPE : CIM + predicate })
  const solve = (own, other, conflicts, side) => {
    const { objects } = readConflicts(conflicts, own, other)
    const { first, second } = resolution(objects, Object.fromEntries(questions(objects).map((key) => [key, side])))
    const merged = apply(apply(base, own), first)
    // The first change makes the object equal to the other side. Thus the merge has no conflict.
    expect(merged).toEqual(apply(base, other))
    return [...apply(merged, second)].toSorted()
  }
  it('of a property keeps all other changes of the two sides', () => {
    expect(solve(mine, theirs, [conflict('name')], 'mine')).toEqual(['name=mine', 'r=2', 'type=T', 'x=3'])
    expect(solve(mine, theirs, [conflict('name')], 'theirs')).toEqual(['name=theirs', 'r=2', 'type=T', 'x=3'])
  })
  it('shows the values of the two sides', () => {
    const { objects } = readConflicts([conflict('name')], mine, theirs)
    expect(objects[0].properties[0]).toMatchObject({ before: [{ value: 'old' }], mine: [{ value: 'mine' }], theirs: [{ value: 'theirs' }] })
  })
  it('with a deleted object is one question for the complete object', () => {
    const deleted = [make('D', 'type', 'T'), make('D', 'name', 'old'), make('D', 'r', '1'), make('D', 'x', '1'), make('D', 'y', '1')]
    const conflicts = [conflict('name'), conflict('x')]
    expect(questions(readConflicts(conflicts, deleted, theirs).objects)).toEqual([`${EQ} urn:b`])
    expect(solve(deleted, theirs, conflicts, 'mine')).toEqual([])
    expect(solve(deleted, theirs, conflicts, 'theirs')).toEqual(['name=theirs', 'r=1', 'type=T', 'x=3'])
    expect(solve(mine, deleted, conflicts, 'theirs')).toEqual([])
    expect(solve(mine, deleted, conflicts, 'mine')).toEqual(['name=mine', 'r=2', 'type=T', 'x=1'])
  })
  it('with an object that one side deleted in more than one graph is one question for all of them', () => {
    const at = (graph, list) => list.map((change) => ({ ...change, graph }))
    const deleted = [make('D', 'type', 'T'), make('D', 'p', '1')]
    const own = [...at(EQ, [make('D', 'type', 'T'), make('D', 'name', 'old')]), ...at(SSH, deleted), ...at(`${SSH}2`, deleted), ...at(EQ, [{ ...make('A', 'name', 'x'), subject: 'urn:c' }])]
    const other = [...at(`${SSH}2`, [make('D', 'p', '1'), make('A', 'p', '2')]), ...at('cgmes:model:SVX:north:x', [make('A', 'q', '3')])]
    const conflicts = [{ graph: `${SSH}2`, subject: 'urn:b', predicate: `${CIM}p` }]
    const { objects } = readConflicts(conflicts, own, other)
    expect(objects).toMatchObject([{ graph: `${SSH}2`, graphs: [EQ, SSH, `${SSH}2`], deletedBy: 'mine' }])
    const [key] = questions(objects)
    const { first, second } = resolution(objects, { [key]: 'theirs' })
    // The object comes back in all graphs, and not only in the graph with the conflict.
    expect(short(first).toSorted()).toEqual(['A EQ type T', 'A EQ name old', 'A SSH type T', 'A SSH p 1', 'A SSH type T', 'A SSH p 2'].toSorted())
    expect(second).toEqual([])
    expect(short(resolution(objects, { [key]: 'mine' }).second).toSorted()).toEqual(short(first).map((text) => text.replace('A', 'D')).toSorted())
    // The other direction has the same rule.
    const [mirror] = readConflicts(conflicts, other, own).objects
    expect(mirror).toMatchObject({ graphs: [EQ, SSH, `${SSH}2`], deletedBy: 'theirs' })
    expect(short(resolution([mirror], { [mirror.key]: 'mine' }).second)).toEqual(expect.arrayContaining(['A EQ name old', 'A SSH p 2']))
  })
  it('in the information of a model has no question', () => {
    expect(readConflicts([{ graph: 'cgmes:model-info:EQ:north:x', subject: null, predicate: null }], [], [])).toEqual({ objects: [], others: ['cgmes:model-info:EQ:north:x'] })
  })
})

// [utest->dsn~ui-edit~1]
describe('the changes that the user did not save', () => {
  const storage = () => { const items = new Map(); return { getItem: (name) => items.get(name) ?? null, setItem: (name, value) => items.set(name, value) } }
  it('stay in the browser with the names of the branches', () => {
    const own = storage()
    const change = { dataset: 'g', branch: 'temporary-1', into: 'main' }
    session.rememberEdit(change, own)
    session.rememberEdit({ ...change, dataset: 'h' }, own)
    session.rememberEdit(change, own)
    expect(session.readEdits(own)).toHaveLength(2)
    session.forgetEdit('g', 'temporary-1', own)
    expect(session.readEdits(own).map(({ dataset }) => dataset)).toEqual(['h'])
    own.setItem('cimnemom.edits', '{"no":"list"}')
    expect(session.readEdits(own)).toEqual([])
  })
  // [utest->dsn~ui-own-edits~2]
  it('come from the service after a login, thus a different browser finds them', async () => {
    const own = storage()
    session.rememberEdit({ dataset: 'g', branch: 'temporary-of-another-user', into: 'main' }, own)
    session.rememberEdit({ dataset: 'h', branch: 'temporary-3', into: 'main' }, own)
    const fetch = vi.fn(async () => new Response(JSON.stringify([{ branch: 'temporary-2', into: 'work', author: 'anna' }])))
    vi.stubGlobal('fetch', fetch)
    // Without a login, the service does not know the user. The list of the browser stays.
    await session.syncEdits('g', undefined, own)
    expect(fetch).not.toHaveBeenCalled()
    setSession({ ...getSession(), login: true })
    await session.syncEdits('g', undefined, own)
    expect(fetch.mock.calls[0][0]).toBe('/g/version/edits')
    expect(session.readEdits(own).map(({ dataset, branch, into }) => [dataset, branch, into])).toEqual([['h', 'temporary-3', 'main'], ['g', 'temporary-2', 'work']])
    setSession(null)
    vi.unstubAllGlobals()
  })
  // [utest->dsn~ui-save-form~1]
  it('get a proposal for the name of the new branch', () => {
    const day = new Date(2026, 11, 7)
    const refs = [{ type: 'branch', name: 'mona-2026-12-07' }]
    expect(['mona', 'Mona Møller', 'Jörg', '', 'temporary-x', '-'].map((name) => session.proposeBranch(name, refs, day)))
      .toEqual(['mona-2026-12-07-2', 'Mona-M-ller-2026-12-07', 'Jorg-2026-12-07', 'changes-2026-12-07', 'changes-2026-12-07', 'changes-2026-12-07'])
  })
  it('are possible only for a branch', () => {
    expect(['', 'branch=work', 'branch=temporary-1', 'tag=v1', 'commit=1'].map((at) => session.branchOf({ at }))).toEqual(['main', 'work', null, null, null])
    expect(session.isEdit({ at: 'branch=temporary-1', into: 'main' })).toBe(true)
    expect(session.isEdit({ at: 'branch=work', into: 'main' })).toBe(false)
  })
  it('use a random identifier for a new object', () => {
    expect(session.newIdentifier()).toMatch(/^urn:uuid:[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/)
  })
})

// [utest->dsn~ui-edit~1]
describe('the temporary branch of an edit', () => {
  /** A small service that knows only branches. The member "problems" makes a request fail one time. */
  let branches, requests, problems
  beforeEach(() => {
    [branches, requests, problems] = [new Set(['main']), [], new Map()]
    const items = new Map()
    vi.stubGlobal('localStorage', { getItem: (name) => items.get(name) ?? null, setItem: (name, value) => items.set(name, value) })
    vi.stubGlobal('fetch', async (path, { method = 'GET', body } = {}) => {
      const name = decodeURIComponent(path.split('/version/branches/')[1] ?? '')
      requests.push([method, name, body ? JSON.parse(body) : undefined])
      const problem = problems.get(method)
      if (problem) { problems.delete(method); return problem }
      if (method === 'POST') { const made = `temporary-${requests.length}`; branches.add(made); return new Response(JSON.stringify({ name: made }), { status: 201 }) }
      if (!branches.has(name)) return new Response('{"code":"not_found","detail":"no branch"}', { status: 404 })
      if (method === 'DELETE') branches.delete(name)
      return method === 'DELETE' ? new Response(null, { status: 204 }) : new Response('{}')
    })
  })
  afterEach(() => vi.unstubAllGlobals())
  const methods = () => requests.map(([method]) => method)

  it('stays the same for a second edit of the same branch, thus no change is lost', async () => {
    const edit = await session.startEdit('g', 'main')
    expect(requests[0]).toEqual(['POST', '', { from: 'main', temporary: true, into: 'main' }])
    expect(await session.startEdit('g', 'main')).toEqual(edit)
    // An edit of a different branch or dataset is separate.
    expect((await session.startEdit('g', 'work')).branch).not.toBe(edit.branch)
    expect((await session.startEdit('h', 'main')).branch).not.toBe(edit.branch)
    expect(session.readEdits()).toHaveLength(3)
  })
  it('is new after the service deleted the old one', async () => {
    const old = await session.startEdit('g', 'main')
    branches.delete(old.branch)
    const next = await session.startEdit('g', 'main')
    expect(next.branch).not.toBe(old.branch)
    expect(session.readEdits()).toEqual([next])
  })
  it('is not lost if the service has a problem at this moment', async () => {
    const edit = await session.startEdit('g', 'main')
    problems.set('GET', new Response('', { status: 503 }))
    expect(await session.exists(edit)).toBe(true)
    expect(session.readEdits()).toEqual([edit])
  })
  it('stays in the list if the service cannot delete it', async () => {
    const edit = await session.startEdit('g', 'main')
    problems.set('DELETE', new Response('', { status: 503 }))
    await expect(session.discardEdit('g', edit.branch)).rejects.toThrow('503')
    expect(session.readEdits()).toEqual([edit])
    await session.discardEdit('g', edit.branch)
    expect([session.readEdits(), branches.has(edit.branch)]).toEqual([[], false])
  })
  // [utest->dsn~ui-combine-differences~2]
  it('can start at an earlier commit, and gets the changes before the user sees it', async () => {
    const filled = []
    const edit = await session.startEditAt('g', 'main', 'c1', async (name) => { filled.push([name, session.readEdits().length]) })
    expect(requests[0][2]).toEqual({ from: 'c1', temporary: true, into: 'main' })
    expect(filled).toEqual([[edit.branch, 0]])
    expect(session.readEdits()).toEqual([edit])
  })
  it('does not replace an edit that nobody saved', async () => {
    const edit = await session.startEdit('g', 'main')
    const fill = vi.fn()
    await expect(session.startEditAt('g', 'main', 'c1', fill)).rejects.toThrow('Save or discard them first')
    expect(fill).not.toHaveBeenCalled()
    expect(session.readEdits()).toEqual([edit])
    branches.delete(edit.branch)
    expect((await session.startEditAt('g', 'main', 'c1', fill)).branch).not.toBe(edit.branch)
  })
  it('does not stay on the server if its changes failed, and the user sees the first problem', async () => {
    const fail = async () => { throw new Error('The file is wrong.') }
    await expect(session.startEditAt('g', 'main', 'c1', fail)).rejects.toThrow('The file is wrong.')
    expect([methods(), [...branches], session.readEdits()]).toEqual([['POST', 'DELETE'], ['main'], []])
    problems.set('DELETE', new Response('', { status: 503 }))
    await expect(session.startEditAt('g', 'main', 'c1', fail)).rejects.toThrow('The file is wrong.')
  })
})

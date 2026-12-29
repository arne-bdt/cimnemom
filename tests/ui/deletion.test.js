import { afterEach, describe, expect, it, vi } from 'vitest'
import { setSession } from '../../src/ui/lib/access.js'
import { deletedText } from '../../src/ui/lib/changetable.js'
import { informationRule, sendChanges } from '../../src/ui/lib/changes.js'
import * as deletion from '../../src/ui/lib/deletion.js'
import { placeOf, timesOf } from '../../src/ui/lib/places.js'

const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
const LOAD = 'urn:uuid:60000000-0000-4000-8000-000000000001'
const time = (hour) => new Date(Date.UTC(2026, 0, 1, hour)).toISOString().replace('.000', '')
const nameOf = (profile, hour, mas = 'north') => `cgmes:model:${profile}:${mas}:${time(hour).replace(/[-:]/g, '')}`
/** One hour of data, or data for all times */
const entry = (profile, hour, { mas = 'north', result = false, isAlways = false } = {}) => ({ kind: 'grid', result, period: isAlways, applies: isAlways ? {} : { from: time(hour), until: time(hour + 1) },
  data: { data: nameOf(profile, hour, mas), mas, profile, scenarioTime: time(hour) } })
const EQ = entry('EQ', 0, { isAlways: true })
/** A study with one EQ for all times, and with one SSH for each hour */
const study = (hours) => [EQ, ...Array.from({ length: hours }, (_, hour) => entry('SSH', hour))]
const contextOf = (entries, hour = 0) => ({ commit: 'c1', models: entries.filter(({ data, period }) => period || data.scenarioTime === time(hour)).map(({ data }) => ({ data: data.data, mas: data.mas })) })
const page = (entries, content = 'SCENARIO') => ({ base: '/s', entries, commit: 'c1', session: { content } })

/** A service in which each of these graphs contains the class and two values of the load. */
function serve(graphs, more = {}) {
  const requests = []
  vi.stubGlobal('fetch', vi.fn(async (path, options = {}) => {
    requests.push({ path, ...options })
    const [part] = Object.keys(more).filter((key) => path.includes(key))
    if (part) return new Response(JSON.stringify(more[part]))
    const bindings = graphs.filter((graph) => options.body.includes(`GRAPH <${graph}>`)).map((graph) => ({ graph: { type: 'uri', value: graph }, objects: { type: 'literal', value: '1' }, values: { type: 'literal', value: '2' } }))
    return new Response(JSON.stringify({ results: { bindings } }))
  }))
  return requests
}
const others = (entries, { hour = 0, authorities = [], content } = {}) => deletion.readOthers(page(entries, content), contextOf(entries, hour), authorities, [LOAD])
afterEach(() => { vi.unstubAllGlobals(); setSession(null) })

// [utest->dsn~ui-study-deletion~2]
describe('the values at the other times of a study', () => {
  it.each([[1, 0, 0], [2, 2, 1], [168, 334, 167], [672, 1342, 671]])('for %i times are %i values at %i other times', async (hours, values, times) => {
    const entries = study(hours)
    serve(entries.map(({ data }) => data.data))
    const found = await others(entries, { hour: hours - 1 })
    expect(found).toMatchObject({ isStudy: true, values, times, locked: [] })
    expect(found.graphs).toHaveLength(times)
    expect(found.graphs).not.toContain(EQ.data.data)
    expect(deletion.messageEnd(found)).toBe(times ? `, with ${values.toLocaleString('en')} values of SSH at ${times} other time${times === 1 ? '' : 's'}` : '')
    expect(deletion.othersText(found)).toBe(!times ? 'The study has no more values of this object at other times.' : `It also deletes ${values.toLocaleString('en')} values of SSH at ${times} other time${times === 1 ? '' : 's'} of the study.`)
  })
  it('do not exist for a profile without times', async () => {
    const requests = serve([EQ.data.data])
    expect(await others([EQ])).toMatchObject({ isStudy: true, graphs: [], values: 0 })
    expect(requests).toEqual([])
  })
  it.each(['OFFICIAL', 'TEST', undefined])('stay in a dataset that is not a study (%s)', async (content) => {
    const entries = study(2)
    const requests = serve(entries.map(({ data }) => data.data))
    const found = await deletion.readOthers({ ...page(entries), session: { content } }, contextOf(entries), [], [LOAD])
    expect([found, requests, deletion.othersText(found)]).toEqual([deletion.NO_OTHERS, [], ''])
    expect(deletion.deletionRule([LOAD], found.graphs)).toBe('')
  })
  it('do not contain results, because these are then out of date', async () => {
    const entries = [...study(2), ...[0, 1].flatMap((hour) => [entry('SV', hour, { result: true }), entry('TP', hour, { result: true })])]
    serve(entries.map(({ data }) => data.data))
    const found = await others(entries)
    expect(found).toMatchObject({ graphs: [nameOf('SSH', 1)], hasResults: true })
    expect(deletion.othersText(found)).toMatch(/of SSH at 1 other time of the study\. The results of calculations stay at all times\. If they used these values, they are then out of date\.$/)
  })
  // [utest->dsn~ui-study-deletion~2]
  it('do not contain the results at the selected time', async () => {
    const entries = [...study(1), entry('SV', 0, { result: true }), entry('TP', 0)]
    serve(entries.map(({ data }) => data.data))
    const context = contextOf(entries)
    const models = context.models.map((item) => ({ ...item, graph: item.data.split(':').slice(0, 3).join(':'), result: item.data === nameOf('SV', 0) }))
    const found = await deletion.readOthers(page(entries), { ...context, models }, [], [LOAD])
    expect(found).toMatchObject({ graphs: [], hasResults: true })
    expect(deletion.othersText(found)).toBe('The study has no more values of this object at other times. The results of calculations stay at all times. If they used these values, they are then out of date.')
    const kept = deletion.keptResults({ content: 'SCENARIO' }, models)
    expect([...kept]).toEqual([nameOf('SV', 0)])
    const open = { report: { models }, graphs: models.map(({ graph }) => graph) }
    expect(deletion.withoutResults(open, kept).graphs).toEqual(['cgmes:model:EQ', 'cgmes:model:SSH', 'cgmes:model:TP'])
    // In a different dataset, the deletion changes the results as before.
    for (const session of [{ content: 'OFFICIAL' }, null]) expect(deletion.keptResults(session, models).size).toBe(0)
    expect(deletion.withoutResults(open, new Set())).toBe(open)
  })
  it('contain an input topology, and each profile has its own times', async () => {
    const entries = [...study(3), entry('TP', 0), entry('TP', 2)]
    serve(entries.map(({ data }) => data.data))
    expect(await others(entries)).toMatchObject({ values: 6, times: 2, profiles: ['SSH', 'TP'], hasResults: false })
  })
  it('have the same limit for the authorities as the context', () => {
    const entries = [...study(2), entry('SSH', 1, { mas: 'south' })]
    const inputs = (authorities) => deletion.otherData(entries, contextOf(entries).models, authorities).inputs.map(({ data }) => data.data)
    expect(inputs(['north'])).toEqual([nameOf('SSH', 1)])
    expect(inputs([])).toEqual([nameOf('SSH', 1), nameOf('SSH', 1, 'south')])
  })
  it('name the authority if there is more than one', async () => {
    const entries = [...study(2), entry('SSH', 1, { mas: 'south' })]
    serve(entries.map(({ data }) => data.data))
    const found = await others(entries)
    expect(deletion.othersText(found)).toBe('It also deletes 4 values of SSH of north, SSH of south at 1 other time of the study.')
    // The context already contains the second authority.
    const more = [...study(2), entry('SSH', 0, { mas: 'south' })]
    serve(study(2).map(({ data }) => data.data))
    expect(deletion.messageEnd(await others(more))).toBe(', with 2 values of SSH of north at 1 other time')
  })
  it('come from the commit of the context', async () => {
    const entries = study(2)
    const requests = serve(study(3).map(({ data }) => data.data), { '/s/models': study(3) })
    const found = await deletion.readOthers({ ...page(entries), commit: 'c0' }, contextOf(entries), [], [LOAD])
    expect(found.times).toBe(2)
    expect(requests.map(({ path }) => path)).toEqual(['/s/models?commit=c1', '/s/sparql?commit=c1'])
  })
  it('can stop the deletion with internal data', async () => {
    setSession({ login: true, rights: ['EDIT'], internalProfiles: ['SSH'], grants: [] })
    const entries = study(2)
    serve(entries.map(({ data }) => data.data))
    const found = await others(entries)
    expect(deletion.lockedText(found)).toContain('internal data at other times also contains it. SSH is an internal profile.')
    expect(deletion.lockedText(deletion.NO_OTHERS)).toBe('')
  })
  it('do not hide an error of one query', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => new Response('{"detail":"Too slow."}', { status: 503 })))
    await expect(others(study(2))).rejects.toThrow('Too slow.')
  })
})

// [utest->dsn~ui-study-deletion~2]
describe('the update for a deletion', () => {
  it('contains the values of the context and one rule for the other times', async () => {
    const requests = serve([], { '/update': { id: 'c2' } })
    const change = { isAdded: false, graph: EQ.data.data, subject: LOAD, property: TYPE, value: { type: 'uri', value: 'urn:load' } }
    await sendChanges('/s', 'edit', [change], { expected: 'c1', rule: deletion.deletionRule([LOAD], [nameOf('SSH', 1), nameOf('SSH', 2)]) })
    expect(requests).toHaveLength(1)
    expect(requests[0].headers['If-Match']).toBe('"c1"')
    expect(requests[0].headers.rule).toBeUndefined()
    expect(requests[0].body).toMatch(/DELETE DATA \{[^;]*;\s*DELETE \{ GRAPH \?graph \{ \?object \?property \?value \} \} WHERE/)
    expect(requests[0].body.match(/GRAPH <cgmes:model:SSH/g)).toHaveLength(2)
  })
})

// [utest->dsn~ui-study-deletion~2]
describe('a rejected deletion', () => {
  const entries = study(2)
  const rejected = (text, code = 'forbidden') => deletion.deletionProblem(Object.assign(new Error(text), { code }), entries)
  it('names the data that the user can read', () => {
    expect(rejected(`You do not have the permission DELETE for the graph ${nameOf('SSH', 1)}.`).message)
      .toMatch(/^Nothing was deleted\. You do not have the permission to delete all values of SSH of north at 2026-01-01 .* A model administrator can give it to you\.$/)
  })
  it('does not name other data', () => {
    expect(rejected('You do not have the permission DELETE for the graph cgmes:model:SSH:secret:x.').message).not.toMatch(/secret|SSH/)
  })
  it('keeps the message of a different error', () => {
    expect(rejected('The branch changed.', 'precondition_failed').message).toBe('The branch changed.')
    expect(rejected('You do not have the permission CREATE for the graph x.').message).toContain('CREATE')
  })
})

// [utest->dsn~ui-study-deletion~2]
describe('the text about deleted objects', () => {
  const deleted = (item, iri = LOAD, home = EQ.data.data) => ({ iri, graph: item.data.data, home, state: 'deleted',
    properties: [{ property: TYPE, before: [{}], after: [] }, { property: 'urn:p', before: [{}], after: [] }, { property: 'urn:q', before: [{}], after: [] }] })
  const textOf = (objects, entries) => deletedText(objects, new Map(entries.map(({ data }) => [data.data, placeOf(data.data, entries)])))
  it.each([[1, '2 values at 1 time'], [2, '4 values at 2 times'], [168, '336 values at 168 times']])('tells the values for %i times', (hours, text) => {
    const entries = study(hours)
    expect(textOf(entries.map((item) => deleted(item)), entries)).toBe(`1 object is deleted, with ${text} and 2 values for all times.`)
  })
  it('counts two objects, and not the values that disappear from an object that stays', () => {
    const entries = study(2)
    const other = LOAD.replace(/1$/, '2')
    expect(textOf([...entries.map((item) => deleted(item)), ...entries.map((item) => deleted(item, other))], entries)).toMatch(/^2 objects are deleted, with 8 values/)
    expect(textOf(entries.slice(1).map((item) => deleted(item)), entries)).toBe('')
  })
  it('does not count an object that moved to a different graph', () => {
    const entries = [EQ, entry('EQ', 1, { isAlways: true }), entry('EQ', 2, { isAlways: true })]
    const [first, second, third] = entries.map((item) => deleted(item))
    expect(textOf([first, second, third], entries)).toMatch(/^1 object is deleted/)
    expect(textOf([first, second, { ...third, state: 'new' }], entries)).toBe('')
  })
  it('is empty for one graph', () => expect(textOf([deleted(EQ)], [EQ])).toBe(''))
  it('counts only data with a time', () => {
    expect(timesOf([{ applies: {}, time: 'a' }, { applies: { from: 'b' }, time: 'b' }, { applies: { from: 'c', until: 'd' }, time: '' }, { applies: null, time: 'e' }, { applies: null, time: '' }])).toEqual(['c', 'e'])
  })
})

// [utest->dsn~ui-study-deletion~2]
describe('the information about data without an object', () => {
  const lost = { isAdded: false, graph: 'cgmes:model-info:SSH:north:x', subject: 'cgmes:model:SSH:north:x', property: 'urn:time', value: { type: 'literal', value: 'a"b', datatype: 'urn:t' } }
  const back = [{ isAdded: true, graph: 'cgmes:model:SSH:north:x', subject: LOAD, property: TYPE, value: { type: 'uri', value: 'urn:load' } }]
  it('comes back together with the objects', () => {
    const nested = [{ ...lost, property: 'urn:period', value: { type: 'bnode', value: 'B1' } }, { ...lost, subject: 'B1', property: 'urn:start', value: { type: 'uri', value: 'urn:s' } }]
    expect(informationRule(back, [lost, ...nested]).split('\n').map((line) => line.trim())).toEqual(['INSERT DATA {', 'GRAPH <cgmes:model-info:SSH:north:x> {', '<cgmes:model:SSH:north:x> <urn:time> "a\\"b"^^<urn:t> .',
      '<cgmes:model:SSH:north:x> <urn:period> _:B1 .', '_:B1 <urn:start> <urn:s> .', '}', '}'])
  })
  it('stays if the data still exists, or if the update brings back nothing', () => {
    // A new revision deletes one value and adds a different one.
    expect(informationRule(back, [lost, { ...lost, isAdded: true }])).toBe('')
    expect(informationRule([{ ...back[0], isAdded: false }], [lost])).toBe('')
    expect(informationRule(back.map((change) => ({ ...change, graph: 'cgmes:model:EQ:north:x' })), [lost])).toBe('')
  })
})

// [utest->dsn~ui-study-deletion~2]
describe('the values of a deleted object after a merge', () => {
  const [EQ1, SSH] = [EQ.data.data, (hour) => nameOf('SSH', hour)]
  const OTHER = LOAD.replace(/1$/, '2')
  const removal = (graph, iri = LOAD) => `D <${iri}> <${TYPE}> <urn:load> <${graph}> .`
  /**
   * A service with the common commit "c0" and the newest commits of the two branches.
   * @param contents for each commit: the graphs, with the objects that each of them contains
   * @param patches  the changes of the two branches since the common commit
   */
  function branches({ contents, patches, entries = study(4), heads = { edit: 'c1', main: 'c2' }, common = 'c0' }) {
    const requests = []
    vi.stubGlobal('fetch', vi.fn(async (path, options = {}) => {
      requests.push({ path, ...options })
      const url = new URL(path, 'http://x')
      const commit = url.searchParams.get('commit')
      const name = /\/version\/branches\/(\w+)/.exec(path)?.[1]
      if (name) return new Response(JSON.stringify({ commit: heads[name] }))
      if (path.includes('/version/changes')) {
        const text = patches[commit]
        return new Response(text === 'large' && !url.searchParams.has('graph') ? 'x'.repeat(17 * 1024 * 1024) : text === 'large' ? patches.small : text, { headers: { ETag: `"${commit}"`, 'SPARQL-VC-Bases': common } })
      }
      if (path.includes('/models')) return new Response(JSON.stringify(entries.filter(({ data }) => contents[commit][data.data])))
      if (!path.includes('/sparql')) return new Response(JSON.stringify({ id: 'c3' }))
      const asked = Object.entries(contents[commit]).map(([graph, objects]) => [graph, objects.filter((iri) => options.body.includes(`<${iri}>`))]).filter(([graph, objects]) => objects.length && options.body.includes(`GRAPH <${graph}>`))
      const bindings = options.body.includes('DISTINCT ?object WHERE') ? asked.flatMap(([, objects]) => objects.map((value) => ({ object: { value } })))
        : asked.map(([graph, objects]) => ({ graph: { value: graph }, objects: { value: `${objects.length}` }, values: { value: `${2 * objects.length}` } }))
      return new Response(JSON.stringify({ results: { bindings } }))
    }))
    return requests
  }
  const classes = new Map([['urn:load', new Map([['EQ', { concrete: true, described: false }], ['SSH', { concrete: true, described: true }]])]])
  const read = (content = 'SCENARIO') => deletion.readRests({ base: '/s', entries: study(4), session: { content }, schema: async () => classes }, { branch: 'edit', into: 'main' })
  const base = { [EQ1]: [LOAD, OTHER], [SSH(0)]: [LOAD, OTHER], [SSH(1)]: [LOAD, OTHER], [SSH(2)]: [OTHER] }
  const without = (contents) => Object.fromEntries(Object.entries(contents).map(([graph, objects]) => [graph, objects.filter((iri) => iri !== LOAD)]))
  const deleted = [EQ1, SSH(0), SSH(1)].map((graph) => removal(graph)).join('\n')

  it('are the new ones in the target branch, also in a new graph', async () => {
    branches({ contents: { c0: base, c1: without(base), c2: { ...base, [SSH(2)]: [LOAD, OTHER], [SSH(3)]: [LOAD, OTHER] } }, patches: { c1: deleted, c2: '' } })
    const found = await read()
    expect(found).toMatchObject({ objects: [LOAD], graphs: [SSH(2), SSH(3)], values: 4, times: 2, isBehind: true })
    expect(deletion.restsText(found)).toBe('4 values of SSH at 2 times')
  })
  it('are also the ones that the user added while somebody else deleted the object', async () => {
    branches({ contents: { c0: base, c1: { ...base, [SSH(3)]: [LOAD] }, c2: without(base) }, patches: { c1: '', c2: deleted } })
    expect(await read()).toMatchObject({ objects: [LOAD], graphs: [SSH(3)], values: 2 })
  })
  it('stay visible after the user combined the branches', async () => {
    branches({ contents: { c0: base, c1: { ...without(base), [SSH(3)]: [LOAD] } }, patches: { c1: deleted }, heads: { edit: 'c1', main: 'c0' } })
    expect(await read()).toMatchObject({ graphs: [SSH(3)], isBehind: false })
  })
  it('do not include a change of a present value, because the merge has a conflict', async () => {
    branches({ contents: { c0: base, c1: without(base), c2: base }, patches: { c1: deleted, c2: `A <${LOAD}> <urn:p> 5 <${SSH(1)}> .` } })
    expect(await read()).toMatchObject({ graphs: [], values: 0 })
  })
  it('do not exist for an object that only moved, or that a second graph also creates', async () => {
    const more = { ...base, [SSH(3)]: [LOAD] }
    const requests = branches({ contents: { c0: base, c1: base, c2: more }, patches: { c1: `${removal(EQ1)}\nA <${LOAD}> <${TYPE}> <urn:load> <${nameOf('EQ', 1)}> .`, c2: '' } })
    expect((await read()).graphs).toEqual([])
    expect(requests.some(({ path }) => path.includes('/sparql'))).toBe(false)
    branches({ contents: { c0: base, c1: base, c2: more }, patches: { c1: deleted, c2: '' } })
    expect((await read()).graphs).toEqual([])
  })
  it('are visible after a very large change, because the data for all times is small', async () => {
    const requests = branches({ contents: { c0: base, c1: without(base), c2: { ...base, [SSH(3)]: [LOAD] } }, patches: { c1: 'large', c2: '', small: removal(EQ1) } })
    expect(await read()).toMatchObject({ objects: [LOAD], graphs: [SSH(3)] })
    expect(requests.some(({ path }) => new URL(path, 'http://x').searchParams.getAll('graph').join() === EQ1)).toBe(true)
  })
  it('are not of interest in a dataset that is not a study', async () => {
    const requests = branches({ contents: {}, patches: {} })
    expect([await read('OFFICIAL'), requests]).toEqual([deletion.NO_RESTS, []])
  })
  it('disappear with a rule after the branch got the newest data', async () => {
    const rests = { ...deletion.NO_RESTS, objects: [LOAD], graphs: [SSH(3)], values: 2, times: 1, data: ['SSH'], isBehind: true }
    const requests = branches({ contents: {}, patches: {} })
    await deletion.deleteRests('/s', { branch: 'edit', into: 'main' }, rests, { author: 'anna' })
    expect(requests.map(({ path }) => path)).toEqual(['/s/version/merge', '/s/version/branches/edit', '/s/update?branch=edit'])
    expect(JSON.parse(requests[0].body)).toEqual({ into: 'edit', from: 'main' })
    expect(requests[2].headers).toMatchObject({ 'If-Match': '"c1"', 'SPARQL-VC-Message': encodeURIComponent('Delete 2 values of SSH at 1 time') })
    expect(requests[2].body).toContain(`GRAPH <${SSH(3)}>`)
  })
})

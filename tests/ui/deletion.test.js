import { afterEach, describe, expect, it, vi } from 'vitest'
import { setSession } from '../../src/ui/lib/access.js'
import { deletedText } from '../../src/ui/lib/changetable.js'
import { sendChanges } from '../../src/ui/lib/changes.js'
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
    const bindings = graphs.filter((graph) => options.body.includes(`GRAPH <${graph}>`)).map((graph) => ({ graph: { type: 'uri', value: graph }, values: { type: 'literal', value: '2' } }))
    return new Response(JSON.stringify({ results: { bindings } }))
  }))
  return requests
}
const others = (entries, { hour = 0, authorities = [], content } = {}) => deletion.readOthers(page(entries, content), contextOf(entries, hour), authorities, [LOAD])
afterEach(() => { vi.unstubAllGlobals(); setSession(null) })

// [utest->dsn~ui-study-deletion~1]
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
    expect(deletion.othersText(found)).toMatch(/of SSH at 1 other time of the study\. The results of calculations at other times stay, and they are then out of date\.$/)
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

// [utest->dsn~ui-study-deletion~1]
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

// [utest->dsn~ui-study-deletion~1]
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

// [utest->dsn~ui-study-deletion~1]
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
  it('is empty for one graph', () => expect(textOf([deleted(EQ)], [EQ])).toBe(''))
  it('counts only data with a time', () => {
    expect(timesOf([{ applies: {}, time: 'a' }, { applies: { from: 'b' }, time: 'b' }, { applies: { from: 'c', until: 'd' }, time: '' }, { applies: null, time: 'e' }, { applies: null, time: '' }])).toEqual(['c', 'e'])
  })
})

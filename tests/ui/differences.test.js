import { afterEach, expect, test, vi } from 'vitest'
import { hasSum, headersOf, isGroup, readDifferences, isSameState, missingTexts, namesOfStates, readOther, selectionOf, sortGroups, writeOther } from '../../src/ui/lib/differences.js'

const entry = (scenarioTime, mas = 'a') => ({ kind: 'grid', period: false, data: { scenarioTime, mas } })
const [T1, T2, T3] = [1, 2, 3].map((hour) => `2030-01-01T0${hour}:30:00Z`)
const here = { at: '', mas: [], scenarioTime: T2 }
const nothing = { at: '', scenarioTime: '', mas: [] }

// [utest->dsn~ui-differences~2]
test('the address contains the other state', () => {
  expect(readOther(writeOther({ at: 'branch=a&b', scenarioTime: T1, mas: ['x', 'y'] }))).toEqual({ at: 'branch=a&b', scenarioTime: T1, mas: ['x', 'y'] })
  expect(readOther('')).toEqual(nothing)
  expect(writeOther(nothing)).toBe('')
})
test('without a selection, the other state is the time before', () => {
  const entries = [T1, T2, T3].map((time) => entry(time))
  expect(selectionOf(here, nothing, entries)).toMatchObject({ at: '', scenarioTime: T1 })
  expect(selectionOf(here, { ...nothing, scenarioTime: T3 }, entries).scenarioTime).toBe(T3)
  // In a different version, the same time is the usual question.
  expect(selectionOf(here, { ...nothing, at: 'branch=work' }, entries)).toMatchObject({ at: 'branch=work', scenarioTime: T2 })
  expect(selectionOf(here, { ...nothing, at: 'branch=work' }, [entry(T3)]).scenarioTime).toBe(T3)
  expect(isSameState(here, selectionOf({ ...here, scenarioTime: T1 }, nothing, entries))).toBe(false)
  expect(isSameState({ ...here, scenarioTime: T1 }, selectionOf({ ...here, scenarioTime: T1 }, nothing, entries))).toBe(true)
})
test('the names contain only what is different', () => {
  const name = (at) => at.slice(7) || 'main'
  expect(namesOfStates({ ...here, at: 'branch=work' }, here, name, String)).toEqual(['work', 'main'])
  expect(namesOfStates({ ...here, mas: ['a'] }, { ...here, mas: ['b'] }, name, String)).toEqual(['a', 'b'])
})
test('a group tells what is different', () => {
  const group = (kind, graph, name) => ({ kind, graph, name })
  expect(sortGroups([group('VALUE', 'cgmes:model:SV', 'x#a'), group('VALUE', 'cgmes:model:SSH', 'x#b'), group('NEW', 'cgmes:model:SV', 'x#c')]).map(({ name }) => name)).toEqual(['x#c', 'x#b', 'x#a'])
  expect([hasSum({ sum: 1 }, { symbol: 'W' }), hasSum({ sum: 1 }, { symbol: 'V' }), hasSum({}, { symbol: 'W' })]).toEqual([true, false, false])
  expect(missingTexts([{ graph: 'cgmes:model:SV', state: 'MISSING' }, { graph: 'cgmes:model:EQ', state: 'SAME' }], 'this', 'that')).toEqual(['Only that contains data of SV.'])
})

afterEach(() => vi.unstubAllGlobals())
test('the page asks for one part of a group in the two states', async () => {
  vi.stubGlobal('fetch', vi.fn(async () => new Response('{"groups":[]}')))
  const other = { ...here, at: 'branch=a&b', scenarioTime: T1 }
  await readDifferences('/g', { selection: here, entries: [] }, { selection: other, entries: [] }, null, 0)
  await readDifferences('/g', { selection: here, entries: [] }, { selection: other, entries: [] }, { graph: 'cgmes:model:SV', kind: 'VALUE', name: 'x#a' }, 2)
  const [all, part] = fetch.mock.calls.map(([path]) => new URL(path, 'http://x').searchParams)
  expect([all.get('scenarioTime'), all.has('graph')]).toEqual([T2, false])
  // The other state is one value, and its own parameters do not mix with those of the page.
  expect(Object.fromEntries(new URLSearchParams(all.get('with')))).toEqual({ branch: 'a&b', scenarioTime: T1 })
  expect(['graph', 'kind', 'name', 'offset', 'limit'].map((name) => part.get(name))).toEqual(['cgmes:model:SV', 'VALUE', 'x#a', '200', '100'])
})
test('the address selects a group, and long names do not make the table wide', () => {
  const group = { graph: 'g', name: 't', kind: 'VALUE' }
  expect([isGroup(group, { graph: 'g', type: 't', mode: '' }), isGroup(group, { graph: 'g', type: 't', mode: 'NEW' }), isGroup(group, { graph: 'h', type: 't', mode: '' })]).toEqual([true, false, false])
  expect(headersOf('work', 'main')).toEqual(['work', 'main'])
  expect(headersOf('x'.repeat(31), 'main')).toEqual(['Other state', 'This state'])
})

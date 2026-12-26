import { expect, test } from 'vitest'
import { hasSum, isSameState, missingTexts, namesOfStates, readOther, selectionOf, sortGroups, writeOther } from '../../src/ui/lib/differences.js'

const entry = (scenarioTime, mas = 'a') => ({ kind: 'grid', period: false, data: { scenarioTime, mas } })
const [T1, T2, T3] = [1, 2, 3].map((hour) => `2030-01-01T0${hour}:30:00Z`)
const here = { at: '', mas: [], scenarioTime: T2 }
const nothing = { at: '', scenarioTime: '', mas: [] }

// [utest->dsn~ui-differences~1]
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

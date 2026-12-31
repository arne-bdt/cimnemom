import { readFileSync, readdirSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import { choicesOfTime } from '../../src/ui/lib/contextbar.js'
import { showClock } from '../../src/ui/lib/model.js'
import { lastTime, rememberTime, scenarioTimes, timeOfNow, withTime } from '../../src/ui/lib/times.js'

const at = (clock, day = '01') => `2026-03-${day}T${clock}:00Z`
const now = Date.parse(at('14:40'))
/** Data of a grid. Without a period, it has no time resolution. An empty period means all times. */
const entry = (mas, scenarioTime, applies = { from: scenarioTime, until: scenarioTime }, more = {}) => ({ kind: 'grid', period: false, applies, data: { mas, scenarioTime }, ...more })
const slot = (mas, time, from, until) => entry(mas, time, { from, until })
const selection = { at: '', mas: [], scenarioTime: '' }

// [utest->dsn~ui-scenario-time~1]
describe('the scenario time of a page', () => {
  it('is the time whose period contains the present moment', () => {
    const hours = ['12', '13', '14', '15'].map((hour) => slot('a', at(`${hour}:30`), at(`${hour}:00`), at(`${Number(hour) + 1}:00`)))
    expect(timeOfNow(hours, [], now)).toBe(at('14:30'))
    // The end is not a part of a period.
    expect([timeOfNow(hours, [], Date.parse(at('15:00'))), timeOfNow(hours, [], Date.parse(at('16:00')))]).toEqual([at('15:30'), ''])
    // The time in the middle of the hour starts later, but its period contains this moment.
    expect(timeOfNow(hours, [], Date.parse(at('14:05')))).toBe(at('14:30'))
  })
  it('uses the shortest period, and no data for all times', () => {
    const entries = [slot('a', at('00:00'), at('00:00'), at('00:00', '02')), slot('a', at('14:30'), at('14:30'), at('14:45')), entry('a', at('10:00'), {}, { period: true })]
    expect(timeOfNow(entries, [], now)).toBe(at('14:30'))
    expect(timeOfNow(entries.slice(0, 1), [], now)).toBe(at('00:00'))
    expect(timeOfNow(entries.slice(2), [], now)).toBe('')
  })
  it('is for the hour of a time without a time resolution, and the last time that started applies', () => {
    const quarters = ['14:00', '14:15', '14:30', '14:45', '15:00'].map((clock) => entry('a', at(clock)))
    expect(timeOfNow(quarters, [], now)).toBe(at('14:30'))
    expect(timeOfNow(quarters.slice(3), [], now)).toBe(at('14:45'))
    expect(timeOfNow([entry('a', at('13:59'))], [], now)).toBe('')
  })
  it('is without data for now the last time of the user, and at the first visit the first time', () => {
    const entries = [entry('a', at('10:30')), entry('a', at('08:30')), entry('a', at('09:30')), entry('b', at('20:30'))]
    const timeWith = (data, wanted = selection, moment = now) => withTime(wanted, { entries, ...data }, moment).scenarioTime
    expect(timeWith({})).toBe(at('08:30'))
    expect(timeWith({ lastTime: at('10:30') })).toBe(at('10:30'))
    // The time disappeared from the dataset, or the selected authority does not have it.
    expect([timeWith({ lastTime: at('11:30') }), timeWith({ lastTime: at('20:30') }, { ...selection, mas: ['a'] })]).toEqual([at('08:30'), at('08:30')])
    expect(timeWith({ lastTime: at('10:30') }, selection, Date.parse(at('09:10')))).toBe(at('09:30'))
    // The time of an address always stays.
    expect(timeWith({}, { ...selection, scenarioTime: at('23:30') })).toBe(at('23:30'))
    expect(withTime(selection, { entries: [] }).scenarioTime).toBe('')
  })
  it('comes from data with a period only if there is no other data', () => {
    const period = entry('a', at('12:00'), { from: at('12:00'), until: at('18:00') }, { period: true })
    const always = entry('a', at('01:00'), {}, { period: true })
    expect(scenarioTimes([period, always, entry('a', at('13:00'))])).toEqual([at('13:00')])
    expect(scenarioTimes([period, always])).toEqual([at('12:00')])
    expect(scenarioTimes([always])).toEqual([at('01:00')])
    expect(timeOfNow([period, always], [], now)).toBe(at('12:00'))
  })
  it('has the name "Now" in the selection, with the real time, and an unknown time stays visible', () => {
    const entries = ['13:30', '14:30', '15:30'].map((clock) => entry('a', at(clock)))
    const list = (wanted, moment) => choicesOfTime(entries, { ...selection, ...wanted }, moment)
    expect(list({}, now)[0]).toEqual({ time: at('14:30'), text: `Now (${showClock(at('14:30'))})` })
    expect(list({}, now).map(({ time }) => time)).toEqual([at('14:30'), at('13:30'), at('15:30')])
    expect(list({ scenarioTime: at('01:00') }, 0).map(({ time }) => time)).toEqual([at('01:00'), at('13:30'), at('14:30'), at('15:30')])
    expect(JSON.stringify([list({}, now), list({}, 0)])).not.toMatch(/newest|automatic/i)
  })
  it('belongs to a user and a dataset in the memory of the browser', () => {
    const values = new Map()
    const storage = { getItem: (key) => values.get(key) ?? null, setItem: (key, value) => values.set(key, value) }
    rememberTime('grid', 'ann', 't1', ['grid', 'other'], storage)
    rememberTime('other', 'ann', 't2', ['grid', 'other'], storage)
    rememberTime('grid', null, 't3', ['grid', 'other'], storage)
    expect([lastTime('grid', 'ann', storage), lastTime('other', 'ann', storage), lastTime('grid', null, storage), lastTime('grid', 'bob', storage)]).toEqual(['t1', 't2', 't3', ''])
    rememberTime('other', 'ann', 't4', ['other'], storage)
    expect(lastTime('grid', 'ann', storage)).toBe('')
    values.set('cimnemom.times', '{')
    expect([lastTime('grid', 'ann', storage), lastTime('grid', 'ann', null)]).toEqual(['', ''])
  })
})

// [utest->dsn~ui-scenario-time~1]
it('no page makes the parameters of a context itself', () => {
  const files = ['pages', 'parts'].flatMap((folder) => readdirSync(`src/ui/${folder}`).filter((name) => name.endsWith('.svelte')).map((name) => `src/ui/${folder}/${name}`))
  expect(files.length).toBeGreaterThan(50)
  expect(files.filter((file) => /\[\s*'scenarioTime'|(set|append)\('scenarioTime'|scenarioTime=/.test(readFileSync(file, 'utf8')))).toEqual([])
})

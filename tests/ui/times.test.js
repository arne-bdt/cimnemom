import { readFileSync, readdirSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import { authoritiesText, choicesOfTime, textsNearNow } from '../../src/ui/lib/contextbar.js'
import { contextParameters, showClock, showTime } from '../../src/ui/lib/model.js'
import { authoritiesAt, contextOfPage, contextOfPeriod, lastTime, nearestTime, rememberTime, scenarioTimes, timeOfNow, withTime } from '../../src/ui/lib/times.js'

const at = (clock, day = '01') => `2026-03-${day}T${clock}:00Z`
const now = Date.parse(at('14:40'))
/** Data of a grid. Without a period, it has no time resolution. An empty period means all times. */
const entry = (mas, scenarioTime, applies = { from: scenarioTime, until: scenarioTime }, more = {}) => ({ kind: 'grid', period: false, applies, data: { mas, scenarioTime }, ...more })
const slot = (mas, time, from, until) => entry(mas, time, { from, until })
const selection = { at: '', mas: [], scenarioTime: '' }

// [utest->dsn~ui-scenario-time~2]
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
  it('is not a time with data that does not apply now', () => {
    const more = (entry, profile) => ({ ...entry, data: { ...entry.data, profile } })
    const ssh = ['00', '01', '09'].map((hour) => more(slot('a', at(`${hour}:30`), at(`${hour}:00`), at(`${hour.slice(0, 1)}${Number(hour.slice(1)) + 1}:00`.replace('010', '10'))), 'SSH'))
    ssh[2].applies.until = at('10:00')
    const entries = [more(slot('a', at('00:00'), at('00:00'), at('00:00', '02')), 'EQ'), ...ssh]
    // At midnight, the service adds the SSH of the first hour to the EQ of the day.
    expect(timeOfNow(entries, [], now)).toBe('')
    expect(withTime(selection, { entries, lastTime: at('09:30') }, now).scenarioTime).toBe(at('09:30'))
    expect(timeOfNow(entries, [], Date.parse(at('09:50')))).toBe(at('09:30'))
    expect(timeOfNow(entries.slice(0, 1), [], now)).toBe(at('00:00'))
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
  it('has a date if the clock alone is not clear', () => {
    const days = ['14', '15', '16'].map((day) => slot('a', at('00:00', day), at('00:00', day), at('00:00', `${Number(day) + 1}`)))
    expect(choicesOfTime(days, selection, Date.parse(at('08:00', '16')))[0]).toEqual({ time: at('00:00', '16'), text: `Now (${showTime(at('00:00', '16'))})` })
    const texts = (one, other, isLong, moment) => textsNearNow([one, other], isLong, Date.parse(moment))
    expect(texts(at('00:00', '16'), at('00:00', '15'), true, at('00:01', '16'))).toEqual([at('00:00', '16'), at('00:00', '15')].map((time) => showTime(time)))
    // A page with hours that stays open for one day
    expect(texts(at('14:30', '16'), at('14:30', '15'), false, at('14:31', '16'))).toEqual([at('14:30', '16'), at('14:30', '15')].map((time) => showTime(time)))
    expect(texts(at('15:30'), at('14:30'), false, at('15:01'))).toEqual([at('15:30'), at('14:30')].map((time) => showClock(time)))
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

// [utest->dsn~ui-absent-authorities~2]
describe('the authorities without data at a time', () => {
  const entries = [entry('a', at('08:30')), entry('b', at('09:30')), entry('b', at('12:30')), entry('c', at('00:00'), {}, { period: true })]
  it('have their nearest time', () => {
    expect(authoritiesAt(entries, { mas: [], scenarioTime: at('08:30') })).toEqual({ all: ['a', 'b', 'c'], absent: [{ mas: 'b', time: at('09:30') }] })
    expect(authoritiesAt(entries, { mas: ['b'], scenarioTime: at('12:30') }).absent).toEqual([])
    expect(nearestTime([at('10:00'), at('08:00'), at('12:30')], at('09:00'))).toBe(at('08:00'))
  })
  it('follow the periods of the service, without their end', () => {
    const day = [slot('a', at('06:00'), at('06:00'), at('06:00', '02')), entry('b', at('07:00'), { from: at('07:00') })]
    const absent = (time) => authoritiesAt(day, { mas: [], scenarioTime: time }).absent.map(({ mas }) => mas)
    expect([at('05:00'), at('06:00'), at('07:00'), at('06:00', '02')].map(absent)).toEqual([['a', 'b'], ['b'], [], ['a']])
  })
  it('are in the text of the bar, but only if there are some', () => {
    const text = (mas, scenarioTime) => authoritiesText({ mas, scenarioTime }, entries)
    expect(text([], at('08:30'))).toBe('All (2 of 3 have data at this time)')
    expect(authoritiesText({ mas: [], scenarioTime: at('08:30') }, entries.slice(0, 3))).toBe('All (1 of 2 has data at this time)')
    expect([text(['a'], at('08:30')), text(['a', 'c'], at('08:30')), text(['b'], at('08:30')), text(['a', 'b'], at('08:30')), text(['a', 'b', 'c'], at('09:30'))]).toEqual(['a', 'a, c', 'b (no data)', '2 selected (1 of 2 has data at this time)', '3 selected (2 of 3 have data at this time)'])
  })
  it('are not in a request, because the service rejects them', () => {
    const wanted = { ...selection, mas: ['a', 'b', 'unknown'], scenarioTime: at('08:30') }
    expect(contextOfPage(wanted, { at: '', entries }).mas).toEqual(['a', 'unknown'])
    // If nobody has data, the request does not become a request for all authorities. The entries of a different version tell nothing.
    expect(contextOfPage({ ...wanted, mas: ['b'] }, { at: '', entries }).mas).toEqual(['b'])
    expect(contextOfPage(wanted, { at: 'branch=x', entries }).mas).toEqual(wanted.mas)
  })
  it('are in a request about a period if they have data at one of its times', () => {
    const [data, wanted] = [{ at: '', entries: entries.slice(0, 3) }, { ...selection, mas: ['a', 'b'], scenarioTime: at('08:30') }]
    const authoritiesOf = (...times) => contextParameters(wanted, data, times).getAll('mas')
    expect([authoritiesOf(), authoritiesOf(at('08:30'), at('09:30')), authoritiesOf(at('08:30'), at('12:30'))]).toEqual([['a'], ['a', 'b'], ['a', 'b']])
    expect(contextOfPeriod(wanted, data, [at('09:30'), at('12:30')])).toEqual({ context: { ...wanted, mas: ['b'] }, absent: ['a'] })
    expect(contextOfPeriod({ ...wanted, mas: [] }, data, [at('09:30'), at('12:30')])).toEqual({ context: { ...wanted, mas: [] }, absent: ['a'] })
  })
})

// [utest->dsn~ui-scenario-time~2]
it('no page makes the parameters of a context itself', () => {
  const files = ['pages', 'parts'].flatMap((folder) => readdirSync(`src/ui/${folder}`).filter((name) => name.endsWith('.svelte')).map((name) => `src/ui/${folder}/${name}`))
  expect(files.length).toBeGreaterThan(50)
  expect(files.filter((file) => /\[\s*'scenarioTime'|(set|append)\('scenarioTime'|scenarioTime=/.test(readFileSync(file, 'utf8')))).toEqual([])
})

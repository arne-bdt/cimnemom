import assert from 'node:assert/strict'
import { readFileSync, readdirSync } from 'node:fs'
import test from 'node:test'
import { changedValues, changesAt, countOf, marksAt, proposal, timeOf } from './changes.js'
import { readable, unitName, valueName } from './names.js'
import { sortTypes } from './symbols.js'
import { checkName, en, errorText, fill, findingText, moment, period, text } from './texts.js'
import { dayOf, stepAt, steps, timesIn } from './times.js'

process.env.TZ = 'Europe/Stockholm'

test('a name is readable', () => {
  assert.equal(readable('ACLineSegment'), 'AC line segment')
  assert.equal(readable('Equipment.normallyInService'), 'Normally in service')
  assert.equal(readable('IdentifiedObject.mRID'), 'mRID')
  assert.deepEqual(['ACLineSegment.r', 'ACLineSegment.bch', 'RotatingMachine.p', 'Switch.open', 'RotatingMachine.ratedS'].map(readable), ['r', 'bch', 'p', 'Open', 'Rated S'])
  assert.deepEqual(['MVAr', 'ohm', null].map(unitName), ['Mvar', 'Ω', ''])
  assert.deepEqual([{ text: '-4.2' }, { text: 'true' }, { text: 'Kind.generatorOrCondenser', object: 'http://iec.ch#Kind.generatorOrCondenser' }, { text: 'ST3.T1', object: 'urn:uuid:1' }].map((value) => valueName(value)), ['−4.2', 'yes', 'Generator or condenser', 'ST3.T1'])
})

test('equipment comes before the other types', () => {
  const { equipment, others } = sortTypes(['Terminal', 'Breaker', 'BaseVoltage', 'Substation'].map((type) => ({ type, count: 1 })))
  assert.deepEqual([equipment, others].map((list) => list.map(({ type }) => type)), [['Substation', 'Breaker'], ['BaseVoltage', 'Terminal']])
})

test('a study has one step for each difference in its data', () => {
  const entry = (profile, from, until, authority = 'a') => ({ part: { authority, profile }, from: `2031-05-01T${from}:00Z`, until: `2031-05-01T${until}:00Z` })
  const study = { from: '2031-05-01T00:00:00Z', until: '2031-05-01T20:00:00Z', entries: [entry('EQ', '00:00', '20:00'), entry('EQ', '00:00', '20:00', 'schema'), entry('SSH', '12:00', '13:00'), entry('SSH', '13:00', '14:00')] }
  const list = steps(study)
  assert.deepEqual(list.map(({ from, missing }) => `${from.slice(11, 13)} ${missing}`), ['00 SSH', '12 ', '13 ', '14 SSH'])
  assert.equal(stepAt(list, undefined), list[1])
  assert.equal(stepAt(list, '2031-05-01T15:00:00Z'), list[3])
  assert.equal(steps({ ...study, entries: [] }).length, 1)
})

test('the files propose the day of a new study', () => {
  const times = timesIn('<md:Model.scenarioTime>2031-05-01T12:30:00Z</md:Model.scenarioTime><md:Model.created>2030-01-01T00:00:00Z</md:Model.created>')
  assert.deepEqual(times, ['2031-05-01T12:30:00Z'])
  const { from, until } = dayOf([...times, 'wrong'])
  assert.deepEqual([from.toISOString(), until.toISOString()], ['2031-04-30T22:00:00.000Z', '2031-05-01T22:00:00.000Z'])
})

const PART = { authority: 'a', profile: 'SSH' }
const PERIOD = { from: '2031-05-01T12:00:00Z', until: '2031-05-01T13:00:00Z' }
const property = (name, before, after) => ({ property: { id: `#${name}`, name, unit: null }, before: [{ text: before, object: null }], after: [{ text: after, object: null }] })
const preview = { conflicts: [], checks: [], changes: [{ part: PART, ...PERIOD, kind: 'changed', statements: 2, more: 0, objects: [{ object: { id: 'b', name: 'Breaker 1', type: 'Breaker' }, kind: 'changed', properties: [property('Switch.open', 'false', 'true')] }] }] }

test('a preview gives the changed values and a text', () => {
  assert.equal(changedValues(preview).length, 1)
  assert.equal(countOf(preview), 1)
  assert.equal(countOf({ changes: [{ part: PART, kind: 'new', objects: [], more: 0 }], conflicts: [{}] }), 2)
  assert.equal(countOf(null), 0)
  assert.equal(timeOf({ changes: [{ from: '2031-05-01T00:00:00Z', until: '2031-05-02T00:00:00Z' }, PERIOD] }), PERIOD.from)
  assert.equal(timeOf(null), undefined)
  assert.equal(proposal(preview), 'Breaker 1: Open no → yes')
  const now = changesAt(preview, PERIOD.from)
  assert.deepEqual(now.before(PART, 'b', '#Switch.open'), [{ text: 'false', object: null }])
  assert.ok(now.objects.has('b'))
  assert.equal(changesAt(preview, PERIOD.until).objects.size, 0)
  const names = [...'12345'].map((name) => ({ object: { id: name, name }, kind: 'changed', properties: [property('Switch.open', 'false', 'true')] }))
  assert.equal(proposal({ changes: [{ ...preview.changes[0], objects: names }] }), '1, 2, 3 + 2')
})

test('a finding marks its objects only at its time', () => {
  const found = { checks: [{ check: 'example/voltage', required: true, findings: [{ code: 'high', values: {}, ...PERIOD, objects: [{ id: 'b' }] }] }] }
  assert.deepEqual(marksAt(found, PERIOD.from).map(({ object, finding }) => [object, finding.check, finding.required]), [['b', 'example/voltage', true]])
  assert.deepEqual(marksAt(found, PERIOD.until), [])
  assert.deepEqual(marksAt(null, PERIOD.from), [])
})

test('a time uses the time zone of the user', () => {
  assert.equal(period(PERIOD.from, PERIOD.until), '1 May 2031, 14:00–15:00')
  assert.equal(period('2031-04-30T22:00:00Z', '2031-05-02T22:00:00Z'), '1 May 2031 – 2 May 2031')
  assert.equal(moment(PERIOD.from, new Date('2031-05-01T20:00:00Z')), '14:00')
  assert.equal(moment(PERIOD.from, new Date('2031-05-02T20:00:00Z')), '1 May 2031, 14:00')
})

test('a sentence contains its values', () => {
  assert.equal(text('change.count', { count: 1 }), '1 unsaved change')
  assert.equal(text('change.count', { count: 2 }), '2 unsaved changes')
  assert.equal(fill('{a} {b}', { a: 1 }), '1 {b}')
  assert.equal(errorText({ code: 'not-xml', values: { file: 'EQ.xml' } }), 'EQ.xml: The file is not correct XML.')
  assert.equal(errorText({ code: 'new-code' }), text('error.internal'))
  const components = [{ name: 'example', texts: { en: { voltage: 'voltage', high: 'More than {limit} kV.' } } }]
  assert.equal(findingText('example/voltage', { code: 'high', values: { limit: 420 } }, components), 'More than 420 kV.')
  assert.equal(findingText('example/voltage', { code: 'low', values: {} }, components), 'example/voltage tells: low')
  assert.equal(checkName('example/voltage', components), 'voltage')
  assert.equal(findingText('example/voltage', { code: 'check-failed', values: {} }, components), 'The check voltage did not operate.')
  assert.equal(findingText('other/check', { code: 'check-failed', values: {} }, components), 'The check other/check did not operate.')
})

test('the pages use no words of the software, and all their sentences are in the catalogue', () => {
  const sentences = Object.values(en).flatMap((entry) => typeof entry === 'string' ? entry : Object.values(entry))
  for (const sentence of sentences) assert.doesNotMatch(sentence, /\b(draft|version|branch|commit|merge|graph|dataset|triple)s?\b/i)
  const source = new URL('../', import.meta.url)
  const pages = readdirSync(source, { recursive: true }).filter((name) => name.endsWith('.svelte'))
  assert.ok(pages.length > 10)
  for (const name of pages) {
    const page = readFileSync(new URL(name, source), 'utf8')
    for (const [, key] of page.matchAll(/text\('([\w.-]+)'/g)) assert.ok(key in en, `${name}: ${key}`)
    const shown = page.replace(/<(script|style)[\s\S]*?<\/\1>|<!--[\s\S]*?-->/g, '').replaceAll('cimnemom', '')
    // A text between two tags without an expression
    assert.deepEqual([...shown.matchAll(/>([^<>{}]*[a-z]{2}[^<>{}]*)</gi)].map(([, words]) => words), [], name)
  }
})

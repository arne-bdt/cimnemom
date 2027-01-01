import assert from 'node:assert/strict'
import { readFileSync, readdirSync } from 'node:fs'
import test from 'node:test'
import { changedValues, changesAt, countOf, proposal, timeOf } from './changes.js'
import { isInterrupted, layout, readGrid } from './grid.js'
import { readable, unitName, valueName } from './names.js'
import { sortTypes } from './symbols.js'
import { en, errorText, fill, findingText, moment, period, text } from './texts.js'
import { dayOf, stepAt, steps, timesIn } from './times.js'

process.env.TZ = 'Europe/Stockholm'

/** Two substations with a line, and a breaker and a disconnector at each end: busbar – disconnector – breaker – line */
function grid(open = [], more = {}) {
  const values = { 'Terminal.ConductingEquipment': {}, 'Terminal.ConnectivityNode': {}, 'ConnectivityNode.ConnectivityNodeContainer': {}, 'VoltageLevel.Substation': { levelA: 'A', levelB: 'B' }, 'Switch.normalOpen': {}, 'Switch.open': {}, 'IdentifiedObject.name': { line: 'Line 1', breakerA: 'Breaker of A' }, ...more }
  const connect = (equipment, ...nodes) => nodes.forEach((node, i) => {
    values['Terminal.ConductingEquipment'][`${equipment}${i}`] = equipment
    values['Terminal.ConnectivityNode'][`${equipment}${i}`] = node
    values['ConnectivityNode.ConnectivityNodeContainer'][node] = `level${node[0]}`
  })
  for (const side of ['A', 'B']) {
    connect(`busbar${side}`, `${side}1`)
    connect(`disconnector${side}`, `${side}1`, `${side}2`)
    connect(`breaker${side}`, `${side}2`, `${side}3`)
    for (const type of ['disconnector', 'breaker']) values['Switch.normalOpen'][type + side] = 'false'
  }
  connect('line', 'A3', 'B3')
  open.forEach((id) => { values['Switch.open'][id] = 'true' })
  return readGrid([{ id: 'A', name: 'Substation A' }, { id: 'B', name: 'Substation B' }], values)
}

test('a line goes from substation to substation, with the first switch at each end', () => {
  const { places, lines } = grid()
  assert.deepEqual(places.map(({ id }) => id), ['A', 'B'])
  assert.equal(lines.length, 1)
  assert.deepEqual(lines[0], { id: 'line', name: 'Line 1', isOut: false, ends: [{ place: 'A', isOpen: false, switch: { id: 'breakerA', name: 'Breaker of A' } }, { place: 'B', isOpen: false, switch: { id: 'breakerB', name: '' } }] })
  assert.equal(isInterrupted(lines[0]), false)
})

test('an open switch interrupts its end of the line', () => {
  const [{ ends, ...line }] = grid(['disconnectorA']).lines
  assert.deepEqual(ends.map(({ isOpen }) => isOpen), [true, false])
  assert.equal(ends[0].switch.id, 'disconnectorA')
  assert.equal(isInterrupted({ ends, ...line }), true)
  assert.equal(isInterrupted(grid([], { 'Equipment.inService': { line: 'false' } }).lines[0]), true)
  assert.equal(isInterrupted(grid([], { 'ACDCTerminal.connected': { line0: 'false' } }).lines[0]), true)
  assert.equal(grid([], { 'Equipment.inService': { breakerB: 'false' } }).lines[0].ends[1].isOpen, true)
})

test('the drawing is stable, and close places are neighbours', () => {
  const places = [...'ABCD'].map((id) => ({ id }))
  const line = (from, to) => ({ ends: [{ place: from }, { place: to }] })
  const chain = { places, lines: [line('A', 'B'), line('B', 'C'), line('C', 'D')] }
  const found = layout(chain)
  assert.deepEqual(found, layout(chain))
  for (const { x, y } of found.values()) assert.ok(x >= 0 && x <= 1 && y >= 0 && y <= 1)
  const order = places.toSorted((a, b) => found.get(a.id).x - found.get(b.id).x).map(({ id }) => id).join('')
  assert.ok(['ABCD', 'DCBA'].includes(order), order)
  assert.deepEqual(layout({ places: [{ id: 'A' }], lines: [] }).get('A'), { x: 0.5, y: 0.5 })
  assert.equal(layout({ places, lines: [] }).size, 4)
})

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
const preview = { changes: [{ part: PART, ...PERIOD, kind: 'changed', statements: 2, more: 0, objects: [{ object: { id: 'b', name: 'Breaker 1', type: 'Breaker' }, kind: 'changed', properties: [property('Switch.open', 'false', 'true')] }] }] }

test('a preview gives the changed values and a text', () => {
  assert.equal(changedValues(preview).length, 1)
  assert.equal(countOf(preview), 1)
  assert.equal(countOf({ changes: [{ part: PART, kind: 'new', objects: [], more: 0 }] }), 1)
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
  const components = [{ name: 'example', texts: { en: { high: 'More than {limit} kV.' } } }]
  assert.equal(findingText('example/voltage', { code: 'high', values: { limit: 420 } }, components), 'More than 420 kV.')
  assert.equal(findingText('example/voltage', { code: 'low', values: {} }, components), 'example/voltage tells: low')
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

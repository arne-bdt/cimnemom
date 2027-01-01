import { describe, expect, it } from 'vitest'
import { findingsOf, ofProperty } from '../../src/ui/lib/findings.js'
import { isDifferent } from '../../src/ui/lib/edit.js'
import { containerOf, keyProperties } from '../../src/ui/lib/keys.js'
import { nameFrom, namesOfProperties, readable } from '../../src/ui/lib/names.js'
import { cellsQuery, objectsQuery, readCells, readTargets, targetsQuery } from '../../src/ui/lib/objects.js'
import { problemsOf, reviewsOf } from '../../src/ui/lib/start.js'
import { columnScale, isNumeric, largeChange, otherUnit, scaleOf, showFixed, showNumber, showQuantity, unitOf } from '../../src/ui/lib/units.js'
import { SERIES_PROFILE } from '../../src/ui/lib/seriesnames.js'
import { HEADER, MENU, RELOADS, VIEWS, areaOf, bookOf, keyOf, menuFor, partsFor, studyNeed } from '../../src/ui/lib/views.js'
import { existsSync, readFileSync } from 'node:fs'

const CIM = 'http://iec.ch/TC57/CIM100#'
const uri = (value) => ({ type: 'uri', value })
const literal = (value, more = {}) => ({ type: 'literal', value, ...more })

// [utest->dsn~ui-terms~1]
describe('the names', () => {
  it('are readable, but symbols stay', () => {
    const names = { ACLineSegment: 'AC line segment', 'Equipment.normallyInService': 'Normally in service', 'ACLineSegment.r': 'r', 'ACLineSegment.bch': 'bch', 'ACLineSegment.b0ch': 'b0ch', 'IdentifiedObject.mRID': 'mRID',
      'ConductingEquipment.BaseVoltage': 'Base voltage', 'RotatingMachine.ratedS': 'Rated S', 'ControlArea.pTolerance': 'p tolerance', 'GeneratingUnit.maxOperatingP': 'Max operating P', DCLine: 'DC line', VsConverter: 'Vs converter' }
    expect(Object.keys(names).map((name) => readable(CIM + name))).toEqual(Object.values(names))
  })
  it('show the class if two properties would have the same name', () => {
    const [a, b, c] = ['ControlArea.type', 'Season.type', 'Switch.open'].map((name) => CIM + name)
    expect([...namesOfProperties([a, b, c]).values()]).toEqual(['Type (Control area)', 'Type (Season)', 'Open'])
    expect(namesOfProperties([a, c], 'cim').get(c)).toBe('Switch.open')
  })
})

// [utest->dsn~ui-names~2]
it('gives an object without a name the name of the object to which it refers', () => {
  expect(nameFrom(`${CIM}SvStatus`, 'AL1')).toBe('Status of AL1')
  expect(nameFrom(`${CIM}Terminal`, 'T1')).toBe('Terminal of T1')
  const row = (property, name) => ({ object: uri('urn:s'), property: uri(CIM + property), name: literal(name) })
  expect(readTargets([row('B.x', 'second'), row('A.x', 'first'), {}])).toEqual(new Map([['urn:s', 'first']]))
  expect(targetsQuery(['urn:s'], ['cgmes:model:SV'], new Map([[`${CIM}IdentifiedObject`, new Map()]]))).toContain('?target ?np ?n')
})

// [utest->dsn~ui-units~2]
describe('the units', () => {
  it('are readable', () => {
    expect([['VPerVAr', 'k'], ['m2'], ['m3Pers'], ['WPers', 'M'], ['ohm'], ['none', 'none', 'PU'], ['none', 'none', 'PerCent'], ['none', 'none', 'Money'], ['S', 'micro']].map((unit) => unitOf(...unit)?.text))
      .toEqual(['kV/var', 'm²', 'm³/s', 'MW/s', 'Ω', 'pu', '%', undefined, 'µS'])
  })
  it('get a different prefix if a number is very small or very large', () => {
    expect(showQuantity('6.58436e-5', unitOf('S'))).toBe('65.8436 µS')
    expect(showQuantity('0.0005', unitOf('W', 'M'))).toBe('500 W')
    expect(showQuantity('380', unitOf('V', 'k'))).toBe('380 kV')
    expect(showQuantity('1.5', unitOf('ohm'))).toBe('1.5 Ω')
    expect(showQuantity('0', unitOf('S'))).toBe('0 S')
    expect(showQuantity('0.00001', unitOf('none', 'none', 'PU'))).toBe('0.00001 pu')
    expect(showQuantity('not a number', unitOf('S'))).toBe('not a number S')
    // The form uses the unit of the schema, and shows the value of the tables also.
    expect([otherUnit('6,58436e-5', unitOf('S')), otherUnit('1.5', unitOf('ohm')), otherUnit('', unitOf('S')), otherUnit('5', undefined)]).toEqual(['65.8436 µS', '', '', ''])
  })
  it('are equal for all numbers of a column', () => {
    const scale = scaleOf(['0.00002', '6.5e-5', ''], unitOf('S'))
    expect(scale.text).toBe('µS')
    expect(['0.00002', '6.5e-5'].map((value) => showNumber(value, scale.shift))).toEqual(['20', '65'])
  })
  // [utest->dsn~ui-decimals~1]
  it('have the same number of decimals in one column', () => {
    const show = (values, unit) => { const { shift, decimals } = columnScale(values, unit); return values.map((value) => showFixed(value, shift, decimals)) }
    expect(show(['56.2244', '112.448', '749.661', '90'], unitOf('W', 'M'))).toEqual(['56.22', '112.45', '749.66', '90.00'])
    expect(show(['2.10316', '14.7167'], unitOf('ohm'))).toEqual(['2.103', '14.717'])
    expect(show(['1', '20'])).toEqual(['1', '20'])
    // A small number does not become zero, and a very large number keeps its usual text.
    expect(show(['0.0004', '100.5'])).toEqual(['0.0004', '100.50'])
    expect(show(['123456789.5', '1.5'])).toEqual(['123456789.5', '1.5'].map((value) => showNumber(value)))
    expect(show(['text', '1.25', ''])).toEqual(['text', '1.25', ''])
  })
  // [utest->dsn~ui-large-change~1]
  it('show if a change is unusually large', () => {
    const float = 'http://www.w3.org/2001/XMLSchema#float'
    expect([['112.448', '7.5'], ['100', '149'], ['100', '151'], ['2', '50'], ['5', '-5'], ['0', '7'], ['', '7'], ['5', 'x']].map(([a, b]) => largeChange(a, b, float))).toEqual(['−93 %', '', '+51 %', '25 times the old value', '−200 %', '', '', ''])
    expect(largeChange('1', '2', float.replace('float', 'integer'))).toBe('')
  })
  it('never change the number itself', () => {
    expect(showNumber('412.3456789')).toBe('412.3457')
    expect(showNumber('1234567890123')).toBe('1234567890123')
    expect(showNumber('1.5e-9')).toBe('1.5 · 10⁻⁹')
    expect(showNumber('1.50')).toBe('1.5')
    expect([isNumeric('http://www.w3.org/2001/XMLSchema#float'), isNumeric('http://www.w3.org/2001/XMLSchema#string'), isNumeric()]).toEqual([true, false, false])
  })
})

// [utest->dsn~ui-columns~1]
describe('the columns of a list', () => {
  const line = ['ACLineSegment.gch', 'ACLineSegment.x', 'ACLineSegment.r', 'Conductor.length', 'ConductingEquipment.BaseVoltage', 'IdentifiedObject.name'].map((name) => CIM + name)
  it('start with the most important properties', () => {
    expect(keyProperties(line).map((iri) => iri.split('.').at(-1))).toEqual(['BaseVoltage', 'r', 'x', 'length'])
    expect(keyProperties([`${CIM}IdentifiedObject.name`, `${CIM}Other.a`])).toEqual([`${CIM}Other.a`])
  })
  it('can sort the objects', () => {
    const query = objectsQuery({ types: [`${CIM}Breaker`, `${CIM}Fuse`], graphs: ['cgmes:model:EQ'] }, new Map(), 1, { sort: `${CIM}Switch.open`, isDown: true, all: ['cgmes:model:EQ', 'cgmes:model:SSH'] })
    expect(query).toContain('ORDER BY DESC(MIN(?v)) ?object').toContain('"cgmes:model:SSH"').toContain('OFFSET 50').toContain(`VALUES ?kind { <${CIM}Breaker> <${CIM}Fuse> }`)
    expect(objectsQuery({ types: ['urn:t'], graphs: [] }, new Map())).toContain('ORDER BY LCASE(MIN(STR(?n)))')
  })
  it('take a value from the profile that creates the object', () => {
    const row = (graph, value) => ({ graph: uri(graph), object: uri('urn:a'), property: uri('urn:p'), value: literal(value) })
    expect(readCells([row('SSH', 'other'), row('EQ', 'one'), row('EQ', 'two')], ['EQ']).get('urn:a urn:p').map(({ value }) => value)).toEqual(['one', 'two'])
    expect(cellsQuery(['urn:a'], ['urn:p'], ['cgmes:model:EQ'])).toContain('VALUES ?property { <urn:p> }')
  })
})

// [utest->dsn~ui-path~1]
it('finds the object that contains an object', () => {
  const facts = [{ property: `${CIM}Equipment.EquipmentContainer`, value: uri('urn:level') }, { property: `${CIM}ConductingEquipment.BaseVoltage`, value: uri('urn:base') }]
  expect(containerOf(facts)).toBe('urn:level')
  expect(containerOf(facts.slice(1))).toBeNull()
})

// [utest->dsn~ui-findings~3]
it('connects the results of a validation with the fields of an object', () => {
  const result = (object, ...path) => ({ object: uri(object), path, message: 'x' })
  const found = findingsOf([result('urn:a', 'urn:p'), result('urn:b', 'urn:p'), result('urn:a')], 'urn:a', 'r1')
  expect(found.map(({ path, report }) => [path, report])).toEqual([[['urn:p'], 'r1'], [[], 'r1']])
  expect(ofProperty(found, 'urn:p')).toHaveLength(1)
})

// [utest->dsn~ui-changed-fields~1]
it('knows which fields of a form the user changed', () => {
  const field = { kind: 'value', before: [literal('1.5')] }
  expect([isDifferent(field, '1.5'), isDifferent(field, '2'), isDifferent(field, ''), isDifferent({ kind: 'link', before: [uri('urn:a')] }, ['urn:a']), isDifferent({ kind: 'fixed', before: [] }, 'x')]).toEqual([false, true, true, false, false])
})

// [utest->dsn~ui-start~6]
describe('the first page', () => {
  const set = (author, status, more = {}) => ({ author, status, into: 'main', closed: false, ...more })
  const sets = [set('anna', 'DRAFT'), set('anna', 'IN_REVIEW'), set('max', 'IN_REVIEW'), set('anna', 'APPROVED'), set('anna', 'REJECTED', { closed: true })]
  it('shows the reviews that wait for the user, but not the own ones', () => {
    const count = (session, may = true) => { const { own, waiting } = reviewsOf(sets, session, () => may); return [own.length, waiting.length] }
    expect(count({ login: true, user: 'anna', grants: [] })).toEqual([2, 1])
    expect(count({ login: true, user: 'max', grants: [{ approveOwn: true }] })).toEqual([1, 2])
    expect(count({ login: true, user: 'anna', grants: [] }, false)).toEqual([2, 0])
    expect(count({ login: false })).toEqual([1, 2])
  })
  it('counts the problems of the models', () => {
    const entry = (data, missing = []) => ({ missing, data: { uses: [], ...data } })
    expect(problemsOf([entry({ edited: true }), entry({ edited: true }, ['urn:x']), entry({})]).map(({ type, count }) => [type, count])).toEqual([['missing', 1], ['edited', 2]])
    expect(problemsOf([entry({}, ['urn:x'])])[0].text).toBe('needs other models that nobody imported')
    // Nobody exchanges a calculated grid.
    expect(problemsOf([entry({ edited: true, outdated: true }, ['urn:x'])], true).map(({ type }) => type)).toEqual(['missing'])
  })
})

// [utest->dsn~ui-pages~1]
describe('the table of the pages', () => {
  it('contains a file, a title and a help text for each page', () => {
    for (const [name, view] of Object.entries(VIEWS)) {
      expect(existsSync(new URL(`../../src/ui/pages/${view.page}.svelte`, import.meta.url)), name).toBe(true)
      expect([Boolean(view.title), Boolean(view.help)], name).toEqual([true, true])
      if (!view.book) continue
      const [file, part] = view.book.split('#')
      const chapter = new URL(`../../src/book/${file}.md`, import.meta.url)
      expect(existsSync(chapter), bookOf(name)).toBe(true)
      const titles = [...readFileSync(chapter, 'utf8').matchAll(/^#+ (.*)$/gm)].map(([, title]) => title.toLowerCase().replace(/[^a-z0-9]+/g, '-'))
      if (part) expect(titles, name).toContain(part)
    }
  })
  it('shows only the entries that a role can use, and the page that is open', () => {
    const names = (rights, view = 'start') => menuFor(rights, view, [SERIES_PROFILE]).flatMap(([, views]) => views)
    expect(names(['READ', 'EDIT', 'APPROVE', 'CONFIGURE', 'GRANT'])).toEqual(MENU.flatMap(([, views]) => views))
    expect(['calculation', 'datasets', 'rules'].filter((view) => names(['READ']).includes(view))).toEqual([])
    // Each user can see the own permissions there.
    expect(names(['READ'])).toContain('permissions')
    expect(names(['READ'], 'rules')).toContain('rules')
    expect(names(['READ', 'EDIT'], 'calculations')).toContain('calculation')
  })
  // [utest->dsn~ui-menu~8]
  it('shows only the pages with a use for the type of the dataset, and the page that is open', () => {
    const names = (type, view = 'start') => menuFor(['READ', 'EDIT'], view, [], [], type).flatMap(([, views]) => views)
    const only = (type) => ['projects', 'results', 'calculation'].filter((view) => names(type).includes(view))
    expect([only('MASTER_DATA'), only('STUDY'), only('')]).toEqual([['projects', 'calculation'], ['results', 'calculation'], ['projects', 'results', 'calculation']])
    expect(names('MASTER_DATA', 'results')).toContain('results')
    expect(names('STUDY', 'project')).toContain('projects')
    expect([partsFor('differences', ['READ'], 'MASTER_DATA'), partsFor('differences', ['READ'], 'STUDY')].map((list) => list.length)).toEqual([1, 2])
    expect(partsFor('compare', ['READ'], 'MASTER_DATA')).toHaveLength(2)
  })
  // [utest->dsn~ui-needs-study~1]
  it('has a text for the pages that need a study', () => {
    expect(['results', 'calculation', 'calculations', 'objects'].map((view) => Boolean(studyNeed(view, 'MASTER_DATA')))).toEqual([true, true, false, false])
    expect(studyNeed('results', 'STUDY')).toBe('')
  })
  // [utest->dsn~ui-archives~1]
  it('shows the deliveries only to a user who can see an archive or make one', () => {
    const has = (rights, archives, view = 'start') => menuFor(rights, view, [], archives).flatMap(([, views]) => views).includes('deliveries')
    expect(has(['READ', 'EDIT', 'APPROVE'], [])).toBe(false)
    expect(has(['READ'], [{ name: 'day-ahead' }])).toBe(true)
    expect(has(['READ', 'CONFIGURE'], [])).toBe(true)
    expect(has(['READ'], [], 'imports')).toBe(true)
    expect(partsFor('deliveries', ['READ']).map(([name]) => name)).toEqual(['deliveries', 'imports'])
    expect(partsFor('import', ['CONFIGURE']).map(([name]) => name)).toEqual(['deliveries', 'imports', 'archives'])
  })
  it('has each page in the menu, in the header, or below an entry of the menu', () => {
    const menu = [...HEADER, ...MENU.flatMap(([, views]) => views)]
    expect(Object.keys(VIEWS).filter((name) => !menu.includes(areaOf(name)))).toEqual([])
    expect(RELOADS.map).toBe('Map')
  })
  it('starts a page again only for a different content', () => {
    const key = (more) => keyOf({ view: 'object', object: 'a', at: '', ...more })
    expect(key({ at: 'branch=x' })).toBe(key({}))
    expect(key({ object: 'b' })).not.toBe(key({}))
  })
})

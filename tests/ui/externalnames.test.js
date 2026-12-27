import { expect, test } from 'vitest'
import * as external from '../../src/ui/lib/externalnames.js'

const uri = (value) => ({ type: 'uri', value })
const literal = (value) => ({ type: 'literal', value: `${value}` })
const GIS = uri('cgmes:names:GIS:example.org_north')
const SCADA = uri('cgmes:names:SCADA:example.org_north')

// [utest->dsn~ui-external-names~1]
test('the name of the graph tells the system and the authority', () => {
  expect(external.readList(GIS.value)).toEqual({ graph: GIS.value, system: 'GIS', authority: 'example.org_north' })
  expect(external.listPath('/grid', { branch: 'work' }, external.readList(GIS.value))).toBe('/grid/names/GIS?branch=work&mas=example.org_north')
  expect([external.problemOfSystem('GIS 1'), external.problemOfSystem(''), external.problemOfSystem('a:b')].every(Boolean)).toBe(true)
  expect(external.problemOfSystem(' SAP-PM_1.0 ')).toBe('')
})

// [utest->dsn~ui-external-names~1]
test('an object can have many names', () => {
  const rows = [{ list: SCADA, object: uri('urn:a'), name: literal('B2') }, { list: GIS, object: uri('urn:a'), name: literal('10') }, { list: GIS, object: uri('urn:a'), name: literal('9') }]
  expect(external.readNamesOfObject(rows).map(({ system, name }) => `${system} ${name}`)).toEqual(['GIS 9', 'GIS 10', 'SCADA B2'])
  expect(external.readFound(rows).get('urn:a').map(({ name }) => name)).toEqual(['9', '10', 'B2'])
  expect(external.findQuery('47"1')).toContain('47\\"1')
})

// [utest->dsn~ui-external-names~1]
test('each list shows its problems', () => {
  const [gis, scada] = external.readLists([{ list: SCADA, count: literal(1) }, { list: GIS, count: literal(3) }], [{ list: GIS, name: literal('4711'), count: literal(2) }],
    [{ list: GIS, name: literal('5'), object: uri('urn:x') }])
  expect(gis).toMatchObject({ system: 'GIS', count: 3, shared: [{ name: '4711', count: 2 }], unknown: [{ name: '5', object: 'urn:x' }] })
  expect(scada).toMatchObject({ system: 'SCADA', shared: [], unknown: [] })
  // Without a list, the query for the numbers can have one empty row.
  expect(external.readLists([{ count: literal(0) }], [{ count: literal(0) }], [])).toEqual([])
})

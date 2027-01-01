import { expect, test } from 'vitest'
import * as external from '../../src/ui/lib/externalnames.js'

const uri = (value) => ({ type: 'uri', value })
const literal = (value) => ({ type: 'literal', value: `${value}` })
const GIS = uri('cgmes:names:GIS:example.org_north')
const SCADA = uri('cgmes:names:SCADA:example.org_north')

// [utest->dsn~ui-external-names~2]
test('the name of the graph tells the system and the authority', () => {
  expect(external.readList(GIS.value)).toEqual({ graph: GIS.value, system: 'GIS', authority: 'example.org_north' })
  expect(external.listPath('/grid', { branch: 'work' }, external.readList(GIS.value))).toBe('/grid/names/GIS?branch=work&mas=example.org_north')
  expect([external.problemOfSystem('GIS 1'), external.problemOfSystem(''), external.problemOfSystem('a:b')].every(Boolean)).toBe(true)
  expect(external.problemOfSystem(' SAP-PM_1.0 ')).toBe('')
})

// [utest->dsn~ui-external-names~2]
test('an object can have many names', () => {
  const rows = [{ list: SCADA, object: uri('urn:a'), name: literal('B2') }, { list: GIS, object: uri('urn:a'), name: literal('10') }, { list: GIS, object: uri('urn:a'), name: literal('9') }]
  expect(external.readNamesOfObject(rows).map(({ system, name }) => `${system} ${name}`)).toEqual(['GIS 9', 'GIS 10', 'SCADA B2'])
  expect(external.readFound(rows).get('urn:a').map(({ name }) => name)).toEqual(['9', '10', 'B2'])
  expect(external.findQuery('47"1', ['cgmes:model:EQ'])).toContain('47\\"1')
})

// [utest->dsn~ui-external-names~2]
test('each list shows its problems', async () => {
  const graphs = ['cgmes:model:EQ']
  const answers = { [external.LISTS]: [{ list: SCADA, count: literal(1) }, { list: GIS, count: literal(3000) }], [external.SHARED]: [{ list: GIS, count: literal(1200) }],
    [external.unknownQuery(graphs)]: [{ list: GIS, count: literal(1) }], [external.sharedNamesQuery(GIS.value)]: [{ name: literal('4711'), count: literal(2) }],
    [external.unknownNamesQuery(GIS.value, graphs)]: [{ name: literal('5'), object: uri('urn:x') }] }
  // Another query gives an error, for example the names of a list without a problem.
  const ask = async (query) => { if (!answers[query]) throw new Error(query); return answers[query] }
  const [gis, scada] = await external.readLists(ask, graphs)
  // The numbers are for all names, and not only for the names that the page shows.
  expect(gis).toMatchObject({ system: 'GIS', count: 3000, sharedCount: 1200, unknownCount: 1, shared: [{ name: '4711', count: 2 }], unknown: [{ name: '5', object: 'urn:x' }] })
  expect(scada).toMatchObject({ system: 'SCADA', sharedCount: 0, unknownCount: 0, shared: [], unknown: [] })
  // Without a list, the query for the numbers can have one empty row.
  expect(await external.readLists(async () => [{ count: literal(0) }], [])).toEqual([])
})

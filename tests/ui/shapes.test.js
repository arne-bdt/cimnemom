import { describe, expect, it } from 'vitest'
import * as shapes from '../../src/ui/lib/shapes.js'

const SH = 'http://www.w3.org/ns/shacl#'
const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
const GRAPH = 'cgmes:shapes:Names'

// [utest->dsn~ui-shapes~1]
describe('the sets of shapes', () => {
  it('get their names from the files', () => {
    expect(shapes.shapesGraph('61970-600-2_Equipment-AP-Con-Simple-SHACL.ttl')).toBe('cgmes:shapes:61970-600-2_Equipment-AP-Con-Simple')
    expect(shapes.shapesGraph('My rules (new).rdf')).toBe('cgmes:shapes:My-rules-new')
    expect(shapes.shapesGraph('???.ttl')).toBeNull()
    expect([shapes.shapesType('a.ttl'), shapes.shapesType('a.RDF')]).toEqual(['text/turtle', 'application/rdf+xml'])
  })
  it('keep the settings of the user in the browser', () => {
    const items = new Map()
    const storage = { getItem: (name) => items.get(name) ?? null, setItem: (name, value) => items.set(name, value) }
    const settings = { without: [GRAPH], off: [{ graph: GRAPH, shape: 'urn:s' }] }
    shapes.writeSettings('g', settings, storage)
    expect(shapes.readSettings('g', storage)).toEqual(settings)
    expect(shapes.readSettings('h', storage)).toEqual({ without: [], off: [] })
    items.set('cimnemom.shapes.g', '[')
    expect(shapes.readSettings('g', storage)).toEqual({ without: [], off: [] })
  })
})

// [utest->dsn~ui-validation~1]
describe('the validation', () => {
  const result = (id, focus, severity, shape, message, more = '') => `_:${id} <${TYPE}> <${SH}ValidationResult> .
_:${id} <${SH}focusNode> <${focus}> .
_:${id} <${SH}resultSeverity> <${SH}${severity}> .
_:${id} <${SH}sourceShape> <${shape}> .
_:${id} <${SH}resultMessage> "${message}"@en .
${more}`
  const text = `_:r <${TYPE}> <${SH}ValidationReport> .
_:r <${SH}conforms> "false"^^<http://www.w3.org/2001/XMLSchema#boolean> .
_:r <${SH}result> _:b1 .
${result('b1', 'urn:a', 'Warning', 'urn:s1', 'high', `_:b1 <${SH}resultPath> <urn:p> .\n_:b1 <${SH}value> "=1" .\n`)}${result('b2', 'urn:a', 'Violation', 'urn:s2', 'bad', `_:b2 <${SH}resultPath> _:path .\n_:path <${SH}inversePath> <urn:q> .\n`)}${result('b3', 'urn:c', 'Violation', 'urn:s2', 'bad')}`
  const results = shapes.readReport(text, GRAPH)
  it('disables a shape only in the set that contains it', () => {
    const off = [{ graph: GRAPH, shape: 'urn:s1' }, { graph: 'cgmes:shapes:Other', shape: 'urn:s2' }]
    expect(shapes.validationPath('/g', new URLSearchParams({ branch: 'main' }), GRAPH, off)).toBe('/g/shacl?branch=main&shapes=cgmes%3Ashapes%3ANames&disable=urn%3As1')
  })
  it('reads the results of a report', () => {
    expect(results).toHaveLength(3)
    expect(results[0]).toMatchObject({ object: { value: 'urn:a' }, path: ['urn:p'], severity: 'Warning', message: 'high', shape: 'urn:s1' })
    expect(results[1].path).toEqual(['^urn:q'])
  })
  it('puts violations first and marks the results that a change causes', () => {
    const groups = shapes.groupResults(shapes.markNew(results, results.slice(0, 2)))
    expect(groups.map(({ severity, results, newCount }) => [severity, results.length, newCount])).toEqual([['Violation', 2, 1], ['Warning', 1, 0]])
  })
  it('writes a table without formulas', () => {
    const [head, first] = shapes.reportTable(results, new Map([['urn:a', { name: 'A "1"', type: 'http://x#Line' }]])).split('\r\n')
    expect(head).toContain('"Severity","Name"')
    expect(first).toBe('"Warning","A ""1""","Line","urn:a","urn:p","\'=1","high","urn:s1","Names"')
  })
  it('continues with the other sets after an error', async () => {
    let now = 0
    let most = 0
    const task = (i) => async () => {
      most = Math.max(most, ++now)
      await new Promise((resolve) => { setTimeout(resolve, 2) })
      now--
      if (i === 1) throw new Error('slow')
      return i
    }
    const answers = await shapes.inParallel([0, 1, 2, 3, 4].map(task))
    expect(answers.map(({ value, error }) => value ?? error.message)).toEqual([0, 'slow', 2, 3, 4])
    expect(most).toBe(3)
  })
})

import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import { parseExample } from '../../src/book/lib/example.js'
import { runSparql as query } from '../../src/book/lib/run-sparql.js'
import { parseData } from '../../src/book/lib/sample-data.js'

const read = (path) => readFileSync(new URL(`../../src/book/public/${path}`, import.meta.url), 'utf8')
const runSparql = (text, data) => query(text, parseData([data]))
const data = read('data/plans.trig.txt')
const many = (n) => Array.from({ length: n }, (_, i) => `<urn:ex:s${i}> <urn:ex:p> ${i} .`).join('\n')
const all = 'SELECT ?s ?o WHERE { ?s <urn:ex:p> ?o }'
const values = (result) => result.rows.map((row) => row.map((term) => term?.value ?? null))

describe('runSparql', () => {
  it('runs an example and keeps the empty cells', async () => {
    const { text } = parseExample(read('examples/same-breaker-twice.rq'))
    const result = await runSparql(text, read('data/no-base.trig.txt'))
    expect(result.columns).toEqual(['name', 'open'])
    expect(values(result)).toHaveLength(6)
    expect(values(result)[0]).toEqual(['FS10-ST3_G1-S', null])
    expect(result.more).toBe(false)
  })

  // [utest->dsn~book-dataset-clauses~1]
  it.each([
    ['walks through merged graphs', 'SELECT ?o FROM <urn:g:a> FROM <urn:g:b> { <urn:1> <urn:p>+ ?o } ORDER BY ?o', [['urn:2'], ['urn:3']]],
    ['counts the same statement one time', 'PREFIX g: <urn:g:>\nSELECT (COUNT(*) AS ?n)\nFROM g:a # FROM <urn:x>\nFROM g:b\nWHERE { ?s ?p ?o }', [['2']]],
    ['keeps FROM NAMED apart', 'SELECT ?g (COUNT(*) AS ?n) FROM <urn:g:a> FROM NAMED <urn:g:b> { GRAPH ?g { ?s ?p ?o } } GROUP BY ?g', [['urn:g:b', '2']]],
    ['shows no triples without a graph', 'SELECT ?s { ?s ?p ?o }', []],
  ])('%s', async (_, text, expected) => {
    const graphs = '<urn:g:a> { <urn:1> <urn:p> <urn:2> } <urn:g:b> { <urn:1> <urn:p> <urn:2> . <urn:2> <urn:p> <urn:3> }'
    expect(values(await runSparql(text, graphs))).toEqual(expected)
  })

  it('keeps the columns of an empty result', async () => {
    const result = await runSparql('SELECT ?a ?b WHERE { ?a <urn:ex:none> ?b }', data)
    expect(result).toMatchObject({ columns: ['a', 'b'], rows: [], more: false })
  })

  it('gives the columns of SELECT *', async () => {
    const result = await runSparql('SELECT * WHERE { ?s <urn:ex:p> ?o }', many(1))
    expect(result.columns.toSorted()).toEqual(['o', 's'])
  })

  it('supports ASK and CONSTRUCT', async () => {
    expect(values(await runSparql('ASK { ?s <urn:ex:p> 0 }', many(1)))).toEqual([['true']])
    const result = await runSparql('CONSTRUCT { ?s <urn:ex:q> ?o } WHERE { ?s <urn:ex:p> ?o }', many(1))
    expect(values(result)).toEqual([['urn:ex:s0', 'urn:ex:q', '0']])
  })

  // [utest->dsn~book-result-limit~1]
  it.each([[99, 99, false], [100, 100, false], [101, 100, true], [500, 100, true]])(
    'limits %i rows to %i (more: %s)', async (total, shown, more) => {
      const select = await runSparql(all, many(total))
      expect([select.rows.length, select.more]).toEqual([shown, more])
      const construct = await runSparql('CONSTRUCT WHERE { ?s <urn:ex:p> ?o }', many(total))
      expect([construct.rows.length, construct.more]).toEqual([shown, more])
    })

  it('reports a syntax error', async () => {
    await expect(runSparql('SELECT ?s WHERE {', data)).rejects.toMatchObject({ type: 'syntax' })
  })

  it.each([
    'INSERT DATA { <urn:ex:a> <urn:ex:b> 1 }',
    'LOAD <http://example.org/x>',
    'SELECT * WHERE { SERVICE <http://example.org/sparql> { ?s ?p ?o } }',
    'SELECT * WHERE { { SELECT * WHERE { OPTIONAL { SERVICE SILENT ?x { ?s ?p ?o } } } } }',
    'SELECT * WHERE { ?s ?p ?o FILTER EXISTS { SERVICE <http://example.org/sparql> { ?s ?p ?o } } }',
  ])('rejects %s', async (text) => {
    await expect(runSparql(text, data)).rejects.toMatchObject({ type: 'rejected' })
  })
})

describe('parseExample', () => {
  it('separates the names of the data and the graphs from the text', () => {
    expect(parseExample('# data: a b\r\nASK {}\r\n')).toEqual({ data: ['a', 'b'], graphs: [], text: 'ASK {}' })
    expect(parseExample('# data: a\n# graphs: g:1 g:2\nx')).toEqual({ data: ['a'], graphs: ['g:1', 'g:2'], text: 'x' })
  })
  it('rejects a file without the name of the data', () => {
    expect(() => parseExample('ASK {}')).toThrow(/data/)
  })
})

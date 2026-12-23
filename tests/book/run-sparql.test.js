import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import { parseExample } from '../../src/book/lib/example.js'
import { runSparql } from '../../src/book/lib/run-sparql.js'

const read = (path) => readFileSync(new URL(`../../src/book/public/${path}`, import.meta.url), 'utf8')
const data = read('data/small-grid.ttl')
const many = (n) => Array.from({ length: n }, (_, i) => `<urn:ex:s${i}> <urn:ex:p> ${i} .`).join('\n')
const all = 'SELECT ?s ?o WHERE { ?s <urn:ex:p> ?o }'
const values = (result) => result.rows.map((row) => row.map((term) => term?.value ?? null))

describe('runSparql', () => {
  it('runs the breaker example and keeps the empty cell', async () => {
    const { text } = parseExample(read('examples/breakers.rq'))
    const result = await runSparql(text, data)
    expect(result.columns).toEqual(['substation', 'breaker', 'open'])
    expect(values(result)).toEqual([
      ['North', 'Breaker 1', 'false'], ['North', 'Breaker 2', 'true'], ['South', 'Breaker 3', null]])
    expect(result.more).toBe(false)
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
  it('separates the name of the data from the text', () => {
    expect(parseExample('# data: a.ttl\r\nASK {}\r\n')).toEqual({ data: 'a.ttl', text: 'ASK {}' })
  })
  it('rejects a file without the name of the data', () => {
    expect(() => parseExample('ASK {}')).toThrow(/data/)
  })
})

import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import { parseExample } from '../../src/book/lib/example.js'
import { runShacl as validate } from '../../src/book/lib/run-shacl.js'
import { parseData } from '../../src/book/lib/sample-data.js'

const read = (path) => readFileSync(new URL(`../../src/book/public/${path}`, import.meta.url), 'utf8')
const PREFIXES = '@prefix sh: <http://www.w3.org/ns/shacl#> . @prefix e: <urn:ex:> .\n'
const runShacl = (shapes, data, graphs = []) => validate(shapes, parseData([data]), graphs)
const values = ({ rows }) => rows.map((row) => row.map((term) => term?.value ?? null))

it('finds the two breakers with an incorrect normal position', async () => {
  const { text, graphs } = parseExample(read('examples/required-values.ttl'))
  const rows = values(await runShacl(text, read('data/broken.trig.txt'), graphs))
  expect(rows.map((row) => [row[2].split('#')[1], row[3].split('#')[1], row[4], row[5]]).toSorted()).toEqual([
    ['DatatypeConstraintComponent', 'Switch.normalOpen', 'closed', 'The normal position must be true or false.'],
    ['MinCountConstraintComponent', 'Switch.normalOpen', null, 'A breaker needs exactly one normal position.']])
})

// [utest->dsn~book-shacl-graphs~1]
describe('selected graphs', () => {
  const data = `<urn:g:a> { <urn:ex:1> a <urn:ex:Small> } <urn:g:b> { <urn:ex:1> <urn:ex:p> 1 }
    <urn:g:tree> { <urn:ex:Small> <http://www.w3.org/2000/01/rdf-schema#subClassOf> <urn:ex:Big> }`
  const shape = (name) => `${PREFIXES} e:S a sh:NodeShape ; sh:targetClass e:${name} ; sh:property [ sh:path e:p ; sh:minCount 1 ] .`

  it('validates the selected graphs together and nothing else', async () => {
    expect((await runShacl(shape('Small'), data, ['urn:g:a'])).rows).toHaveLength(1)
    expect((await runShacl(shape('Small'), data, ['urn:g:a', 'urn:g:b'])).rows).toHaveLength(0)
    expect((await runShacl(shape('Small'), data, ['urn:g:b'])).rows).toHaveLength(0)
  })
  it('uses the class tree only if the selected graphs contain it', async () => {
    expect((await runShacl(shape('Big'), data, ['urn:g:a'])).rows).toHaveLength(0)
    expect((await runShacl(shape('Big'), data, ['urn:g:a', 'urn:g:tree'])).rows).toHaveLength(1)
  })
})

it('runs a SPARQL constraint with sh:prefixes', async () => {
  const shapes = `${PREFIXES}
    e:o sh:declare [ sh:prefix "e" ; sh:namespace "urn:ex:"^^<http://www.w3.org/2001/XMLSchema#anyURI> ] .
    e:S a sh:NodeShape ; sh:targetClass e:T ; sh:severity sh:Warning ;
      sh:sparql [ sh:prefixes e:o ; sh:message "bad" ; sh:select "SELECT $this ?value WHERE { $this e:p ?value FILTER (?value > 1) }" ] .`
  const result = await runShacl(shapes, 'PREFIX e: <urn:ex:> e:a a e:T ; e:p 1 . e:b a e:T ; e:p 2 .')
  expect(values(result)).toEqual([
    ['http://www.w3.org/ns/shacl#Warning', 'urn:ex:b', 'http://www.w3.org/ns/shacl#SPARQLConstraintComponent', null, '2', 'bad']])
})

it('returns no rows for correct data', async () => {
  const shapes = `${PREFIXES} e:S a sh:NodeShape ; sh:targetClass e:T ; sh:nodeKind sh:IRI .`
  expect(await runShacl(shapes, 'PREFIX e: <urn:ex:> e:a a e:T .')).toMatchObject({ rows: [], more: false })
})

it('limits the violations to 100', async () => {
  const data = Array.from({ length: 101 }, (_, i) => `<urn:ex:${i}> a <urn:ex:T> .`).join('\n')
  const shapes = `${PREFIXES} e:S a sh:NodeShape ; sh:targetClass e:T ; sh:nodeKind sh:Literal .`
  const { rows, more } = await runShacl(shapes, data)
  expect([rows.length, more]).toEqual([100, true])
})

it('reports a syntax error in the shapes', async () => {
  await expect(runShacl('ex:a', '')).rejects.toMatchObject({ type: 'syntax' })
})

it('rejects SERVICE in a constraint', async () => {
  const shapes = `${PREFIXES} e:S a sh:NodeShape ; sh:targetClass e:T ;
    sh:sparql [ sh:select "SELECT $this WHERE { SERVICE <http://example.org/s> { $this ?p ?o } }" ] .`
  await expect(runShacl(shapes, '')).rejects.toMatchObject({ type: 'rejected' })
})

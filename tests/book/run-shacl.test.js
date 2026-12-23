import { readFileSync } from 'node:fs'
import { expect, it } from 'vitest'
import { parseExample } from '../../src/book/lib/example.js'
import { runShacl } from '../../src/book/lib/run-shacl.js'

const read = (path) => readFileSync(new URL(`../../src/book/public/${path}`, import.meta.url), 'utf8')
const PREFIXES = '@prefix sh: <http://www.w3.org/ns/shacl#> . @prefix e: <urn:ex:> .\n'
const values = ({ rows }) => rows.map((row) => row.map((term) => term?.value ?? null))

it('finds the breaker without a switch state', async () => {
  const { text } = parseExample(read('examples/breaker-shapes.ttl'))
  expect(values(await runShacl(text, read('data/small-grid.ttl')))).toEqual([[
    'http://www.w3.org/ns/shacl#Violation', 'http://example.org/grid#breaker-3', 'http://www.w3.org/ns/shacl#MinCountConstraintComponent',
    'http://iec.ch/TC57/CIM100#Switch.open', null, 'A breaker must be open or closed. The data must say which.']])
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

import { existsSync, readdirSync, readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import dataModel from '@rdfjs/data-model'
import dataset from '@rdfjs/dataset'
import { Parser } from 'n3'
import { expect, it } from 'vitest'
import { dataFile, isShacl, parseExample } from '../../../src/book/lib/example.js'
import { quadToRow } from '../../../src/book/lib/result.js'
import { readReport } from '../../../src/book/lib/run-shacl.js'
import { runJob } from '../../../src/book/lib/run-job.js'
import { readJson } from '../../../src/book/lib/sparql-json.js'
import { sameRows } from './same-results.js'

const root = (path) => fileURLToPath(new URL(`../../../${path}`, import.meta.url))
const read = (path) => readFileSync(root(path), 'utf8')
const examples = readdirSync(root('src/book/public/examples'))

async function jenaRows(name) {
  const json = `dist/jena/${name}.json`
  if (existsSync(root(json))) return (await readJson(JSON.parse(read(json)))).rows
  const quads = new Parser({ factory: dataModel }).parse(read(`dist/jena/${name}.nt`))
  return isShacl(name) ? (await readReport(dataset.dataset(quads))).rows : quads.map(quadToRow)
}
// The two libraries use different default messages. Compare a message only if the example gives it.
const comparable = (rows, name, text) => (isShacl(name) && !text.includes('sh:message') ? rows.map((row) => row.slice(0, 4)) : rows)

// [itest->req~book-same-results~1]
// [itest->dsn~book-jena-comparison~2]
it.each(examples)('%s gives the same result as Apache Jena', async (name) => {
  const { text, data, graphs } = parseExample(read(`src/book/public/examples/${name}`))
  const kind = isShacl(name) ? 'shacl' : 'sparql'
  const book = await runJob({ kind, text, data: data.map(dataFile), graphs }, { load: async (path) => read(`src/book/public/${path}`) })
  expect(book.more, 'An example of the book must have a maximum of 100 rows.').toBe(false)
  const [a, b] = [book.rows, await jenaRows(name)].map((rows) => comparable(rows, name, text))
  const same = sameRows(a, b, /\bORDER\s+BY\b/i.test(text))
  if (!same) expect(a).toEqual(b)
  expect(same).toBe(true)
}, 30_000)

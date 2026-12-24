import dataModel from '@rdfjs/data-model'
import dataset from '@rdfjs/dataset'
import { Parser, Store } from 'n3'
import { Validator } from 'shacl-engine'
import { targetResolvers, validations } from 'shacl-engine/sparql.js'
import { checkQuery } from './check-query.js'
import { ExampleError } from './example.js'
import { readRows, toPlain } from './result.js'

const SH = 'http://www.w3.org/ns/shacl#'
const factory = {
  dataset: dataset.dataset,
  ...Object.fromEntries(['blankNode', 'defaultGraph', 'literal', 'namedNode', 'quad', 'variable']
    .map((name) => [name, dataModel[name].bind(dataModel)])),
}

function parseShapes(text) {
  let quads
  try {
    quads = new Parser({ factory }).parse(text)
  } catch (error) {
    throw new ExampleError('syntax', error.message)
  }
  const prefixes = quads.filter((q) => q.predicate.value === `${SH}prefix`).map((prefix) => {
    const namespace = quads.find((q) => q.subject.equals(prefix.subject) && q.predicate.value === `${SH}namespace`)
    return `PREFIX ${prefix.object.value}: <${namespace?.object.value}>\n`
  }).join('')
  for (const { predicate, object } of quads) {
    if (predicate.value === `${SH}select` || predicate.value === `${SH}ask`) {
      // $PATH is not SPARQL. SHACL puts the path of the shape in its place.
      checkQuery(prefixes + object.value.replaceAll('$PATH', '<urn:path>'))
    }
  }
  return factory.dataset(quads)
}

/** Read `sh:resultPath`. A path with more than one step has no single name. */
function path(report, result) {
  const [quad] = report.match(result, factory.namedNode(`${SH}resultPath`))
  if (!quad) return null
  return quad.object.termType === 'BlankNode' ? { type: 'Literal', value: '(path)' } : toPlain(quad.object)
}

const SUBCLASS = dataModel.namedNode('http://www.w3.org/2000/01/rdf-schema#subClassOf')

/** Put the graphs together. Without names, take the default graph. */
function selectGraphs(store, graphs) {
  const names = graphs.length > 0 ? graphs.map((name) => dataModel.namedNode(name)) : [dataModel.defaultGraph()]
  return new Store(names.flatMap((name) => store.getQuads(null, null, null, name))
    .map((q) => dataModel.quad(q.subject, q.predicate, q.object)))
}

/** Validate the selected graphs together. Each row is one result, for example a violation or a warning. */
// [impl->dsn~book-shacl-graphs~1]
export async function runShacl(shapesText, store, graphs) {
  const shapes = parseShapes(shapesText)
  const data = selectGraphs(store, graphs)
  // By the standard, the class tree comes from the data. This engine reads it only from the shapes.
  for (const quad of data.getQuads(null, SUBCLASS, null, null)) shapes.add(quad)
  const { dataset: report } = await new Validator(shapes, { factory, validations, targetResolvers })
    .validate({ dataset: data })
  return readReport(report)
}

/** Read a SHACL validation report. */
export async function readReport(report) {
  const value = (subject, name) => [...report.match(subject, factory.namedNode(SH + name))][0]?.object
  const results = [...report.match(null, factory.namedNode(`${SH}result`))].map((quad) => quad.object)
  return {
    columns: ['severity', 'focus node', 'constraint', 'path', 'value', 'message'],
    ...await readRows(results, (result) => [
      toPlain(value(result, 'resultSeverity')),
      toPlain(value(result, 'focusNode')),
      toPlain(value(result, 'sourceConstraintComponent')),
      path(report, result),
      toPlain(value(result, 'value')),
      toPlain(value(result, 'resultMessage')),
    ]),
  }
}

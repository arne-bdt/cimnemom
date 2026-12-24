import dataModel from '@rdfjs/data-model'
import { Store } from 'n3'

const cache = new WeakMap()

function build(graphs, store) {
  const selected = new Store()
  for (const { named, name } of graphs) {
    for (const quad of store.getQuads(null, null, null, dataModel.namedNode(name))) {
      selected.addQuad(named ? quad : dataModel.quad(quad.subject, quad.predicate, quad.object))
    }
  }
  return selected
}

/**
 * Make the dataset that FROM and FROM NAMED describe, and remove the clauses from the text.
 * Comunica does not merge the graphs of more than one FROM: a path stays in one graph, and equal statements count twice.
 */
// [impl->dsn~book-dataset-clauses~1]
export function selectDataset(text, { graphs, clauses }, store) {
  if (graphs.length === 0) return { text, store }
  const key = JSON.stringify(graphs)
  if (cache.get(store)?.key !== key) cache.set(store, { key, store: build(graphs, store) })
  return { text: `${text.slice(0, clauses.start)} ${text.slice(clauses.end)}`, store: cache.get(store).store }
}

import { Parser, Store } from 'n3'

export function parseData(texts) {
  // Each file has its own blank nodes, thus it needs its own parser.
  return new Store(texts.flatMap((text) => new Parser().parse(text)))
}

async function fetchText(url) {
  const response = await fetch(url)
  if (!response.ok) throw new Error(`${url}: ${response.status}`)
  return response.text()
}

let last = {}

/** Load the sample data. The worker keeps the last data, thus the next example with the same data starts quickly. */
// [impl->dsn~book-local-data~2]
export async function loadData(urls, load = fetchText) {
  const key = urls.join(' ')
  if (last.key !== key) last = { key, store: parseData(await Promise.all(urls.map((url) => load(url)))) }
  return last.store
}

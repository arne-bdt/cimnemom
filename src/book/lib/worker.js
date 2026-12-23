import { runSparql } from './run-sparql.js'

self.onmessage = async ({ data: { text, data } }) => {
  try {
    self.postMessage({ result: await runSparql(text, data) })
  } catch (error) {
    self.postMessage({ error: { type: error.type ?? 'internal', message: error.message } })
  }
}

import { runJob } from './run-job.js'

self.onmessage = async ({ data }) => {
  try {
    self.postMessage({ result: await runJob(data, { onReady: () => self.postMessage({ ready: true }) }) })
  } catch (error) {
    self.postMessage({ error: { type: error.type ?? 'internal', message: error.message, key: error.key, values: error.values } })
  }
}

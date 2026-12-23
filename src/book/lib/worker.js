import { runJob } from './run-job.js'

self.onmessage = async ({ data }) => {
  try {
    self.postMessage({ result: await runJob(data) })
  } catch (error) {
    self.postMessage({ error: { type: error.type ?? 'internal', message: error.message } })
  }
}

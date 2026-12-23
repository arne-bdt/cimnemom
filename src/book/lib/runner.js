import { ExampleError } from './example.js'

export const SPARQL_LIMIT_MS = 5000

const startWorker = () => new Worker(new URL('./worker.js', import.meta.url), { type: 'module' })

/** Run one example in a new worker. Stop the worker when it ends or when the time ends. */
export function runInWorker(job, { limit = SPARQL_LIMIT_MS, createWorker = startWorker } = {}) {
  return new Promise((resolve, reject) => {
    const worker = createWorker()
    const stop = () => {
      clearTimeout(timer)
      worker.terminate()
    }
    const timer = setTimeout(() => {
      stop()
      reject(new ExampleError('time-limit', `The example did not end in ${limit / 1000} seconds. The book stopped it.`))
    }, limit)
    worker.onmessage = ({ data: { result, error } }) => {
      stop()
      if (error) reject(new ExampleError(error.type, error.message))
      else resolve(result)
    }
    worker.onerror = (event) => {
      stop()
      reject(new ExampleError('internal', event.message || 'The worker did not start.'))
    }
    worker.postMessage(job)
  })
}

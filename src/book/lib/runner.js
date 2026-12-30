import { bookError, ExampleError } from './example.js'

export const LIMITS_MS = { sparql: 5000, count: 5000, shacl: 30_000 }
export const LOAD_LIMIT_MS = 60_000

const startWorker = () => new Worker(new URL('./worker.js', import.meta.url), { type: 'module' })
let idle = null

/** Run one job in a worker. Use a worker again only after it ended its last job. Stop it when the time ends. */
// [impl->dsn~book-worker~2]
export function runInWorker(job, { limit = LIMITS_MS[job.kind], createWorker = startWorker } = {}) {
  return new Promise((resolve, reject) => {
    const worker = idle ?? createWorker()
    idle = null
    let timer
    const startTimer = (time, key) => {
      clearTimeout(timer)
      timer = setTimeout(() => {
        worker.terminate()
        reject(bookError('time-limit', key, { seconds: time / 1000 }))
      }, time)
    }
    startTimer(LOAD_LIMIT_MS, 'dataTime')
    worker.onmessage = ({ data: { ready, result, error } }) => {
      if (ready) return startTimer(limit, 'exampleTime')
      clearTimeout(timer)
      if (idle) worker.terminate()
      else idle = worker
      if (error) reject(new ExampleError(error.type, error.message, error))
      else resolve(result)
    }
    worker.onerror = (event) => {
      clearTimeout(timer)
      worker.terminate()
      reject(event.message ? new ExampleError('internal', event.message) : bookError('internal', 'noWorker'))
    }
    worker.postMessage(job)
  })
}

/** Forget the worker that waits for the next job. */
export function stopIdleWorker() {
  idle?.terminate()
  idle = null
}

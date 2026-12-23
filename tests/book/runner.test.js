import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { runInWorker, SPARQL_LIMIT_MS } from '../../src/book/lib/runner.js'

class FakeWorker {
  constructor() { FakeWorker.last = this; this.stopped = false }
  postMessage(message) { this.message = message }
  terminate() { this.stopped = true }
}
const start = (options) => runInWorker({ text: 'q', data: 'd' }, { createWorker: () => new FakeWorker(), ...options })

beforeEach(() => vi.useFakeTimers())
afterEach(() => vi.useRealTimers())

it('returns the result and stops the worker', async () => {
  const run = start()
  FakeWorker.last.onmessage({ data: { result: { rows: [] } } })
  await expect(run).resolves.toEqual({ rows: [] })
  expect(FakeWorker.last.stopped).toBe(true)
})

it('stops the worker after 5 seconds and not before', async () => {
  expect(SPARQL_LIMIT_MS).toBe(5000)
  const run = start()
  const check = expect(run).rejects.toMatchObject({ type: 'time-limit' })
  await vi.advanceTimersByTimeAsync(4999)
  expect(FakeWorker.last.stopped).toBe(false)
  await vi.advanceTimersByTimeAsync(1)
  expect(FakeWorker.last.stopped).toBe(true)
  await check
})

it('passes on the type of an error', async () => {
  const run = start()
  FakeWorker.last.onmessage({ data: { error: { type: 'syntax', message: 'line 1' } } })
  await expect(run).rejects.toMatchObject({ type: 'syntax', message: 'line 1' })
})

it('reports a worker that cannot start', async () => {
  const run = start()
  FakeWorker.last.onerror({ message: 'no script' })
  await expect(run).rejects.toMatchObject({ type: 'internal' })
  expect(FakeWorker.last.stopped).toBe(true)
})

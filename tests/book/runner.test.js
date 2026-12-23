import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { LIMITS_MS, runInWorker } from '../../src/book/lib/runner.js'

class FakeWorker {
  constructor() { FakeWorker.last = this; this.stopped = false }
  postMessage(message) { this.message = message }
  terminate() { this.stopped = true }
}
const start = (kind = 'sparql') => runInWorker({ kind, text: 'q', data: 'd' }, { createWorker: () => new FakeWorker() })

beforeEach(() => vi.useFakeTimers())
afterEach(() => vi.useRealTimers())

it('returns the result and stops the worker', async () => {
  const run = start()
  FakeWorker.last.onmessage({ data: { result: { rows: [] } } })
  await expect(run).resolves.toEqual({ rows: [] })
  expect(FakeWorker.last.stopped).toBe(true)
})

// [utest->dsn~book-worker~1]
it.each([['sparql', 5000], ['count', 5000], ['shacl', 30_000]])('stops %s after %i ms and not before', async (kind, limit) => {
  expect(LIMITS_MS[kind]).toBe(limit)
  const run = start(kind)
  const check = expect(run).rejects.toMatchObject({ type: 'time-limit' })
  await vi.advanceTimersByTimeAsync(limit - 1)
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

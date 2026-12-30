import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { LIMITS_MS, LOAD_LIMIT_MS, runInWorker, stopIdleWorker } from '../../src/book/lib/runner.js'

class FakeWorker {
  static count = 0
  constructor() { FakeWorker.last = this; FakeWorker.count += 1; this.stopped = false }
  postMessage(message) { this.message = message }
  terminate() { this.stopped = true }
}
const start = (kind = 'sparql') => runInWorker({ kind, text: 'q', data: 'd' }, { createWorker: () => new FakeWorker() })

beforeEach(() => vi.useFakeTimers())
afterEach(() => { stopIdleWorker(); vi.useRealTimers() })
const send = (data) => FakeWorker.last.onmessage({ data })

it('returns the result and uses the worker again', async () => {
  const count = FakeWorker.count
  for (let i = 0; i < 2; i += 1) {
    const run = start()
    send({ ready: true })
    send({ result: { rows: [] } })
    await expect(run).resolves.toEqual({ rows: [] })
  }
  await vi.advanceTimersByTimeAsync(LOAD_LIMIT_MS)
  expect([FakeWorker.count - count, FakeWorker.last.stopped]).toEqual([1, false])
})

it('does not give two examples to one worker', async () => {
  const count = FakeWorker.count
  const runs = [start(), start()]
  expect(FakeWorker.count - count).toBe(2)
  for (const run of runs) run.catch(() => {})
  await vi.advanceTimersByTimeAsync(LOAD_LIMIT_MS)
})

it('keeps only one worker after two examples at the same time', async () => {
  const runs = [start(), FakeWorker.last, start(), FakeWorker.last]
  for (const worker of [runs[1], runs[3]]) worker.onmessage({ data: { result: 1 } })
  await Promise.all([runs[0], runs[2]])
  expect([runs[1].stopped, runs[3].stopped]).toEqual([false, true])
})

it('has a separate limit for the sample data', async () => {
  const run = start()
  const check = expect(run).rejects.toMatchObject({ type: 'time-limit', message: expect.stringContaining('sample data') })
  await vi.advanceTimersByTimeAsync(LOAD_LIMIT_MS)
  expect(FakeWorker.last.stopped).toBe(true)
  await check
})

// [utest->dsn~book-worker~2]
it.each([['sparql', 5000], ['count', 5000], ['shacl', 30_000]])('stops %s after %i ms and not before', async (kind, limit) => {
  expect(LIMITS_MS[kind]).toBe(limit)
  const run = start(kind)
  await vi.advanceTimersByTimeAsync(LOAD_LIMIT_MS / 2)
  send({ ready: true })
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
  const other = start()
  FakeWorker.last.onmessage({ data: { error: { type: 'syntax', message: 'm', key: 'graphName', values: { name: 'g' } } } })
  await expect(other).rejects.toMatchObject({ key: 'graphName', values: { name: 'g' } })
})

it('reports a worker that cannot start', async () => {
  const run = start()
  FakeWorker.last.onerror({ message: 'no script' })
  await expect(run).rejects.toMatchObject({ type: 'internal', message: 'no script' })
  expect(FakeWorker.last.stopped).toBe(true)
  const other = start()
  FakeWorker.last.onerror({})
  await expect(other).rejects.toMatchObject({ key: 'noWorker' })
})

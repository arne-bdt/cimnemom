import { afterEach, expect, it, vi } from 'vitest'
import { copyTime, keepGrid, problemOfCopy } from '../../src/ui/lib/copies.js'

afterEach(() => vi.unstubAllGlobals())

// [utest->dsn~ui-time-copy~2]
it('copies the data of one time to a free time', async () => {
  const times = ['2026-01-01T00:30:00Z']
  expect([problemOfCopy({ to: '', times }) !== '', problemOfCopy({ to: '2026-01-01T00:30:00.000Z', times }) !== '', problemOfCopy({ to: '2033-01-01T00:00:00Z', times })]).toEqual([true, true, ''])
  vi.stubGlobal('fetch', vi.fn(async () => new Response('{}')))
  await copyTime('/d', { branch: 'main', mas: ['a', 'b'], from: 't1', to: 't2', author: 'Zoë' })
  const [path, { body }] = fetch.mock.calls[0]
  expect([path, body]).toEqual(['/d/context/copy?branch=main&mas=a&mas=b&scenarioTime=t1', '{"scenarioTime":"t2"}'])
})
it('makes the name of a branch free again after an error', async () => {
  const requests = []
  vi.stubGlobal('fetch', vi.fn(async (path, { method }) => { requests.push(`${method} ${path}`); return path.includes('/context/copy') ? new Response('{"detail":"no"}', { status: 409 }) : new Response('{}') }))
  await expect(keepGrid('/d', 'd', { name: 'x', grid: 'temporary-1', to: 't' })).rejects.toThrow('no')
  expect(requests).toEqual(['POST /d/version/branches', 'POST /d/context/copy?branch=x', 'DELETE /d/version/branches/x'])
})

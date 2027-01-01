import { afterEach, describe, expect, it, vi } from 'vitest'

afterEach(() => { vi.unstubAllGlobals(); vi.resetModules() })
const USUAL = { maxFound: 10000, maxFindings: 5000, maxReports: 20, maxRuns: 500, maxImports: 1000, maxTimes: 3000, parallelUploads: 1, parallelTimes: 6, maxColumns: 100, maxValues: 5_000_000, maxSubstations: 1000, nearDays: 7, gridCheckSeconds: 60 }
/** Each test needs a new page. */
const load = () => import('../../src/ui/lib/limits.js')

// [utest->dsn~page-limits~5]
describe('the limits of the pages', () => {
  it('come from the service one time', async () => {
    const { limits, readLimits } = await load()
    vi.stubGlobal('fetch', vi.fn(async () => new Response(JSON.stringify({ maxFound: 7, maxFindings: 8, maxReports: 9, maxRuns: 10, maxImports: 11, maxTimes: 12, parallelUploads: 3, parallelTimes: 4, maxColumns: 5, maxValues: 6, maxSubstations: 13, nearDays: 14, gridCheckSeconds: 15 }))))
    const first = readLimits()
    // The page does not wait for the answer.
    expect(limits()).toEqual(USUAL)
    await first
    await readLimits()
    expect(limits()).toEqual({ maxFound: 7, maxFindings: 8, maxReports: 9, maxRuns: 10, maxImports: 11, maxTimes: 12, parallelUploads: 3, parallelTimes: 4, maxColumns: 5, maxValues: 6, maxSubstations: 13, nearDays: 14, gridCheckSeconds: 15 })
    expect(fetch.mock.calls.map(([path]) => path)).toEqual(['/limits'])
  })
  it('have usual values without an answer, and the page asks again later', async () => {
    const { limits, readLimits } = await load()
    vi.stubGlobal('fetch', vi.fn(async () => new Response('', { status: 404 })))
    await readLimits()
    expect(limits()).toEqual(USUAL)
    await readLimits()
    expect(fetch).toHaveBeenCalledTimes(2)
  })
  it('do not accept a value that would stop a page', async () => {
    const { adviceFor, limits, setLimits } = await load()
    setLimits({ maxFound: 0, maxFindings: 'x', maxReports: 3, other: 1 })
    expect(limits()).toEqual({ ...USUAL, maxReports: 3 })
    expect(adviceFor('nmm.ui.max-found')).toBe('An administrator can increase the setting nmm.ui.max-found.')
  })
})

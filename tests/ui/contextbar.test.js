import { afterEach, describe, expect, it, vi } from 'vitest'
import { authoritiesText, automaticTime, choicesOf, specialText } from '../../src/ui/lib/contextbar.js'
import { pagesOf } from '../../src/ui/lib/paging.js'
import { deleteBranchWithData, unsavedText } from '../../src/ui/lib/session.js'
import { VIEWS, hasContext } from '../../src/ui/lib/views.js'

const entry = (mas, scenarioTime, kind = 'grid') => ({ kind, data: { mas, scenarioTime } })
const entries = [entry('http://b.example/X', '2026-01-01T00:00:00Z'), entry('http://a.example/X', '2026-01-01T01:00:00Z'), entry('http://common.example', '2020-01-01T00:00:00Z', 'common')]
const selection = { mas: [], scenarioTime: '', start: '', version: '' }

// [utest->dsn~ui-context-bar~1]
describe('the bar with the selected data', () => {
  it('offers the authorities and the times of the grids, and keeps an unknown selection', () => {
    expect(choicesOf(entries, selection)).toEqual({ authorities: ['http://a.example/X', 'http://b.example/X'], times: ['2026-01-01T00:00:00Z', '2026-01-01T01:00:00Z'] })
    const other = choicesOf(entries, { ...selection, mas: ['http://c.example'], scenarioTime: '2027-01-01T00:00:00Z' })
    expect([other.authorities.at(-1), other.times.at(-1)]).toEqual(['http://c.example', '2027-01-01T00:00:00Z'])
  })
  it('names the selected authorities', () => {
    expect(authoritiesText(selection)).toBe('All')
    expect(authoritiesText({ mas: ['http://a.example/X', 'http://b.example/X'] })).toBe('a.example/X, b.example/X')
    expect(authoritiesText({ mas: ['a', 'b', 'c'] })).toBe('3 selected')
  })
  it('shows the newest time of the selected authorities', () => {
    const [all, one] = [automaticTime(entries, selection), automaticTime(entries, { ...selection, mas: ['http://b.example/X'] })]
    expect(all).not.toBe(one)
    expect(automaticTime(entries, { ...selection, scenarioTime: '2026-01-01T00:00:00Z' })).toBe(all)
  })
  it('tells if the page "Context" limits the data', () => {
    expect(specialText(selection)).toBe('')
    expect(specialText({ start: 'SV', version: '7' })).toBe('newest SV and its inputs, exchanged version 7')
  })
  it('is on each page with data of a context', () => {
    const shown = (more) => hasContext({ ...selection, object: '', type: '', report: '', ...more })
    expect(Object.keys(VIEWS).filter((view) => shown({ view }))).toEqual(['objects', 'structure', 'object', 'table', 'edit', 'series', 'diagrams', 'diagram', 'results', 'map', 'draw', 'calculation', 'differences', 'validation', 'context'])
    // The object already decides the data, and a report has a selection of its own.
    expect([shown({ view: 'edit', object: 'urn:x' }), shown({ view: 'validation', report: '1' })]).toEqual([false, false])
  })
})

// [utest->dsn~ui-paging~1]
describe('the pages of a list', () => {
  it('have a position and the numbers of the pages before and after', () => {
    expect(pagesOf(0, 50, 50)).toBe(null)
    expect(pagesOf(0, 50, 1200, 'object')).toEqual({ text: '1 to 50 of 1,200 objects', previous: null, next: 1 })
    expect(pagesOf(2, 50, 107, 'object')).toEqual({ text: '101 to 107 of 107 objects', previous: 1, next: null })
  })
  it('have a way back if the list became shorter', () => {
    expect(pagesOf(9, 50, 107, 'object')).toEqual({ text: 'This page is empty. The list has 107 objects.', previous: 2, next: null })
  })
})

// [utest->dsn~ui-delete-branch~1]
describe('the deletion of a branch', () => {
  afterEach(() => vi.unstubAllGlobals())
  it('includes unsaved changes only after the second question', async () => {
    const fetch = vi.fn(async () => new Response(null, { status: 204 }))
    vi.stubGlobal('fetch', fetch)
    await deleteBranchWithData('demo', 'wind.park', false, 'anna')
    await deleteBranchWithData('demo', 'wind.park', true, 'anna')
    expect(fetch.mock.calls.map(([address, { method }]) => `${method} ${address}`)).toEqual(['DELETE /demo/version/branches/wind.park?data=true', 'DELETE /demo/version/branches/wind.park?data=true&unsaved=true'])
  })
  it('tells how much work it destroys', () => {
    expect(unsavedText({ message: 'The deletion would destroy unsaved work in 1 temporary branch. The last use was 5 minutes ago. To delete it, add "unsaved=true".' }))
      .toBe('The deletion would destroy unsaved work in 1 temporary branch. The last use was 5 minutes ago.')
    expect(unsavedText({ message: 'A different text.' })).toBe('A different text.')
  })
})

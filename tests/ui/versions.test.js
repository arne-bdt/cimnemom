import { describe, expect, it } from 'vitest'
import { ServiceError, canRetry } from '../../src/ui/lib/api.js'
import { defaultDataset, rememberDataset } from '../../src/ui/lib/datasets.js'
import { titleFrom } from '../../src/ui/lib/reviews.js'
import { titlesOf, versionName } from '../../src/ui/lib/versions.js'

// [utest->dsn~ui-version-names~1]
it('names a version by its purpose, with the technical name', () => {
  const titles = titlesOf([{ project: { branch: 'wind', title: 'Wind park', closed: false } }, { project: { branch: 'old', title: 'Old', closed: true } }],
    [{ branch: 'fix', title: 'Second', closed: false, changed: '2026-02-01' }, { branch: 'fix', title: 'First', closed: false, changed: '2026-01-01' }, { branch: 'wind', title: 'Review', closed: false, changed: '2026-01-01' }], 'OFFICIAL')
  expect(['branch=main', 'branch=wind', 'branch=fix', 'branch=old', 'tag=v1', 'commit=0199-12345678'].map((at) => versionName(at, titles)))
    .toEqual(['Official data (main)', 'Project: Wind park (wind)', 'Changes: Second (fix)', 'Branch old', 'Marked state v1 (tag)', 'State of one change (commit 12345678)'])
  expect(versionName('branch=main')).toBe('Current data (main)')
})

// [utest->dsn~ui-first-dataset~1]
describe('the first dataset', () => {
  const CONTENT = { study: 'SCENARIO', demo: 'TEST', grid: 'OFFICIAL', other: 'TEST' }
  const session = async (name) => ({ content: CONTENT[name] ?? null })
  const storage = () => { const items = new Map(); return { getItem: (name) => items.get(name) ?? null, setItem: (name, value) => items.set(name, value) } }
  const first = async (names, own = storage()) => (await defaultDataset(names, session, own)).dataset
  it('is the last one, then official data, and never a scenario if there is other data', async () => {
    expect(await first(['a-study', 'demo', 'grid'])).toBe('grid')
    expect(await first(['study', 'demo'])).toBe('demo')
    expect(await first(['study'])).toBe('study')
    const own = storage()
    rememberDataset('demo', await session('demo'), own)
    rememberDataset('study', await session('study'), own)
    expect(await first(['study', 'demo', 'grid'], own)).toBe('demo')
    // The user lost the access to it.
    expect(await first(['study', 'grid'], own)).toBe('grid')
  })
})

// [utest->dsn~ui-problems~1]
it('offers a second try only if it can help', () => {
  const problem = (status, code) => new ServiceError('text', code, [], [], null, status)
  expect([problem(0, 'no_answer'), problem(503), problem(429), new Error('text')].map(canRetry)).toEqual([true, true, true, true])
  expect([problem(400), problem(403), problem(404)].map(canRetry)).toEqual([false, false, false])
})

// [utest->dsn~ui-save-form~1]
it('proposes the message of the newest commit as the title of a change set', () => {
  const titles = (...messages) => titleFrom(messages.map((message) => ({ message })))
  expect([titles('Merge main into x', 'Correct a line\nMore text', 'Older'), titles('Revert 1'), titles()]).toEqual(['Correct a line', '', ''])
})

import { afterEach, expect, test, vi } from 'vitest'
import * as access from '../../src/ui/lib/access.js'
import { entryText, isChanged, readChangeSet, stepsOf } from '../../src/ui/lib/reviews.js'

const session = (rights) => access.setSession({ login: true, user: 'anna', name: 'Anna', roles: [], rights, grants: [], protectedBranches: ['main'] })
afterEach(() => { access.setSession(null); vi.unstubAllGlobals() })
const texts = (status, rest) => stepsOf({ status, into: 'main', closed: false, ...rest }).map((step) => step.text)

// [utest->dsn~ui-review~2]
test('the steps depend on the status and the rights', () => {
  session(['READ', 'EDIT'])
  expect(texts('DRAFT')).toEqual(['Ask for a review', 'Add the comment'])
  expect(texts('IN_REVIEW')).toEqual(['Set back to draft', 'Add the comment'])
  expect(texts('IN_REVIEW', { into: 'work' })).toContain('Approve and merge')
  session(['READ', 'EDIT', 'APPROVE'])
  expect(texts('IN_REVIEW')).toEqual(['Approve and merge', 'Reject', 'Set back to draft', 'Add the comment'])
  expect(texts('REJECTED')).toEqual(['Ask for a review', 'Set back to draft', 'Add the comment'])
  expect(texts('APPROVED')).toEqual([])
  expect(texts('REJECTED', { closed: true })).toEqual([])
  session(['READ'])
  expect(texts('IN_REVIEW')).toEqual([])
})

test('a new commit after the request for a review is visible', () => {
  const set = { status: 'IN_REVIEW', history: [{ status: 'IN_REVIEW', commit: 'a' }, { status: 'REJECTED' }, { status: 'IN_REVIEW', commit: 'b' }, { comment: 'x' }] }
  expect(isChanged(set, 'b')).toBe(false)
  expect(isChanged(set, 'a')).toBe(true)
  expect(isChanged({ ...set, status: 'REJECTED' }, 'c')).toBe(false)
})

test('the page shows the open change set of a branch', async () => {
  const sets = [{ id: 4, into: 'main', status: 'REJECTED', closed: true }, { id: 3, into: 'main', status: 'APPROVED' }, { id: 2, into: 'main', status: 'DRAFT' }, { id: 1, into: 'x', status: 'DRAFT' }]
  let answer = sets
  const fetch = vi.fn(async () => new Response(JSON.stringify(answer)))
  vi.stubGlobal('fetch', fetch)
  expect((await readChangeSet('/grid', 'a b', 'main')).id).toBe(2)
  expect(fetch.mock.calls[0][0]).toBe('/grid/change-sets?branch=a+b')
  answer = sets.slice(0, 2)
  expect((await readChangeSet('/grid', 'a', 'main')).id).toBe(3)
  answer = sets.slice(0, 1)
  expect(await readChangeSet('/grid', 'a', 'main')).toBe(null)
})

test('the history is a text', () => {
  expect(entryText({ status: 'DRAFT', title: 'x' }, 0)).toBe('made the change set with the status "draft"')
  expect(entryText({ status: 'IN_REVIEW', title: 'y' }, 1)).toBe('set the status "in review" and changed the title to "y"')
  expect(entryText({ comment: 'z' }, 2)).toBe('wrote a comment')
})

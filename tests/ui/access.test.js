import { afterEach, expect, test, vi } from 'vitest'
import * as access from '../../src/ui/lib/access.js'
import { problemOfBranch, readAuthor } from '../../src/ui/lib/session.js'

const session = (rights) => ({ login: true, user: 'anna', name: 'Anna', roles: ['modeler'], rights, grants: [], protectedBranches: ['main'] })
afterEach(() => { access.setSession(null); vi.unstubAllGlobals() })

// [utest->dsn~ui-session~1]
test('without a login, the user can do everything', () => {
  expect(access.may('GRANT')).toBe(true)
  expect(access.mayChange('main')).toBe(true)
  expect(readAuthor({ getItem: () => 'Zoë' })).toBe('Zoë')
})

test('the login supplies the author and the rights', () => {
  access.setSession(session(['READ', 'EDIT']))
  expect(readAuthor({ getItem: () => 'Zoë' })).toBe('anna')
  expect(access.may('CONFIGURE')).toBe(false)
  expect(access.mayChange('main')).toBe(false)
  expect(access.mayChange('work')).toBe(true)
  access.setSession(session(['READ', 'EDIT', 'APPROVE']))
  expect(access.mayMerge('main')).toBe(true)
  access.setSession(session(['READ']))
  expect(access.mayChange('work')).toBe(false)
})

// [utest->dsn~ui-review~2]
test('the name of a new branch is free and simple', () => {
  const refs = [{ type: 'branch', name: 'main' }]
  expect(problemOfBranch('', refs)).toMatch(/Enter/)
  expect(problemOfBranch('main', refs)).toMatch(/exists/)
  expect(problemOfBranch('temporary-1', refs)).toMatch(/Use letters/)
  expect(problemOfBranch('a b', refs)).toMatch(/Use letters/)
  expect(problemOfBranch('work-1', refs)).toBe('')
})

// [utest->dsn~ui-permissions~4]
test('a permission always contains the operation Read', () => {
  const form = { type: 'group', name: ' /Planning ', dataset: '', mas: '', profile: 'SSH', operations: ['DELETE'], approveOwn: false }
  expect(access.grantOf(form)).toEqual({ subject: 'group:/Planning', dataset: '*', mas: '*', profile: 'SSH', operations: ['READ', 'DELETE'], approveOwn: false })
  expect(access.problemOfGrant(form, [])).toBe('')
  expect(access.problemOfGrant(form, [access.grantOf(form)])).toMatch(/same user/)
  expect(access.problemOfGrant({ ...form, name: 'Planning' }, [])).toMatch(/slash/)
  expect(access.problemOfGrant({ ...form, name: ' ' }, [])).toMatch(/Enter/)
  expect(access.problemOfGrant({ ...form, profile: 'http://a' }, [])).toMatch(/short name/)
})

test('the form can change an entry', () => {
  const [first, second] = [{ subject: 'user:a:b', dataset: '*', mas: 'http://a', profile: 'SSH', operations: ['READ'], approveOwn: false }, access.grantOf(access.newGrant())]
  expect(access.formOfGrant(first)).toEqual({ type: 'user', name: 'a:b', dataset: '', mas: 'http://a', profile: 'SSH', operations: ['READ'], approveOwn: false })
  expect(access.grantOf(access.formOfGrant(first))).toEqual(first)
  expect(access.problemOfGrant(access.formOfGrant(first), [first, second], first)).toBe('')
  expect(access.problemOfGrant(access.formOfGrant(second), [first, second], first)).toMatch(/same user/)
})

test('a name that nobody uses gets a warning', () => {
  const known = { datasets: ['demo'], authorities: ['http://a'], profiles: ['EQ'] }
  expect(access.unknownNames({ dataset: ' Demo', mas: '', profile: '*' }, known)).toEqual([])
  expect(access.unknownNames({ dataset: 'dmo', mas: 'http://b', profile: 'EG' }, known)).toHaveLength(3)
})

test('the history shows what changed', () => {
  const grant = (subject, ...operations) => ({ subject, dataset: '*', mas: '*', profile: '*', operations, approveOwn: false })
  const before = [grant('role:modeler', 'READ', 'UPDATE'), grant('user:a', 'READ'), grant('user:b', 'READ', 'CREATE')]
  const now = [grant('user:c', 'READ'), grant('user:b', 'CREATE', 'READ'), grant('role:modeler', 'READ')]
  expect(access.differencesOf(now, before)).toEqual({ added: [now[0]], removed: [before[1]], changed: [now[2]] })
})

test('the names of the users', () => {
  expect(access.subjectText('role:model-manager')).toBe('role Model manager')
  expect(access.subjectText('group:/A:B')).toBe('group /A:B')
})

test('the change contains the version that the user read', async () => {
  const fetch = vi.fn(async () => new Response('{"number":4}', { headers: { 'Content-Type': 'application/json' } }))
  vi.stubGlobal('fetch', fetch)
  await access.writePermissions({ number: 3 }, [])
  const [, options] = fetch.mock.calls[0]
  expect(new Headers(options.headers).get('If-Match')).toBe('"3"')
  expect(JSON.parse(options.body)).toEqual({ grants: [] })
})

test('a manager needs a permission to approve the own changes', () => {
  const manager = (approveOwn) => ({ ...session(['READ', 'EDIT', 'APPROVE']), grants: [{ approveOwn }] })
  access.setSession(manager(false))
  expect([access.mayMerge('main'), access.mayChange('main'), access.mayChange('work')]).toEqual([true, false, true])
  expect(access.whoChanges('main')).toMatch(/different model manager/)
  access.setSession(manager(true))
  expect(access.mayChange('main')).toBe(true)
  expect(access.problemOfGrant({ ...access.newGrant(), approveOwn: true }, [])).toMatch(/only read/)
})

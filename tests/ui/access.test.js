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
  expect(access.mayChange('main')).toBe(true)
  access.setSession(session(['READ']))
  expect(access.mayChange('work')).toBe(false)
})

// [utest->dsn~ui-review~1]
test('the name of a new branch is free and simple', () => {
  const refs = [{ type: 'branch', name: 'main' }]
  expect(problemOfBranch('', refs)).toMatch(/Enter/)
  expect(problemOfBranch('main', refs)).toMatch(/exists/)
  expect(problemOfBranch('temporary-1', refs)).toMatch(/Use letters/)
  expect(problemOfBranch('a b', refs)).toMatch(/Use letters/)
  expect(problemOfBranch('work-1', refs)).toBe('')
})

// [utest->dsn~ui-permissions~1]
test('a permission always contains the operation Read', () => {
  const form = { type: 'group', name: ' /Planning ', mas: '', profile: 'SSH', operations: ['DELETE'] }
  expect(access.grantOf(form)).toEqual({ subject: 'group:/Planning', mas: '*', profile: 'SSH', operations: ['READ', 'DELETE'] })
  expect(access.problemOfGrant(form, [])).toBe('')
  expect(access.problemOfGrant(form, [access.grantOf(form)])).toMatch(/same user/)
  expect(access.problemOfGrant({ ...form, name: 'Planning' }, [])).toMatch(/slash/)
  expect(access.problemOfGrant({ ...form, name: ' ' }, [])).toMatch(/Enter/)
  expect(access.problemOfGrant({ ...form, profile: 'http://a' }, [])).toMatch(/short name/)
})

test('the texts and the lists of the page', () => {
  expect(access.subjectText('role:model-manager')).toBe('role Model manager')
  expect(access.subjectText('group:/A:B')).toBe('group /A:B')
  expect(access.readRestricted('SSH, EQ;SSH\n')).toEqual(['EQ', 'SSH'])
  expect(access.withoutReader([{ profile: '*' }, { profile: 'EQ' }], ['EQ', 'SSH'])).toEqual(['SSH'])
})

test('the change contains the version that the user read', async () => {
  const fetch = vi.fn(async () => new Response('{"number":4}', { headers: { 'Content-Type': 'application/json' } }))
  vi.stubGlobal('fetch', fetch)
  await access.writePermissions({ number: 3 }, [], ['SSH'])
  const [, options] = fetch.mock.calls[0]
  expect(new Headers(options.headers).get('If-Match')).toBe('"3"')
  expect(JSON.parse(options.body)).toEqual({ grants: [], restricted: ['SSH'] })
})

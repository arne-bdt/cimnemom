import { change, read } from './api.js'

/** The user of the page, and the permissions of all users. */

/** Without a login, the user has all rights. */
const LOCAL = { login: false, user: null, name: null, roles: [], rights: ['READ', 'EDIT', 'APPROVE', 'CONFIGURE', 'GRANT'], grants: [], protectedBranches: [] }
let session = LOCAL
export const getSession = () => session
export const setSession = (value) => { session = value ?? LOCAL }

// [impl->dsn~ui-session~1]
export const readSession = (dataset, signal) => read(`/session${dataset ? `?${new URLSearchParams({ dataset })}` : ''}`, signal)
/** End the session here and in the login server. */
export async function logout() {
  const { location: address } = await change('/logout')
  location.assign(address)
}
export const may = (right) => session.rights.includes(right)
/** The server makes the decision for each change. The page only hides actions that cannot succeed. */
export const mayChange = (branch) => may('EDIT') && (may('APPROVE') || !session.protectedBranches.includes(branch))

export const ROLES = [['model-user', 'Model user'], ['modeler', 'Modeler'], ['model-manager', 'Model manager'], ['model-administrator', 'Model administrator']]
export const OPERATIONS = [['READ', 'Read'], ['CREATE', 'Create'], ['UPDATE', 'Change'], ['DELETE', 'Delete']]
export const RIGHTS = { READ: 'read data', EDIT: 'change data in branches', APPROVE: 'change protected branches', CONFIGURE: 'change schemas, rules and datasets', GRANT: 'change permissions' }
export const SUBJECTS = [['role', 'Role'], ['group', 'Group'], ['user', 'User']]

// [impl->dsn~ui-permissions~1]
export function subjectText(subject) {
  const [type, ...rest] = subject.split(':')
  const name = rest.join(':')
  return type === 'role' ? `role ${ROLES.find(([id]) => id === name)?.[1] ?? name}` : `${type} ${name}`
}

export const newGrant = () => ({ type: 'role', name: 'modeler', mas: '*', profile: '*', operations: ['READ'] })

/** The entry for the server. A user who can change data can always read it. */
export const grantOf = (form) => ({ subject: `${form.type}:${form.name.trim()}`, mas: form.mas.trim() || '*', profile: form.profile.trim() || '*',
  operations: OPERATIONS.map(([id]) => id).filter((id) => id === 'READ' || form.operations.includes(id)) })

export function problemOfGrant(form, grants) {
  if (!form.name.trim()) return 'Enter who gets the permission.'
  if (form.type === 'group' && !form.name.trim().startsWith('/')) return 'The name of a group starts with a slash, for example /Planning.'
  if (!/^(\*|[A-Za-z0-9._-]+)$/.test(form.profile.trim() || '*')) return 'The profile is a short name, for example SSH.'
  const grant = grantOf(form)
  return grants.some((other) => ['subject', 'mas', 'profile'].every((key) => other[key] === grant[key])) ? 'There is an entry for the same user and the same data. Delete it first.' : ''
}

export const readRestricted = (text) => [...new Set(text.split(/[\s,;]+/).filter(Boolean))].sort()

/** Warn before an administrator hides data from all users. */
export const withoutReader = (grants, restricted) => restricted.filter((profile) => !grants.some((grant) => grant.profile === profile))

export async function readPermissions(signal) {
  const [version, history] = await Promise.all([read('/permissions', signal), read('/permissions/history?limit=20', signal)])
  return { ...version, history }
}
export const writePermissions = (version, grants, restricted) =>
  change('/permissions', { method: 'PUT', type: 'application/json', expected: String(version.number), body: JSON.stringify({ grants, restricted }) })

import { change, read } from './api.js'

/** The user of the page, and the permissions of all users. */

/** Without a login, the user has all rights. */
const LOCAL = { login: false, user: null, name: null, roles: [], rights: ['READ', 'EDIT', 'APPROVE', 'CONFIGURE', 'GRANT'], grants: [], protectedBranches: [], notice: null, content: null }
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
// [impl->dsn~login-notice~1]
export const readNotice = async (signal) => (await read('/notice', signal)).text
export const saveNotice = (text) => change('/notice', { method: 'PUT', type: 'application/json', body: JSON.stringify({ text }) })
/** The session remembers the text. After a change of the text, the user must read it again. */
export const confirmNotice = (text) => change('/session/notice', { type: 'application/json', body: JSON.stringify({ text }) })

// [impl->dsn~official-data~1]
/** What a dataset contains: the name for the users, and its explanation */
export const CONTENTS = {
  OFFICIAL: ['Official data', 'The data that your organization uses for its work.'],
  TEST: ['Test data', 'Data for tests and exercises. It is not official.'],
  SCENARIO: ['Scenario', 'An isolated copy for a study. It is never official.'],
}
export const saveContent = (dataset, content) => change(`/datasets/${encodeURIComponent(dataset)}/content`, { method: 'PUT', type: 'application/json', body: JSON.stringify(content) })
export const may = (right) => session.rights.includes(right)
/** The server makes the decision for each change. The page only hides actions that cannot succeed. */
export const isProtected = (branch) => session.protectedBranches.includes(branch)
export const mayMerge = (branch) => may('EDIT') && (may('APPROVE') || !isProtected(branch))
/** A change that goes directly into a protected branch has no second person. */
export const mayChange = (branch) => mayMerge(branch) && (!isProtected(branch) || session.grants.some((grant) => grant.approveOwn))
/** Tell why the user cannot change a branch directly. */
export const whoChanges = (branch) => may('APPROVE') ? `A different model manager must approve your changes of the branch ${branch}.` : `Only a model manager can change the branch ${branch}.`

export const ROLES = [['model-user', 'Model user'], ['modeler', 'Modeler'], ['model-manager', 'Model manager'], ['model-administrator', 'Model administrator']]
export const OPERATIONS = [['READ', 'Read'], ['CREATE', 'Create'], ['UPDATE', 'Change'], ['DELETE', 'Delete']]
export const RIGHTS = { READ: 'read data', EDIT: 'change data in branches', APPROVE: 'change protected branches', CONFIGURE: 'change schemas, rules and datasets', GRANT: 'change permissions' }
export const SUBJECTS = [['role', 'Role'], ['group', 'Group'], ['user', 'User']]

// [impl->dsn~ui-permissions~3]
export function subjectText(subject) {
  const [type, ...rest] = subject.split(':')
  const name = rest.join(':')
  return type === 'role' ? `role ${ROLES.find(([id]) => id === name)?.[1] ?? name}` : `${type} ${name}`
}

export const newGrant = () => ({ type: 'role', name: 'modeler', dataset: '*', mas: '*', profile: '*', operations: ['READ'], approveOwn: false })

/** The entry for the server. A user who can change data can always read it. */
export const grantOf = (form) => ({ subject: `${form.type}:${form.name.trim()}`, dataset: form.dataset.trim() || '*', mas: form.mas.trim() || '*', profile: form.profile.trim() || '*',
  operations: OPERATIONS.map(([id]) => id).filter((id) => id === 'READ' || form.operations.includes(id)), approveOwn: form.approveOwn })

export function problemOfGrant(form, grants) {
  if (!form.name.trim()) return 'Enter who gets the permission.'
  if (form.type === 'group' && !form.name.trim().startsWith('/')) return 'The name of a group starts with a slash, for example /Planning.'
  if (!/^(\*|[A-Za-z0-9._-]+)$/.test(form.profile.trim() || '*')) return 'The profile is a short name, for example SSH.'
  const grant = grantOf(form)
  if (grant.approveOwn && grant.operations.length < 2) return 'A user who can only read data has no own changes to approve.'
  return grants.some((other) => ['subject', 'dataset', 'mas', 'profile'].every((key) => other[key] === grant[key])) ? 'There is an entry for the same user and the same data. Delete it first.' : ''
}

export async function readPermissions(signal) {
  const [version, history] = await Promise.all([read('/permissions', signal), read('/permissions/history?limit=20', signal)])
  return { ...version, history }
}
export const writePermissions = (version, grants) =>
  change('/permissions', { method: 'PUT', type: 'application/json', expected: String(version.number), body: JSON.stringify({ grants }) })

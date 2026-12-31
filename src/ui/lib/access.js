import { change, read } from './api.js'
import { TYPES } from './datasets.js'

/** The user of the page, and the permissions of all users. */

/** Without a login, the user has all rights. */
const LOCAL = { login: false, user: null, name: null, roles: [], rights: ['READ', 'EDIT', 'APPROVE', 'CONFIGURE', 'RULES', 'GRANT'], grants: [], protectedBranches: [], internalProfiles: [], parallelImports: 1, notice: null, content: null, datasetTypes: [], type: null, isCopy: false, isCreator: false }
let session = LOCAL
export const getSession = () => session
export const setSession = (value) => { session = value ? { internalProfiles: [], ...value } : LOCAL }

// [impl->dsn~ui-session~2]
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

// [impl->dsn~official-data~2]
/** What a dataset contains: the name for the users, and its explanation */
export const CONTENTS = {
  OFFICIAL: ['Official data', 'The data that your organization uses for its work.'],
  TEST: ['Test data', 'Data for tests and exercises. It is not official.'],
  STUDY: TYPES.STUDY,
}
export const saveContent = (dataset, content) => change(`/datasets/${encodeURIComponent(dataset)}/content`, { method: 'PUT', type: 'application/json', body: JSON.stringify(content) })
export const may = (right) => session.rights.includes(right)
/** The server makes the decision for each change. The page only hides actions that cannot succeed. */
export const isProtected = (branch) => session.protectedBranches.includes(branch)
export const mayMerge = (branch) => may('EDIT') && (may('APPROVE') || !isProtected(branch))
/** A change that goes directly into a protected branch has no second person. */
export const mayChange = (branch) => mayMerge(branch) && (!isProtected(branch) || session.grants.some((grant) => grant.approveOwn))
// [impl->dsn~internal-profiles~1]
export const isInternal = (profile) => session.internalProfiles.includes(profile)
/** The internal profiles in a list, each one time. */
export const internalOf = (profiles) => session.internalProfiles.filter((name) => profiles.includes(name))
/** Only a permission that names an internal profile permits changes of its data. */
export const mayChangeProfile = (profile) => !session.login || !isInternal(profile) || session.grants.some((grant) => grant.profile === profile && grant.operations.length > 1)
export const whoChangesProfile = (names) => `${names.join(', ')} ${names.length === 1 ? 'is an internal profile' : 'are internal profiles'}. To change this data, you need a permission that names the profile. A model administrator can give it to you.`
/** Tell why the user cannot change a branch directly. */
export const whoChanges = (branch) => may('APPROVE') ? `A different model manager must approve your changes of the branch ${branch}.` : `Only a model manager can change the branch ${branch}.`

export const ROLES = [['model-user', 'Model user'], ['modeler', 'Modeler'], ['model-manager', 'Model manager'], ['model-administrator', 'Model administrator']]
export const OPERATIONS = [['READ', 'Read'], ['CREATE', 'Create'], ['UPDATE', 'Change'], ['DELETE', 'Delete']]
export const RIGHTS = { READ: 'read data', EDIT: 'change data in branches', APPROVE: 'change protected branches', CONFIGURE: 'change schemas, shapes and datasets', RULES: 'change rule sets, quality gates and severities', GRANT: 'change permissions' }
export const SUBJECTS = [['role', 'Role'], ['group', 'Group'], ['user', 'User'], ['workflow', 'Workflow']]

// [impl->dsn~ui-permissions~8]
export function subjectText(subject) {
  const [type, ...rest] = subject.split(':')
  const name = rest.join(':')
  return type === 'role' ? `role ${ROLES.find(([id]) => id === name)?.[1] ?? name}` : `${type} ${name}`
}

// [impl->dsn~ui-permissions~8]
const ARCHIVE = 'archive:'
/** An entry can apply to an archive of deliveries. Then the field for the dataset contains its name with a prefix. The result is null for a dataset. */
export const archiveOfGrant = (dataset) => dataset.trim().startsWith(ARCHIVE) ? dataset.trim().slice(ARCHIVE.length) : null
export const grantForArchive = (name) => `${ARCHIVE}${name}`
export const placeText = (dataset) => dataset === '*' ? 'all' : archiveOfGrant(dataset) === null ? dataset : `archive ${archiveOfGrant(dataset)}`
/** The entries that apply to each new archive. */
export const grantsOfNewArchive = (grants) => grants.filter(({ dataset }) => dataset === '*')

export const newGrant = () => ({ type: 'role', name: 'modeler', dataset: '', mas: '', profile: '', operations: ['READ'], approveOwn: false })
/** The form with the values of an entry. An empty field is the same as a star. */
export function formOfGrant(grant) {
  const [type, ...name] = grant.subject.split(':')
  const textOf = (value) => value === '*' ? '' : value
  return { type, name: name.join(':'), dataset: textOf(grant.dataset), mas: textOf(grant.mas), profile: textOf(grant.profile), operations: [...grant.operations], approveOwn: Boolean(grant.approveOwn) }
}
/** A new permission for a workflow. The page of the workflow has a link to this form. */
export const grantOfWorkflow = (name, dataset) => ({ ...newGrant(), type: 'workflow', name, dataset })

/** The entry for the server. A user who can change data can always read it. */
export const grantOf = (form) => ({ subject: `${form.type}:${form.name.trim()}`, dataset: form.dataset.trim() || '*', mas: form.mas.trim() || '*', profile: form.profile.trim() || '*',
  operations: OPERATIONS.map(([id]) => id).filter((id) => id === 'READ' || form.operations.includes(id)), approveOwn: form.type !== 'workflow' && form.approveOwn })

const KEYS = ['subject', 'dataset', 'mas', 'profile']
const keyOf = (grant) => JSON.stringify(KEYS.map((key) => grant[key]))
const isSame = (one, other) => keyOf(one) === keyOf(other) && [...one.operations].sort().join() === [...other.operations].sort().join() && Boolean(one.approveOwn) === Boolean(other.approveOwn)

/** The entry in the newest list, or null if somebody changed or deleted it. The objects of each list are new. */
export const sameEntry = (grants, wanted) => wanted && grants.find((grant) => isSame(grant, wanted)) || null

/** @param changed the entry that the form changes, or null for a new one */
export function problemOfGrant(form, grants, changed = null) {
  if (!form.name.trim()) return 'Enter who gets the permission.'
  if (form.type === 'group' && !form.name.trim().startsWith('/')) return 'The name of a group starts with a slash, for example /Planning.'
  if (form.type === 'workflow' && !/^[a-z][a-z0-9-]{0,39}$/.test(form.name.trim())) return 'Enter the short name of the workflow, for example check-master-data.'
  if (!/^(\*|[A-Za-z0-9._-]+)$/.test(form.profile.trim() || '*')) return 'The profile is a short name, for example SSH.'
  const grant = grantOf(form)
  if (grant.approveOwn && grant.operations.length < 2) return 'A user who can only read data has no own changes to approve.'
  return grants.some((other) => other !== changed && keyOf(other) === keyOf(grant)) ? 'There is an entry for the same name and the same data. Select "Change" in its row.' : ''
}

/** Names that the service does not know. They are permitted, because data can come later. But a wrong letter gives a permission without an effect. */
export const unknownNames = (form, { datasets, authorities, profiles, archives = [] }) => [
  archiveOfGrant(form.dataset) === null ? [form.dataset, datasets, (name) => `There is no dataset "${name}".`] : [archiveOfGrant(form.dataset), archives, (name) => `There is no archive "${name}".`],
  [form.mas, authorities, (name) => `The open dataset contains no data of the authority "${name}".`],
  [form.profile, profiles, (name) => `The open dataset contains no data of the profile "${name}".`],
].filter(([name, known]) => name.trim() && name.trim() !== '*' && !known.some((other) => other.toLowerCase() === name.trim().toLowerCase())).map(([name, , text]) => text(name.trim()))

/** The internal profiles that nobody can change, because no entry names them. */
export const unchangeable = (grants) => session.internalProfiles.filter((name) => !grants.some((grant) => grant.profile === name && grant.operations.length > 1))
/** An entry for all profiles contains only the reading of internal profiles. */
export const isLimited = (grant) => grant.profile === '*' && grant.operations.length > 1 && session.internalProfiles.length > 0

// [impl->dsn~ui-permissions~8]
/** The model administrator always has the right "Rules". The service does not store this. */
export const ALWAYS_RULES = 'model-administrator'
/**
 * The roles with the right "Rules" after the changes, in the sequence of the service.
 * @param choices only the roles that the user changed. Thus a change of a different administrator stays.
 */
export const rolesAfter = (roles, choices) => ROLES.map(([id]) => id).filter((id) => id !== ALWAYS_RULES && (choices[id] ?? roles.includes(id))).sort()
export const roleNames = (roles) => ROLES.filter(([id]) => roles.includes(id)).map(([, text]) => text).join(', ')

/**
 * The differences between two versions of the permissions.
 * @param now the entries (grants) and the roles with the right "Rules" (rulesRoles)
 */
export function differencesOf({ grants, rulesRoles }, { grants: before, rulesRoles: rolesBefore }) {
  const [old, now] = [before, grants].map((list) => new Map(list.map((grant) => [keyOf(grant), grant])))
  return { added: grants.filter((grant) => !old.has(keyOf(grant))), removed: before.filter((grant) => !now.has(keyOf(grant))), changed: grants.filter((grant) => old.has(keyOf(grant)) && !isSame(grant, old.get(keyOf(grant)))),
    given: rulesRoles.filter((role) => !rolesBefore.includes(role)), taken: rolesBefore.filter((role) => !rulesRoles.includes(role)) }
}

// [impl->dsn~workflow-approval~2]
/** The approvals of definitions that a version added, and those that it ended without a new one. A text for each. */
export function approvalsOf({ approvals = [] }, { approvals: before = [] }) {
  const has = (list, one, keys) => list.some((other) => keys.every((key) => other[key] === one[key]))
  const text = ({ workflow, dataset }) => `workflow ${workflow} in ${dataset}`
  return { approved: approvals.filter((one) => !has(before, one, ['dataset', 'workflow', 'definition'])).map(text), ended: before.filter((one) => !has(approvals, one, ['dataset', 'workflow'])).map(text) }
}

export async function readPermissions(signal) {
  const [version, history] = await Promise.all([read('/permissions', signal), read('/permissions/history?limit=20', signal)])
  return { ...version, history }
}
/** @param permissions the complete new permissions, with the entries and the roles with the right "Rules" */
export const writePermissions = (version, { grants, rulesRoles }) =>
  change('/permissions', { method: 'PUT', type: 'application/json', expected: String(version.number), body: JSON.stringify({ grants, rulesRoles }) })

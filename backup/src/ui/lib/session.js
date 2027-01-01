import { getSession } from './access.js'
import { change, read } from './api.js'

/**
 * The edits that the user did not save. The data is in a temporary branch of the server. The browser only keeps the names,
 * thus the user can continue after the browser was closed. With a login, the server also knows the names.
 */

const EDITS = 'cimnemom.edits'
const AUTHOR = 'cimnemom.author'
/** With a login, the server ignores the name from the browser. */
export const readAuthor = (storage = localStorage) => getSession().user ?? storage.getItem(AUTHOR) ?? ''
export const writeAuthor = (author, storage = localStorage) => storage.setItem(AUTHOR, author)

const TEMPORARY = 'branch=temporary-'
export const isEdit = (selection) => Boolean(selection.into) && selection.at.startsWith(TEMPORARY)
/** The branch that the user can edit, or null. A tag or an old commit never changes. */
export const branchOf = (selection) => !selection.at ? 'main' : selection.at.startsWith('branch=') && !selection.at.startsWith(TEMPORARY) ? selection.at.slice(7) : null

// [impl->dsn~ui-edit~1]
export function readEdits(storage = localStorage) {
  try {
    const edits = JSON.parse(storage.getItem(EDITS))
    return Array.isArray(edits) ? edits.filter((edit) => edit?.dataset && edit.branch && edit.into) : []
  } catch {
    return []
  }
}
export const forgetEdit = (dataset, branch, storage = localStorage) =>
  storage.setItem(EDITS, JSON.stringify(readEdits(storage).filter((edit) => edit.dataset !== dataset || edit.branch !== branch)))

export function rememberEdit(edit, storage = localStorage) {
  forgetEdit(edit.dataset, edit.branch, storage)
  storage.setItem(EDITS, JSON.stringify([...readEdits(storage), edit]))
}

// [impl->dsn~ui-own-edits~2]
/** With a login, the list of the server replaces the list of the browser. Thus the user finds the edits of a different browser, and not those of a different user. */
export async function syncEdits(dataset, signal, storage = localStorage) {
  if (!getSession().login) return
  const own = await read(`/${encodeURIComponent(dataset)}/version/edits`, signal)
  storage.setItem(EDITS, JSON.stringify([...readEdits(storage).filter((edit) => edit.dataset !== dataset), ...own.map(({ branch, into }) => ({ dataset, into, branch }))]))
}

const branches = (dataset) => `/${encodeURIComponent(dataset)}/version/branches`

/** Make a temporary branch, or use the edit of the same branch that exists. */
export async function startEdit(dataset, into) {
  await syncEdits(dataset)
  for (const edit of readEdits().filter((item) => item.dataset === dataset && item.into === into)) if (await exists(edit)) return edit
  const { name } = await change(branches(dataset), { type: 'application/json', body: JSON.stringify({ from: into, temporary: true, into }) })
  const edit = { dataset, into, branch: name }
  rememberEdit(edit)
  return edit
}

// [impl->dsn~ui-combine-differences~2]
/**
 * Make changes from an earlier commit of the branch, for example with a file that somebody made for this earlier version. Save then combines them with the newer data.
 * @param fill sends the changes to the temporary branch
 */
export async function startEditAt(dataset, into, commit, fill) {
  await syncEdits(dataset)
  for (const edit of readEdits().filter((item) => item.dataset === dataset && item.into === into)) {
    if (await exists(edit)) throw new Error(`You have changes for the branch ${into} that nobody saved. Save or discard them first.`)
  }
  const { name } = await change(branches(dataset), { type: 'application/json', body: JSON.stringify({ from: commit, temporary: true, into }) })
  try {
    await fill(name)
  } catch (error) {
    await deleteBranch(dataset, name).catch(() => {})
    throw error
  }
  const edit = { dataset, into, branch: name }
  rememberEdit(edit)
  return edit
}

/** The server deletes an edit that nobody used for a day, and all edits when it stops. */
export async function exists({ dataset, branch }) {
  try {
    await read(`${branches(dataset)}/${encodeURIComponent(branch)}`)
    return true
  } catch (error) {
    if (error.code === 'not_found') forgetEdit(dataset, branch)
    return error.code !== 'not_found'
  }
}

export async function discardEdit(dataset, branch) {
  await change(`${branches(dataset)}/${encodeURIComponent(branch)}`, { method: 'DELETE' })
  forgetEdit(dataset, branch)
}

// [impl->dsn~ui-review~3]
/** Save the changes into a new branch. The user needs this if only a manager can change the original branch. */
export async function createBranch(dataset, name, from) {
  return change(branches(dataset), { type: 'application/json', body: JSON.stringify({ name, from }) })
}
/** A temporary branch for some steps of the page. It is not an edit of the user, thus no list shows it. */
export const createCopy = async (dataset, from) => (await change(branches(dataset), { type: 'application/json', body: JSON.stringify({ from, temporary: true }) })).name
export const deleteBranch = (dataset, name) => change(`${branches(dataset)}/${encodeURIComponent(name)}`, { method: 'DELETE' })
// [impl->dsn~ui-delete-branch~1]
/**
 * Delete a branch and all of its commits that no other branch and no tag contains.
 * @param withUnsaved also delete the unsaved changes of users that need these commits. Without it, such changes stop the deletion.
 */
export const deleteBranchWithData = (dataset, name, withUnsaved, author) =>
  change(`${branches(dataset)}/${encodeURIComponent(name)}?${new URLSearchParams({ data: true, ...withUnsaved ? { unsaved: true } : {} })}`, { method: 'DELETE', author })
/** The part of the message for a user: how many changes there are, and their last use. The rest of it is for programs. */
export const unsavedText = ({ message }) => (/^[^.]+\. The last use was [^.]+\./.exec(message)?.[0] ?? message)
export const problemOfBranch = (name, refs) => !name ? 'Enter a name for the branch.' : !/^[A-Za-z0-9][A-Za-z0-9._-]*$/.test(name) || name.startsWith('temporary-') ? 'Use letters, numbers, dots, hyphens and underscores.'
  : refs.some((ref) => ref.name === name) ? 'This name exists.' : ''

// [impl->dsn~ui-save-form~1]
/** A name for a new branch that is free, for example "mona-2026-12-27". */
export function proposeBranch(user, refs, today = new Date()) {
  const name = user.normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/[^A-Za-z0-9._-]+/g, '-').replace(/^[^A-Za-z0-9]+|-+$/g, '').slice(0, 60) || 'changes'
  const day = [today.getFullYear(), today.getMonth() + 1, today.getDate()].map((part) => `${part}`.padStart(2, '0')).join('-')
  const start = `${name.startsWith('temporary-') ? 'changes' : name}-${day}`
  for (let number = 1; ; number++) {
    const text = number > 1 ? `${start}-${number}` : start
    if (!problemOfBranch(text, refs)) return text
  }
}

/** A new identifier. The function randomUUID of the browser does not operate on a page without HTTPS. */
export const newIdentifier = () => `urn:uuid:${newUuid()}`
export function newUuid() {
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  bytes[6] = bytes[6] & 0x0f | 0x40
  bytes[8] = bytes[8] & 0x3f | 0x80
  return [...bytes].map((byte) => byte.toString(16).padStart(2, '0')).join('').replace(/^(.{8})(.{4})(.{4})(.{4})/, '$1-$2-$3-$4-')
}

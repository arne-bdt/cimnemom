import { change, read } from './api.js'

/**
 * The edits that the user did not save. The data is in a temporary branch of the server. The browser only keeps the names,
 * thus the user can continue after the browser was closed.
 */

const EDITS = 'cimnemom.edits'
const AUTHOR = 'cimnemom.author'
export const readAuthor = (storage = localStorage) => storage.getItem(AUTHOR) ?? ''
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

const branches = (dataset) => `/${encodeURIComponent(dataset)}/version/branches`

/** Make a temporary branch, or use the edit of the same branch that exists. */
export async function startEdit(dataset, into) {
  for (const edit of readEdits().filter((item) => item.dataset === dataset && item.into === into)) if (await exists(edit)) return edit
  const { name } = await change(branches(dataset), { type: 'application/json', body: JSON.stringify({ from: into, temporary: true }) })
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

/** A new identifier. The function randomUUID of the browser does not operate on a page without HTTPS. */
export function newIdentifier() {
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  bytes[6] = bytes[6] & 0x0f | 0x40
  bytes[8] = bytes[8] & 0x3f | 0x80
  return `urn:uuid:${[...bytes].map((byte) => byte.toString(16).padStart(2, '0')).join('').replace(/^(.{8})(.{4})(.{4})(.{4})/, '$1-$2-$3-$4-')}`
}

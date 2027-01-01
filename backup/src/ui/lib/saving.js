import { read } from './api.js'
import { counted } from './names.js'

/** Functions for the imports that the server saves in the background. */

// [impl->dsn~ui-import-saving~3]
/** The states of a file. The files of one import have them in this sequence. */
export const STATES = {
  WAITING: { symbol: '○', text: 'Waiting', kind: 'quiet' },
  READING: { symbol: '…', text: 'The server reads it', kind: 'edited' },
  READABLE: { symbol: '◔', text: 'Readable. The server saves it.', kind: 'edited' },
  SAVED: { symbol: '✔', text: 'Saved', kind: 'good' },
  UNCHANGED: { symbol: '✔', text: 'No change', kind: 'good' },
  FAILED: { symbol: '✖', text: 'Not saved', kind: 'missing' },
  ERROR: { symbol: '✖', text: 'Error', kind: 'missing' },
  OPEN: { symbol: '▲', text: 'Your decision', kind: 'outdated' },
  UNKNOWN: { symbol: '⚠', text: 'Not known', kind: 'outdated' },
  SKIPPED: { symbol: '○', text: 'Not imported', kind: 'outdated' },
}
export const isSending = ({ state }) => ['WAITING', 'READING'].includes(state)

/** What the user must do now. */
export function sentenceOf(files) {
  const count = (...states) => files.filter(({ state }) => states.includes(state)).length
  // The user decides about these files. There is nothing to correct.
  const open = count('OPEN')
  const bad = count('FAILED', 'ERROR', 'UNKNOWN', 'SKIPPED')
  const numbers = `Saved: ${count('SAVED', 'UNCHANGED')} of ${counted(files.length, 'file')}.`
  // The server left out a part of these files. Without them, this part is lost.
  const needed = files.filter(({ omitted }) => omitted?.length)
  const left = needed.reduce((sum, { omitted }) => sum + omitted.length, 0)
  const keep = `Keep ${needed[0]?.name}${needed.length > 1 ? ` and ${counted(needed.length - 1, 'more file')}` : ''}: ${counted(left, 'file')} ${left === 1 ? 'is' : 'are'} not imported.`
  const advice = files.some(isSending) ? ['Keep this window open until the server has all files.']
    : count('READABLE') ? ['All users can read the data already.', 'You can leave this page, but keep your files until they are saved.'] : bad || open ? needed.length ? [keep] : [] : needed.length ? [keep] : ['You do not need to keep your files for the server.']
  return [numbers, ...advice, ...open ? ['Select below what to do.'] : [], ...bad ? ['Correct the problem, and send the files that are not saved again.'] : []].join(' ')
}

export const pause = (time, signal) => new Promise((resolve, reject) => {
  const timer = setTimeout(resolve, time)
  signal?.addEventListener('abort', () => { clearTimeout(timer); reject(signal.reason) }, { once: true })
})

/** The number of seconds until the server answers, also if the save did not end. */
const WAIT = 10
/** The state of a commit: SAVED, SAVING or FAILED, and the last problem. */
export const readSaving = (base, commit, wait = 0, signal) => read(`${base}/version/commits/${encodeURIComponent(commit)}/saving?wait=${wait}`, signal)
export const nextSaving = (base, commit, signal) => readSaving(base, commit, WAIT, signal)

/** The oldest import in the list of the exchanges that is not saved, or undefined. */
export const openImport = (log) => log.findLast(({ result }) => result === 'SAVING')

/** Test if an action on a branch must wait, because the server saves its last import. */
export async function isSavingBranch(base, branch, signal) {
  const head = (await read(`${base}/version/refs`, signal)).find(({ type, name }) => type === 'branch' && name === branch)
  return Boolean(head) && (await readSaving(base, head.commit, 0, signal)).state === 'SAVING'
}

const WEEK = 7 * 24 * 60 * 60 * 1000
/**
 * The imports of the user from the last seven days that the server could not save, from new to old. An import disappears from the list after somebody
 * sent the same models again. Other errors are not in the list: the user saw them immediately, and the log contains no commit for them.
 */
export function lostImports(log, session, now = Date.now()) {
  const isLost = ({ type, result, commit }) => type === 'IMPORT' && result === 'FAILED' && Boolean(commit)
  const later = new Set()
  const found = []
  for (const entry of log) {
    if (entry.type !== 'IMPORT') continue
    const isOwn = !session.login || entry.author === session.user
    if (isLost(entry) && isOwn && now - Date.parse(entry.time) < WEEK && !(entry.models.length && entry.models.every((model) => later.has(model)))) found.push(entry)
    if (entry.result !== 'FAILED' || entry.commit) for (const model of entry.models) later.add(model)
  }
  return found
}

import { isUnsaved } from './unsaved.svelte.js'

/** An error with the message and the code of the service. */
export class ServiceError extends Error {
  constructor(message, code, conflicts = [], reports = [], start = null, status = 0) {
    super(message)
    this.code = code
    this.status = status
    this.conflicts = conflicts
    this.reports = reports
    /** The commit at which a client can make a branch to combine the changes. */
    this.start = start
    /** The incorrect files of an import. The list can be shorter than their number. */
    this.problems = []
    this.problemCount = 0
    /** The profiles of the files, if their types are the problem. */
    this.profiles = []
  }
}

// [impl->dsn~ui-problems~2]
/** A second try can help, for example after a break of the network. It cannot help if the request itself is not possible. */
export const canRetry = ({ status = 0 }) => status < 400 || status >= 500 || [408, 429].includes(status)

async function send(path, options) {
  let response
  try {
    response = await fetch(path, options)
  } catch (error) {
    if (error.name === 'AbortError') throw error
    throw new ServiceError('The service does not answer. Make sure that it operates, and try again.', 'no_answer')
  }
  if (response.ok) return response
  throw errorOf(response.status, await response.json().catch(() => ({})))
}
/** The error for an answer of the service. */
function errorOf(status, problem) {
  if (status === 401 && globalThis.location) {
    // The session ended. A new load of the page would delete the input of the user, thus the user logs in at a different place.
    if (isUnsaved()) return new ServiceError('Your session ended. Log in in a new window, and then try again here. Your input is still on this page.', 'login')
    // The browser goes to the login and then opens the same address again.
    location.reload()
    return new ServiceError('Your session ended. The page opens the login.', 'login')
  }
  const error = new ServiceError(problem.detail ?? `The service returned the status ${status}.`, problem.code, problem.conflicts, problem.validations, problem.start, status)
  return Object.assign(error, { problems: problem.problems ?? [], problemCount: problem.problemCount ?? 0, profiles: problem.profiles ?? [] })
}

/** Read JSON from the service. */
export const read = async (path, signal) => (await send(path, { headers: { Accept: 'application/json' }, signal })).json()

/** Read JSON together with the commit of the data. */
export async function readWithCommit(path, signal) {
  const response = await send(path, { headers: { Accept: 'application/json' }, signal })
  return { commit: (response.headers.get('ETag') ?? '').replace(/^W\/|"/g, ''), content: await response.json() }
}

export const readText = async (path, signal) => (await send(path, { signal })).text()

// [impl->dsn~ui-move-preview~4]
/** Ask a question that needs a body. It changes nothing. */
export const ask = async (path, body, signal) => (await send(path, { method: 'POST', body: JSON.stringify(body), signal, headers: { 'Content-Type': 'application/json', Accept: 'application/json' } })).json()

/** Execute a query. Each row is an object with the RDF terms of the SPARQL JSON format. */
export async function query(base, parameters, sparql, signal) {
  const response = await send(`${base}/sparql?${parameters}`, { method: 'POST', body: sparql, signal,
    headers: { 'Content-Type': 'application/sparql-query', Accept: 'application/sparql-results+json' } })
  return (await response.json()).results.bindings
}

/** The rows of a text in the format CSV, without the first line. Most answers contain no quotation marks, and then the function is quick. */
export function readTable(text) {
  if (text.includes('"')) return [...text.matchAll(/((?:"(?:[^"]|"")*"|[^",\r\n]*)(?:,(?:"(?:[^"]|"")*"|[^",\r\n]*))*)\r?\n/g)].slice(1)
    .map(([, line]) => [...`,${line}`.matchAll(/,(?:"((?:[^"]|"")*)"|([^",]*))/g)].map(([, quoted, plain]) => quoted?.replaceAll('""', '"') ?? plain))
  const lines = text.split(/\r?\n/)
  return lines.slice(1, lines.at(-1) ? undefined : -1).map((line) => line.split(','))
}
/** Execute a query with many rows. Each row is a list of texts, without the types of the values. This is much smaller than JSON. */
export async function queryTable(base, parameters, sparql, signal) {
  const response = await send(`${base}/sparql?${parameters}`, { method: 'POST', body: sparql, signal, headers: { 'Content-Type': 'application/sparql-query', Accept: 'text/csv' } })
  return readTable(await response.text())
}

async function sendChange(path, { method = 'POST', body, type, author, message, expected } = {}) {
  const headers = {}
  if (type) headers['Content-Type'] = type
  if (author) headers['SPARQL-VC-Author'] = encodeURIComponent(author)
  const text = message || (body instanceof File ? `Import the file ${body.name}` : '')
  if (text) headers['SPARQL-VC-Message'] = encodeURIComponent(text)
  if (expected) headers['If-Match'] = `"${expected}"`
  const response = await send(path, { method, body, headers })
  const answer = await response.text()
  if (!answer) return { commit: null, isSaved: true }
  // [impl->dsn~ui-import-saving~3]
  return { commit: JSON.parse(answer), isSaved: response.status !== 202 }
}

/** Send a change. The result is the new commit, or null if there was nothing to change. Without a message, the commit names the file. */
export const change = async (path, options) => (await sendChange(path, options)).commit

/** Send a file. If it is not saved in the answer, all users can read the data, but the database does not contain it now. */
export async function importFile(path, options) {
  const { commit: answer, isSaved } = await sendChange(path, options)
  // Master data tells which files are not the newest version, and which ones it left out. If no file was new, the answer contains no commit.
  return { commit: answer?.id ? answer : null, isSaved, notNewest: answer?.notNewest, omitted: answer?.omitted, outside: answer?.outside, undecided: answer?.undecided }
}

// [impl->dsn~ui-uploads~1]
/**
 * Send a file and tell the progress. Only this older function of the browser supplies it.
 * @param report gets the part that is on its way, from 0 to 1
 */
export const sendFile = (path, file, type, report) => new Promise((resolve, reject) => {
  const request = new XMLHttpRequest()
  const readAnswer = () => { try { return JSON.parse(request.responseText) } catch { return null } }
  request.upload.addEventListener('progress', ({ loaded, total }) => report(total ? loaded / total : 1))
  request.addEventListener('load', () => {
    const answer = readAnswer()
    if (request.status >= 200 && request.status < 300 && answer) resolve(answer)
    else reject(errorOf(request.status, answer ?? {}))
  })
  request.addEventListener('error', () => reject(new ServiceError('The connection stopped. The file is possibly not complete on the server.', 'no_answer')))
  request.open('POST', path)
  request.setRequestHeader('Content-Type', type)
  request.setRequestHeader('Accept', 'application/json')
  request.send(file)
})

const MAX_TEXT = 16 * 1024 * 1024
/** Read a text. The result is null if it is too long for a page. */
async function readLimited(response) {
  const reader = response.body.pipeThrough(new TextDecoderStream()).getReader()
  const parts = []
  let length = 0
  for (let part = await reader.read(); !part.done; part = await reader.read()) {
    parts.push(part.value)
    length += part.value.length
    if (length > MAX_TEXT) {
      await reader.cancel()
      return null
    }
  }
  return parts.join('')
}

/** Read the changes of a version. The text is null if it is too long, for example after an import of a large file. */
export async function readPatchSince(path, signal) {
  const response = await send(path, { signal })
  return { commit: response.headers.get('ETag').replace(/^W\/|"/g, ''), common: response.headers.get('SPARQL-VC-Bases'), text: await readLimited(response) }
}

/** Read the changes of one commit. The text is null if it is too long. */
export const readPatchOf = async (path, signal) => readLimited(await send(path, { signal }))

// [impl->dsn~ui-undo~2]
/** What an undo would change, without a commit. */
export async function tryRevert(base, request, expected, signal) {
  const response = await send(`${base}/version/revert?trial=true`, { method: 'POST', headers: { 'Content-Type': 'application/json', 'If-Match': `"${expected}"` }, body: JSON.stringify(request), signal })
  return { kept: Number(response.headers.get('Cimnemom-Kept-Headers') ?? 0), text: await readLimited(response) }
}

/** Read the results of a validation in the format N-Triples. */
export async function readResults(path, signal) {
  const text = await readLimited(await send(path, { signal }))
  if (text === null) throw new ServiceError('The report is too long for this page. Save it as a file, or disable the shape with the most results.', 'too_large')
  return text
}

/** Get a file. An error becomes a message and not a file with an error text. */
/** @returns null if the server has nothing to send */
export async function download(path) {
  const response = await send(path, {})
  if (response.status === 204) return null
  const name = /filename="?([^";]+)/.exec(response.headers.get('Content-Disposition') ?? '')?.[1]
  return { content: await response.blob(), name, type: response.headers.get('Content-Type') ?? '',
    leftOut: Number(response.headers.get('Cimnemom-Left-Out') ?? 0),
    internal: (response.headers.get('Cimnemom-Left-Out-Internal') ?? '').split(',').filter(Boolean) }
}

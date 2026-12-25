/** An error with the message and the code of the service. */
export class ServiceError extends Error {
  constructor(message, code) {
    super(message)
    this.code = code
  }
}

async function send(path, options) {
  let response
  try {
    response = await fetch(path, options)
  } catch (error) {
    if (error.name === 'AbortError') throw error
    throw new ServiceError('The service does not answer. Make sure that it operates, and try again.', 'no_answer')
  }
  if (response.ok) return response
  const problem = await response.json().catch(() => ({}))
  throw new ServiceError(problem.detail ?? `The service returned the status ${response.status}.`, problem.code)
}

/** Read JSON from the service. */
export const read = async (path, signal) => (await send(path, { headers: { Accept: 'application/json' }, signal })).json()

export const readText = async (path, signal) => (await send(path, { signal })).text()

/** Execute a query. Each row is an object with the RDF terms of the SPARQL JSON format. */
export async function query(base, parameters, sparql, signal) {
  const response = await send(`${base}/sparql?${parameters}`, { method: 'POST', body: sparql, signal,
    headers: { 'Content-Type': 'application/sparql-query', Accept: 'application/sparql-results+json' } })
  return (await response.json()).results.bindings
}

/** Send a change. The result is the new commit, or null if there was nothing to change. */
export async function change(path, { method = 'POST', body, type, author, message } = {}) {
  const headers = {}
  if (type) headers['Content-Type'] = type
  if (author) headers['SPARQL-VC-Author'] = encodeURIComponent(author)
  if (message) headers['SPARQL-VC-Message'] = encodeURIComponent(message)
  const response = await send(path, { method, body, headers })
  const text = await response.text()
  return text ? JSON.parse(text) : null
}

/** Get a file. An error becomes a message and not a file with an error text. */
export async function download(path) {
  const response = await send(path, {})
  const name = /filename="?([^";]+)/.exec(response.headers.get('Content-Disposition') ?? '')?.[1]
  return { content: await response.blob(), name, type: response.headers.get('Content-Type') ?? '' }
}

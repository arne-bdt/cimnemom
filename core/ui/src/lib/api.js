/** The requests to the server. An error has a code and values, and the catalogue of texts contains its sentence. */

export class Failure extends Error {
  constructor(code, values = {}, answer = null) {
    super(code)
    this.code = code
    this.values = values
    this.answer = answer
  }
}

async function ask(method, path, body, type = 'application/json') {
  let answer
  try {
    answer = await fetch(path, { method, body, headers: body ? { 'Content-Type': type } : {} })
  } catch {
    throw new Failure('no-connection')
  }
  const text = await answer.text()
  const content = text && answer.headers.get('Content-Type')?.includes('json') ? JSON.parse(text) : null
  if (!answer.ok) throw new Failure(content?.code ?? 'internal', content?.values, content)
  return content
}

/** An address with its parameters. A list gives one parameter for each of its values. */
export function address(path, parameters = {}) {
  const list = Object.entries(parameters).filter(([, value]) => value !== undefined && value !== null && value !== '').flatMap(([name, value]) => [value].flat().map((one) => [name, one]))
  return list.length ? `${path}?${new URLSearchParams(list)}` : path
}

export const get = (path, parameters) => ask('GET', address(path, parameters))
export const post = (path, body) => ask('POST', path, JSON.stringify(body))
export const put = (path, body) => ask('PUT', path, JSON.stringify(body))
export const remove = (path) => ask('DELETE', path)
export const upload = (file) => ask('POST', address('/api/files', { name: file.name }), file, 'application/octet-stream')

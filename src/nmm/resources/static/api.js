/** Read JSON from the service. An error contains the message of the service. */
export async function read(path, signal) {
  let response
  try {
    response = await fetch(path, { headers: { Accept: 'application/json' }, signal })
  } catch (error) {
    if (error.name === 'AbortError') throw error
    throw new Error('The service does not answer. Make sure that it operates, and load the page again.')
  }
  if (response.ok) return response.json()
  const problem = await response.json().catch(() => ({}))
  throw new Error(problem.detail ?? `The service returned the status ${response.status}.`)
}

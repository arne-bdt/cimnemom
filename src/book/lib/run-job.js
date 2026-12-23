/** Do one job. The modules load only when a job needs them. */
export async function runJob({ kind, text, data, endpoint }) {
  if (kind === 'count') return (await import('./endpoint-client.js')).countTriples(endpoint)
  if (kind === 'shacl') {
    const source = endpoint ? await (await import('./endpoint-client.js')).getAllData(endpoint) : data
    return (await import('./run-shacl.js')).runShacl(text, source)
  }
  if (endpoint) return (await import('./endpoint-client.js')).queryEndpoint(endpoint, text)
  return (await import('./run-sparql.js')).runSparql(text, data)
}

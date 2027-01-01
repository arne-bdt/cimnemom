/**
 * Do one job. The modules load only when a job needs them.
 * `onReady` tells the page that the libraries and the sample data are ready. The time limit starts at this moment.
 */
export async function runJob({ kind, text, data, graphs, endpoint }, { load, onReady = () => {} } = {}) {
  if (endpoint) {
    onReady()
    const client = await import('./endpoint-client.js')
    if (kind === 'count') return client.countTriples(endpoint, graphs)
    if (kind === 'sparql') return client.queryEndpoint(endpoint, text)
    const { runShacl } = await import('./run-shacl.js')
    const { parseData } = await import('./sample-data.js')
    return runShacl(text, parseData([await client.getGraphs(endpoint, graphs)]), [])
  }
  const [{ loadData }, engine] = await Promise.all([
    import('./sample-data.js'), kind === 'shacl' ? import('./run-shacl.js') : import('./run-sparql.js')])
  const store = await loadData(data, load)
  onReady()
  return kind === 'shacl' ? engine.runShacl(text, store, graphs) : engine.runSparql(text, store)
}

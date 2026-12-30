// A module for workflows: does a study have a result of a power flow (SV) for each scenario time?
// To make your own module, copy this file. Change DESCRIPTION, QUERY and the function "check".
// [impl->dsn~example-modules~1]
import { createServer } from 'node:http';
import { json } from 'node:stream/consumers';

const { NMM_URL = 'http://localhost:8080', HOST = '127.0.0.1', PORT = '8085', TIMEOUT = '60' } = process.env; // TIMEOUT: seconds for one query

const DESCRIPTION = { title: 'Result of a power flow', version: '1', functions: ['CHECK'], parameters: [] };

// The graph "cgmes:context" tells which data of a scenario time agrees. An SV of old inputs is not a part of it.
// The query finds each SSH that no SV used, directly or through a TP.
const QUERY = `
PREFIX nmm: <https://arne-bdt.github.io/cimnemom/vocabulary#>
SELECT ?ssh WHERE {
  GRAPH <cgmes:context> {
    ?ssh a nmm:Selected ; nmm:profile "SSH" .
    FILTER NOT EXISTS { ?sv a nmm:Selected ; nmm:profile "SV" ; nmm:uses+ ?ssh }
  }
}`;

async function check(task) {
  const times = task.scenarioTimes ?? [];
  let solved = 0;
  for (const scenarioTime of times) {
    const missing = await query(task, QUERY, { scenarioTime });
    if (missing.length === 0) solved++;
  }
  return {
    answer: times.length > 0 && solved === times.length ? 'complete' : 'missing',
    text: `${solved} of ${times.length} scenario times have a result that agrees with the present data.`,
    values: [{ name: 'Scenario times', value: `${times.length}`, unit: null }, { name: 'With a result', value: `${solved}`, unit: null }],
  };
}

// The other lines are the same for each module.

/** Send a query with the SPARQL 1.1 Protocol. The answer has the format SPARQL 1.1 Query Results JSON. */
async function query(task, text, parameters = {}) {
  const selection = new URLSearchParams({ commit: task.commit, ...parameters });
  for (const authority of task.authorities ?? []) selection.append('mas', authority);
  const headers = { 'Content-Type': 'application/sparql-query', Accept: 'application/sparql-results+json' };
  if (task.key) headers['Cimnemom-Calculation'] = task.key;
  const address = `${NMM_URL}/${encodeURIComponent(task.dataset)}/sparql?${selection}`;
  const response = await fetch(address, { method: 'POST', headers, body: text, signal: AbortSignal.timeout(TIMEOUT * 1000) });
  if (!response.ok) { // The service refused the query. Its answer tells the reason.
    const { detail } = await response.json().catch(() => ({}));
    throw Object.assign(new Error(detail ?? `The query failed with the status ${response.status}.`), { status: response.status });
  }
  const content = await response.json();
  return content.results.bindings.map((row) => Object.fromEntries(Object.entries(row).map(([name, term]) => [name, term.value])));
}

async function answer(request) {
  if (request.method === 'GET' && request.url === '/description') return [200, DESCRIPTION];
  if (request.method !== 'POST' || request.url !== '/checks') return [404, { detail: 'This address does not exist.' }];
  try {
    return [200, await check(await json(request))];
  } catch (error) {
    if (error.status) return [error.status, { detail: error.message }];
    if (error instanceof SyntaxError) return [400, { detail: `The request is not correct: ${error.message}` }];
    return [503, { detail: `The check failed: ${error.message}` }];
  }
}

createServer(async (request, response) => {
  const [status, content] = await answer(request);
  response.writeHead(status, { 'Content-Type': 'application/json' }).end(JSON.stringify(content));
}).listen(Number(PORT), HOST);

// A module for workflows: does a study have a result of a power flow (SV) for each scenario time?
// To make your own module, copy this file. Change DESCRIPTION, QUERY and the function "check".
// [impl->dsn~example-modules~1]
import { createServer } from 'node:http';
import { json } from 'node:stream/consumers';

const { NMM_URL = 'http://localhost:8080', HOST = '127.0.0.1', PORT = '8085', TIMEOUT = '60' } = process.env; // TIMEOUT: seconds for one query

const DESCRIPTION = { title: 'Result of a power flow', version: '1', functions: ['CHECK'], parameters: [] };

// The graph "cgmes:context" tells which data of a scenario time agrees. An SV of old inputs is not a part of it.
// The query finds the reasons why a time is not solved:
// "missing": there is no data for the load and the generation (SSH) or no result (SV), or no SV used an SSH, directly or through a TP.
// "unnamed": there is an SV, but its header names no SSH. It names the same equipment (EQ) as the SSH, or it names no model.
const QUERY = `
PREFIX nmm: <https://arne-bdt.github.io/cimnemom/vocabulary#>
SELECT DISTINCT ?reason WHERE {
  GRAPH <cgmes:context> {
    { VALUES ?profile { "SSH" "SV" }
      FILTER NOT EXISTS { ?model a nmm:Selected ; nmm:profile ?profile }
      BIND ("missing" AS ?reason) }
    UNION
    { ?ssh a nmm:Selected ; nmm:profile "SSH" .
      FILTER NOT EXISTS { ?sv a nmm:Selected ; nmm:profile "SV" ; nmm:uses+ ?ssh }
      BIND (IF(EXISTS {
        ?sv a nmm:Selected ; nmm:profile "SV" .
        FILTER NOT EXISTS { ?sv nmm:uses+ ?other . ?other nmm:profile "SSH" }
        FILTER (EXISTS { ?ssh nmm:uses ?equipment . ?sv nmm:uses+ ?equipment } || NOT EXISTS { ?sv nmm:uses ?any })
      }, "unnamed", "missing") AS ?reason) }
  }
}`;

// In the view "files", each model is one graph. The query finds each SV without a voltage, in CGMES 3.0 and in CGMES 2.4.15.
const EMPTY = `
SELECT ?graph WHERE {
  GRAPH ?graph { }
  FILTER strstarts(str(?graph), "cgmes:file:SV:")
  FILTER NOT EXISTS {
    VALUES ?class { <http://iec.ch/TC57/CIM100#SvVoltage> <http://iec.ch/TC57/2013/CIM-schema-cim16#SvVoltage> }
    GRAPH ?graph { ?voltage a ?class }
  }
}`;

async function stateOf(task, scenarioTime) {
  const reasons = (await query(task, QUERY, { scenarioTime })).map(({ reason }) => reason);
  if (reasons.includes('missing') || (await query(task, EMPTY, { scenarioTime, view: 'files' })).length) return 'missing';
  return reasons.length ? 'unnamed' : 'solved';
}

async function check(task) {
  const times = task.scenarioTimes ?? [];
  const count = { solved: 0, unnamed: 0, missing: 0 };
  for (const time of times) count[await stateOf(task, time)]++;
  const { solved, unnamed } = count;
  return {
    answer: !times.length || count.missing ? 'missing' : unnamed ? 'unknown' : 'complete',
    text: `${solved} of ${times.length} scenario times have a result that agrees with the present data.`
      + (unnamed ? ` Scenario times with a result that does not name its SSH: ${unnamed}. Nobody can tell if such a result agrees.` : ''),
    values: [{ name: 'Scenario times', value: `${times.length}`, unit: null }, { name: 'With a result', value: `${solved}`, unit: null },
      { name: 'With a result that does not name its SSH', value: `${unnamed}`, unit: null }],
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
  const isAway = (error) => { throw problem(503, `The NMM service does not answer: ${error.cause?.message ?? error.message}`); };
  const response = await fetch(address, { method: 'POST', headers, body: text, signal: AbortSignal.timeout(TIMEOUT * 1000) }).catch(isAway);
  if (!response.ok) { // The service refused the query. Its answer tells the reason.
    const content = await response.json().catch(() => null);
    throw problem(response.status, content?.detail ?? `The query failed with the status ${response.status}.`);
  }
  const content = await response.json().catch(isAway);
  return content.results.bindings.map((row) => Object.fromEntries(Object.entries(row).map(([name, term]) => [name, term.value])));
}

const problem = (status, detail) => Object.assign(new Error(detail), { status });

async function answer(request) {
  if (request.method === 'GET' && request.url === '/description') return [200, DESCRIPTION];
  if (request.method !== 'POST' || request.url !== '/checks') return [404, { detail: 'This address does not exist.' }];
  const task = await json(request).catch(() => null);
  if (!task?.dataset || !task.commit) return [400, { detail: 'The request is not correct. It must be JSON with the members dataset and commit.' }];
  try {
    return [200, await check(task)];
  } catch (error) {
    if (error.status) return [error.status, { detail: error.message }];
    console.error(error); // An error in this file. The log shows its line.
    return [500, { detail: `The module has an error: ${error}` }];
  }
}

createServer(async (request, response) => {
  const [status, content] = await answer(request);
  response.writeHead(status, { 'Content-Type': 'application/json' }).end(JSON.stringify(content));
}).listen(Number(PORT), HOST);

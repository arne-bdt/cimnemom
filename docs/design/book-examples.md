# Design: Book Examples

The requirements are in [book-examples.md](../requirements/book-examples.md).
The libraries are in [ADR 4](../adr/0004-run-book-examples-in-the-browser-and-compare-with-jena.md).

### Example Component
`dsn~book-component~2`

Status: approved

One custom HTML element shows an example. It contains an editor, the buttons "Run" and "Reset", the data source and a result area.
The element reads the initial text and the name of the sample data from an example file. It keeps the initial text for the reset.
The result area shows a table for SPARQL. For SHACL, it shows one row for each result with the severity, the focus node, the constraint and the message.

Covers:
- `req~book-run-sparql~1`
- `req~book-run-shacl~2`
- `req~book-change-example~1`
- `req~book-reset-example~1`

Needs: impl, utest

### Example Worker
`dsn~book-worker~1`

Status: approved

Each run starts in a new Web Worker. The worker contains Comunica and shacl-engine.
The page starts a timer of 5 seconds for SPARQL and 30 seconds for SHACL. When the time ends, the page stops the worker and shows the cause.
The timer includes all requests to an endpoint. A worker is necessary because a long SHACL validation blocks its thread.

Covers:
- `req~book-time-limit~2`
- `req~book-shacl-time-limit~1`

Needs: impl, utest

### Local Data
`dsn~book-local-data~1`

Status: approved

The sample data and the example files are static files of the book. The worker loads them from the address of the book and runs the engines on them.
All libraries are part of the book. The page does not load code from a different address.

Covers:
- `req~book-no-server~1`
- `req~book-browsers~1`

Needs: impl, utest

### Result Limit
`dsn~book-result-limit~1`

Status: approved

The worker reads a maximum of 101 rows and then stops the query. It sends 100 rows to the page.
If row 101 exists, the page shows that there are more rows.

Covers:
- `req~book-row-limit~1`

Needs: impl, utest

### Error Messages
`dsn~book-errors~1`

Status: approved

The worker returns an error with a type: syntax, time limit, connection, response of the server or rejected query.
The page shows a text for each type next to the example. For a connection error, the text contains the address, the possible causes and the note about Safari.

Covers:
- `req~book-example-error~1`
- `req~book-endpoint-error~1`

Needs: impl, utest

### Endpoint Setting
`dsn~book-endpoint-setting~1`

Status: approved

One setting applies to all examples. It contains only the address of the endpoint. The browser keeps it in the session storage of the tab.
The page rejects an address that contains a user name or a password. Requests use the `fetch` option `credentials: "omit"`.
Each example shows "Sample data" or the address of the endpoint. The button "Use sample data" removes the address.

Covers:
- `req~book-select-endpoint~1`
- `req~book-leave-endpoint~1`
- `req~book-show-source~1`
- `req~book-no-credentials~1`

Needs: impl, utest

### Endpoint Client
`dsn~book-endpoint-client~1`

Status: approved

The worker parses each text as a SPARQL 1.2 query before it sends a request. It rejects SPARQL Update and each text that it cannot parse.
It also rejects SERVICE, because SERVICE can send data to a different address. This rule applies to local data too.
The client sends a POST request with the type `application/sparql-query`. It does not send a request to a different address, and the book contains no analytics.
A Content Security Policy cannot limit the address, because the reader selects it. Thus a test must record all requests.
In a test with an HTTPS page and a local Fuseki server, Chromium 161 and Firefox 162 permitted the requests. WebKit 27.2, the engine of Safari, blocked them.

Covers:
- `req~book-read-only~1`
- `req~book-private-data~1`
- `req~book-endpoint-browsers~1`

Needs: impl, utest

### SHACL with Endpoint Data
`dsn~book-endpoint-shacl~1`

Status: approved

The browser validates the data, because Fuseki does not supply a SHACL service in its default configuration.
The client first sends a COUNT query. The page then shows a warning with the number of triples, before it gets the data.
If the reader accepts the warning, the timer starts. The client then gets the default graph with a CONSTRUCT query and validates it in the worker.
In a test, 100,000 triples needed 1 second for SHACL Core and 15 seconds with one SPARQL constraint.

Covers:
- `req~book-validate-endpoint~1`
- `req~book-size-warning~1`

Needs: impl, utest

### Comparison with Jena
`dsn~book-jena-comparison~1`

Status: approved

A Java test runs each example with Apache Jena and writes the results to files. A JavaScript test runs the same examples with the worker code and compares the results.
The comparison uses sets of rows. It uses the sequence only if the query contains ORDER BY. It compares numbers by value, with a relative tolerance of 1e-9 for divisions and floats.
Blank nodes are equal if there is a mapping between them that makes the results equal.

Covers:
- `req~book-same-results~1`

Needs: impl, itest

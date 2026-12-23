# Requirements: Book Examples

The technology is in [ADR 4](../adr/0004-run-book-examples-in-the-browser-and-compare-with-jena.md).

### Run a SPARQL Example
`req~book-run-sparql~1`

Status: proposed

When the reader starts a SPARQL example, the book must show the query result on the same page.

Rationale: The reader learns from the result without a different tool.

Covers:
- `feat~book-examples~1`

Needs: dsn

### Run a SHACL Example
`req~book-run-shacl~1`

Status: proposed

When the reader starts a SHACL example, the book must show each violation with its focus node, its constraint and its message.

Rationale: The reader must see which data is incorrect and why.

Covers:
- `feat~book-examples~1`

Needs: dsn

### Change an Example
`req~book-change-example~1`

Status: proposed

When the reader changes the text of an example and starts it, the book must use the changed text.

Rationale: Readers learn when they try their own changes.

Covers:
- `feat~book-examples~1`

Needs: dsn

### Reset an Example
`req~book-reset-example~1`

Status: proposed

When the reader resets an example, the book must show the initial text of the example.

Rationale: A reader can try changes without risk.

Covers:
- `feat~book-examples~1`

Needs: dsn

### Show an Example Error
`req~book-example-error~1`

Status: proposed

If an example cannot run, the book must show the cause of the error next to the example.

Rationale: Without the cause, the reader cannot correct the text.

Covers:
- `feat~book-examples~1`

Needs: dsn

### Run without a Server
`req~book-no-server~1`

Status: proposed

While no SPARQL endpoint is active, the book must run all examples without a request to a query server.

Rationale: The book stays usable on a static host.

Covers:
- `feat~book-examples~1`

Needs: dsn

### Same Results as Apache Jena
`req~book-same-results~1`

Status: proposed

For each example, the book must give the same result as Apache Jena with the same data.

Two results are the same if they contain the same rows or violations. The sequence of rows is important only if the query sorts them. Numbers are the same if their values are the same.

Rationale: The reader can use the examples in cimnemom without changes.

Covers:
- `feat~book-examples~1`

Needs: dsn, itest

### Select an Endpoint
`req~book-select-endpoint~1`

Status: proposed

When the reader enters the address of a SPARQL endpoint, the book must send the subsequent SPARQL examples to that endpoint.

Rationale: The reader can examine their own network model.

Covers:
- `feat~book-reader-data~1`

Needs: dsn

### Go Back to the Sample Data
`req~book-leave-endpoint~1`

Status: proposed

When the reader removes the endpoint, the book must run the subsequent examples with the sample data.

Rationale: The reader can always go back to the results that the text explains.

Covers:
- `feat~book-reader-data~1`

Needs: dsn

### Send Only Read Queries
`req~book-read-only~1`

Status: proposed

While an endpoint is active, the book must reject each SPARQL Update before it sends a request.

Rationale: An example must not change the data of the reader.

Covers:
- `feat~book-reader-data~1`

Needs: dsn

### Show the Data Source
`req~book-show-source~1`

Status: proposed

The book must show the active data source next to each example result.

Rationale: The reader must not confuse sample data with their own data.

Covers:
- `feat~book-reader-data~1`

Needs: dsn

### Show a Connection Error
`req~book-endpoint-error~1`

Status: proposed

If the book cannot connect to the endpoint, it must show the address and the possible causes.

The possible causes include a server that does not operate, a missing CORS permission and a restriction of the browser.

Rationale: The browser hides the exact cause from the page.

Covers:
- `feat~book-reader-data~1`

Needs: dsn

### Keep Reader Data Private
`req~book-private-data~1`

Status: proposed

The book must send the queries and the results of the reader only to the endpoint that the reader entered.

Rationale: Network models can be confidential.

Covers:
- `feat~book-reader-data~1`

Needs: dsn

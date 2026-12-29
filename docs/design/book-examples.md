# Design: Book Examples

The requirements are in [book-examples.md](../requirements/book-examples.md).
The libraries are in [ADR 4](../adr/0004-run-book-examples-in-the-browser-and-compare-with-jena.md).

### Example Component
`dsn~book-component~3`

Status: approved

One custom HTML element shows an example. It contains an editor, the buttons "Run" and "Reset", the data source and a result area.
The first line of an example file contains the names of the sample data. In a SHACL example, the second line contains the graphs to validate. The element shows these graphs in a field that the reader can change.
The element keeps the initial text and the initial graphs for the reset.
The result area shows a table for SPARQL. For SHACL, it shows one row for each result with the severity, the focus node, the constraint and the message.

Covers:
- `req~book-run-sparql~1`
- `req~book-run-shacl~2`
- `req~book-change-example~1`
- `req~book-reset-example~1`
- `req~book-select-graphs~1`

Needs: impl, utest

### Colors of an Example
`dsn~book-highlight~1`

Status: approved

A small function divides the text into keywords, functions, variables, names, IRIs, strings, numbers and comments. It is not a parser, thus it also operates with an incomplete text. An unknown word has no color. A query in a shape gets the colors of a query.
The colors are in a layer behind the text field, and the text of the field is transparent. Thus the keyboard, screen readers and the undo function of the browser operate as before. If the reader uses the high contrast mode of the computer, the field shows its text without the layer.
The colors are the ones of the other code in the book. This needs no library.

Covers:
- `req~book-highlight~1`

Needs: impl, utest

### Example Worker
`dsn~book-worker~2`

Status: approved

Each run operates in a Web Worker that does nothing else at the same time. The worker contains Comunica and shacl-engine.
The worker tells the page when the libraries and the sample data are ready. The page then starts a timer of 5 seconds for SPARQL and 30 seconds for SHACL. When the time ends, the page stops the worker and shows the cause.
The preparation has a separate limit of 60 seconds. For an endpoint, the timer includes all requests.
The page keeps one worker after a run. The next run uses it again, because this worker already has the libraries and the data.
A worker is necessary because a long SHACL validation blocks its thread.

Covers:
- `req~book-time-limit~3`
- `req~book-shacl-time-limit~2`

Needs: impl, utest

### Local Data
`dsn~book-local-data~2`

Status: approved

The sample data and the example files are static files of the book. The page loads the example. When the reader starts the example, the worker loads the sample data from the address of the book. It runs the engines on this data.
The worker keeps the last data in memory. One example can use more than one data file.
The data files are TriG, but their names end with `.trig.txt`. GitHub Pages compresses this type of file, and it does not compress `.trig` files.
All libraries are part of the book. The page does not load code from a different address.

Covers:
- `req~book-no-server~1`
- `req~book-browsers~1`

Needs: impl, utest

### Dataset Clauses
`dsn~book-dataset-clauses~1`

Status: approved

Comunica does not merge the graphs of more than one FROM clause. A property path stays in one graph, and the same statement in two graphs counts two times.
Thus the worker makes the dataset itself. It copies the graphs of FROM into the default graph, copies the graphs of FROM NAMED, and removes the clauses from the query.
The parser supplies the position of the clauses. The default graph of the sample data is empty.

Covers:
- `req~book-same-results~2`
- `req~book-graph-names~1`

Needs: impl, utest

### Graphs for SHACL
`dsn~book-shacl-graphs~1`

Status: approved

The worker copies the selected graphs into one graph and validates this graph.
SHACL reads the class tree from the data, but shacl-engine reads it only from the shapes. Thus the worker also adds the `rdfs:subClassOf` statements of the selected graphs to the shapes.

Covers:
- `req~book-select-graphs~1`
- `req~book-same-results~2`

Needs: impl, utest

### Sample Data
`dsn~book-sample-data~1`

Status: approved

The script `tools/book_data.py` makes the sample data from ReliCapGrid, and from the CGMES vocabularies and descriptions of profiles of ENTSO-E. It adds the datatypes and puts each model into the graphs with the logical names.
The examples use the full Svedala grid. Thus they give the same results as a server that imported the original files.
One data file contains only one substation, because a property path on the full grid needs more than 5 seconds in the browser.
Data files with errors or with invented changes say this in their first lines and on the page "About the data". The file `LICENSE.txt` contains the licences and the attribution.

Covers:
- `req~book-published-data~1`

Needs: utest

### Reading Order
`dsn~book-reading-order~1`

Status: approved

The navigation contains these parts in this sequence: introduction, questions with SPARQL, the inside of a model, the exchange, rules with SHACL, and reference.
Only the part about rules and the reference contain SHACL examples.

Covers:
- `req~book-introduction~1`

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
`dsn~book-endpoint-shacl~2`

Status: approved

The browser validates the data, because Fuseki does not supply a SHACL service in its default configuration.
The client first sends a COUNT query with one FROM clause for each selected graph. The page then shows a warning with the number of triples, before it gets the data.
If the reader accepts the warning, the timer starts. The client then gets the same graphs with a CONSTRUCT query and validates them in the worker.
Without a selected graph, the client uses the default graph. The client rejects a graph name that is not a full IRI.
In a test, 100,000 triples needed 1 second for SHACL Core and 15 seconds with one SPARQL constraint.

Covers:
- `req~book-validate-endpoint~2`
- `req~book-size-warning~1`

Needs: impl, utest

### Numbers in the Result
`dsn~book-numbers~1`

Status: approved

The engine writes a calculated number of the type `xsd:float` or `xsd:double` with an exponent, for example `2.07E2`. The result table shows such a number, and a number with more than 12 digits, in the usual form with a maximum of 12 digits. The tooltip shows the original text. Other numbers do not change.

Covers:
- `req~book-same-results~2`

Needs: impl, utest

### Comparison with Jena
`dsn~book-jena-comparison~3`

Status: approved

A Java test runs each example with Apache Jena and writes the results to files. A JavaScript test runs the same examples with the worker code and compares the results.
For SHACL, the Java test validates the selected graphs together.
The comparison uses sets of rows. It uses the sequence only if the query contains ORDER BY. It compares numbers by value.
Jena adds `xsd:float` values with single precision, and Comunica uses double precision. Thus two values of the type `xsd:float` or `xsd:double` can have a relative difference of 1e-6 or an absolute difference of 0.0001. For other numbers, the relative tolerance is 1e-9.
The examples do not convert numbers to `xsd:decimal`, because simple queries are easier to learn.
Blank nodes are equal if there is a mapping between them that makes the results equal.

Covers:
- `req~book-same-results~2`

Needs: impl, itest

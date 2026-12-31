# Requirements: Book Examples

The technology is in [ADR 4](../adr/0004-run-book-examples-in-the-browser-and-compare-with-jena.md).

### Run a SPARQL Example
`req~book-run-sparql~1`

Status: approved

When the reader starts a SPARQL example, the book must show the query result on the same page.

Rationale: The reader learns from the result without a different tool.

Covers:
- `feat~book-examples~1`

Needs: dsn

### Run a SHACL Example
`req~book-run-shacl~2`

Status: approved

When the reader starts a SHACL example, the book must show each result with its severity, its focus node, its constraint and its message.

Rationale: The reader must see which data is incorrect and why.

Covers:
- `feat~book-examples~1`

Needs: dsn

### Change an Example
`req~book-change-example~1`

Status: approved

When the reader changes the text of an example and starts it, the book must use the changed text.

Rationale: Readers learn when they try their own changes.

Covers:
- `feat~book-examples~1`

Needs: dsn

### Reset an Example
`req~book-reset-example~1`

Status: approved

When the reader resets an example, the book must show the initial text of the example.

Rationale: A reader can try changes without risk.

Covers:
- `feat~book-examples~1`

Needs: dsn

### Show an Example Error
`req~book-example-error~1`

Status: approved

If an example cannot run, the book must show the cause of the error next to the example.

Rationale: Without the cause, the reader cannot correct the text.

Covers:
- `feat~book-examples~1`

Needs: dsn

### Run without a Server
`req~book-no-server~1`

Status: approved

While no SPARQL endpoint is active, the book must run all examples without a request to a query server.

Rationale: The book stays usable on a static host.

Covers:
- `feat~book-examples~1`

Needs: dsn

### Same Results as Apache Jena
`req~book-same-results~2`

Status: approved

For each example, the book must give the same result as Apache Jena with the same data.

Two results are the same if they contain the same rows or violations. The sequence of rows is important only if the query sorts them. Numbers are the same if their values are the same. Two calculated floating-point numbers are also the same if only their rounding is different.

Rationale: The reader can use the examples in cimnemom without changes.

Covers:
- `feat~book-examples~1`

Needs: dsn, itest

### Select an Endpoint
`req~book-select-endpoint~1`

Status: approved

When the reader enters the address of a SPARQL endpoint, the book must send the subsequent SPARQL examples to that endpoint.

Rationale: The reader can examine their own network model.

Covers:
- `feat~book-reader-data~1`

Needs: dsn

### Go Back to the Sample Data
`req~book-leave-endpoint~1`

Status: approved

When the reader removes the endpoint, the book must run the subsequent examples with the sample data.

Rationale: The reader can always go back to the results that the text explains.

Covers:
- `feat~book-reader-data~1`

Needs: dsn

### Send Only Read Queries
`req~book-read-only~1`

Status: approved

While an endpoint is active, the book must reject each SPARQL Update before it sends a request.

Rationale: An example must not change the data of the reader.

Covers:
- `feat~book-reader-data~1`

Needs: dsn

### Show the Data Source
`req~book-show-source~1`

Status: approved

The book must show the active data source next to each example result.

Rationale: The reader must not confuse sample data with their own data.

Covers:
- `feat~book-reader-data~1`

Needs: dsn

### Show a Connection Error
`req~book-endpoint-error~1`

Status: approved

If the book cannot connect to the endpoint, it must show the address and the possible causes.

The possible causes include a server that does not operate, a missing CORS permission and a restriction of the browser.

Rationale: The browser hides the exact cause from the page.

Covers:
- `feat~book-reader-data~1`

Needs: dsn

### Keep Reader Data Private
`req~book-private-data~1`

Status: approved

The book must send the queries and the results of the reader only to the endpoint that the reader entered.

Rationale: Network models can be confidential.

Covers:
- `feat~book-reader-data~1`

Needs: dsn

### Stop a Slow SPARQL Example
`req~book-time-limit~3`

Status: approved

When a SPARQL example runs for 5 seconds, the book must stop it and tell the reader the cause.

This time does not include the time to load the sample data. It includes the time to get data from an endpoint.

Rationale: A slow example must not block the page.

Covers:
- `feat~book-examples~1`

Needs: dsn, itest

### Stop a Slow SHACL Example
`req~book-shacl-time-limit~2`

Status: approved

When a SHACL example runs for 30 seconds, the book must stop it and tell the reader the cause.

This time does not include the time to load the sample data. It includes the time to get data from an endpoint.

Rationale: The browser must get all the data before it can validate the data.

Covers:
- `feat~book-examples~1`

Needs: dsn, itest

### Limit the Result Rows
`req~book-row-limit~1`

Status: approved

When a result has more than 100 rows, the book must show only the first 100 rows and tell the reader that there are more.

Rationale: A long table makes the page slow and does not help the reader.

Covers:
- `feat~book-examples~1`

Needs: dsn

### Supported Browsers
`req~book-browsers~1`

Status: approved

The book must run all examples with the sample data in the current versions of Chrome, Edge, Firefox and Safari.

Rationale: Most readers use one of these browsers.

Covers:
- `feat~book-examples~1`

Needs: dsn, itest

### Browsers for a Local Endpoint
`req~book-endpoint-browsers~1`

Status: approved

The book must connect to an endpoint on the computer of the reader in the current versions of Chrome, Edge and Firefox.

Rationale: Safari possibly prevents a connection from an HTTPS page to a local HTTP address.

Covers:
- `feat~book-reader-data~1`

Needs: dsn, itest

### No Passwords or Tokens
`req~book-no-credentials~1`

Status: approved

The book must not ask for, send or keep a password or a token for an endpoint.

Rationale: A page that does not process secret data cannot lose it.

Covers:
- `feat~book-reader-data~1`

Needs: dsn

### Validate Data from the Endpoint
`req~book-validate-endpoint~2`

Status: approved

When the reader starts a SHACL example while an endpoint is active, the book must validate the selected graphs of that endpoint.

Rationale: The reader can find errors in their own network model.

Covers:
- `feat~book-validate-reader-data~1`

Needs: dsn

### Warn about Large Data Sets
`req~book-size-warning~1`

Status: approved

Before the book gets data from an endpoint for a SHACL example, it must warn the reader to use only small data sets.

Rationale: The browser gets all the data, and a large data set can stop the page.

Covers:
- `feat~book-validate-reader-data~1`

Needs: dsn

### Select the Graphs to Validate
`req~book-select-graphs~1`

Status: approved

When the reader starts a SHACL example, the book must validate only the graphs that the example shows to the reader. The reader can change these graphs.

Rationale: A rule sees only the data that it gets. The reader must know which data this is.

Covers:
- `feat~book-examples~1`

Needs: dsn

### Use Logical Graph Names
`req~book-graph-names~1`

Status: approved

Each example must name the graphs that it uses. The names are the logical names, for example `cgmes:schema:EQ`, `cgmes:model:EQ` and `cgmes:header:EQ`.

Rationale: The same example operates on a cimnemom server without a change.

Covers:
- `feat~book-examples~1`

Needs: dsn

### Use Published Test Data
`req~book-published-data~1`

Status: approved

The examples must use the ReliCapGrid data of ENTSO-E. The book must show the origin, the licence and each change of the data.

Rationale: The reader sees a realistic model and can compare the results with the original files.

Covers:
- `feat~book-examples~1`

Needs: dsn

### Introduce CIM and CGMES
`req~book-introduction~1`

Status: approved

The book must start with an introduction to CIM and CGMES for readers who know neither of them. SHACL must come after SPARQL.

Rationale: A reader must know the model before a query or a rule is useful.

Covers:
- `feat~book-examples~1`

Needs: dsn

### Colors in an Example
`req~book-highlight~1`

Status: approved

The book must show the parts of a query and of a shape in different colors, also while the reader changes the text.

Rationale: The reader sees the structure faster, and finds typing errors.

Covers:
- `feat~book-examples~1`

Needs: dsn

### Four Languages
`req~book-languages~1`

Status: approved

The book must be available in English, German, Dutch and French. When the reader selects a language, the book must show the same page in that language.

English is the original. If a page has no translation, its links in that language go to the English page.

Rationale: Grid engineers read faster in the language of their work.

Covers:
- `feat~book-languages~1`

Needs: dsn

### Texts of the Book in Each Language
`req~book-texts~1`

Status: approved

On a translated page, the book must show all its own texts in the language of the page. These are the navigation, the search, the examples, the diagrams and the messages.

The queries and their results do not change. The same applies to the names of classes and properties, and to the messages of the libraries.

Rationale: A page with two languages is difficult to read. The names of CIM are the same in each language.

Covers:
- `feat~book-languages~1`

Needs: dsn

### Mark a Translation
`req~book-translation-note~1`

Status: approved

Each translated page must tell that an AI made the translation. If the English page is newer, the translated page must tell this too.

Rationale: No person examines the translations. The reader must know this.

Covers:
- `feat~book-languages~1`

Needs: dsn

### Remarks of the Readers
`req~book-remarks~1`

Status: approved

Each page must have a link that opens a new issue on GitHub with the address of the page in its title. The book must not send the issue.

Rationale: Readers find incorrect translations and other errors. They decide which text they publish.

Covers:
- `feat~book-languages~1`

Needs: dsn

### Same Content in Each Language
`req~book-same-content~1`

Status: approved

A translated page must have the same structure as its English page. The structure contains the examples, diagrams, internal links, addresses of headings and blocks of code.

This does not apply while the English page is newer. A newer English page must not stop the publication of the book.

Rationale: A link to a heading operates in each language, and a missing part does not stay hidden.

Covers:
- `feat~book-languages~1`

Needs: dsn

### Terms in Four Languages
`req~book-terms~1`

Status: approved

The book must show a table with the terms of grid operators in the four languages. The reader must be able to filter it.

Rationale: Operators of different countries work together. Each language has its own technical words.

Covers:
- `feat~book-languages~1`

Needs: dsn

### Graphics beside the Explanations
`req~book-graphics~1`

Status: approved

The book must show graphics of the grid beside its explanations. The subjects are terminals, profiles, switch positions, topological nodes and power flows. The names, connections and values in these graphics must agree with the sample data.

Each graphic must have a text for screen readers with the same facts. Color must not be the only sign for a fact.

Rationale: A picture shows a structure faster than a text. The reader compares it with the results of the examples.

Covers:
- `feat~book-examples~1`

Needs: dsn

### Find the Buses
`req~book-bus-finder~1`

Status: approved

When the reader opens or closes a switch in the graphic of Storfors, the book must show which connectivity nodes are one topological node.

Rationale: The reader sees the work of a topology processor immediately.

Covers:
- `feat~book-examples~1`

Needs: dsn

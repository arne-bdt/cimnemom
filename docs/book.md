# The Book

The "Semantic Guide for CIM/CGMES" is in the folder `book`. Its pages are Markdown files, and [VitePress](https://vitepress.dev) makes the web pages from them. The examples use [Comunica](https://comunica.dev) for SPARQL and [shacl-engine](https://github.com/rdf-ext/shacl-engine) for SHACL.

| Folder in `book` | Content |
|---|---|
| The folder itself, `de`, `nl`, `fr` | The pages in four languages |
| `public` | The examples, the sample data and its licenses |
| `lib`, `.vitepress` | The program of the examples, the graphics and the texts |
| `tests` | The unit tests, the browser tests and the comparison with Apache Jena |
| `jena` | The Java test that runs each example with Apache Jena |
| `tools` | The programs for the translations, the sample data and the logo |

Keep the public addresses of the pages. Other people link to them.

## What the book must do

- When the reader starts a SPARQL example, the book must show the query result on the same page.
- When the reader starts a SHACL example, the book must show each result with its severity, its focus node, its constraint and its message.
- When the reader changes the text of an example and starts it, the book must use the changed text.
- When the reader resets an example, the book must show the initial text of the example.
- If an example cannot run, the book must show the cause of the error next to the example.
- While no SPARQL endpoint is active, the book must run all examples without a request to a query server.
- For each example, the book must give the same result as Apache Jena with the same data. Two results are the same if they contain the same rows or violations. The sequence of rows is important only if the query sorts them. Numbers are the same if their values are the same. Two calculated floating-point numbers are also the same if only their rounding is different.
- When the reader enters the address of a SPARQL endpoint, the book must send the subsequent SPARQL examples to that endpoint.
- When the reader removes the endpoint, the book must run the subsequent examples with the sample data.
- While an endpoint is active, the book must reject each SPARQL Update before it sends a request.
- The book must show the active data source next to each example result.
- If the book cannot connect to the endpoint, it must show the address and the possible causes. The possible causes include a server that does not operate, a missing CORS permission and a restriction of the browser.
- The book must send the queries and the results of the reader only to the endpoint that the reader entered.
- When a SPARQL example runs for 5 seconds, the book must stop it and tell the reader the cause. This time does not include the time to load the sample data. It includes the time to get data from an endpoint.
- When a SHACL example runs for 30 seconds, the book must stop it and tell the reader the cause. This time does not include the time to load the sample data. It includes the time to get data from an endpoint.
- When a result has more than 100 rows, the book must show only the first 100 rows and tell the reader that there are more.
- The book must run all examples with the sample data in the current versions of Chrome, Edge, Firefox and Safari.
- The book must connect to an endpoint on the computer of the reader in the current versions of Chrome, Edge and Firefox.
- The book must not ask for, send or keep a password or a token for an endpoint.
- When the reader starts a SHACL example while an endpoint is active, the book must validate the selected graphs of that endpoint.
- Before the book gets data from an endpoint for a SHACL example, it must warn the reader to use only small data sets.
- When the reader starts a SHACL example, the book must validate only the graphs that the example shows to the reader. The reader can change these graphs.
- Each example must name the graphs that it uses. The names are the logical names, for example `cgmes:schema:EQ`, `cgmes:model:EQ` and `cgmes:header:EQ`.
- The examples must use the ReliCapGrid data of ENTSO-E. The book must show the origin, the licence and each change of the data.
- The book must start with an introduction to CIM and CGMES for readers who know neither of them. SHACL must come after SPARQL.
- The book must show the parts of a query and of a shape in different colors, also while the reader changes the text.
- The book must be available in English, German, Dutch and French. When the reader selects a language, the book must show the same page in that language. English is the original. If a page has no translation, its links in that language go to the English page.
- On a translated page, the book must show all its own texts in the language of the page. These are the navigation, the search, the examples, the diagrams and the messages. The queries and their results do not change. The same applies to the names of classes and properties, and to the messages of the libraries.
- Each translated page must tell that an AI made the translation. If the English page is newer, the translated page must tell this too.
- Each page must have a link that opens a new issue on GitHub with the address of the page in its title. The book must not send the issue.
- A translated page must have the same structure as its English page. The structure contains the examples, diagrams, internal links, addresses of headings and blocks of code. This does not apply while the English page is newer. A newer English page must not stop the publication of the book.
- The book must show a table with the terms of grid operators in the four languages. The reader must be able to filter it.
- The book must show graphics of the grid beside its explanations. The subjects are terminals, profiles, switch positions, topological nodes and power flows. The names, connections and values in these graphics must agree with the sample data. Each graphic must have a text for screen readers with the same facts. Color must not be the only sign for a fact.
- When the reader opens or closes a switch in the graphic of Storfors, the book must show which connectivity nodes are one topological node.

## How it operates

### Example Component

One custom HTML element shows an example. It contains an editor, the buttons "Run" and "Reset", the data source and a result area.
The first line of an example file contains the names of the sample data. In a SHACL example, the second line contains the graphs to validate. The element shows these graphs in a field that the reader can change.
The element keeps the initial text and the initial graphs for the reset.
The result area shows a table for SPARQL. For SHACL, it shows one row for each result with the severity, the focus node, the constraint and the message.

### Colors of an Example

A small function divides the text into keywords, functions, variables, names, IRIs, strings, numbers and comments. It is not a parser, thus it also operates with an incomplete text. An unknown word has no color. A query in a shape gets the colors of a query.
The colors are in a layer behind the text field, and the text of the field is transparent. Thus the keyboard, screen readers and the undo function of the browser operate as before. If the reader uses the high contrast mode of the computer, the field shows its text without the layer.
The colors are the ones of the other code in the book. This needs no library.

### Example Worker

Each run operates in a Web Worker that does nothing else at the same time. The worker contains Comunica and shacl-engine.
The worker tells the page when the libraries and the sample data are ready. The page then starts a timer of 5 seconds for SPARQL and 30 seconds for SHACL. When the time ends, the page stops the worker and shows the cause.
The preparation has a separate limit of 60 seconds. For an endpoint, the timer includes all requests.
The page keeps one worker after a run. The next run uses it again, because this worker already has the libraries and the data.
A worker is necessary because a long SHACL validation blocks its thread.

### Local Data

The sample data and the example files are static files of the book. The page loads the example. When the reader starts the example, the worker loads the sample data from the address of the book. It runs the engines on this data.
The worker keeps the last data in memory. One example can use more than one data file.
The data files are TriG, but their names end with `.trig.txt`. GitHub Pages compresses this type of file, and it does not compress `.trig` files.
All libraries are part of the book. The page does not load code from a different address.

### Dataset Clauses

Comunica does not merge the graphs of more than one FROM clause. A property path stays in one graph, and the same statement in two graphs counts two times.
Thus the worker makes the dataset itself. It copies the graphs of FROM into the default graph, copies the graphs of FROM NAMED, and removes the clauses from the query.
The parser supplies the position of the clauses. The default graph of the sample data is empty.

### Graphs for SHACL

The worker copies the selected graphs into one graph and validates this graph.
SHACL reads the class tree from the data, but shacl-engine reads it only from the shapes. Thus the worker also adds the `rdfs:subClassOf` statements of the selected graphs to the shapes.

### Sample Data

The script [book_data.py](../book/tools/book_data.py) makes the sample data from ReliCapGrid, and from the CGMES vocabularies and descriptions of profiles of ENTSO-E. It adds the datatypes and puts each model into the graphs with the logical names.
The examples use the full Svedala grid. Thus they give the same results as a server that imported the original files.
One data file contains only one substation, because a property path on the full grid needs more than 5 seconds in the browser.
Data files with errors or with invented changes say this in their first lines and on the page "About the data". The file `LICENSE.txt` contains the licences and the attribution.

### Reading Order

The navigation contains these parts in this sequence: introduction, questions with SPARQL, the inside of a model, the exchange, rules with SHACL, and reference.
Only the part about rules and the reference contain SHACL examples.

### Result Limit

The worker reads a maximum of 101 rows and then stops the query. It sends 100 rows to the page.
If row 101 exists, the page shows that there are more rows.

### Error Messages

The worker returns an error with a type: syntax, time limit, connection, response of the server or rejected query.
The page shows a text for each type next to the example. For a connection error, the text contains the address, the possible causes and the note about Safari.

### Endpoint Setting

One setting applies to all examples. It contains only the address of the endpoint. The browser keeps it in the session storage of the tab.
The page rejects an address that contains a user name or a password. Requests use the `fetch` option `credentials: "omit"`.
Each example shows "Sample data" or the address of the endpoint. The button "Use sample data" removes the address.

### Endpoint Client

The worker parses each text as a SPARQL 1.2 query before it sends a request. It rejects SPARQL Update and each text that it cannot parse.
It also rejects SERVICE, because SERVICE can send data to a different address. This rule applies to local data too.
The client sends a POST request with the type `application/sparql-query`. It does not send a request to a different address, and the book contains no analytics.
A Content Security Policy cannot limit the address, because the reader selects it. Thus a test must record all requests.
In a test with an HTTPS page and a local Fuseki server, Chromium 161 and Firefox 162 permitted the requests. WebKit 27.2, the engine of Safari, blocked them.

### SHACL with Endpoint Data

The browser validates the data, because Fuseki does not supply a SHACL service in its default configuration.
The client first sends a COUNT query with one FROM clause for each selected graph. The page then shows a warning with the number of triples, before it gets the data.
If the reader accepts the warning, the timer starts. The client then gets the same graphs with a CONSTRUCT query and validates them in the worker.
Without a selected graph, the client uses the default graph. The client rejects a graph name that is not a full IRI.
In a test, 100,000 triples needed 1 second for SHACL Core and 15 seconds with one SPARQL constraint.

### Numbers in the Result

The engine writes a calculated number of the type `xsd:float` or `xsd:double` with an exponent, for example `2.07E2`. The result table shows such a number, and a number with more than 12 digits, in the usual form with a maximum of 12 digits. The tooltip shows the original text. Other numbers do not change.

### Comparison with Jena

A Java test runs each example with Apache Jena and writes the results to files. A JavaScript test runs the same examples with the worker code and compares the results.
For SHACL, the Java test validates the selected graphs together.
The comparison uses sets of rows. It uses the sequence only if the query contains ORDER BY. It compares numbers by value.
Jena adds `xsd:float` values with single precision, and Comunica uses double precision. Thus two values of the type `xsd:float` or `xsd:double` can have a relative difference of 1e-6 or an absolute difference of 0.0001. For other numbers, the relative tolerance is 1e-9.
The examples do not convert numbers to `xsd:decimal`, because simple queries are easier to learn.
Blank nodes are equal if there is a mapping between them that makes the results equal.

### Pages in Each Language

The English pages keep their addresses. The pages of the other languages are in the folders `de`, `nl` and `fr`, with the same file names. VitePress gives each language its own sidebar and its own search index.
The language menu contains only the languages that have the page. It keeps the position on the page, because the anchors are the same. VitePress supposes that each page exists in each language, thus the book replaces the function that makes this menu.
The build changes a link to a page without a translation into a link to the English page. It also adds the language to each example, and adapts the relative addresses of the data files. Thus the example files and the data exist only one time.
Each page has the correct `lang` attribute. For search engines, its head names the same page in the other languages (`hreflang`).

### Texts in Each Language

The folder `book/lib/texts` contains one file for each language. It has all constant texts: the titles in the sidebar, the search, the examples, the diagrams, the note and the messages. A test compares the keys and the names in braces with the English file.
An error of the book has a key and its values. The worker sends both to the page, and the page selects the text. The messages of Comunica and shacl-engine stay in English.
The columns of a SHACL result have a translation. The columns of a query keep the names of its variables. The numbers in a result are data and do not change. Other numbers use the format of the language.
VitePress has no setting for some texts for screen readers. The build replaces them in the source of the theme, and it stops if an update of VitePress removes one of them.

### Note and Link for Remarks

The note is above each translated page. It tells that an AI made the translation, and has links to the English page and to a new issue on GitHub. If the English page is newer, the note starts with this information.
An English page has one line with the link for remarks at its end.
The link contains only the title of the issue. The reader writes the text and sends it on GitHub.

### Comparison of the Translations

The front matter of a translated page records the version of its original: the first 12 characters of the SHA-256 value of the English file. A page is outdated if this value is different from that of the present English file.
A unit test compares each page that is not outdated with its original. It compares the examples, the diagrams, the headings with their anchors, and the internal links. It also compares the blocks of code without their comments, and the names in `code`. It uses the Markdown program of VitePress.
An outdated page does not stop the tests or the build. A command lists all outdated and missing pages, see [Translate the book](book-translation.md).

### Table of Terms

The file `book/terms.json` contains the terms, with their sources if there is an official one. One component shows it on the page "Terms in four languages" in each language.
The filter finds the terms that contain all words of the reader, in each of the languages and in the note. Accents and capital letters have no effect.

### Graphics

Each graphic is a component with an SVG drawing. The build writes it into the HTML file of the page. Thus it is visible immediately, and it moves nothing.
The names, connections and values are in `book/lib/grid-facts.js` and `book/lib/topology.js`. The drawing, its text for screen readers and its caption get the values from there. A page does not load the sample data for a graphic, because the data has 5 MB. A test compares the two files with the sample data. A browser test compares the lines and the symbols in the drawing of Storfors with these files.
The colors have a meaning: blue for switches, orange for electricity, and purple for data. A form, a number or a word always tells the same fact. A square is a breaker, a circle is a disconnector, and a filled one is closed.
On a small screen, the words in a drawing become larger, and the name of a switch does not repeat its feeder.

### Bus Finder

The graphic shows the 14 switches and the 12 connectivity nodes at the 135 kV level of Storfors. In the initial state, its switches have the positions of SSH. Closed switches join their nodes. Each node shows the number of its topological node. The two busbars have the lowest numbers, thus their numbers do not change more than necessary.
The function uses only the positions. It ignores switches that are out of service or retained, because the page explains them later.
Each switch is a button for the mouse, a finger and the keyboard. Its label tells its name, its type and its position. A key that the reader holds operates the switch only once. The mouse shows the name of a node. The first six topological nodes have different colors, and the others have grey dots. After each operation, a line tells the number of topological nodes and the new position. For screen readers, a list tells the nodes of each topological node.
The button "Reset" shows the initial state again. The graphic does not keep the positions after the reader leaves the page.

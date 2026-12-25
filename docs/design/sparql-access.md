# Design: SPARQL Access

The requirements are in [sparql-access.md](../requirements/sparql-access.md). Apache Jena executes the queries.
The code is in the module `store`, in the packages `query` and `web`.

### Default Graph for Queries
`dsn~default-graph~1`

Status: approved

The default graph of a query is the stored default graph. It is empty if no client changes it. A query selects named graphs with `GRAPH`, `FROM` or the parameter `default-graph-uri`.

Covers:
- `req~named-graphs~1`

Needs: impl, utest

### Views
`dsn~views~1`

Status: approved

A client of the store can give names to graphs for one request. The HTTP header `SPARQL-VC-View` contains JSON, compressed with gzip and encoded with Base64:

- `graphs`: for each name, the stored graphs that it shows. Each of them can have a commit. Without it, the commit of the request applies.
- `hidden`: the starts of names. `GRAPH ?g` does not find these stored graphs.
- `data`: more graphs as N-Quads. They exist only in this request.

If a name shows more than one graph, it is their union with each statement one time. A view operates in queries, updates, validations and in the Graph Store Protocol. A client that knows the name of a hidden graph can use it.

A client can change a name if it shows one graph of the newest commit. It can also delete statements from a union of such graphs. All other changes are errors, because the place of the change is not clear.

The store does not know the meaning of the names. The [NMM service](contexts.md#requests-in-a-context) makes the views. The header can have 200,000 characters. This is sufficient for some thousand models.

Covers:
- `req~one-boundary-graph~1`
- `req~context~1`

Needs: impl, utest

### SPARQL Query
`dsn~sparql-query~1`

Status: approved

The server executes a query on an immutable state, with a time limit. The graphs in the request replace the graphs in the query.

Covers:
- `req~sparql-query~1`
- `req~query-time~1`

Needs: impl, utest

### SPARQL Update
`dsn~sparql-update~1`

Status: approved

The server executes an update on copies that keep only the differences from the state. The differences become the commit. The time limit applies.

Covers:
- `req~sparql-update~1`
- `req~query-time~1`

Needs: impl, utest

### SPARQL Interface
`dsn~sparql-interface~1`

Status: approved

`/{dataset}/sparql` and `/{dataset}/update` obey the SPARQL 1.1 Protocol. The formats for tables are JSON, XML, CSV and TSV. The formats for graphs are Turtle, N-Triples, RDF/XML and JSON-LD.

Covers:
- `req~sparql-query~1`
- `req~sparql-update~1`

Needs: impl, utest

### Parameters for Queries and Updates
`dsn~sparql-parameters~1`

Status: approved

A request can contain values for the variables of the query or the update. The name of the HTTP parameter is `$` and the name of the variable. The value is one RDF term in the syntax of SPARQL, for example `<urn:uuid:1>`, `"text"@en` or `1.5`.

- **One value:** The server replaces the variable with the value everywhere.
- **Many values:** The query contains an empty block, for example `VALUES ?s { }`. The client repeats the parameter `$s`, and each value becomes one row. This also operates with one value.
- **Many variables:** For `VALUES (?s ?p) { }`, the first values of the two parameters make the first row, and so on. The number of values must be the same.

An empty block without a parameter stays empty. Thus the query finds nothing, and an update changes nothing.

The server first reads the query, and then puts the values into the result. Thus a value is always data, and text such as `} DELETE` has no effect. The server rejects a value that is not exactly one IRI or literal. It also rejects a parameter that the query does not use. In a view, the name of a graph can also be a value.

A request can have 10,000 parameters. If there are more, the server rejects the request.

Jena 6.4.0 loses `WITH` and `USING` when it changes an update. The server puts them back.

Covers:
- `req~sparql-parameters~1`

Needs: impl, utest

### Graph Store Interface
`dsn~graph-store-interface~3`

Status: approved

`/{dataset}/data` supplies GET, PUT, POST and DELETE for the graph in the parameter `graph` or for `default`. GET with the parameter `prefix` returns all graphs whose names start with this text. A client can repeat it. Without these parameters, GET returns the full dataset. In addition to the usual formats, it supports the binary format Jelly. The server does not accept JSON-LD, because JSON-LD can refer to a context on a different server.

Covers:
- `req~graph-store~1`
- `req~no-remote~1`

Needs: impl, utest

### Error Responses
`dsn~error-responses~1`

Status: approved

Each error is a problem document (RFC 9457) with a member `code`. A merge conflict also has the member `conflicts`. The server keeps the first megabyte of a result. Thus it can report an error until then. After that, it breaks the connection, and the client sees that data is missing.

Covers:
- `req~errors~1`
- `req~query-time~1`
- `req~merge-conflict~2`

Needs: impl, utest

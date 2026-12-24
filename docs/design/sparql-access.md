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

### Union Graphs
`dsn~union-graphs~1`

Status: approved

The setting `store.union-graphs` contains the starts of names. With the start `cgmes:boundary:`, the graph `cgmes:boundary:EQ` contains no data of its own. It shows the statements of all graphs such as `cgmes:boundary:EQ:North`, each statement one time. The default contains `cgmes:boundary:` and `cgmes:boundary-header:`.

A union operates in queries, updates, validations and in the Graph Store Protocol. `GRAPH ?g` finds the union, but not its parts. Otherwise, a query would count each statement two times. A client that knows the name of a part can read and change it. The complete dataset from `/{dataset}/data` contains the parts and not the unions.

A client can delete statements from a union. The store then deletes them from each part. A new statement in a union is an error, because the store cannot select the part.

Covers:
- `req~one-boundary-graph~1`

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

### Graph Store Interface
`dsn~graph-store-interface~2`

Status: approved

`/{dataset}/data` supplies GET, PUT, POST and DELETE for the graph in the parameter `graph` or for `default`. Without the two parameters, GET returns the full dataset. In addition to the usual formats, it supports the binary format Jelly. The server does not accept JSON-LD, because JSON-LD can refer to a context on a different server.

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

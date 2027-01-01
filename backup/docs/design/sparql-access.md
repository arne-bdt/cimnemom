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

### End of a Query
`dsn~query-end~2`

Status: approved

The store watches each query, each update and each validation. At the end of its time, or if the [memory](#memory-of-a-query) is too small, the watch interrupts the thread of the work. The parts of Apache Jena that read data examine this sign. The store adds the same examination to a sort, to a property path and to the [comparison of texts in a shape](validation.md#time-limit-for-shacl).

After the interruption, each error means that the watch ended the work. The watch covers only the calculation. It never interrupts the save of a commit, thus an update has its complete effect or none. It also does not interrupt the thread that opens the [file of a large graph](versions.md#graph-files), thus the next query can use the file.

Covers:
- `req~query-time~1`
- `req~validation-time-limit~1`

Needs: impl, utest

### Memory of a Query
`dsn~query-memory~2`

Status: approved

If the Java memory in use is more than `store.query-memory` after a garbage collection, the store can end one query, update or validation. The answer has the status 503 and the code `memory`.

The store examines the memory at three times:

- **After a garbage collection:** Java tells the store about each one.
- **While a work collects objects:** each work tells the watch about some of its rows, triples, groups and texts. If the last collection found too little memory, the work waits for a decision. Thus it cannot fill the memory in the meantime.
- **Before a function makes a text of more than 262,144 characters:** the work waits until there is memory for it. Many texts below the [limit for one text](#limits-for-the-functions-of-a-query) can together be too large, and Java makes all arguments of a function before its call.

The store ends the work that keeps the most memory. The watch holds weak references to the objects that the works told it about. The objects that still exist after the collection are the measure. If no work keeps much memory, but there is no space for a long text, the store ends the query that needs this text.

- **Garbage:** the memory in use can contain garbage. Thus the store requests a complete collection before it ends a work, but only if the objects show a possible cause. In the container, Java does this at the same time as other work (`-XX:+ExplicitGCInvokesConcurrent`). With 2.6 GB of data and four processors, the longest stop of all requests was 21 ms. Without this option, it was 2.7 s. In a container with less than 2 GB, Java uses a simple collector, and all requests stop during each complete collection. The works that collect objects wait for the result. The setting `store.memory-check-interval` contains the shortest time between two of these collections. In the meantime, the store uses the result of the last normal collection, and a query with a long text waits.
- **Loaded data:** the data of the datasets can need almost all memory. A query that only reads and sends rows then continues, because its end would not help.
- **Paths and validations:** they do not tell which objects they keep. The store ends one of them only if two conditions are true. Almost no memory is free, and the memory in use increased very much after the start of the work.
- **Next examination:** after an end, the store waits for two seconds, because the memory must become free first. The store ends the next work only if the memory in use increased again by a quarter of the free memory.

This table shows a store with 1 GB of Java memory and two processors. Loaded data uses 90 % of the memory. Three clients export all data, and two others count and group it, for 25 s (measured on 2026-12-30):

| Measurement | Value |
|---|---|
| Queries that the store ended | 0 of 27 |
| Complete collections that the store requested | 0 |
| Longest time for an answer about the health | 0.09 s |

Covers:
- `req~query-memory~1`

Needs: impl, utest

### Limits for the Functions of a Query
`dsn~function-limits~2`

Status: approved

The store has two limits for the values that a query makes: `store.max-text-size` for the characters of one text, and `store.max-digits` for the digits of one number. The answer has the status 400 and the code `invalid`, and it names the setting.

- **Functions:** the limits apply to all functions that make a text or a long number. This includes functions with an IRI, and the old names of Jena functions. The store examines the size before it makes the value.
- **All texts together:** the [examination of the memory](#memory-of-a-query) limits them.
- **Numbers from texts:** `STRDT` and functions such as `xsd:integer` accept no longer text than the limit for the digits. Java needs very much time to read a longer number.
- **Remembered values:** Jena remembers 10,000 values for all queries. The store changes this, and Jena then remembers only values with a maximum of 1024 characters (`store.max-remembered-size`). Thus the texts of a query leave the memory with the query.
- **Other limits:** Jena already limits the time of `REGEX` and `REPLACE` and the size of powers.
- **Lists and maps:** the store does not support the composite datatypes of Jena and `FOLD`. They are not a part of SPARQL.

Covers:
- `req~query-memory~1`

Needs: impl, utest

### Comparison of Two Variables
`dsn~correct-filters~1`

Status: approved

This is one of the [workarounds for Jena](../jena-workarounds.md). Before Apache Jena executes a query, it can replace `FILTER(?a = ?b)` with a join. This is much faster. But Jena 6.4.0 also does this if one of the variables has no value. The result then contains rows that the filter must delete ([report](https://github.com/apache/jena/issues/4499)). This occurs for a filter in `OPTIONAL` and for a filter after `UNION`.

The store permits this step only if all these conditions are true:

- The two variables have a value in each solution.
- One of them is never a literal, or the filter uses `sameTerm`. The numbers 1 and 1.0 are equal, but a join does not find them.
- No other filter inside the pattern uses one of them, and no part with `OPTIONAL` is the only place of one of them.
- The pattern contains no query inside, no `BIND` and no `VALUES`.
- In an `EXISTS` or `NOT EXISTS`, no pattern outside uses one of them. Jena puts the values from outside into the pattern. After the step, the pattern calculates the same variable again, and the query fails.

In all other cases, Jena compares each pair of solutions. This applies to queries, updates and SHACL rules with SPARQL. A test compares [random queries](../arc42/08-concepts.md#stages-of-the-tests) with an engine that calculates each step literally as the specification of SPARQL.

No query of cimnemom, of PowSyBl or of the book compares two variables with `=`. Thus their time stays the same. These are queries of a user with the grid Svedala (median, 2026-12-29):

| Query | Jena | Without the step | cimnemom |
|---|---|---|---|
| Terminals and lines, `FILTER(?x = ?l)` | 0.6 ms | 259 ms | 0.5 ms |
| Breakers and their state in a different graph | 2.2 ms | 488 ms | 1.8 ms |
| Terminals with `OPTIONAL` and a filter for the line | 10 ms | 156 ms | 9 ms |
| The same, but the compared value can be absent | 22 ms | 139 ms | 168 ms |

To make the last query faster, use the same variable in the two places, and no filter.

Covers:
- `req~sparql-query~1`
- `req~sparql-update~1`

Needs: impl, utest

### Comparison with a Constant
`dsn~filters-with-constants~1`

Status: approved

Jena writes the constant of `FILTER(?a = :c)` into the pattern, and then gives it to the variable. The index then finds the rows directly. But Jena 6.4.0 also does this if the variable has no value. Then a row stays that the filter must delete. In an `EXISTS`, the query fails if the variable also has a value outside.

The store permits this step only if all these conditions are true:

- The variable has a value in each solution.
- Each filter in the pattern also has this value at its place, and the filter of an `OPTIONAL` does not use the variable.
- No query inside with `LIMIT` contains the variable.
- In an `EXISTS` or `NOT EXISTS`, no pattern outside uses the variable.
- The constant is an IRI or a simple text. For a number, Jena does not see the difference between 1 and 1.0 in a join.

For `FILTER(?a = :c || ?b = :d)`, Jena makes one pattern for each comparison. It returns a row two times if the two comparisons are true. The store also makes these patterns, but each of them leaves out the rows of the patterns before it. For `?a IN (:c, :d)`, this is not necessary, because a row cannot agree with two different constants.

These are queries with the grid Svedala (median, 2026-12-31):

| Query | Before | After |
|---|---|---|
| A terminal, `=` with a constant | 0.5 ms | 0.6 ms |
| Two terminals, `IN` | 0.7 ms | 0.7 ms |
| A terminal or an equipment, two variables with `\|\|` | 0.6 ms | 0.6 ms |
| A filter with a constant after `UNION` | 21 ms | 20 ms |
| `IN`, and the filter of an `OPTIONAL` uses the same variable | 0.8 ms | 2.1 ms |

Only the last query has a different plan because of the workaround.

Covers:
- `req~sparql-query~1`
- `req~sparql-update~1`

Needs: impl, utest

### Values for `EXISTS`
`dsn~exists-values~1`

Status: approved

SPARQL puts the values of the outer row into the pattern of `EXISTS` and `NOT EXISTS`. Jena 6.4.0 puts them only into the first part of a join. The other parts of the join do not know the values. A filter there finds no value and deletes each row, and an `OPTIONAL` there finds too much. `MINUS` and a query inside with `LIMIT` have the same error. It also occurs without the optimizer. The usual index join hides it in most queries.

After all steps of the optimizer, the store examines each `EXISTS`. It changes only a pattern in which such a part uses a variable from outside. For each row, it writes the values into a copy of this pattern. All steps of the optimizer stay.

These are queries with the grid Svedala (median, 2026-12-31). The errors do not affect the first six rows. Their plans are the same, and the differences come from the measurement:

| Query | Before | After |
|---|---|---|
| Breakers without a state, `NOT EXISTS` in a different graph | 0.7 ms | 0.7 ms |
| Lines without a limit, `NOT EXISTS` with three patterns | 0.4 ms | 0.4 ms |
| Terminals with a voltage, `EXISTS` with `OPTIONAL` | 8 ms | 8 ms |
| Equipment with more than one terminal, a query inside with `COUNT` | 5 ms | 5 ms |
| 127 queries as the web interface makes them | 129 ms | 112 ms |
| Eight files with SHACL rules of CGMES 3.0 | 184 ms | 200 ms |
| Equipment with one terminal, a filter in a group in `NOT EXISTS` | 4.0 s, 3,536 rows | 31 ms, 296 rows |
| Equipment alone in its container, `MINUS` in `EXISTS` | 6.3 s, 1,954 rows | 1.5 s, 104 rows |
| A filter after a [query inside](#filters-and-queries-inside) with `OPTIONAL` | 0.3 ms, no rows | 0.5 ms, 97 rows |
| A group with `OPTIONAL` that must not be an [index join](#index-joins) | 690 ms, 454,338 rows | 0.3 ms, no rows |

The store also knows a value from outside that comes from `BIND` or from a filter with a constant. It also corrects an `EXISTS` in `ORDER BY`.

The plans of all supplied queries and of the SHACL rules of CGMES 3.0 are the same as before. Only the sequence of the conditions in one filter is different. The examination of 315 queries needs less than 20 ms, with the optimizer.

Covers:
- `req~sparql-query~1`
- `req~sparql-update~1`

Needs: impl, utest

### Filters and Queries Inside
`dsn~inner-query-filters~2`

Status: approved

Jena moves a filter near the pattern that gives its values. It assumes that a query inside gives a value for each variable in its `SELECT`. This is not correct after an `OPTIONAL`, for example. Then the filter examines the row before a different part gives the value, and the result loses rows.

A `BIND` has the same error, because its calculation can fail.

The store does not move such a filter if these two conditions are true:

- The query inside or the `BIND` does not always give a value for a variable of the filter.
- A different part of the pattern can also give a value for this variable.

All other filters move as before.

Covers:
- `req~sparql-query~1`
- `req~sparql-update~1`

Needs: impl, utest

### Index Joins
`dsn~index-joins~2`

Status: approved

For most joins, Jena reads the rows of the left part and uses their values to find the rows of the right part. This index join is fast. But it is incorrect if the right part contains one of these structures, and the structure uses a variable of the left part:

- An `OPTIONAL`, before a different pattern gives a value to this variable.
- A query with `LIMIT` or `OFFSET`, because the values change which rows it counts.
- A filter, a `BIND` or a `GROUP BY` at a place where the variable does not always have a value.
- A `BIND` that gives a value to the variable. Jena then compares two numbers and not two terms, and 1 agrees with 1.0.

Jena 6.4.0 examines only the top of the right part. The store examines all of it, and then calculates the two parts independently. All other joins stay index joins.

Covers:
- `req~sparql-query~1`
- `req~sparql-update~1`

Needs: impl, utest

### Shared Results
`dsn~shared-results~1`

Status: approved

The first of some identical queries calculates the result. The others wait for it, and then the store sends the same bytes to each client. If the first query has an error, the others get the same error. Nobody waits longer than the time limit for a query.

Queries are identical only if they have the same dataset, commit, view and permissions. The text, the parameters and the format must also be the same. The commit can have more than one name, for example two branches.

The first query does not send data until its result is complete. Thus a slow client does not stop the others. There are two limits:

- **1 MB:** If nobody waits, the store sends the start of a larger result immediately. A later query calculates again.
- **16 MB:** The store does not keep a larger result. Each waiting query then calculates its own result.

A query with `NOW`, `RAND`, `UUID` or `STRUUID` always calculates its own result. If not, two clients could get the same new identifier.

The measurement `cimnemom_queries_shared_total` counts the queries that did not need a calculation. After the calculation, the store does not keep the result.

Covers:
- `req~identical-queries~1`

Needs: impl, utest

### Recent Queries
`dsn~query-cache~1`

Status: approved

The store keeps the queries that it read recently. The NMM service keeps the names of the graphs in these queries. If there are more than 2 million characters, the oldest query goes away. The services do not keep a text with more than 65,536 characters, because it usually contains data. Use [parameters](#parameters-for-queries-and-updates) for such data.

Each request gets its own copy of the query, because parameters change it. The store reads a query again if it contains a function with an IRI, for example `xsd:integer(?x)`. Jena keeps data about this function in the query, and two threads must not use it.

The store does not keep the algebra. The parameters are a part of it, and it needs little time:

| Query | Read the text | Make the algebra |
|---|---|---|
| One pattern | 0.10 ms | 0.01 ms |
| Four patterns with a group and a query inside | 0.27 ms | 0.09 ms |
| 1,000 IRIs in a `VALUES` block | 9.2 ms | 0.05 ms |

Without this, each of the two services reads the text for each request.

Covers:
- `req~repeated-queries~1`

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

`/{dataset}/sparql` and `/{dataset}/update` obey the SPARQL 1.1 Protocol. The formats for tables are JSON, XML, CSV and TSV. The formats for graphs are Turtle, N-Triples, RDF/XML and JSON-LD. A client can also request [Jelly](power-flow.md#results-in-jelly).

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

Jena 6.4.0 [loses](../jena-workarounds.md) `WITH` and `USING` when it changes an update. The server puts them back.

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

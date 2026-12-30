# Requirements: SPARQL Access

The interfaces are in [ADR 7](../adr/0007-use-the-sparql-protocols-with-version-control.md).

### Answer SPARQL Queries
`req~sparql-query~1`

Status: approved

The server must answer SPARQL 1.1 queries for each version.

Covers:
- `feat~sparql-access~1`

Needs: dsn

### Name the Graphs in a Query
`req~named-graphs~1`

Status: approved

If a query does not select graphs, the server must use only the default graph of the version.

Rationale: Each query then shows from which profile its data comes.

Covers:
- `feat~sparql-access~1`

Needs: dsn

### Execute SPARQL Updates
`req~sparql-update~1`

Status: approved

The server must execute SPARQL 1.1 updates on a branch.

Covers:
- `feat~sparql-access~1`

Needs: dsn

### Read and Write Graphs
`req~graph-store~1`

Status: approved

The server must supply the SPARQL 1.1 Graph Store HTTP Protocol for each version.

Covers:
- `feat~sparql-access~1`

Needs: dsn

### Parameters for Queries and Updates
`req~sparql-parameters~1`

Status: approved

The server must accept values separately from the text of a query or an update. One parameter can have many values. A value must not change the structure of the query.

Rationale: A program that puts a value into the text can open the way for an injection attack.

Covers:
- `feat~sparql-access~1`

Needs: dsn

### Limit the Query Time
`req~query-time~1`

Status: approved

When a query or an update runs longer than the configured limit, the server must stop it and report the cause.

Rationale: One slow query must not stop the work of other clients.

Covers:
- `feat~sparql-access~1`

Needs: dsn

### Limit the Query Memory
`req~query-memory~1`

Status: approved

A query, an update or a validation can need so much memory that the server cannot continue. The server must then end this work and report the cause. The work of the other users and their unsaved data must stay available.

Rationale: All users share the memory of the server. An example is a sort of very many rows.

Covers:
- `feat~sparql-access~1`

Needs: dsn

### Identical Queries at the Same Time
`req~identical-queries~1`

Status: approved

If identical queries for the same version operate at the same time, the server must calculate the result one time. A user must not get the result of a user with different permissions.

Rationale: After a change, many clients can send the same query to show the new data.

Covers:
- `feat~sparql-access~1`

Needs: dsn

### Repeated Queries
`req~repeated-queries~1`

Status: approved

The server must use its work for the text of a query again if a client sent the same text recently.

Rationale: Programs send the same text with different parameters.

Covers:
- `feat~sparql-access~1`

Needs: dsn

### Report Errors
`req~errors~1`

Status: approved

If a request fails, the server must return the cause in a format that programs can read.

Covers:
- `feat~sparql-access~1`
- `feat~model-exchange~1`

Needs: dsn

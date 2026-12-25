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

### Report Errors
`req~errors~1`

Status: approved

If a request fails, the server must return the cause in a format that programs can read.

Covers:
- `feat~sparql-access~1`
- `feat~model-exchange~1`

Needs: dsn

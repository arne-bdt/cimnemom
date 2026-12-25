# 26. Load results only when a query needs them

Date: 2026-12-25

## Status

Accepted

## Context

The store keeps all data in memory (ADR 8). For SV this is not possible. A calculation replaces the complete SV of a grid, and almost all values change. Thus differences from a base have no advantage (ADR 17).

The project owner proposed QLever as a helper for data that is too large for the memory. It must not become a second place for permanent data. Queries could use `SERVICE`.

We measured this with the RealGrid model of ENTSO-E on 12 processor cores. One SV graph has 184,447 triples. We changed all values for each time. A day with 35 grids and 96 times has 3,360 graphs and 620 million triples.

| Measurement | Jena | QLever |
|---|---|---|
| Memory for one SV graph | 28 MB to 33 MB | Only the cache and the data of the query |
| Memory for one day of 35 grids, calculated | 95 GB to 111 GB | 1 GB in the test with 210 graphs |
| Size on disk for one SV graph | 2.5 MB in PostgreSQL | 2 MB to 5 MB |
| Make 35 graphs of one time available | 1.2 s from the compressed form, without the time of the database | Approximately 14 s in a new index, calculated from 210 graphs in 83 s |
| Replace one graph in a running server | 0.1 s | 10 s to 12 s, and 50 MB to 150 MB of memory |
| Maximum of each terminal in 96 graphs of one grid | Not measured | 0.6 s |
| Maximum of each terminal in 210 graphs of 35 grids | Not measured | 0.8 s |

More observations with QLever:

- It changes the datatype of numbers. For example, `xsd:float` becomes `xsd:decimal`, and `1.50` becomes `1.5`.
- It answers queries without a token. Only changes need the token.
- We found no function for SHACL.

A query with `SERVICE` in Jena joined the generators in memory with the SV in QLever:

| Position of `SERVICE` | Time for 923 rows |
|---|---|
| No `SERVICE`, all data in memory | 0.2 s |
| First in the query | 0.5 s |
| Last in the query, or in a subquery | Stopped after 9 s, because Jena sends one request for each row |

## Options

1. Keep SV in memory. This needs approximately 100 GB for one day.
2. Load SV from PostgreSQL when a query needs it, and keep the last used graphs in a limited cache. A query over many times must load many graphs, thus it is slow.
3. Put SV into QLever, and use `SERVICE` in all queries that need it. The user must know the correct position in the query. The permissions do not apply, and SHACL cannot read the data.
4. Option 2 for all queries, and QLever as an optional helper for questions about many times. This is one more service to operate.

## Decision

We will use option 4 in two steps.

1. The store loads result profiles only when a query needs them. PostgreSQL stays the only permanent store.
2. If a user needs analyses over many times, the NMM service makes a temporary QLever index from PostgreSQL. It makes a new index and does not change an old one.

Users do not write `SERVICE`. The NMM service sends the query to QLever and limits it to the graphs that the user can read. No other program can connect to QLever.

## Consequences

- Queries stay portable, and SHACL and the permissions operate for SV as before.
- The memory for results has a limit that the operator sets. A query for one time needs approximately 1 GB for 35 grids.
- A query over all times in Jena is slow. The second step is for this case.
- A result from QLever can have a different datatype. Exports and validations always use the data from PostgreSQL.
- If the temporary index disappears, no data is lost.
- Each step needs its requirements before the implementation.

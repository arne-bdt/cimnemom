# 8. Keep the events in PostgreSQL

Date: 2026-12-24

## Status

Accepted. Replaces [ADR 6](0006-store-versions-as-immutable-states-and-patches.md).

## Context

The project owner requested a relational database for the permanent data. The reasons are transactions, experience in operation, redundancy and backup. See `req~database~1` and `req~more-servers~1`.
The application keeps the graphs in memory and answers SPARQL queries from there.
Each commit is an event. The current state is the result of all events.

## Options

1. PostgreSQL with our own small list of events: two servers can use one database, and all PostgreSQL tools for backup operate. The disadvantage is approximately 300 lines of our own code.
2. [Doltgres](https://dolthub.com/blog/2026-08-06-doltgres-1-0/), a database with the functions of Git and the interface of PostgreSQL. It has branches and merges. The first disadvantage is that it merges table rows and not RDF graphs. Also, version 1.0 is only some months old. Its developers reported [data losses in earlier versions](https://dolthub.com/blog/2026-09-04-postgres-data-loss-post-mortem).
3. A library for event sourcing on PostgreSQL, for example [eventk](https://github.com/eventk-dev/eventk/wiki) or the pattern of [postgresql-event-sourcing](https://github.com/eugene-khyst/postgresql-event-sourcing). The disadvantage is that these solutions have many functions that we do not need. The central idea is the same as in option 1: a unique number for each event.
4. Files, as in ADR 6: no database is necessary. The disadvantages are our own code for transactions and backup, and only one server.

## Decision

We will use option 1. The immutable states in memory from ADR 6 stay.
The database contains the graphs as blobs in the format Jelly, compressed with Zstandard. A snapshot of the full state limits the time for a start.

## Measured values

Svedala is a test grid from [ReliCapGrid](https://github.com/entsoe/relicapgrid/) with 95,000 triples. RealGrid is a test grid of the ENTSO-E conformity assessment with 1.4 million triples. All services operate in containers on one computer with 12 processor cores.

| Operation | Svedala | RealGrid |
|---|---|---|
| Import of four files as an archive | 2.6 seconds | 17 seconds |
| Small SPARQL update | 0.5 seconds | 0.1 seconds |
| Export of all files as an archive | 1.7 seconds | 12 seconds |
| Start of the store | not measured | 10 seconds |
| Size of the changes in the database | not measured | 19 megabytes |

## Consequences

An operator can use the usual PostgreSQL functions for backup and for a second database server.
SQL cannot query the triples, because the blobs are binary. SPARQL is the only query language.
The memory of the server still limits the size of the datasets.
A user on one computer needs a database. The file `compose.yaml` starts it.

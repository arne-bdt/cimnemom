# 26. Read large graphs from compact files

Date: 2026-12-25

## Status

Accepted

## Context

The store keeps all data in memory (ADR 8). For SV this is not possible. A calculation replaces the complete SV of a grid, and almost all values change. Thus differences from a base have no advantage (ADR 17).

We measured this with the RealGrid model of ENTSO-E on 12 processor cores. One SV graph has 184,447 triples. We changed all values for each time. A day with 35 grids and 96 times has 3,360 graphs and 620 million triples. As Jena graphs, they need 95 GB to 111 GB of memory.

The project owner proposed to load such graphs on demand, and to write them temporarily to the disk.

| Make 35 SV graphs available, 6 threads | Only read | Complete |
|---|---|---|
| PostgreSQL on the same computer, compressed Jelly | 0.07 s | 1.06 s |
| File with compressed Jelly | 0.02 s | 0.91 s |
| File with Jelly, not compressed | 0.05 s | 0.99 s |

Thus the source of the data is not important. Most of the time, Jena makes the objects of the graph. These objects also need the memory.

For this reason, we made a prototype of a read-only graph in one compact file. Terms are numbers, an identifier needs 16 bytes, and the file contains the indexes. Java maps the file into its address space and does not read it first.

| Measurement | Jena graph in memory | Compact file |
|---|---|---|
| Java memory for one SV graph | 28 MB to 33 MB | 0.002 MB |
| Size of the file for SV | – | 8.7 MB |
| Size of the file for EQ with 0.95 million triples | 150 MB of memory | 35 MB |
| Open 35 SV graphs | 1.06 s | 0.003 s |
| Make the file for one SV graph | – | 1.1 s, not optimized |
| Query: flows of all generators | 26 ms | 25 ms |
| Query: all 24,579 flows with names | 93 ms | 114 ms |
| Query: the 10 highest flows | 33 ms | 46 ms |
| Read all triples of the SV graph | 2 ms | 24 ms |

The prototype and Jena gave the same results for 30,000 random searches in each of the two graphs. All files were in the file cache of the operating system. The first access to a file on a slow disk needs more time.

## Options

1. Keep all graphs as Jena graphs. This needs approximately 100 GB for the SV of one day.
2. Load the usual Jena graphs on demand, from PostgreSQL or from a file. Each query for a new time waits approximately 1 s and needs 1 GB. A query over many times is slow.
3. Use QLever for such data. We examined it. Its queries over many graphs are fast. But it needs 10 s to replace one graph, it changes datatypes, and it does not know our permissions. It is one more service to operate.
4. Read large graphs from compact files. The disadvantages are our own file format and code for it.

## Decision

We will use option 4. The project owner decided against QLever.

- PostgreSQL stays the only permanent store. The files are a cache. The store can make each file again.
- The store makes a file when a query needs the graph for the first time. The operator limits the size of the directory.
- The store starts with SV. Later, the bases of all large graphs can use the same form.

## Consequences

- The operating system decides which parts of the files are in memory. It can remove them at any time.
- Queries, SHACL and permissions operate as before, because the compact graph is a usual Jena graph for them.
- One day of 35 grids needs approximately 29 GB on the disk, if a user opens all graphs.
- After a restart, the store can use the existing files.
- An error in our code can give an incorrect result. Thus the tests compare it with the graph of Jena.
- The implementation needs its requirements first.

## Result

The [design](../design/versions.md#packed-graphs) now operates for SV. We measured it with 280 SV graphs, which are 35 grids with 8 times, and PostgreSQL.

| Measurement | Usual graphs | Files |
|---|---|---|
| Load the branch with 52 million triples | not complete after 90 s with 10 GB of memory | 0.2 s |
| Java memory after the queries | – | 5 MB |
| Make the file for one SV graph | – | 0.1 s, before 1.1 s |
| Open all 280 files after a restart | – | 0.07 s |
| Average of all power flows of 35 grids for one time | – | 4 s |
| Highest voltage of all grids and times | – | 3 s |

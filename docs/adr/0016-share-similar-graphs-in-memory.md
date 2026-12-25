# 16. Share similar graphs in memory

Date: 2026-12-24

## Status

Accepted

## Context

The store keeps all states in memory (ADR 8). Each hour of a profile is a complete graph, and each scenario contains a copy of the master data (ADR 15). For 24 hours of Svedala in ReliCapGrid, the SSH data needed 98 MB and the SV data 140 MB. The project owner agreed to store differences, to share graphs between datasets, and to unload datasets without use (`req~memory~2`).

## Options

1. The store finds similar graphs from their triples. It needs no information about CIM, and it also operates after a restart. The disadvantage is a calculation for each new graph.
2. The NMM service tells the store which graphs are similar. The calculation is not necessary. The disadvantage is a larger interface, and the store must also keep this information.
3. Each scenario has its own store process. A failure or a high load has no effect on other scenarios. The disadvantage is that processes cannot share graphs.

## Decision

We will use option 1, but the store compares only graphs of the same authority and profile. It gets this information from the name of the graph.

The project owner decides which branches are in memory. The store unloads nothing automatically, because calculations read all hours of a scenario at the same time.

## Consequences

- A measurement with simulated changes of all decimal numbers gave 10 MB for the SSH data and 46 MB for the SV data. Ten more copies of EQ needed less than 1 MB.
- A query on a graph with differences was up to 40% slower in the measurement. The usual value was 25%.
- After a start, the store loads all branches that a user selected. For 920,000 triples, this needed one second without the time of the database.
- The datasets stay isolated. A shared graph never changes, and each change makes a new state in only one dataset.
- SV changes completely in each hour. We ignore this profile now. Later, the store could load it only when a query needs it.
- Option 3 stays possible for more load than one server can process.

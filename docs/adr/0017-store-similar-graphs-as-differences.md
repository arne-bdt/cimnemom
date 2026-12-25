# 17. Store similar graphs as differences

Date: 2026-12-25

## Status

Accepted

## Context

The database contained each hour of a profile as a complete graph. For one large grid with 96 SSH, it needed 225 MB, and the store needed 8 seconds to load them. In production, the data grows by dozens of gigabytes each day, and scenarios stay for about 10 years (`req~copy-graphs~1`, `req~loaded-branches~1`). In memory, similar graphs already share a base ([ADR 16](0016-share-similar-graphs-in-memory.md)).

## Options

1. A content refers to one complete base graph and contains only the differences. The database then has the same structure as the memory. The disadvantage is a dependency: a damaged base also damages the graphs that use it.
2. Each content stays complete, and the store reads it with more threads. The format stays simple. The disadvantage is that the size does not change, and eight threads are the limit of the speed.
3. Each hour refers to the hour before it. The differences are smaller. The disadvantage is a chain: to read the last hour, the store must read all hours.

## Decision

We will use option 1. A base never has a base itself.

## Consequences

- For one large grid with 96 SSH, the database needs 33 MB, and the store loads the data in 2 seconds. In this measurement, 1.5% of the triples of each SSH are different. The advantage is smaller if more values change.
- A second scenario with the same data loads in 7 milliseconds, because it uses the same contents in memory.
- A snapshot after a small change is also small.
- SV has no advantage, because almost all its values change.
- A backup must contain the complete table `content`. The foreign keys show a missing base.
- Contents from earlier versions of the software stay complete. The store can read both forms.

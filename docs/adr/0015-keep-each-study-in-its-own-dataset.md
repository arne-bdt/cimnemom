# 15. Keep each study in its own dataset

Date: 2026-12-24

## Status

Accepted

## Context

Master data stays the same for days or longer. A study needs this data together with values for each hour or quarter of an hour (`req~study~2`). These values often come from a time series database. The content of a study can be different from the master data: a value replaces the header of a time series (`req~study-isolation~1`).

The ENTSO-E guide separates the data of the grid from data that depends on the scenario. The requirements list asks for data from time series (WS-23). Neither document gives a time resolution for each profile. This is an addition of cimnemom.

The project owner later selected the name "study". Before 2026-12-29, this record used the name "scenario" for the same type of dataset.

## Options

1. A study is a dataset with its own copy. No change can go to the master data by accident. The disadvantage is that the store keeps the same data two times.
2. A study is a branch in the dataset of the master data. The copy is not necessary, and a merge can transfer corrections. The disadvantage is that a merge also transfers all values of the study. All studies also stay in the history of the master data.

For the time resolution, one value for each profile is sufficient. Exceptions for an authority would make the selection difficult to understand.

## Decision

We will use option 1. The project owner made this decision. Each profile has a maximum of one time resolution, without exceptions. [ADR 36](0036-let-administrators-decide-about-profiles.md) replaced it by a more general decision.

## Consequences

- A study is a usual dataset. All functions for versions, queries and exports operate without a change.
- A correction in a study does not enter the master data. A client must make it there also.
- A separate module reads the time series database and writes the values. The NMM service does not know this database.
- The memory of the store increases with each study and each hour. [ADR 16](0016-share-similar-graphs-in-memory.md) contains the solution.

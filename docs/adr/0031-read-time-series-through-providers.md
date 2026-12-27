# 31. Read time series through providers

Date: 2026-12-27

## Status

Proposed. The project owner accepts this decision, because it waits for examples of real series.

## Context

A scenario needs current plans and forecasts in its operating data. These values are in time series databases. The project owner selected TimescaleDB as the first one, and others follow through the same interface.

[ADR 15](0015-keep-each-scenario-in-its-own-dataset.md) tells that a separate module reads the database and writes the values. The [study about time series](../studies/time-series.md) contains the complete concept with an example.

## Options

### Access to the database

1. A Java interface in the NMM service. This is the smallest quantity of code, without a new container. But the service then contains the driver and the password of each database, and each new database needs a new version of the service.
2. A provider with HTTP that only reads. The NMM service contains the mapping, the calculation of the new values, the preview and the commit. Each provider needs a container, and it must implement the average and the last value.
3. A program that reads and writes through the existing interfaces. The service needs no change, and this is possible today. But each program repeats the mapping, the signs and the preview.

### Location of the mapping

- A. A graph in the dataset, as for the [external names](../design/external-names.md). It has versions and branches. A scenario can contain a copy, and then it also tells which mapping it used. But the service does not copy such a graph today, thus this needs a change. A correction does not reach a scenario that exists.
- B. A table in the database of the NMM service. All scenarios share one mapping. But it needs its own versions and permissions, and an old scenario cannot tell which mapping it used.
- C. The schedules of the network code profiles. They contain the values and not the name of a series. One day of a large grid needs millions of statements.

## Decision

We propose option 2 and option A.

- A mapping has a name, for example `forecast` or `measured`. An import uses one mapping, and asks all its providers.
- A line of the mapping contains the object, the profile, the property, the provider, the series, the rule, the share, the factor and the unit. The share is the part that the object gets. The factor changes the sign or the unit.
- Each authority has its own graph for a mapping. The mapping changes only the data of this authority, and the service calculates the sums separately for each authority.
- One series can have many targets, and one target can have more than one series. The service adds these values only after all answers are complete.
- A missing value is a gap. The old value stays and is reported. This also applies to a sum with a missing part.
- A permission with `*` includes the reading of the mappings, but not their change. To change a mapping or to search for series, a person needs a permission that names the mapping.
- An import needs the right to read the mapping. Its report names series, thus only a person with this right can read it.
- The configuration of a provider tells which series the mappings of each authority can use. The service examines this at the load of a mapping and at each import, because a SPARQL update can change the graph.
- Each run of a series has its own covered period, step and unit. For each time, the newest run that covers this time applies.
- A provider tells if it supports the transaction time, and the oldest time for which it has values. The service moves the times for a valid time.
- An import replaces the values of all mapped properties. It does not look for values that a person changed. The user sees a preview before the save.
- An answer that is not complete stops the import without a commit.

## Consequences

- The NMM service knows the interface of the providers, but no time series database. A provider does not write. This changes one consequence of ADR 15.
- The [copy of the data for a scenario](../design/scenarios.md#copy-of-the-data) must also contain the mappings that its creator can read.
- Two branches that change the same target get a conflict. All lines of a target are in one place.
- A provider can use any language. One common test with constant data must pass for each provider.
- Each property with a number or a boolean in an input profile can be a target. The service contains no list of CIM classes. A profile with the time resolution `global` cannot have targets.
- The program that fills the database must tell the covered period of each run.
- The values in the scenario are the truth for a calculation. A provider can delete old runs.
- The master data needs no headers of time series, if the project owner agrees.
- With a login, nobody can change a mapping before an administrator gives the permission and the operator permits the series.
- Without a login, each user has all rights. Then only the configuration of the provider protects the series.
- Each person who can read the operating data can also read the imported values.

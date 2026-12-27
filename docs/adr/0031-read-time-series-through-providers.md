# 31. Read time series through providers

Date: 2026-12-27

## Status

Accepted. The project owner agreed to the concept on 2026-12-27. The owner asked for a profile of its own, views of the coverage, and no separate CSV format. The agent decided the other points (R343 to R350 in the [list of decisions](../review.md)). The owner then agreed to one mapping for each authority and selected the address of the profile (R352, R353). Examples of real series follow later.

## Context

A scenario needs current plans and forecasts in its operating data. These values are in time series databases. The project owner selected TimescaleDB as the first one, and others follow through the same interface.

[ADR 15](0015-keep-each-scenario-in-its-own-dataset.md) tells that a separate module reads the database and writes the values. The [study about time series](../studies/time-series.md) contains the complete concept with an example. Users want to edit the mapping together with the master data.

## Options

### Access to the database

1. A Java interface in the NMM service. This is the smallest quantity of code, without a new container. But the service then contains the driver and the password of each database, and each new database needs a new version of the service.
2. A provider with HTTP that only reads. The NMM service contains the mapping, the calculation of the new values, the preview and the commit. Each provider needs a container, and it must implement the average and the last value.
3. A program that reads and writes through the existing interfaces. The service needs no change, and this is possible today. But each program repeats the mapping, the signs and the preview.

### Location of the mapping

- A. A special graph in the dataset, filled from a CSV file. It has versions and branches. But it needs its own pages, import, permissions and copy into a scenario.
- B. A table in the database of the NMM service. All scenarios share one mapping. But it needs its own versions and permissions, and an old scenario cannot tell which mapping it used.
- C. The schedules of the network code profiles. They contain the values and not the name of a series. One day of a large grid needs millions of statements.
- D. Usual working data of an own profile (RDFS). The pages, exports, rules, permissions, merges and scenarios for all data also apply to it. But the merge does not find each double series, and exports contain the mapping.

### Models of the providers

- I. One model for each authority of a grid. Each provider is an object in it.
- II. One model for each provider, with an authority of its own. A test showed that a context of the grid then does not contain the mapping, or it fails after a new version of the equipment.
- III. One copy of the profile for each provider, with its own keyword. This permits different permissions for each provider. But each new provider needs an administrator.

## Decision

We use option 2, option D and option I. This replaces the first proposal, which was option A.

- The product supplies a profile with the keyword `TSM` and a rule set. It has four classes: provider, series, and one target each for a number and for a boolean.
- A series has an exact name and a provider. A target connects a series with an object and the IRI of a property in one profile. For a number, it also has a rule, a share, a factor, the unit for this factor, and the number of parts.
- The mapping has no scenario time and no link to the equipment. The service rejects a mapping with one of them. It changes only the data of its own authority.
- Each provider has a group, for example `forecast` or `measured`. An import uses one group, asks all its providers, and adds the values only after all answers are complete.
- An answer that is not complete stops the import without a commit.
- An import examines each target before the calculation. Errors are an incorrect number of parts, a double series, or shares with a sum above 100 %. After an error, the old value stays and the report tells the reason.
- A missing value is a gap. The old value stays and is reported. This also applies to a sum with a missing part.
- A setting contains the internal profiles, first `TSM`. An export contains them only on request. Calculation modules and copies of an object do not get them. A permission with `*` includes their reading, but not their change.
- An import needs the right to read the mapping. Its report names series, thus only a person with this right can read it.
- The configuration of a provider tells which series the mapping of each authority can use. The service examines this at each import, because any change of the data can change the mapping.
- Each run of a series has its own covered period, step and unit. For each time, the newest run that covers this time applies.
- A provider tells if it supports the transaction time, and the oldest time for which it has values. The service moves the times for a valid time.
- An import replaces the values of all mapped properties. It does not look for values that a person changed. The user sees a preview before the save.
- The mapping has no file format of its own. The CSV import for all data learns to add and delete objects.

## Consequences

- The NMM service knows the interface of the providers, but no time series database. A provider does not write. This changes one consequence of ADR 15.
- A new scenario contains the mapping without new code. A correction in the master data does not reach a scenario that exists. If the creator cannot read the mapping, the scenario contains none.
- Two branches that give a series different names get a conflict. Two branches that add a target for the same property do not. The number of parts finds this case at the import, and the rule set can find it before a merge.
- The import of a full model replaces the mapping of all providers of an authority.
- The code of the NMM service knows the classes of its own profile. It still contains no list of CIM classes of the grid.
- The namespace of the profile must agree with the CIM version of the grid. Grids in CGMES 2.4.15 need an additional step.
- A provider can use any language. One common test with constant data must pass for each provider.
- Each property with a number or a boolean in an input profile can get values. A profile with the time resolution `global` cannot.
- The program that fills the database must tell the covered period of each run.
- The values in the scenario are the truth for a calculation. A provider can delete old runs.
- The master data needs no headers of time series.
- With a login, nobody can change a mapping before an administrator gives the permission. Nobody can import its values before the operator permits the series.
- Without a login, each user has all rights. Then only the configuration of the provider protects the series.
- Each person who can read the operating data can also read the imported values.

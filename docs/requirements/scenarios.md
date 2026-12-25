# Requirements: Scenarios

The terms are in the [glossary](../glossary.md). The decision is in [ADR 15](../adr/0015-keep-each-scenario-in-its-own-dataset.md).

### Time Resolution of a Profile
`req~time-resolution~1`

Status: approved

A client can set one time resolution for each profile of a dataset: global, daily, hourly or quarter-hourly.

Rationale: Master data stays the same for a long time. An operating state changes each hour or each quarter of an hour.

Covers:
- `feat~contexts~1`
- `feat~scenarios~1`

Needs: dsn

### Data for a Time Slot
`req~time-slot~1`

Status: approved

If a profile has a time resolution, the server must use its data for each scenario time in the same time slot.

Rationale: A request for 10:15 then finds the hourly data for 10:00. All times are in UTC, but a daily period can start at another time than 00:00 UTC.

Covers:
- `feat~contexts~1`

Needs: dsn

### Make a Scenario
`req~scenario~1`

Status: approved

The server must make a scenario from the data of the selected version, authorities and period.

Rationale: A study needs data that nobody changes during the work.

Covers:
- `feat~scenarios~1`

Needs: dsn

### Isolated Scenario
`req~scenario-isolation~1`

Status: approved

A change in a scenario must have no effect on its source, and a change in the source must have no effect on the scenario.

Rationale: The data of a scenario can be different from the master data. For example, values from a time series database replace the headers of the time series.

Covers:
- `feat~scenarios~1`

Needs: dsn

### Omit Profiles
`req~scenario-omit~1`

Status: approved

A client can select the profiles that the server does not copy into a scenario.

Rationale: The master data can contain data that has no meaning in a scenario, for example the headers of time series.

Covers:
- `feat~scenarios~1`

Needs: dsn

### Origin of a Scenario
`req~scenario-origin~1`

Status: approved

The server must tell for each scenario its source, the commit of the source, the period and the authorities.

Rationale: A person can then find the master data of a study.

Covers:
- `feat~scenarios~1`

Needs: dsn

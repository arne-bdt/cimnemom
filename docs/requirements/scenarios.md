# Requirements: Scenarios

The terms are in the [glossary](../glossary.md). The decision is in [ADR 15](../adr/0015-keep-each-scenario-in-its-own-dataset.md).

### Official Data and Test Data
`req~official-data~1`

Status: approved

The server must know if a dataset contains official data or test data, and show this to each user. Only a model administrator can mark a dataset as official. A new dataset must start as test data, and a scenario must never be official.

Rationale: A user must not use test data for the daily work.

Covers:
- `feat~scenarios~1`

Needs: dsn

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

Rationale: A request for 10:15 then finds the hourly data for 10:00. All times are in UTC, but a daily period can start at midnight in local time.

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

### Export of a Scenario
`req~export-scenario~2`

Status: approved

The server must export the models of all times in a scenario as one CIMXML archive. The client selects one of three forms:

- All models are full models.
- The models of the first time are full models. Each later model is the difference from the model of the time before.
- The models of the first time are full models. Each later model is the difference from the model of the first time.

If a client imports the archive into an empty dataset, the data must be the same.

Rationale: From hour to hour, only a part of the data changes. With differences from the first time, only the loss of the first hour of an authority has an effect on the hours after it.

Covers:
- `feat~scenarios~1`
- `feat~model-exchange~1`

Needs: dsn

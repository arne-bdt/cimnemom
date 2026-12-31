# Requirements: Studies

The terms are in the [glossary](../glossary.md). The decision is in [ADR 15](../adr/0015-keep-each-study-in-its-own-dataset.md).

### Official Data and Test Data
`req~official-data~1`

Status: approved

The server must know if a dataset contains official data or test data, and show this to each user. Only a model administrator can mark a dataset as official. A new dataset must start as test data, and a study must never be official.

Rationale: A user must not use test data for the daily work.

Covers:
- `feat~studies~1`

Needs: dsn

### Type of a Dataset
`req~dataset-type~2`

Status: approved

A dataset must be master data or a study. A user who makes a dataset must be able to select the type. The server must tell the type to each user of the dataset.

While an import writes times into the data, the server must not give the type master data to a dataset. An operator can permit it for tests.

An older dataset without a type must operate as before. The server must propose a type for it with a reason. Only a model administrator can confirm a type. The server must reject a type that does not agree with the data of the dataset. The type must not change while the dataset contains data. A copy of a different dataset must always be a study.

Rationale: Master data has projects and no times in its data. A study has times and no projects. A wrong type without a question would change what users can do with their data. Master data with times would contradict its type, and the type could not change any more.

Covers:
- `feat~studies~1`

Needs: dsn

### Type of a Profile
`req~profile-type~1`

Status: approved

Each profile of a dataset must have one of three types: Structural, Schedule or Market Time Unit. The server must propose a type with a reason, and only a model administrator can confirm it. A study must get a copy of the types.

The server must reject a change of a type if the data of this profile does not agree with the new type.

Rationale: Master data contains only structural data. The types come from the ENTSO-E NMM Implementation Guide, version 1.0, Figure 9.

Covers:
- `feat~studies~1`
- `feat~contexts~1`

Needs: dsn

### Time Resolution of a Profile
`req~time-resolution~1`

Status: approved

A client can set one time resolution for each profile of a dataset: global, daily, hourly or quarter-hourly.

Rationale: Master data stays the same for a long time. An operating state changes each hour or each quarter of an hour.

Covers:
- `feat~contexts~1`
- `feat~studies~1`

Needs: dsn

### Data for a Time Slot
`req~time-slot~1`

Status: approved

If a profile has a time resolution, the server must use its data for each scenario time in the same time slot.

Rationale: A request for 10:15 then finds the hourly data for 10:00. All times are in UTC, but a daily period can start at midnight in local time.

Covers:
- `feat~contexts~1`

Needs: dsn

### Make a Study
`req~study~1`

Status: approved

The server must make a study from the data of the selected version, authorities and period.

Rationale: A user needs data that nobody changes during the work.

Covers:
- `feat~studies~1`

Needs: dsn

### Isolated Study
`req~study-isolation~1`

Status: approved

A change in a study must have no effect on its source, and a change in the source must have no effect on the study.

Rationale: The data of a study can be different from the master data. For example, values from a time series database replace the headers of the time series.

Covers:
- `feat~studies~1`

Needs: dsn

### Omit Profiles
`req~study-omit~1`

Status: approved

A client can select the profiles that the server does not copy into a study.

Rationale: The master data can contain data that has no meaning in a study, for example the headers of time series.

Covers:
- `feat~studies~1`

Needs: dsn

### Origin of a Study
`req~study-origin~1`

Status: approved

The server must tell for each study its source, the commit of the source, the period and the authorities.

Rationale: A person can then find the master data that the study started from.

Covers:
- `feat~studies~1`

Needs: dsn

### Export of a Study
`req~export-study~2`

Status: approved

The server must export the models of all times in a study as one CIMXML archive. The client selects one of three forms:

- All models are full models.
- The models of the first time are full models. Each later model is the difference from the model of the time before.
- The models of the first time are full models. Each later model is the difference from the model of the first time.

If a client imports the archive into an empty dataset, the data must be the same.

Rationale: From hour to hour, only a part of the data changes. With differences from the first time, only the loss of the first hour of an authority has an effect on the hours after it.

Covers:
- `feat~studies~1`
- `feat~model-exchange~1`

Needs: dsn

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
`req~dataset-type~3`

Status: approved

A dataset must be master data or a study. A user who makes a dataset must select the type, and the type must not change after this. The server must tell the type to each user of the dataset. A copy of a different dataset must always be a study.

Rationale: Master data has projects and no times in its data. A study has times and no projects.

Covers:
- `feat~studies~1`

Needs: dsn

### Choices for a Profile
`req~profile-choice~1`

Status: approved

For each profile of a dataset, a model administrator must decide two facts:

- If the master data contains data of this profile.
- What one file of this profile applies to in a study: the whole study, one day, one hour, 15 minutes, or exactly its time.

The two decisions are independent. The system must not decide from a schema or from a list in the product. A new profile has no decision, and the system must tell this to the user. An operator must be able to write usual decisions for new datasets into the configuration. A study must get a copy of the decisions.

The server must reject a new decision if data of this profile does not agree with it, and name this data.

Rationale: Each organization works differently. For example, one organization keeps typical loads in its master data, and a different one does not.

Covers:
- `feat~studies~1`
- `feat~contexts~1`

Needs: dsn

### Values from the Master Data in a Study
`req~substitute~1`

Status: approved

Master data can contain data of a profile whose files have times in a study. In the study, this data must apply to each time without data of its own. The server and each page with this data must tell in words for which times and profiles it applies.

Rationale: Typical values make a calculation possible. But the user must know that nobody supplied values for this time.

Covers:
- `feat~studies~1`
- `feat~contexts~1`

Needs: dsn

### Data for a Time Slot
`req~time-slot~2`

Status: approved

One file of a profile can apply to a day, an hour or 15 minutes. The server must then use its data for each scenario time in this time slot.

Rationale: A request for 10:15 then finds the hourly data for 10:00. All times are in UTC, but a daily period can start at midnight in local time.

Covers:
- `feat~contexts~1`

Needs: dsn

### Make a Study
`req~study~2`

Status: approved

The server must make a study from the data of the selected version, authorities and period. The version can be a branch, a tag, a commit, the branch of a project or a future grid. The data with times can come from a different study of the same master data.

If data with times belongs to an older version of the grid, the server must give a warning and not an error.

Rationale: A user needs data that nobody changes during the work.

Covers:
- `feat~studies~1`

Needs: dsn

### Missing Data for a Calculation
`req~missing-inputs~1`

Status: approved

The server must tell which data a calculation in a study needs and does not find. This includes the profiles, the models, and the objects without values.

Rationale: A project can add a load, and no file contains its power. The user must find and complete it before the power flow.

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
`req~study-origin~2`

Status: approved

The server must tell for each study its source, the commit of the source, the period and the authorities. It must also tell which grid the user selected, and which projects this grid does not contain. If a file is for a time outside of the period, the server must tell this.

Rationale: A person can then find the master data that the study started from. A result is only useful if a person knows the grid and the day.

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

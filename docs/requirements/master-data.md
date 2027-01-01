# Requirements: Master Data without Times

The terms are in the [glossary](../glossary.md). The decision is in [ADR 35](../adr/0035-keep-no-times-in-master-data.md). The reasons are in the [concept](../studies/master-data-and-scenarios.md).

These requirements apply to a dataset with the [type](studies.md) master data.

### Names without Times
`req~master-data-names~1`

Status: approved

In master data, the server must keep one graph for each authority and profile. The name of the graph and the information about the data must not contain a time. The server must keep the complete received header, and the history must show its scenario time.

Rationale: A user then sees one history of the equipment. Data that refers to an EQ also refers to its new version.

Covers:
- `feat~studies~1`
- `feat~model-exchange~1`

Needs: dsn

### Only Permitted Profiles
`req~master-data-content~3`

Status: approved

The server must reject each change that brings a time into master data, or data of a profile that an administrator did not [permit there](studies.md#choices-for-a-profile). This applies to all functions and to all users, also to an administrator. The error must tell the solution.

The same rule applies to grids, boundaries and common data.

Rationale: One change without this rule is sufficient to make the decision of the administrator useless.

Covers:
- `feat~studies~1`

Needs: dsn

### Sequence of the Versions
`req~master-data-sequence~2`

Status: approved

If a client imports a model into master data, the server must find the sequence of the versions. The superseded models decide first, then the scenario times, and then the version numbers.

Only imports decide about the sequence. An export does not change which file is the newest one, because an export needs only the right to read.

If a file is not the newest version, the answer must tell this, and the data of the branch must stay. The user must be able to select a file as the newest version. The server must not decide from the time alone that the changes of a different source can disappear.

Rationale: Without the time in the name, a new EQ with version 1 would lose against an old EQ with version 3. A correction for today can arrive after an EQ for tomorrow.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Files for a Later Time
`req~master-data-later-file~2`

Status: approved

If the scenario time of a file is in the future, the server must warn the user, because master data applies immediately. The web interface must ask one time for the complete import if the files contain a planned change, and offer a project. In the branch of a project, there must be no warning.

Rationale: A planned change belongs into a project until it is in operation.

Covers:
- `feat~model-exchange~1`
- `feat~projects~1`

Needs: dsn

### Files for Many Times
`req~master-data-many-times~1`

Status: approved

A user can select files of one profile and one authority for more than one time. The web interface must then ask before the import into master data. It must tell that only the newest version becomes valid.

Rationale: The files of a complete day are usually for a study.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Scenario Time of an Export
`req~master-data-export-time~3`

Status: approved

Each header that the server makes for master data must contain a scenario time. Data of an independent profile is the exception, because it applies to all times. A user must be able to give the time for grids. Without it, the same content must give the same time, the same identifier and the same header in each export. An export with a time from a user must not change the exports without one.

An export must name the last exchanged version of the same branch as the previous one. A planned version of a project must not be in this place.

The time of creation must be the time of the export that made the header.

Rationale: The scenario time tells for which time the data is valid. The shapes of ENTSO-E need it.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Files That Are Not for the Master Data
`req~master-data-wrong-files~2`

Status: approved

If a request contains data of a profile that is not permitted, the server must save nothing and tell which models are the cause. A program must be able to permit that the server leaves out these models. The answer and the exchange log must then name each omitted file.

The web interface must name the profiles. It must offer three possibilities: import only the files for the master data, import all files into a study, or cancel.

If nobody decided about a profile, an administrator must be able to decide immediately and then continue the import. All other users must see whom to ask.

Rationale: A delivery often contains EQ and SSH together. The user must know what happens to each file.

Covers:
- `feat~studies~1`
- `feat~model-exchange~1`

Needs: dsn

### Projects without Times
`req~master-data-projects~2`

Status: approved

In master data, a project must keep its changes when its parent gets a new version of a model. A merge must combine the changes of the two sides without an update before it. The same applies to a complete model that a user imports into the project, and to the grid for a later date.

Two different forms of the same number must not cause a conflict. The scenario time of a model from a project must not decide about later imports into the parent. This applies to each way from the project into the parent.

Rationale: The time in the names was the only reason for the update before a merge. A planned model often has a time some years later.

Covers:
- `feat~projects~1`

Needs: dsn

### Reads and Calculations
`req~master-data-reads~1`

Status: approved

A request with a scenario time must get the data of the master data, for each time. A calculation in master data must be an error that names a study as the solution.

Rationale: Programs can use the same request for the two types of datasets. The project owner decided that calculations are only in studies.

Covers:
- `feat~contexts~1`
- `feat~power-flow~1`

Needs: dsn

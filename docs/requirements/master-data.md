# Requirements: Master Data without Times

The terms are in the [glossary](../glossary.md). The decision is in [ADR 35](../adr/0035-keep-no-times-in-master-data.md). The reasons are in the [concept](../studies/master-data-and-scenarios.md).

These requirements apply only to a dataset with the [type](studies.md) master data. The items have the status "proposed" until their code exists. The decision R1460 in the [log](../review.md) permits an agent to approve each one together with its code and tests.

### Names without Times
`req~master-data-names~1`

Status: proposed

In master data, the server must keep one graph for each authority and structural profile. The name of the graph and the information about the data must not contain a time. The server must keep the complete received header, and the history must show its scenario time.

Rationale: A user then sees one history of the equipment. Data that refers to an EQ also refers to its new version.

Covers:
- `feat~studies~1`
- `feat~model-exchange~1`

Needs: dsn

### Only Structural Data
`req~master-data-content~1`

Status: proposed

The server must reject each change that brings a time or operating data into master data. This applies to all functions and to all users, also to an administrator. The error must tell the solution.

A profile without a confirmed type must also cause an error. Boundaries, common data and independent profiles need no confirmed type.

Rationale: One change without this rule is sufficient to make the type of the dataset wrong.

Covers:
- `feat~studies~1`

Needs: dsn

### Sequence of the Versions
`req~master-data-sequence~1`

Status: proposed

If a client imports a model into master data, the server must find the sequence of the versions. The superseded models decide first, then the scenario times, and then the version numbers.

If a file is not the newest version, the answer must tell this, and the data of the branch must stay. The user must be able to select a file as the newest version. The server must not decide from the time alone that the changes of a different source can disappear.

Rationale: Without the time in the name, a new EQ with version 1 would lose against an old EQ with version 3. A correction for today can arrive after an EQ for tomorrow.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Files for a Later Time
`req~master-data-later-file~1`

Status: proposed

If the scenario time of a file is in the future, the server must warn the user, because master data applies immediately. The web interface must do this before the import and offer a project as the alternative. In the branch of a project, there must be no warning.

Rationale: A planned change belongs into a project until it is in operation.

Covers:
- `feat~model-exchange~1`
- `feat~projects~1`

Needs: dsn

### Scenario Time of an Export
`req~master-data-export-time~1`

Status: proposed

Each header that the server exports from master data must contain a scenario time. A user must be able to give this time. Without it, the same content must give the same time, the same identifier and the same header in each export.

The time of creation must be the time of the export that made the header.

Rationale: The scenario time tells for which time the data is valid. The shapes of ENTSO-E need it.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Files with the Wrong Type
`req~master-data-wrong-files~1`

Status: proposed

If a request contains operating data, the server must reject it, save nothing, and tell which models are the cause. A program must be able to permit that the server leaves out these models. The answer and the exchange log must then name each omitted file.

The web interface must show which profiles are structural and which are not. It must offer three possibilities: import only the structural part, import all files into a study, or cancel.

Rationale: A delivery often contains EQ and SSH together. The user must know what happens to each file.

Covers:
- `feat~studies~1`
- `feat~model-exchange~1`

Needs: dsn

### Projects without Times
`req~master-data-projects~1`

Status: proposed

In master data, a project must keep its changes when its parent gets a new version of a model. A merge must combine the changes of the two sides without an update before it. The same applies to a complete model that a user imports into the project, and to the grid for a later date.

Two different forms of the same number must not cause a conflict. The scenario time of a model from a project must not decide about later imports into the parent.

Rationale: The time in the names was the only reason for the update before a merge. A planned model often has a time some years later.

Covers:
- `feat~projects~1`

Needs: dsn

### Reads and Calculations
`req~master-data-reads~1`

Status: proposed

A request with a scenario time must get the data of the master data, for each time. A calculation in master data must be an error that names a study as the solution.

Rationale: Programs can use the same request for the two types of datasets. A calculation needs operating data.

Covers:
- `feat~contexts~1`
- `feat~power-flow~1`

Needs: dsn

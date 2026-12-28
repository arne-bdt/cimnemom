# Concept: Archive of Delivered Grid Models

Date: 2026-12-28

This study describes how cimnemom can keep the grid models that other authorities deliver each hour, and how a scenario can start from them. An agent wrote it. It is not a specification, and nothing of it is in the code.

- **Facts** about the present state name a file.
- **Decisions of the project owner** are only in the [next table](#decisions-of-the-project-owner).
- All other content is a **proposal**. The [open questions](#open-questions) need an answer of the project owner.

## Summary of the proposal

1. The archive is a part of the NMM service with its own tables. It is not a dataset, and the store does not know it.
2. It keeps the **original files** without a change of one byte. One file of a day is complete. All others are differences from it, compressed by Zstandard.
3. A connector is a small external program. It gets the files from an exchange platform for grid models and sends them to cimnemom.
4. The conversion from CGMES 2.4.15 to 3.0 occurs when a scenario uses the files, and not before.
5. A scenario starts from two sources: one commit of the master data, and selected files of the archive. The service imports the last hour first. According to the code, the present store then makes the wanted projection. A test must prove this.
6. Own profiles refer to a grid object directly with its mRID. A small registry gives this object a name.

In a measurement, a day of one large grid needs 37 MB in place of 167 MB in ZIP files. The [calculation](#storage-measurement) shows the conditions.

## Decisions of the project owner

The project owner stated this on 2026-12-28:

| Topic | Statement |
|---|---|
| Source | Each hour, the models of about 35 authorities for the next 24 hours arrive from an exchange platform. The format is CGMES 2.4 today |
| Storage | One full model and 23 differences, as compact as possible. No queries are necessary at first |
| Tables | The relational database contains the headers, the time of arrival and the result of an optional validation |
| Overview | All hours of a week, with the authorities that delivered them |
| Scenario | The user selects the state of the master data, the hours and the authorities |
| Projection | In a scenario, the last hour is the full model. All earlier hours are differences from it |
| Own data | After the grids, the master data enters the scenario if its references have a target. A log contains the other references |
| Size | A scenario must be possible for 35 grids with 250 MB each on average |
| Master data | Several own profiles for redispatch. The grid models of the authorities are not a part of it |

The project owner is not sure if cimnemom needs CGMES 2.4.15 when a stable converter exists.

## The second example, sentence by sentence

| Sentence | Present state | What is missing |
|---|---|---|
| Keep several own profiles in the master data | **Exists.** Each RDFS profile operates ([schemas](../design/schemas.md)) | – |
| Connect own data with the objects of the authorities through a registry | **Partly.** Links with an mRID and [external names](../design/external-names.md) exist | [Registry](#references-and-the-object-registry). A form cannot find an object that is not in the dataset |
| The grid models are not a part of the master data | **Exists.** Nothing demands them in the same dataset | – |
| Administration and overview of all imported grid data | **Partly.** The register and the exchange log belong to one dataset | Archive and page |
| Get all models each hour | **Missing.** A program can already send files to a dataset | Connector, and the interface of the archive |
| Validate them optionally | **Partly.** SHACL operates in a dataset | Validation of archived files, with the rules for their version |
| One full model and 23 differences, without queries | **Partly.** The store keeps similar graphs as differences, but only after an import into loaded data | Archive |
| Tables with headers, times and validation result | **Partly.** Table `model` has the header, `exchange` has the time | Tables of the archive |
| Overview for the next week | **Missing** | Page |
| Select master data, hours and authorities for a scenario | **Partly.** A scenario has one source dataset, one period and a list of authorities | Second source, single hours |
| Last hour as full model, earlier hours as differences | **Partly.** See [Projection](#projection-in-the-scenario) | A constant sequence of the import |
| Import master data with a target, and record the others | **Missing.** The copy of a scenario does not examine references | [Selection and report](#import-of-the-master-data) |
| Start the generation of DL for all substations in parallel | **Partly.** The [browser](../adr/0022-calculate-diagrams-in-the-browser.md) calculates diagrams | A module without a browser, and a workflow |
| Import the newest schedules in parallel | **Missing** | Steps TS6 and TS10 of the [time series](time-series.md#steps) |
| Calculate power flows | **Exists.** Two [modules](../design/power-flow.md) | A workflow step |
| Optimize the redispatch | **Missing** | An external module of the organization |

## Where to keep the deliveries

### What the present code does

| Fact | Source |
|---|---|
| The register connects each exchanged model with working data and one commit of a dataset | `src/nmm/resources/db/nmm/V2__model.sql` |
| The database keeps each graph as Jelly with Zstandard, complete or as the difference from a base | `src/core/java/io/github/arnebdt/cimnemom/data/Blobs.java`, [ADR 17](../adr/0017-store-similar-graphs-as-differences.md) |
| The store finds a base only among the graphs in memory | `src/core/java/io/github/arnebdt/cimnemom/version/BaseGraphs.java` |
| If the differences are larger than one third of the base, the graph stays complete. This is usual for SV | `GraphContent.java` in the same folder |
| An unloaded branch keeps its data in the database. Its data gives the status 409 until a user loads it | `src/store/java/io/github/arnebdt/cimnemom/store/VersionStore.java` |
| A user can delete a dataset or a branch, but not one old hour in a branch | [Delete data](../design/versions.md#delete-data) |
| A dataset has one version of each schema | [ADR 12](../adr/0012-keep-the-schemas-in-the-datasets.md) |

### Comparison

| Subject | A: dataset with unloaded branches | B: own tables with original files (recommended) | C: own tables with Jelly graphs |
|---|---|---|---|
| New code | Little: header table and overview | Archive, page, selection | The same as B, and a parser at arrival |
| Import | Needs the branch in memory | Needs only the header | Parses each file |
| Size for one day | 96 MB to 140 MB | 37 MB to 63 MB | At least 68 MB (all differences, also for SV) |
| Evidence of the received file | No. The statements stay, but not the bytes | Yes, with a SHA-256 value | No |
| CGMES 2.4.15 | Needs a dataset with these schemas | Needs nothing | Needs the schemas for datatypes |
| Delete one version | Not possible | Possible | Possible |
| Start of a scenario | Quick copy, if no conversion is necessary | **Slow: parse and convert** | Medium |

We recommend B. It satisfies the example, and it needs no schemas. The sizes come from the [measurement](#storage-measurement) with RealGrid.

**The disadvantage of B is time.** Each new scenario parses and converts its files again. The present import needed 8 s to 9 s for 0.95 million statements ([risks](../arc42/11-risks.md#risks-and-technical-debt)). One day of RealGrid has 12.2 million statements. This estimate is linear and not a measurement:

| 35 grids, 24 hours | With SV | Without SV |
|---|---|---|
| Size of RealGrid (118 MB for each hour) | 1.1 hours | 0.7 hours |
| Target size (250 MB for each hour) | 2.3 hours | 1.4 hours |

The conversion from 2.4.15 needs more time. With the [upper limit of the speed](frames-and-conversion.md#speed) for one thread, it adds at least 10 minutes for the target size without SV. **This is probably too long for daily work.** The project owner must select a target time. D3 measures 35 copies of RealGrid, and only then we decide between B alone and B with a cache.

Four measures help:

- The user selects only the necessary hours and authorities.
- SV is optional, because the scenario calculates its own power flow.
- The service parses and converts several grids at the same time.
- A workflow prepares the usual scenario before the user needs it.

If this is not sufficient, option C becomes a cache for converted graphs. The original files stay.

### Database or files on a disk?

We recommend PostgreSQL for the start. Header and content are then in one transaction, and the present backup contains them. Two disadvantages are the larger backup and the [maximum of 1 GB](https://www.postgresql.org/docs/18/limits.html) for a field. The alternative is a directory or an object store. It keeps the database small, but the two systems can disagree. The SHA-256 value is the name of a content, thus a later change stays possible.

## Tables

| Table | Important columns |
|---|---|
| `delivery_run` | Archive, connector, start, end, requested period, numbers of new, known and failed files, error text |
| `delivered_model` | Identifier, authority, profiles, scenario time, business process, version, creation time, time of arrival, dependencies, superseded models, complete header, file name, content, status |
| `delivered_content` | SHA-256 of the original XML, size, base or null, compressed data |
| `delivered_validation` | Model or complete hour, rule set and its version, result `OK`, `WARNING`, `ERROR` or `NOT_POSSIBLE`, numbers, report |

- An installation can have more than one archive. Each has its own [permissions](../design/login.md#permissions).
- The authority, times, version and dependencies come from the header. The header of the older form has no field for the business process. The file name contains it, and the connector supplies it.
- All times are in UTC. The page shows the time zone of the user, thus a day can have 23 or 25 hours.
- Two equal files need one content. An example is an EQ that arrives again under a different file name.

**Differences.** The files of one authority, profile and day are a group. The first file of a group is complete. Zstandard uses it as a dictionary for each other file. If a difference is larger than half of a complete file (assumption), the service starts a new base. A base never has a base, thus a reader needs only two rows.

This is one full model and 23 differences, but not in the form of CIM difference models. Such models need a parser, new headers and a constant sequence.

## Import from the exchange platform

```mermaid
flowchart LR
  P[Exchange platform] --> C[Connector: external module]
  C -- "original files, process, run" --> A[Archive in the NMM service]
  A --> O[Overview]
  A --> N[Page: New scenario]
  N --> W[Workflow]
  W --> S[Scenario]
  M[Master data] --> S
```

**The connector** knows the platform, its login and its file names. It asks which identifiers the archive already has, gets only the new files, and sends them. A program can already log in with a token. Thus the connector operates before the workflow engine exists. It has its own schedule, for example each full hour. The import is not a [workflow](workflows-and-modules.md#the-second-example-redispatch), because it makes no commit in a dataset. The page of the archive shows the delivery runs, and a user can stop one. Files that arrived stay, and the next run continues. The product contains one example that reads a directory.

The interface starts and ends a run, tells which identifiers exist, receives files, and sends events.

### Late, repeated and changed files

| Case | Reaction |
|---|---|
| The same identifier and the same bytes | No new row. The run counts it as known. A connector can repeat each request |
| The same identifier and different bytes | Keep the two, mark the second as `CONFLICT`, and never select it automatically |
| A higher version for the same hour | Add it. The newest valid version applies. The old one stays visible |
| A file arrives after its hour | Accept it, with the mark "late" |
| A dependency is missing | The hour is `INCOMPLETE` and names the missing identifier. It becomes complete after the file arrives |
| The file is not readable | Keep the bytes with the status `UNREADABLE` |
| The platform does not answer | The run fails. The next run asks for the full period again |

ENTSO-E gives a corrected file [a new identifier and a higher version](https://eepublicdownloads.entsoe.eu/clean-documents/CIM_documents/Grid_Model_CIM/CGM%20BUILDING%20PROCESS%20IMPLEMENTATION%20GUIDE_v2.0.pdf) (section 6.4). The highest version applies, and the assembly follows the dependencies from SV (section 6.5). The archive uses the same rule. An hour is complete if this path finds all files. Without SV, the path starts from SSH and TP. The boundary can come from the archive or from the master data.

### Validation

The validation is optional and does not delay the storage. A queue in the archive validates the files of one complete hour and writes the result. The rules must fit the version of the files. Thus files in 2.4.15 need rules for 2.4.15.

An error does not delete a file. The archive only stops the automatic selection of this hour.

### Retention

| Content | Proposal (assumption) |
|---|---|
| Headers, runs and validation results | Keep them |
| All versions of the files | 14 days |
| Newest valid version of each hour | 90 days |
| Files that a scenario used | As long as the scenario exists |

A base stays until no other file uses it. A user with the right "Configure" sets the periods. An hour without a file content stays visible in the overview.

## Overview

The page shows one week. Each row is an authority, and each column is a day with 24 small cells:

| Cell | Meaning |
|---|---|
| Complete | All dependencies are available |
| Warning, error | Result of the validation |
| Incomplete | Some files are missing. The page names them |
| Missing | Nothing arrived |
| Number | More than one version arrived |

Each status has a symbol and a text, and not only a color. A click shows the versions, headers, reports and downloads. A table shows the same information for the keyboard. The user marks cells and selects "New scenario". The marked cells become the [inputs of the workflow](workflows-and-modules.md#the-second-example-redispatch).

## A scenario from deliveries

### Selection

| The user selects | Default |
|---|---|
| Commit of the master data | Newest commit of `main` |
| Hours and authorities | The marked cells |
| Version of each file | Newest valid version. "As known at a time" is also possible |
| Profiles | All, but without SV |
| Missing hours | Stay missing |

A missing hour can get the files of a different hour. ENTSO-E publishes [replacement rules](https://www.entsoe.eu/Documents/CIM_documents/Grid_Model_CIM/EMF%20requirements%20specification%20v3_Approved.pdf) (section 6.7). We propose a manual selection first. The page shows the replacement, and the scenario records it.

The scenario records the archive, all identifiers, the SHA-256 values and the version of the converter. Thus a user can repeat it.

### Where the conversion occurs

| Place | Advantage | Disadvantage |
|---|---|---|
| Before the archive | Only one version in the system. Quick start of a scenario | The original is lost, or it needs space two times. An error of the converter damages the archive. Each file costs time, also if nobody uses it |
| **At the start of a scenario (recommended)** | The original is the evidence. A better converter also applies to old files. The archive needs no converter | Each scenario needs the time again |

The study about [frames and conversion](frames-and-conversion.md) describes the converter. It gives the converted model a new identifier and writes a conversion record. The conversion of SSH also needs EQ. Thus it operates on a complete grid, and not on single differences. Until the converter exists, the archive can keep files of 2.4.15, but scenarios with all functions need files of 3.0.

### Projection in the scenario

Is the wanted projection already automatic? Almost:

1. The first graph of a series in memory becomes the base. A series is one authority and one profile ([similar graphs](../design/versions.md#similar-graphs)).
2. In one commit, the names decide the sequence. Thus the **earliest** hour becomes the base today (`forEachSeries` in `src/core/java/io/github/arnebdt/cimnemom/version/GraphTasks.java`).
3. With two commits, the first one decides. If the service imports the last hour first, the last hour becomes the base.
4. The database keeps this relation. Thus it stays the same after a restart.

Point 3 is from the code, and no test proves it. A test must also contain a similar graph of a different scenario in memory, because the store can select it as the base. This saves memory, but the base is then not the last hour. A strict rule needs a small change of the store.

The size does not depend much on the selected hour. In our simulation, SSH of 24 hours needs 10.4 MB with the first hour as the base and 10.6 MB with the last one. SV gets no base, because more than one third of its statements change.

## Import of the master data

The grids enter the scenario first. Then the service copies the master data with a target:

1. It searches for links to an object that is not in the master data itself. The schemas tell which properties are links and which contain values of enumerations. Thus the service also finds links whose identifier is not a UUID.
2. It searches for these identifiers in the grids of the scenario.
3. It omits each object with a reference without a target. It also omits the objects that refer to an omitted object, and repeats this until nothing changes.
4. It writes a report and one commit.

| Column of the report | Example |
|---|---|
| Profile, object and its name | Ramp of unit A |
| Property and missing identifier | – |
| Name and authority from the registry | Unit A, authority North |
| Reason | Authority not selected, hour missing, object not in the grid, more than one target, identifier is not a UUID |

If an object is only in some hours, the service copies it and gives a warning. The master data does not change. A user can open the report later and correct the master data. References without a target are warnings and do not stop a workflow.

An alternative copies all master data and only reports the references. Then nothing disappears, but the optimization gets costs for units that do not exist. The example asks for the first way.

## References and the object registry

### When is a direct link with an mRID sufficient?

A direct link is sufficient if all of these conditions apply:

- The authority keeps the mRID in all deliveries.
- One own object belongs to one grid object.
- The person who edits the data knows the identifier, or a name for it.

ENTSO-E demands a persistent and globally unique identifier for each identified object (rule `uniqueIdentifier` in the [Object Registry specification 2.1](https://eepublicdownloads.entsoe.eu/clean-documents/CIM_documents/Grid_Model_CIM/ObjectRegistry_Profile_Specification_v2.1.pdf)). But the grid is not in the master data, thus a user sees only a UUID. This is the first reason for a registry.

### What the published profile contains

| Version | Content |
|---|---|
| [2.1](https://eepublicdownloads.entsoe.eu/clean-documents/CIM_documents/Grid_Model_CIM/ObjectRegistry_Profile_Specification_v2.1.pdf), approved 2022-09-21 | An `IdentifiedObject` with name, description and optional `ObjectType`. A `Name` has a `NameType` and a `NamingAuthority`. The example is an EIC code |
| [3.0.0](https://eepublicdownloads.blob.core.windows.net/public-cdn-container/clean-documents/CIM_documents/Grid_Model_CIM/NC/2.5/ObjectRegistry_Profile_Specification.pdf), approved 2026-09-10 | `Designation` with a value, a kind (for example `eic` or `uuid`), a type and an authority. It refers to exactly one `IdentifiedObject`. `Name`, `NameType` and `ObjectType` are gone |

The [RDFS and SHACL files](https://github.com/entsoe/NC-AP) of version 3.0 are available. This change is also a real example for a [migration](schema-migration.md).

Version 3.0 connects codes with an object. It contains no class and no name of the object itself, and no authority of its grid. Thus it alone cannot answer "Which unit is this?".

### Proposal

Own data refers to the mRID, and the registry describes the same mRID. Queries stay simple, and the scenario operates without the registry. The disadvantage: a new mRID changes all own data of this object.

The alternative is a link to a registry entry that refers to the mRID. A new mRID then changes only one place. But each query and module needs one more step.

The registry has two parts. Version 3.0 of the published profile contains the codes. A small own profile adds the last known name, class, authority, and the time of the last delivery. The [external names](../design/external-names.md) that exist today can replace the first part until a user needs the exchange of the codes.

A task fills the registry from the archive. It reads the newest EQ of an authority and adds the selected classes, for example generating units.

**Identifiers after a conversion.** CGMES 2.4.15 permits identifiers that are not UUIDs, and the converter [replaces them](frames-and-conversion.md#identifiers-and-the-conversion-record). Own data must refer to the identifier that the scenario will contain. Thus the task calculates it with the same function of the converter. The registry keeps the original identifier as one more name. The test for D7 contains such a grid.

The form of a ramp can then offer these objects.

### Identifiers that change

| Case | Reaction |
|---|---|
| The mRID is not in the newest EQ | The task marks the entry as "not found", and the report of the next scenario names it |
| A new mRID is correct | A user changes the links in the master data, for example with a [CSV file](../design/web-interface-editing.md#csv-files) |

An automatic proposal through a stable code, for example EIC, is possible. We do not plan it until real deliveries show that identifiers change.

## Storage measurement

**Method.** We used the grid RealGrid of the ENTSO-E conformity tests and Svedala of ReliCapGrid, both in CGMES 3.0. They contain one hour only. We **simulated** 24 hours with random changes of 10 % at most, and of 0.5 % of the positions. We encoded them with the present classes `Blobs` and `GraphContent`. We also compressed the XML files with Zstandard, level 12, with the first hour as the dictionary. We read each file again and compared all bytes.

- "Usual": the powers in SSH and all values in SV change. EQ and TP stay equal.
- "Difficult": also all decimal values in SSH change, all topological nodes get new identifiers, and the XML elements have a random sequence. The sequence has no effect on Jelly graphs.

| One day of RealGrid, in MB | EQ (1 file) | SSH (24) | TP (24) | SV (24) | Sum |
|---|---|---|---|---|---|
| CIMXML | 80.8 | 342 | 214 | 330 | 967 |
| ZIP for each file | 7.4 | 49.2 | 41.6 | 68.9 | **167** |
| Jelly, each graph complete | 10.2 | 52.4 | 38.7 | 73.0 | 174 |
| Present store, usual | 10.3 | 10.4 | 1.6 | 73.6 | **96** |
| Present store, difficult | 10.3 | 14.2 | 41.9 | 73.6 | 140 |
| XML with a base, usual | 6.2 | 9.6 | 6.1 | 15.3 | **37** |
| XML with a base, difficult | 8.3 | 16.0 | 12.8 | 25.9 | 63 |

For Svedala, the usual sums are 15.6 MB (ZIP), 8.7 MB (present store) and 2.9 MB (XML with a base).

- Level 3 is not sufficient: SSH alone then needs 47 MB. Level 12 needed 0.4 s to 1.1 s for each file, and reading needed less than 0.02 s.
- For 35 grids, the writing needs about 26 minutes of one processor core for each complete day. This is an extrapolation.

**Extrapolation** for 35 authorities, one version of each hour, 30 days for each month. The values do not include headers, reports and the overhead of PostgreSQL:

| Size of one hourly model | Method | Day | Month | Year |
|---|---|---|---|---|
| RealGrid, 118 MB CIMXML | ZIP | 5.8 GB | 175 GB | 2.1 TB |
| | Present store, usual | 3.4 GB | 101 GB | 1.2 TB |
| | XML with a base, usual to difficult | 1.3 to 2.2 GB | 39 to 66 GB | 0.5 to 0.8 TB |
| 250 MB CIMXML (linear) | ZIP | 12.4 GB | 372 GB | 4.5 TB |
| | XML with a base, usual to difficult | 2.8 to 4.7 GB | 83 to 141 GB | 1.0 to 1.7 TB |

We assume that the 250 MB include EQ, SSH, TP and SV of one hour.

**The number of versions is more important than the format.** Each hour, the platform offers the next 24 hours. In the worst case, each hour gets 24 versions. Then 35 grids of the size of RealGrid need up to 26 GB each day (usual), if EQ does not change. If only few files are new, the size stays near the table. Real deliveries must show the correct number. Files of 600 MB to 800 MB are not measured. The base must then be in memory for each read.

## Workflow steps and external modules

The study about [workflows and modules](workflows-and-modules.md) defines the engine.

| Function | Type | Reason |
|---|---|---|
| Get files from the platform | External module | Each organization uses a different platform |
| Store, overview, retention | Core | Generic for all sources |
| Validate an hour | Queue in the archive | It makes no commit. Own rules are possible |
| Build the scenario from files, with conversion | Task of the service | Needs the register, the store and the projection |
| Import the master data with a report, and fill the registry | Tasks of the service | Generic |
| Generate DL, import schedules, optimize | Modules | Other subjects |

The archive needs no new trigger. A workflow with a time as its trigger can prepare the usual scenario. It uses the rights for [runs without a person](workflows-and-modules.md#registration-identity-and-rights).

## Steps

| Step | Content | After it, the user can | Size |
|---|---|---|---|
| D1 | Tables, storage with a base, upload on a page and through HTTP, download, manual deletion. Overview of a week | See who delivered which hour, and get each original file | M |
| D2 | Example connector for a directory, runs, list of known identifiers, permissions, events | Fill the archive automatically | S |
| D3 | Scenario from the archive for files in CGMES 3.0. Last hour first. Measurement with 35 copies of RealGrid, and the decision about a cache | Work with selected hours and authorities | L |
| D4 | Converter in D3 for CGMES 2.4.15 | Use the present deliveries | S, after C3 of the [converter](frames-and-conversion.md#steps-for-the-converter) |
| D5 | Import of the master data with a report | See which own data applies to the scenario | M |
| D6 | Validation and automatic retention | Trust the overview, and limit the size | M |
| D7 | Simple registry from the archive, and selection in forms | Edit own data without UUIDs | S to M |

D1 and D2 have a value without all other steps. They do not depend on the converter or on the workflow engine. The tasks of D3 and D5 use the engine (WF1). The time for 35 grids also depends on SZ7 of the [sizes](size-and-scenario-servers.md#steps).

## Risks and assumptions

- The simulation does not show how real files differ. Repeat it with some real days before D1 is complete. Such files stay private.
- The start of a scenario can need too much time. Measure it in D3, first with few grids.
- We assume that authorities do not refer to the ZIP file itself as evidence. The archive keeps the XML files, and not the ZIP file around them.

## Open questions

| Question | Recommendation |
|---|---|
| Must the archive keep the original bytes as evidence? | Yes. They also need the smallest space |
| Must the archive keep SV? It is about 40 % of the size | Keep it for 14 days. Omit it from new scenarios |
| How long must files and versions stay? | 14 days for all versions, 90 days for the newest one, and the files of scenarios |
| Why must the last hour be the full model? Is the reason the memory, or the exchange with a different system? | For the memory, each hour is equally good. For an export, we need a rule for the sequence |
| How long can the start of a scenario with 35 grids and 24 hours take? | 30 minutes, and less than 5 minutes for a few grids (assumption). A cache is then probably necessary |

These points are only defaults: an hour with a validation error needs a manual selection, and a missing hour gets no automatic replacement.

## Proposed terms

These terms are not decided:

| Term | Meaning |
|---|---|
| delivery archive | The place for original files from other systems. The word "archive" alone also means a ZIP file in the present documents |
| delivery | One model file from a different system, with its header and time of arrival |
| delivery run | One attempt of a connector to get new deliveries |
| connector | A module that gets files from one other system |
| object registry | A list with names and codes for objects that are not in the dataset |

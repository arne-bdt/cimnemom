# Concept: Archive of Delivered Grid Models

Date: 2026-12-28

This concept describes how cimnemom can keep the grid models that other authorities deliver each hour, and how a study can start from them. An agent wrote it. It is not a specification. The first part of the step D1 is in the code, and the [design](../design/delivery-archive.md) describes it. The [differences](#differences-of-the-first-part) from this concept are at the end of the steps.

- **Facts** about the present state name a file.
- **Decisions of the project owner** are only in the [next table](#decisions-of-the-project-owner).
- "Study" is the new name of a scenario. One heading here uses the [old word](master-data-and-scenarios.md#renaming).
- All other content is a **proposal**. The [open questions](#open-questions) need an answer of the project owner.

## Summary of the proposal

1. The archive is a part of the NMM service with its own tables. An import into the archive changes no dataset, and no graph of it stays in the memory.
2. Imports overlap. For each authority and hour, the [newest complete set without an error](#combine-several-imports) is the default. The user can select a different import for each authority and hour.
3. The archive keeps the **original files** without a change of one byte, compressed by Zstandard.
4. A connector is a small external program. It gets the files from an exchange platform for grid models and sends them to cimnemom.
5. After the arrival, the archive also **prepares** the data. It converts each file to CGMES 3.0 and stores each hour as one difference from one full model.
6. A study starts from the master data and from selected hours of the archive. It only refers to the prepared data. In a prototype, this needed 0.2 s at most for 35 grids and 24 hours, also from 24 imports.
7. Own profiles refer to a grid object directly with its mRID. A small registry gives this object a name.

In a measurement, a day of one large grid without SV needs 22 MB in place of 98 MB in ZIP files. The [calculation](#storage-measurement) shows the conditions.

## Decisions of the project owner

The project owner stated this on 2026-12-28:

| Topic | Statement |
|---|---|
| Source | Each hour, the models of about 35 authorities for the next 24 hours arrive from an exchange platform. The format is CGMES 2.4 today. The models are bus-branch, with EQ, SSH and TP and without SV |
| Place | These imports go into the database only. They do not stay in the memory, and they are not a part of the master data |
| Storage | One full model and 23 differences, as compact as possible. No queries are necessary at first |
| Tables | The relational database contains the headers, the time of arrival and the result of an optional validation |
| Overview | All hours of a week, with the authorities that delivered them |
| Study | It always starts from the master data. Imported deliveries are an optional second source |
| Selection | The user selects which grid from which import applies to which hours. The latest one is the default. One study can combine several imports |
| Full model | The last time is the full model. Each other time is one difference from it. Then nobody must calculate the complete import to open one or two hours at its end |
| Form of the files | An import can have each sequence and each chain. We change it to our own form |
| Period | Each length, from one time to a week. Each profile has its own times |
| Own data | After the grids, the master data enters the study if its references have a target. A log contains the other references |
| Size and time | See the [targets](size-and-scenario-servers.md#targets-of-the-project-owner) |
| Master data | Several own profiles for redispatch. The grid models of the authorities are not a part of it |

The [rules for master data and studies](master-data-and-scenarios.md#rules-of-the-project-owner) also apply. That concept proposes [one source of EQ for each authority](master-data-and-scenarios.md#deliveries-with-an-eq-of-their-own).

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
| Select master data, hours and authorities for a study | **Partly.** A study has one source dataset, one period and a list of authorities | Second source, and [several imports](#combine-several-imports) |
| Last hour as full model, earlier hours as differences | **Partly.** The [quick import](size-and-scenario-servers.md#quick-import-of-24-hours) will do this for a dataset | [Prepared data](#prepared-data) |
| Import master data with a target, and record the others | **Missing.** The copy of a study does not examine references | [Selection and report](#import-of-the-master-data) |
| Start the generation of DL for all substations in parallel | **Partly.** The [browser](../adr/0022-calculate-diagrams-in-the-browser.md) calculates diagrams | A module without a browser, and a workflow |
| Import the newest schedules in parallel | **Missing** | Steps TS6 and TS10 of the [time series](time-series.md#steps) |
| Calculate power flows | **Exists.** Two [modules](../design/power-flow.md) | A workflow step |
| Optimize the redispatch | **Missing** | An external module of the organization |

## An import that is not a part of the master data

| Subject | Import into a dataset | Import into the archive |
|---|---|---|
| Result | A commit on a branch | Rows in the tables of the archive. No dataset, no branch and no commit |
| Memory | The graphs stay until somebody unloads the branch | Only during the reading and the preparation |
| Queries | SPARQL | None. The pages show headers, statuses and reports |
| Use | Immediately | Only through a study |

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

| Subject | A: dataset with unloaded branches | B: own tables with original files | C: own tables with Jelly graphs |
|---|---|---|---|
| New code | Little: header table and overview | Archive, page, selection | The same as B, and a parser at arrival |
| Import | Needs the branch in memory | Needs only the header | Parses each file |
| Size for one day, with SV | 96 MB to 140 MB | 37 MB to 63 MB | At least 68 MB (all differences, also for SV) |
| Evidence of the received file | No. The statements stay, but not the bytes | Yes, with a SHA-256 value | No |
| CGMES 2.4.15 | Needs a dataset with these schemas | Needs nothing | Needs the schemas for datatypes |
| Delete one version | Not possible | Possible | Possible |
| Start of a study | Some seconds, if the source is in the memory | **Slow: parse and convert** | Some seconds |

**We recommend B and C together.** The original files are the evidence, and they need the smallest space. The prepared data makes the start of a study quick. The archive can delete it and make it again. The sizes come from the [measurement](#storage-measurement) with RealGrid.

### Database or files on a disk?

We recommend PostgreSQL for the start. Header and content are then in one transaction, and the present backup contains them. Two disadvantages are the larger backup and the [maximum of 1 GB](https://www.postgresql.org/docs/18/limits.html) for a field. The alternative is a directory or an object store. It keeps the database small, but the two systems can disagree. The SHA-256 value is the name of a content, thus a later change stays possible.

## Tables

| Table | Important columns |
|---|---|
| `delivery_run` | One import: archive, connector, start, end, requested period, numbers of new, known and failed files, error text |
| `delivered_model` | Header: identifier, authority, profiles, scenario time, business process, version, creation time, dependencies, superseded models, complete header. Also time of arrival, file name, content, status |
| `delivery_run_model` | Run and model. It also contains the models that the archive already had |
| `delivered_set` | Archive, authority, period in which it applies, creation time, status, time of completion, missing identifiers, time of the deletion of its files |
| `delivery_run_set` | Run and set. Two runs that offer equal models use the same set |
| `delivered_set_model` | Set and model, also for the EQ that the set needs |
| `delivered_content` | SHA-256 of the original XML, size, base or null, compressed data |
| `prepared_content` | Model, reference to a content of the store, versions of the schemas and of the converter, status, error text |
| `delivered_validation` | Set, rule set and its version, result `OK`, `WARNING`, `ERROR` or `NOT_POSSIBLE`, numbers, report, time |

- An installation can have more than one archive. Each has its own [permissions](../design/login.md#permissions).
- The authority, times, version and dependencies come from the header. The header of the older form has no field for the business process. The file name contains it, and the connector supplies it.
- Two equal files need one content. An example is an EQ that arrives again under a different file name.

**Groups without days.** The windows of two imports overlap, thus a day is not a useful group. The files of one authority and profile use the newest base, also if it came with an earlier import. Zstandard uses this file as a dictionary. The service starts a new base in these cases:

- There is no base, or a difference is larger than half of a complete file (assumption).
- The base is older than 24 hours (assumption). Without this limit, an old base stays for ever.

A base never has a base, thus a reader needs only two rows. The [prepared data](#prepared-data) uses the same rule with its own limit for the size.

## Import from the exchange platform

```mermaid
flowchart LR
  P[Exchange platform] --> C[Connector: external module]
  C -- "original files, process, run" --> A[Archive in the NMM service]
  A --> O[Overview]
  A --> N[Page: New study]
  N --> S[Study]
  M[Master data] --> S
```

**The connector** knows the platform, its login and its file names. It asks which identifiers the archive already has, gets only the new files, and sends them. A program can already log in with a token. Thus the connector operates before the workflow engine exists. It has its own schedule, for example each full hour. The import is not a [workflow](workflows-and-modules.md#the-second-example-redispatch), because it makes no commit in a dataset. The page of the archive shows the delivery runs, and a user can stop one. Files that arrived stay, and the next run continues. The product contains one example that reads a directory.

The interface starts and ends a run, tells which identifiers exist, receives files, and sends events.

### Late, repeated and changed files

| Case | Reaction |
|---|---|
| The same identifier and the same bytes | No new row. The run counts it as known. A connector can repeat each request |
| The same identifier and different bytes | Keep the two. Sets with the first content stay usable. Sets with the second content get the status `CONFLICT`, and nobody can select them |
| A newer model for the same hour | Add it. The [newest usable set](#which-set-is-the-newest-one) applies. The old one stays visible |
| A file arrives after its hour | Accept it, with the mark "late" |
| A dependency is missing | The hour is `INCOMPLETE` and names the missing identifier. It becomes complete after the file arrives |
| The file is not readable | Keep the bytes with the status `UNREADABLE` |
| The platform does not answer | The run fails. The next run asks for the full period again |

### Chains of differences

In exchanged data, a difference model often starts from the hour before. Hour 10 then needs all differences from the full model to hour 9.

| Case | What the archive does |
|---|---|
| All files are present | It combines the steps of the chain into one difference from the full model. It needs no complete graph for each hour. A study thus never reads a chain |
| One hour is missing | All later hours of the chain are `INCOMPLETE`. The overview names the one file that is the cause. After it arrives, all these hours become complete |
| A new version of one hour arrives | The later hours still name the old version in `Model.DependentOn`. They stay valid, and the archive keeps the old version for them |
| Two files need each other, or the chain has no full model | The archive reports an error and calculates nothing |

The header tells the base of each difference. The archive never guesses it from the time.

The full model can be the first, the last or a different hour. The archive tests that each deleted statement exists and that each added statement does not. This test is necessary: in the prototype, incorrect differences gave wrong hours after the combination.

ENTSO-E gives a corrected file [a new identifier and a higher version](https://eepublicdownloads.entsoe.eu/clean-documents/CIM_documents/Grid_Model_CIM/CGM%20BUILDING%20PROCESS%20IMPLEMENTATION%20GUIDE_v2.0.pdf) (section 6.4). The assembly follows the dependencies from SV (section 6.5). The archive uses the same path. An hour is complete if this path finds all files. Without SV, the path starts from SSH and TP. The boundary can come from the archive or from the master data.

### Validation

The validation is optional and does not delay the storage. A queue in the archive validates the files of one complete hour and writes the result. The rules must fit the version of the files. Thus files in 2.4.15 need rules for 2.4.15.

An error does not delete a file. It only stops the [automatic selection](#the-newest-import-is-not-usable) of this set.

### Retention

| Content | Proposal (assumption) |
|---|---|
| Headers, runs, sets and validation results | Keep them |
| All versions of the files | 14 days |
| Newest usable version of each hour | 90 days |
| Files that a study used | As long as the study exists |
| Prepared data that is not the newest usable one for its hour, and that no study uses | Delete it after the next import. The archive can make it again from the original |
| Prepared data of the newest usable version | 7 days |

- **A study keeps only what it needs:** the headers and files of its selected models, their prepared contents and the full models of these contents. All other data of the same import can go.
- **A base stays until no content uses it.** A foreign key in the database already protects it ([contents with a base](../design/versions.md#contents-with-a-base)).
- **"As known at" has a limit.** Before the last 14 days, only the newest usable versions have files. The page shows "files deleted" for the others. It never selects a different set without a message.
- **Necessary change:** the store deletes a content if no dataset uses it (`PostgresEventLogs.deleteContents`). It must also respect the references of the archive.
- The clean-up of the prepared data is important. For one grid, all 24 imports of a day need 265 MB. For 35 grids, this is 9.3 GB for each day, but only 1.0 GB with the newest version of each hour (calculated).

A user with the right "Configure" sets the periods. An hour without a file content stays visible in the overview.

## Overview

The page shows one week. Each row is an authority, and each column is a day with a small cell for each hour:

| Cell | Meaning |
|---|---|
| Complete | The newest set is complete |
| Warning, error | Result of the validation |
| Incomplete | Some files are missing. The page names them |
| Missing | Nothing arrived |
| Number | More than one import contains this hour |

Each status has a symbol and a text, and not only a color. A click shows all imports of this hour, with their headers, reports and downloads. A table shows the same information for the keyboard. The user marks cells and selects "New study". The marked cells become the [inputs of the workflow](workflows-and-modules.md#the-second-example-redispatch).

## Combine several imports

Each import contains the next 24 hours. Thus one hour is in up to 24 imports. A study for one day can need several of them:

| Import | Period | Hour 0 | Hour 1 | Hours 2 to 23 | Next day |
|---|---|---|---|---|---|
| 1 | 00:00 to 24:00 | **Selected** | Older | Older | – |
| 2 | 01:00 to 01:00 | – | **Selected** | Older | Not in the period |
| 3 | 02:00 to 02:00 | – | – | **Selected** | Not in the period |

### Sets

A set contains the models of one import for one authority and one time, together with the EQ that they name.

- **Equal models are one set.** If a later import offers exactly the same models again, it refers to the set that exists. With a new set, the result of the validation would be lost, and a set with an error would become the default again.
- **Two versions of one model in one import:** the set contains the one with the newest creation time.
- **EQ can come from an earlier import.** The header names its exact identifier. If only the master data contains this EQ, the set stays `INCOMPLETE` with the missing identifier. The page of a new study offers it if the selected version of the master data contains this identifier. The preparation then waits for the start of this study, because the conversion needs EQ.
- **SSH and TP come from the same import.** A TP in CGMES 2.4.15 does not name its SSH. Thus nobody can test if an SSH of import 3 agrees with a TP of import 2. A file that import 3 offers again belongs to the two imports, because the run also records known files.
- **The profiles can have different times.** A set exists for each time at which one of its models starts to apply. With SSH for each quarter hour and TP for each hour, four sets contain the same TP. A profile with one content for the complete period is in all sets.
- **The end of a set** is the start of the next set of the same import. The last set gets the length of the set before it. If an import contains only one time, the setting of the archive gives the length (assumption: one hour).

| Status | Condition |
|---|---|
| `COMPLETE` | All necessary profiles and all dependencies are available |
| `INCOMPLETE` | A profile or a dependency is missing, or its file is not readable |
| `CONFLICT` | SSH and TP name different EQs, or the set contains the second content of an identifier |

The administrator selects the necessary profiles of an archive, for example EQ, SSH and TP. A new file calculates the status of each set that waits for it. A complete set stays complete, thus "as known at" gives the same answer later.

### Which set is the newest one?

The creation time in the header decides, because it is the time of the export. A set uses the newest creation time of its models. If two sets are equal, the later time of completion decides. The version number is not sufficient: a new business process starts again with its own numbers (assumption). The time of arrival alone is also not sufficient, because an old file can arrive late.

A creation time after the arrival is not possible. The archive then uses the time of arrival and shows a warning. Without this rule, one incorrect clock hides all later imports of this authority.

This query finds the default for each authority and time. `$5` is the present time, or an earlier time for "as known at":

```sql
SELECT t.authority, t.at, s.id, s.files_deleted
FROM (SELECT DISTINCT d.authority, x.at
      FROM delivered_set d,
        LATERAL (VALUES (greatest(lower(d.valid), $3)), (upper(d.valid))) x(at)
      WHERE d.archive = $1 AND d.authority = ANY ($2)
        AND d.valid && tstzrange($3, $4) AND x.at < $4) t
CROSS JOIN LATERAL (
  SELECT * FROM delivered_set s
  WHERE s.archive = $1 AND s.authority = t.authority AND s.valid @> t.at
    AND s.status = 'COMPLETE' AND s.completed <= $5
    AND NOT EXISTS (SELECT 1 FROM delivered_validation v
      WHERE v.delivered_set = s.id AND v.result = 'ERROR' AND v.finished <= $5
        AND NOT EXISTS (SELECT 1 FROM delivered_validation w
          WHERE w.delivered_set = v.delivered_set AND w.rule_set = v.rule_set
            AND w.finished <= $5 AND (w.finished, w.id) > (v.finished, v.id)))
  ORDER BY s.created DESC, s.completed DESC, s.id DESC LIMIT 1) s
ORDER BY t.authority, t.at
```

- **It compares periods, and not only equal start times.** If an old import has quarter hours and the new one has hours, the new hour replaces its four quarters. A set that starts before the study also applies.
- **Each rule set counts.** An error stays an error until the same rule set gives a better result.
- The query needs an index of the type GiST for archive, authority and period. The extension `btree_gist` of PostgreSQL supplies a part of it.
- For sets that need an EQ of the master data, the condition for the status also accepts `INCOMPLETE` if the master data contains all missing identifiers. A small test gave the correct result. A missing profile is also in this list, thus it never agrees.

**Tests with PostgreSQL 18.** The example gave import 1 for hour 0, import 2 for hour 1, and import 3 for the 22 other hours. The results were also correct for late, incomplete, corrected and conflicting files. An error and an earlier time also gave the correct import. A test with 3,178 random sets compared the query with an independent calculation. All 201,600 results were equal. With 1.2 million sets (60 days, 35 authorities, one hour for each set), the query needed 0.3 s to 1.0 s for a day. A week needed 1.7 s to 3.3 s. Other programs used the computer. A week with quarter hours is not measured.

### The newest import is not usable

| Newest set of the hour | Default | What the cell shows |
|---|---|---|
| Complete, without a validation, or with a warning | This set | Its import, and "not validated" or "warning" |
| Validation in progress | This set | "Validation in progress". If it finds an error before the start of the study, the page shows the new default |
| Incomplete or in conflict | The newest older set that is usable | The older import, and "newer import incomplete" with the missing file |
| Error in the validation | The newest older set that is usable | The older import, and "newer import has an error" with the report |
| Its files are deleted | This set | "Files deleted". The user must select a different import |
| No usable set | None | "No usable data". The hour stays missing |

A user can select a set with an error. A set that is incomplete or in conflict is not available, because its hour cannot be opened. If the older set also has a different EQ, the rule stays the same: the set names its own EQ.

### Select and see the imports

| Action | Effect |
|---|---|
| None | The default in each cell |
| Select an import | All cells for which it has a usable set use it. All other cells keep their import, and the page counts the cells without a usable set |
| Select an import for one authority | The same, for one row |
| Select a cell or a range of cells | A list shows all imports of these hours, with creation time, status and report |
| "As known at" a time | The default uses only sets and validation results that existed at this time |
| "Back to the default" | For the marked cells or for all |

The page shows a table with the authorities as rows and the times as columns. Each cell contains the start of its import, for example "02:00". Cells with a manual selection or an older import have a mark. A text for each authority says the same: "00:00 from import 00:00, 01:00 from import 01:00, 02:00 to 23:00 from import 02:00".

The study records for each authority and time the import, the identifiers, and the reason: default, selection of the user, or "as known at". It also records the SHA-256 values and the version of the converter. Thus a user can repeat it, and the page of the study shows the same table.

### Different EQ versions in one study

SSH and TP of an hour name their EQ. Hour 0 can thus need a different EQ than hour 2. This is the present state, from reading `ContextResolution`, `Contexts.between` and `Studies`:

| Case | Today |
|---|---|
| The two EQs have different scenario times | **Possible.** They are two graphs. For each hour, the [link](../design/contexts.md#resolution-of-a-context) of SSH selects the EQ, and not the time |
| The two EQs have the same scenario time | **Not possible.** They have one graph name, thus the second one is a new version of the first. A study starts with one commit and contains only one version. All hours then use the newest EQ, or the copy stops with the error `model_conflict` |
| SSH and TP of one hour name different EQs | The context gives the error "The context needs two versions of the same data". The archive finds this earlier, as `CONFLICT` |

These parts are missing:

1. **A name for each EQ version.** We propose the first time of the study that uses this version as the time in its graph name. The register keeps the received header. The links select the EQ, thus the versions can also change in the sequence A, B, A.
2. **Links and register entries.** The study must write the link from each SSH and TP to its EQ graph, and an entry for each delivered identifier. If each import sends the same EQ with a new header, many identifiers refer to one graph. The archive compares the statements for this, and not only the SHA-256 value.
3. **Edits.** A change in one EQ has no effect on the other one. The form must tell to which hours the EQ applies, and offer the same change for the others.
4. **Structural data without times.** The concept for master data and studies has an [exception](master-data-and-scenarios.md#deliveries-with-an-eq-of-their-own) for this case.

We found no test with two EQs of one authority and the same scenario time in one study. D3 must add it.

### Midnight and the change of the clocks

- **Midnight has no meaning for an import.** Its window can start at each hour and can have each length. All tables contain UTC.
- **A day is only a filter of the page,** in the time zone of the user. It has 23, 24 or 25 columns. In the autumn, two columns have the name 02:00. Their names then contain the offset from UTC.
- **A day of 25 hours is not a special case.** An import that starts at 00:00 and contains 24 hours ends one hour before midnight. The last hour comes from the next import. If this has not arrived, the hour is missing, and the page tells it.

### A newer import after the start of a study

This is only a proposal, and the [open questions](#open-questions) contain the decision. The study does not change. Its page tells how many cells have a newer usable set. "New study with the same selection" repeats the rules of the selection, and not the old identifiers.

## A study from deliveries

The user selects the version of the master data, the period, the authorities and the profiles. The [table of the imports](#select-and-see-the-imports) shows the source of each hour. The default for the master data is the newest commit of `main`.

A missing hour stays missing. It can also get the files of a different hour. ENTSO-E publishes [replacement rules](https://www.entsoe.eu/Documents/CIM_documents/Grid_Model_CIM/EMF%20requirements%20specification%20v3_Approved.pdf) (section 6.7). We propose a manual selection first. The page shows the replacement, and the study records it.

### Where the conversion occurs

| Place | Advantage | Disadvantage |
|---|---|---|
| Before the archive | Only one version in the system. Quick start of a study | The original is lost, or it needs space two times. An error of the converter damages the archive. Each file costs time, also if nobody uses it |
| At the start of a study | The original is the evidence. A better converter also applies to old files | Each study needs the time again |
| **After the arrival, into the prepared data (recommended)** | The original stays the evidence. A study starts in some seconds. A better converter prepares the files again | Work for files that nobody uses |

The concept for [frames and conversion](frames-and-conversion.md) describes the converter. It gives the converted model a new identifier and writes a conversion record. The conversion of SSH also needs EQ. Thus it keeps an index of the grid. Until the converter exists, the archive can keep files of 2.4.15, but studies with all functions need files of 3.0.

### Full model and differences

**One import.** We compared four stored forms for SSH and TP of one grid with 24 hours. The columns show the contents to read for each profile, and the median time to read them from the database and to make graphs:

| Form | Last hour | First hour | All 24 hours |
|---|---|---|---|
| Chain, full model first | 24, 1.2 s | 1, 0.2 s | 24, 1.3 s |
| Chain backwards, full model last | 1, 0.2 s | 24, 0.9 s | 24, 1.4 s |
| **Full model last, all others are differences from it (decision)** | 1, 0.3 s | 2, 0.3 s | 24, 1.9 s |
| Full model first, all others are differences from it | 2, 0.3 s | 1, 0.3 s | 24, 1.6 s |

- With a chain, one end is slow. With differences from one full model, each hour is quick. A study needs the two ends: the last hours of a new import, and the first hours of the older ones.
- The size was equal, 13.5 MB. The simulated hours do not depend on each other. In real data, a chain can be smaller.
- These are only five runs on two processors, and other programs used the computer. A difference of less than 0.8 s for all 24 hours has no meaning.

**Several imports.** Each import has its own full model. A prototype compared three ways to combine them, for 35 grids and 24 hours with EQ, SSH and TP:

| | Make the study | New data for each study | Files of the complete graphs |
|---|---|---|---|
| 1. Each import keeps its own full model | 0.16 s | None | 3.1 GB for the [example](#combine-several-imports), 10.2 GB for 24 imports (calculated) |
| 2. The start of the study moves all hours to its last hour | 35 s to 98 s | 340 MB to 455 MB | 1.4 GB |
| **3. The arrival moves each import to the full model that exists (recommended)** | 0.08 s to 0.2 s | None | 1.4 GB |

Way 3 costs approximately 0.1 s more for each import and grid. The first import of a base has its last time as the full model. The next imports store all their hours as differences from this full model. Thus each hour is still one difference from one full model, and a reader needs two contents at most. The times and sizes in the table come from imports with the first hour as the full model. A second test used the last hour, with one grid and 24 imports. All imports shared one full model for SSH and one for TP. The size of the database was 261 MB in place of 264 MB. All hours of the three selections were equal to the complete graphs.

**The last hour of a study.** The [decision](#decisions-of-the-project-owner) asks for the last time as the full model. Two conditions make this true without a calculation: the last hour of the study is this full model, and all its other hours use it. An example is one complete import that started a base. In a study from several imports, the last hour is usually a difference. To move all hours to it, a task in the background needs 31 s to 42 s and 455 MB for 35 grids. It gives no smaller memory and no smaller files. An [open question](#open-questions) asks if this is necessary.

**An export** has its own form. It calculates this form and does not depend on the stored form.

**No common full model.** If a difference has more than one third of the statements of the full model, the import starts a new full model for this profile. The results stay correct, but there are more files. This occurs if each import gives new identifiers to the topological nodes, or if nearly all set points change. The prototype tested this with one grid.

**How to move a difference.** The [quick import](size-and-scenario-servers.md#quick-import-of-24-hours) uses the same calculation for chains. If two steps delete D0 and D1 and add A0 and A1, the result deletes (D0 without A1) and (D1 without A0). It adds (A0 without D1) and (A1 without D0). In one million random cases, this was equal to the complete sets.

### Parallel work

| Work | Independent parts | Result |
|---|---|---|
| Read an import | Each file. The headers give the sequence of the calculation | See the [quick import](size-and-scenario-servers.md#quick-import-of-24-hours) |
| Prepare an import | Each authority, profile and hour | 1.9 s for one grid with a known EQ. 35 grids one after the other need 66 s (calculated) |
| Make a study | None. It is one SQL statement | 0.2 s at most |
| Open a study | Each content | 19 s for 35 grids, and 0.4 s with the differences in files |
| Move hours to a different full model, for example for an export | Each complete graph and each hour | 8.8 s with one processor, and 3.3 s with four, for two grids. Eight gave no more gain in the same case |
| Export | Each model | Not measured here |

**One common limit.** Imports, preparation, studies and exports of the NMM service use one group of threads and one limit for the memory. If each function has its own limit, their sum can stop the service. The work of a user comes first, and the queue of the archive uses half of the threads at most (proposal). Each authority has its own transaction, thus an error in one grid does not stop the others.

## Time to build a scenario

### Method

A prototype built a study of 35 copies of RealGrid with 24 hours, EQ, SSH and TP. Each copy has its own identifiers. The last hour is complete, and 23 difference models start from it. **The number of changes is an assumption:** in each hour, 16,244 values change in SSH and 133 connections in TP ("usual"). The data was in CGMES 3.0, and the files were in the memory of the operating system.

The computer was a laptop with 6 cores, 12 threads and 23 GB of memory. Other programs used it, with a load average of 2 to 19. An independent repetition is a part of the values.

### Results

| Way for 35 grids and 24 hours | All hours saved |
|---|---|
| Import before SZ7, calculated from 10 grids with 23.6 s each | 14 minutes |
| Import before SZ7 of 24 full models for each grid, calculated from 2 grids | 29 minutes |
| Present import | See the [results of SZ7](size-and-scenario-servers.md#results-of-the-quick-import) |
| Prototype from files, reader of the product, with the second reading of the store | 90 s to 103 s |
| The same without the second reading | 57 s to 72 s |
| Prototype with a direct reader for CIMXML, without the second reading, new process | 32 s to 66 s |
| The same in a process that already operates | 27 s to 29 s |
| Prepared data, present function "scenario" | 3 s to 6 s |
| Prepared data, prototype | 1.0 s to 1.5 s |
| Prepared data from 3 or 24 imports, second prototype, only the references | 0.08 s to 0.2 s |

**A user waits longer than this.** Probably, the store reads the data again before it answers. With the direct reader, all hours were readable 23 s after the last save, thus after 68 s in the best run. In the same run, the last hour was readable after 45 s, and the list of the models came after 88 s. With the reader of the product and the second reading, this gives approximately 115 s to 140 s (calculated).

Our conclusions:

- **Less than 2 minutes from files is not possible now.** We expected it from SZ7, but the product needs more processor time than the prototype. The document about the size contains the [next steps](size-and-scenario-servers.md#next-steps-for-the-speed).
- **30 seconds need prepared data.** The prototype opened the last hour after 1.1 s to 4.5 s and all 1,715 graphs after 4 s to 6.5 s. It has no HTTP, no SPARQL and no permissions, thus the product will be slower.
- **The differences of this test start from the full model.** Usual deliveries are [chains](#chains-of-differences). In the second prototype, chains were not slower at the arrival.
- Before SZ7, the time had one main cause. The import made a complete graph from each difference model, and the store calculated the difference again. For one grid and one thread, this costs 15.4 s, and the direct way costs 0.5 s.
- `COPY` of PostgreSQL gave no clear gain over `INSERT`.

**The conversion from CGMES 2.4.15** is not in these times. It adds at least [7 s with differences or 39 s with full models](frames-and-conversion.md#speed) (calculated).

### Memory for 24 hours

| 35 copies of RealGrid with 24 hours, usual | Java memory of the store | Files |
|---|---|---|
| All graphs in the memory, calculated from one grid | 10.9 GB | – |
| Complete graphs in files, as the setting permits today | 5.1 GB | 1.3 GB |
| Differences also in files (SZ9), prototype | 22 MB | 2.5 GB |

If 50,768 values change in each hour, the second row needs approximately 21 GB (calculated from 4 grids).

### Prepared data

After the arrival, a queue reads the file, converts it if necessary, and tests it. It stores [one full model and differences from it](#full-model-and-differences). The store uses the same form today. If the converter or a schema changes, the queue prepares the files again.

- **Cost:** 215 s of processor time for one day of 35 grids as differences, and approximately three times more for 24 full models. If all 24 hours arrive again each hour, this is less than 20 % of one core (calculated). The conversion is not included.
- **New in the store:** contents that belong to no dataset, and a commit that names contents directly.
- **Each new import** is prepared, because it contains the newest version of its hours. The [retention](#retention) deletes the versions that nobody needs. If a user selects an older import, the archive prepares it again.
- **An EQ with the same content and a new header** needs 4 s to 5 s for the reading (estimated), but no new content.
- **Files without preparation** use the normal import with the improvements of [SZ7](size-and-scenario-servers.md#quick-import-of-24-hours). They will always exist. The preparation uses the same [code for the differences](../design/model-exchange.md#differences-stay-differences), which needs no dataset.

### Not tested

- Real deliveries, larger grids, and 24 full models in the prototype.
- Several imports at the same time, a missing file in a chain, SV, and the conversion.
- The way through the services, with HTTP and permissions. The product will be slower than the prototype.
- A week, or quarter hours. The difference from the last time can then be larger.
- Several study servers, a validation, and the first start after a restart of the computer.
- Edits in a study that the prototype made.
- The direct reader gives some short-circuit properties in EQ a different datatype. SZ10 must correct this.

## Import of the master data

The grids enter the study first. Then the service copies the master data with a target:

1. It searches for links to an object that is not in the master data itself. The schemas tell which properties are links and which contain values of enumerations. Thus the service also finds links whose identifier is not a UUID.
2. It searches for these identifiers in the grids of the study.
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

Own data refers to the mRID, and the registry describes the same mRID. Queries stay simple, and the study operates without the registry. The disadvantage: a new mRID changes all own data of this object.

The alternative is a link to a registry entry that refers to the mRID. A new mRID then changes only one place. But each query and module needs one more step.

The registry has two parts. Version 3.0 of the published profile contains the codes. A small own profile adds the last known name, class, authority, and the time of the last delivery. The [external names](../design/external-names.md) that exist today can replace the first part until a user needs the exchange of the codes.

A task fills the registry from the archive. It reads the newest EQ of an authority and adds the selected classes, for example generating units.

**Identifiers after a conversion.** CGMES 2.4.15 permits identifiers that are not UUIDs, and the converter [replaces them](frames-and-conversion.md#identifiers-and-the-conversion-record). Own data must refer to the identifier that the study will contain. Thus the task calculates it with the same function of the converter. The registry keeps the original identifier as one more name. The test for D7 contains such a grid.

The form of a ramp can then offer these objects.

### Identifiers that change

| Case | Reaction |
|---|---|
| The mRID is not in the newest EQ | The task marks the entry as "not found", and the report of the next study names it |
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

**Extrapolation** for 35 authorities, one version of each hour, 30 days for each month. The rows for RealGrid are without SV, as the present deliveries. The values do not include headers, reports and the overhead of PostgreSQL:

| Size of one hourly model | Method | Day | Month | Year |
|---|---|---|---|---|
| RealGrid, 104 MB CIMXML | ZIP | 3.4 GB | 103 GB | 1.3 TB |
| | Present store, usual | 0.8 GB | 23 GB | 0.3 TB |
| | XML with a base, usual to difficult | 0.8 to 1.3 GB | 23 to 39 GB | 0.3 to 0.5 TB |
| Future: 250 MB CIMXML with SV (linear) | ZIP | 12.4 GB | 372 GB | 4.5 TB |
| | XML with a base, usual to difficult | 2.8 to 4.7 GB | 83 to 141 GB | 1.0 to 1.7 TB |

**The number of versions is more important than the format.** Each hour, the platform offers the next 24 hours. If all files are new, each hour gets 24 versions. Then 35 grids of the size of RealGrid need up to 13 GB each day (usual, without SV), if EQ does not change. If only few files are new, the size stays near the table. Real deliveries must show the correct number. Files of 600 MB to 800 MB are not measured. The base must be in memory during each read.

## Workflow steps and external modules

The concept for [workflows and modules](workflows-and-modules.md) defines the engine.

| Function | Type | Reason |
|---|---|---|
| Get files from the platform | External module | Each organization uses a different platform |
| Store, overview, retention | Core | Generic for all sources |
| Validate an hour | Queue in the archive | It makes no commit. Own rules are possible |
| Prepare the data, with conversion | Queue in the archive | It makes no commit |
| Build the study from prepared data | Task of the service | Needs the register and the store |
| Import the master data with a report, and fill the registry | Tasks of the service | Generic |
| Generate DL, import schedules, optimize | Modules | Other subjects |

The archive needs no new trigger. A workflow with a time as its trigger can prepare the usual study. It uses the rights for [runs without a person](workflows-and-modules.md#registration-identity-and-rights).

## Steps

| Step | Content | After it, the user can | Size |
|---|---|---|---|
| D1a | **Complete:** tables, storage with a base, upload through HTTP, sets with their status, data for the overview, download, manual deletion, permissions | Send imports with a program, and read their state | L |
| D1b | **Complete:** the page with the upload and the overview | See the state of a week | M |
| D1 | **Complete:** D1a and D1b together. Tables, storage with a base, upload on a page and through HTTP, download, manual deletion. [Sets](#sets) with their status. Overview of a week with all imports of an hour | See who delivered which hour in which import, and get each original file | L |
| D2 | Example connector for a directory, runs, list of known identifiers, permissions, events. Automatic retention of the files | Fill the archive automatically, without a database that grows for ever | M |
| D8 | [Prepared data](#prepared-data) after the arrival: chains, common full model, status, new preparation and clean-up. A commit that refers to contents | Nothing alone. It makes D3 quick | L |
| D3 | Page for the [selection](#select-and-see-the-imports), and the query for the default. Study from several imports, with [several EQ versions](#different-eq-versions-in-one-study) and the record of the selection. Measurement of the complete way from files in CGMES 2.4.15 | Work with selected hours, authorities and imports | L |
| D5 | Import of the master data with a report | See which own data applies to the study | M |
| D6 | Validation of the sets | Trust the overview. Until then, all sets are "not validated" | M |
| D7 | Simple registry from the archive, and selection in forms | Edit own data without UUIDs | S to M |

D1 and D3 are larger than before, because imports overlap. D2 got the retention of D6, because 24 imports arrive each day.

D1 and D2 have a value without all other steps. They do not depend on the converter or on the workflow engine. D8 needs SZ7 of the [sizes](size-and-scenario-servers.md#steps), and C2 of the [converter](frames-and-conversion.md#steps-for-the-converter) for the present deliveries. D3 needs D8, and SZ9 for 35 grids. It is a function of the page and does not need the engine. Later, a [workflow](#workflow-steps-and-external-modules) uses the same function. The earlier step D4 is a part of D8.

### Differences of the first part

The first part is different from the text above in these points. The [decisions](../review.md) R940 to R956 and R970 to R983 contain the reasons.

- A file has blocks of 4 MB, and each block has its own dictionary. The text above calculates with one dictionary for each file.
- A set can apply for less than one hour, and its period comes from the times in the import.
- A missing time does not get the data of the time before, also in one import. If only some profiles have a file for a time, the set is marked.
- There is no validation yet. "Complete" thus only tells that all files are there.

### Measurement of the first part

The computer had 12 threads, and other programs used it at the same time. The service and PostgreSQL 18 operated on the same computer. One import had 24 hours of the public grid RealGrid in CGMES 3.0: one EQ, and SSH and TP for each hour. It had 600 MB, or 99 MB as a ZIP archive. The values of the loads and of the machines were different in each hour, by a random factor from 0.9 to 1.1. The TP files were equal except for their headers.

| Import, with one request | Time with 6 threads and 1 GB for Java | Processor time | Size in the database, all together |
|---|---|---|---|
| The first one | 9.2 s | 42 s | 12 MB |
| A later one, 23 equal hours with new values | 8.3 s | 40 s | 15 MB |
| The first one again | 5.0 s | 6 s | 15 MB |

With 2 threads and only 256 MB for Java, the first import needed 13 s and 30 s of processor time. The complete process then used 0.6 GB of memory. With 1 GB for Java, it used 1.1 GB.

A second test had very small files of 35 authorities for 168 hours. The upload of the 11,795 files needed 45 s, and the end of the import with 5880 sets needed 8 s. With 24 versions of each hour, the overview of the week needed 0.8 s to 1.0 s and had 73 KB.

The same test with one chain of differences for each profile, from the first hour to the last one, needed 69 s for the end. Each set names all models of its chain. Thus the number of rows grows with the square of the length. The setting `nmm.archive.max-chain` limits this.

**Not measured:** 35 large grids, a computer with 64 processors, and files of real imports. Real files probably have more differences, thus they need more space.

## Risks and assumptions

- The simulations do not show how real files differ. They assume that 30 % of the values of an hour change in a later import. Repeat them with some real days before D1 is complete. Such files stay private.
- Prepared data is a cache with a cost: approximately 0.7 GB in the database and 2.5 GB of files for each day of 35 grids. Several studies share one content, thus one damaged row has an effect on all. Add a hash value also for differences.
- We assume that authorities do not refer to the ZIP file itself as evidence. The archive keeps the XML files, and not the ZIP file around them.

## Open questions

| Number | Question | Recommendation |
|---|---|---|
| 1 | Must the last hour of a study from several imports itself be the full model? | No. Each hour is one difference from a common full model, and opens equally fast. A move to the last hour gives no gain, but costs time and space for [each study](#full-model-and-differences). Until your answer, we plan it as a task in the background, because it is your decision |
| 2 | If the latest import is incomplete or has an error, does the older one apply? | Yes, with a clear mark in the cell |
| 3 | What does "latest" mean: the time of the export in the header, or the time of arrival? | The time of the export. An old file that arrives late then never hides a newer one |
| 4 | Can one hour contain an SSH of one import and a TP of a different import? | Not automatically |
| 5 | Must an existing study get the data of a newer import? | Not at first. A notice and "New study with the same selection" are sufficient, and no edit can be lost |
| 6 | Do the exporters keep the identifiers of topological nodes, and does each import contain a new EQ? | Please supply two real imports of the same day. The answer decides if the imports can share a full model |
| 7 | Must the archive keep the original bytes as evidence? | Yes. They also need the smallest space |
| 8 | How long must files and versions stay? | 14 days for all versions, 90 days for the newest one, and the files of studies |

Question 19 of the [sequence](next-steps.md#open-questions-for-the-project-owner) asks how many values change in an hour. A missing hour gets no automatic replacement.

## Proposed terms

These terms are not decided:

| Term | Meaning |
|---|---|
| delivery archive | The place for original files from other systems. The word "archive" alone also means a ZIP file in the present documents |
| delivery | One model file from a different system, with its header and time of arrival |
| delivery run | One import into the archive: one attempt of a connector to get new deliveries |
| delivered set | The models of one import for one authority and one time, with their EQ |
| connector | A module that gets files from one other system |
| object registry | A list with names and codes for objects that are not in the dataset |

# Concept: Master Data and Studies

Date: 2026-12-28

This concept describes two types of datasets: master data without times, and studies with times. An agent wrote it. It is not a specification. The [renaming](#renaming) and the step TY1 are in the code. For TY1, the [design](../design/studies.md#type-of-a-dataset) applies.

- **"Study" is the new name of a scenario.** Since the [renaming](#renaming), only older documents use the old word. "Scenario time" stays, because it is a term of CIM.
- **Rules of the project owner** are only in the [next section](#rules-of-the-project-owner).
- All other content is a **proposal**.
- Statements about the present behavior come from reading the code. A test examined only the [proposal of a type](#the-type-of-a-profile).

## Rules of the project owner

The project owner gave these rules on 2026-12-28:

| Subject | Master data | Study |
|---|---|---|
| Times in the data | No | Yes |
| Content | Structural data, usually with the Object Registry profile, and the mappings of time series | Copies of the structural data, and data of the types Schedule and Market Time Unit |
| Projects | Yes | No |
| Power flow | No | Yes. It needs EQ and SSH, and for a bus-branch grid also TP |
| Store, branches, merges, history of the commits | Yes | Yes |

- **Name:** a scenario becomes a study in all places, also in the interface and in the names of graphs. Two words for one thing would cause confusion. This separate step is [complete](#renaming).
- **Source of a study:** always the master data. Imported deliveries can be a second source.
- **Period:** a study can have one single time, a week, or each length between them. Each profile has its own times. Some profiles are static for the complete period, others change each hour or each quarter of an hour.
- **Corrections** can go from a study back to the master data.
- **Header of an export:** the time of creation is the time of the export. The scenario time is the time for which the data is valid.
- **Late corrections:** the server does not record since when they are true in reality.
- **Bus-branch grids in the master data** need TP there. The product does not support this with special functions, but it must not prevent it.

The types of the profiles come from the ENTSO-E NMM Implementation Guide, version 1.0, Figure 9 (page 30).

## Summary of the proposal

1. An administrator gives each profile of a dataset one of three types. The product proposes a type. The code contains no list of profiles.
2. In master data, the time in a header is not a part of the graph name. A new EQ is then a new version of the same graph, and not a second graph.
3. The service never puts operating data into master data. An import offers a study as the other target.
4. A study starts from one version of the master data. This can also be the branch of a project, or a future grid.
5. A correction goes from a study to the master data as a proposed change, with a preview.
6. Datasets without a type operate as today. Nothing changes them automatically.

```mermaid
flowchart LR
  F[Files with structural data] --> M
  subgraph M[Master data: no times]
    main[Branch main]
    P[Branches of projects]
    G[Future grid]
    P --> main
    main --> G
    P --> G
  end
  main -- structural copy --> S
  P -- structural copy --> S
  G -- structural copy --> S
  subgraph S[Study: with times]
    C[Structural data, no time]
    O[Schedule and Market Time Unit]
  end
  D[Deliveries, files, time series, other studies] --> O
  C -- proposed correction --> P
```

## What contradicts the rules today

| Fact | Source |
|---|---|
| The time of the header becomes a part of the graph name for each model, also for EQ. An EQ with a later time is a second graph | `CimXml.java`, `Part.java`, [ADR 13](../adr/0013-separate-working-data-from-exchanged-models.md) |
| Projects need special code for this | [Complete models](../design/projects.md#complete-models), [ADR 27](../adr/0027-keep-each-project-in-a-branch.md) |
| A user could make a project in a study before the step TY1 | `Projects.java` |
| The marks "official", "test" and "study" do not limit the data. One mark answers two questions: the type, and if the data is official | `AccessController.java` |
| "Keep this grid" gives a future grid a scenario time, in the master data | [Copy to a different time](../design/contexts.md#copy-to-a-different-time) |

The first fact also causes two errors:

- **An old link hides a new EQ.** ER or CO refers to the old EQ graph by its name. A link is more important than a time, thus the context leaves out the new EQ.
- **A difference model with a later time does not contain the changes of a person.** You decided later that this is not an error: an import [overrides](../design/model-exchange.md#commits-of-an-import).

Without a time in the name, the two errors cannot occur in master data. They stay possible in datasets with times.

## The type of a profile

| Type | Examples from the guide | In master data | In a study | Time resolution |
|---|---|---|---|---|
| Structural | EQ, ER, MA, OR, AE, RA, CO (Figure 9). SC, DY, GL and DL (Figure 7, our reading) | Yes | A copy without a time | None |
| Schedule | PS, AS, GD, SSHS, IAM, RAS, SM, SAR, SIS | No | One model for a period. The times are often also in the content | Usually `daily` |
| Market Time Unit | SSH, TP, SV, SSI | No | One model for each time | `hourly` or `quarter-hourly` |

- **"No times" refers to the time of a model.** Structural data can contain a date as a value, for example the start of a season in EQ. This value stays.
- **The type and the time resolution are different facts.** The type tells where data can be. The [time resolution](../design/studies.md#time-slots) tells how long one model applies. The value `global` is necessary only for old datasets.
- **Boundaries and common data** are always structural.
- **An independent profile**, today the mapping of time series, is always structural. Its [stricter rules](../design/schemas.md#independent-profiles) stay.
- **Change of a type.** The service rejects it if the dataset contains data of this profile that does not fit.

**Proposal of the product.** The first rule that applies gives the type:

1. A profile with a property `atTime` gets "Schedule".
2. A result profile, or a profile whose classes are mostly descriptions of objects of other profiles, gets "Market Time Unit".
3. All others get "Structural".

We compared these rules with the schemas for CGMES 3.0 and NCP 2.5 in `tests/nmm/resources/schemas`. For four of the profiles in the table, the result is incorrect: SC gets "Market Time Unit", and GD, IAM and SM get "Structural". A rule for all dates is worse, because EQ contains dates. Thus the proposal is only a help. The page shows the reason for each type, and nothing applies before an administrator confirms it.

| Fact | Location | Reason |
|---|---|---|
| Type of a dataset | Table of the NMM service | It must not differ between two commits. It never changes after the first data |
| Type of a profile | Graph next to `cgmes:time-resolutions` | It has versions, and a study gets a copy |

"Official" stays a separate mark, only for master data. The right "Configure" is sufficient to give a type.

## Names of graphs

| Data | Name |
|---|---|
| Structural, in the two types of datasets | `cgmes:model:EQ:example.org_north` |
| Schedule and Market Time Unit | `cgmes:model:SSH:example.org_north:20260101T003000Z` |

The service accepts names without a time today, and the store does not know scenario times. Thus the change is mainly in the import, the export and the projects. A structural graph has the same name in a study and in its source. This makes a comparison simple.

**The rule applies to each change, and not only to an import.** A program can also write a graph with SPARQL Update, with `PUT /{dataset}/data` or with a merge. The service examines the names of the new graphs in all these cases.

## Import and export of structural models

### Import

An `md:FullModel` always has a scenario time. The import into master data does this:

- It keeps the complete header in the register, and shows the time on the page "History".
- It writes no time into the graph name and none into the information about the data. The second part is necessary, because the time slots read the information.
- It uses the time only for the sequence of the versions: first `Supersedes`, then the scenario time, then the version number. Without the time, a new EQ with version 1 loses against an old EQ with version 3, or against an export with version 3.
- It tells if a file is not the newest version. An example is a correction for today that arrives after an EQ for tomorrow, without `Supersedes`. The user can then select this file as the newest version.
- It gives a warning if the time is in the future, because the data applies immediately. The user can import the file into a project.

The end of the period of a `dcat:Dataset` also stays only in the header.

### Export

The time of creation in the header is the time of the export. The header also needs a scenario time, because `md:Model.scenarioTime` is mandatory in the shapes of ENTSO-E. Data without a time has no such value. We propose:

| Case | Scenario time in the header |
|---|---|
| The data and its dependencies are the same as in an exchanged model | The registered header, as today |
| The user gives a time | This time |
| All other cases in a study | The start of the period |
| All other cases in master data | The time of the commit that made the content, but not before the time of the version that it replaces |

The present moment is not suitable as the scenario time: each export would make a new model, and `req~same-export~1` prevents this. The models of one export can thus have different times. If a receiver needs one time, the user gives it.

### A file with the wrong type

| Target | Content of the file or archive | Reaction |
|---|---|---|
| Master data | Only structural | Import |
| Master data | Only Schedule or Market Time Unit | Reject. The page offers "Import into a study" and "New study" |
| Master data | Mixed, for example EQ and SSH | Nothing is saved at first. The page shows two lists. The user selects: only the structural part, a study with all files, or cancel |
| Study | Schedule or Market Time Unit | Import |
| Study | Structural, for an authority with a copy from the master data | A new version of the copy. The page warns that the master data does not change |
| Both | A profile without a type | Reject, with a link to the page for the types |

### Programs that use the interface

| Request | Dataset without a type | Master data |
|---|---|---|
| Import of EQ and SSH together | As today | An error with the list of the models. A new parameter permits the service to leave out the other types. The answer and the exchange log then name each omitted file |
| Read with `scenarioTime` | As today | Permitted. Data without a time applies to each time |
| Read a graph by its name | As today | The name has no time. A program must take the names from the answers of the service |
| `POST /{dataset}/calculations` | As today | An error that names a study as the solution |

`GET /session` keeps the member `content` with its present values. The type is a new member. One change also has an effect on old datasets: `POST /{dataset}/projects` gives an error in a study.

## Make a study

### What the user selects

| Selection | Default |
|---|---|
| Version of the master data: a branch, a tag, a commit, the branch of a project, or a [future grid](../design/projects.md#calculation-of-the-future-grid) | `main` |
| Period | Each length, from one time to a week. The default is tomorrow in the time zone of the dataset, because the source has no times |
| Authorities and structural profiles | All |
| Origin of the operating data: files, [deliveries](delivery-archive.md#a-study-from-deliveries), [time series](time-series.md), a different study, or nothing | Nothing |

**All structural profiles come from one version.** ER, CO and RA refer to EQ. Profiles from different versions can refer to objects that do not exist. To combine them, a user makes a branch in the master data and starts the study from it.

**The study must know the older versions of EQ.** An SSH names the EQ to which it belongs. After a change in a project, or after a newer delivery, this is an older version. The present copy takes only the register entries of the selected content. The service then reports a missing model, and the calculation modules stop. Thus the copy must also contain the entries of the older versions, and the page gives a warning in place of an error.

The new study shows what is missing for a calculation, and not only the table of the models. The page uses the [quality gates](#quality-gates-and-validation) for this.

### Power flow of a project

A planner calculates a project in a study:

1. The page of the project tells if the parent has newer data, and offers the [update](../design/projects.md#update-of-a-project).
2. "Make a study to calculate" starts a study from the branch of the project. The user selects the origin of the operating data. This can be a small study with typical hours that the installation keeps for this purpose.
3. The page lists the objects without values, for example a new load without power. The planner completes them. The product invents no values.
4. The planner calculates. A change of EQ goes [back to the project](#from-a-study-back-to-the-master-data).

A future grid stays in the master data for its rules. "Make a study from this grid" replaces "Keep this grid". A future grid is a temporary branch, and the service rejects it as a source today. The study must copy its content and record its projects with their commits.

In master data, the page "Calculations" stays in the menu. It contains one sentence and the button for a study. In CGMES 3.0, EQ contains only the normal values of the limits. The values for the operation are in SSH. Thus tables and rules in master data show only normal values.

### Deliveries with an EQ of their own

The rules tell that a study copies the structural data. The [archive](delivery-archive.md#decisions-of-the-project-owner) records that the grid models of the authorities are not in the master data. Then a delivery is the only source of their EQ. Thus we propose one source for each authority:

| Source of EQ and its structural profiles | Condition |
|---|---|
| Master data | The operating data names a version of this EQ that the register of the master data knows. If it is not the copied version, the page gives a warning |
| Delivery | All other authorities |

- If a delivery has one EQ for all hours, the study keeps it without a time.
- If two hours name different EQs, the study keeps each EQ with its time.
- One authority never has the two sources. Otherwise, the data with a time hides the data without one.

### Bus-branch grids in the master data

The guide calls TP "Market Time Unit". An administrator can give TP the type "Structural" in a dataset. The general rules for structural data then apply, and no special code is necessary. The context reports the SSH that TP names as a missing model. It must not stop the import.

## From a study back to the master data

A user finds an error in EQ during a study. Today, the user must repeat the correction in the master data, see [ADR 15](../adr/0015-keep-each-study-in-its-own-dataset.md#consequences). We propose the function "Propose for the master data":

1. It compares the structural data with the **first commit** of the study. It never uses the present master data for this. Thus data that the study [omitted](delivery-archive.md#import-of-the-master-data) is not a deletion.
2. A preview shows the changes. The user selects objects.
3. The service writes the changes into a new branch of the source, which starts at the recorded source commit. The user selects if this is a usual branch or a project.
4. The usual merge finds the conflicts with newer master data. The usual review applies.

| Case | Behavior |
|---|---|
| The source was a project | Its branch is the target |
| The source was a future grid | The user selects the project |
| EQ came from a delivery | The function is not available. The authority must correct its model |
| The value is in SSH, for example a limit for the operation | The correction stays in the study. The function never transfers operating data |

The user needs the right "Edit" for the profile in the master data. The opposite direction, newer master data into an existing study, stays absent. The page only tells that the source has a newer version.

## Quality gates and validation

- A [quality gate](workflows-and-modules.md#quality-gates) tells to which type of dataset it applies: master data, study or both. A gate for a power flow applies only to studies.
- **A bus-branch grid without TP.** The draft "Ready for power flow" names only EQ and SSH as [necessary data](../design/validation.md#quality-gates). Thus the gate does not report a missing TP. We propose a second list for a gate: profiles that are necessary only if the equipment has terminals without a connection of their own. `Roles.java` contains this test, and the settings `nmm.input-if` contain its properties. This part does not need the types.
- Master data has one result for each authority. A study has one for each authority and time.
- A study gets copies of all gates, and uses only its own.
- Rules for projects have no effect in a study, and the page hides their trigger.

## Object Registry and mapping of time series

**Object Registry.** The profile is structural data as any other, and operates with the general functions. The [archive concept](delivery-archive.md#references-and-the-object-registry) describes its use. The [external names](../design/external-names.md) contain similar facts. We propose to keep the two until a user has real data.

**Mapping of time series.** Users edit it in the master data, and a study gets a copy. The import of values operates only in a study. Two parts of the present concepts need a change:

- **Coverage.** The page counts objects that have a value, and these values are in SSH. In master data, it must count all objects of the type, without a sum of the power.
- **Missing hours.** Their template cannot come from the master data, because it has no SSH. It comes from a file, a delivery or a different study.

## Permissions

No new right is necessary. The [permissions](../design/login.md#permissions-for-studies) of the source continue to apply to a study. The type of a dataset is a rule for all users, also for an administrator.

## Datasets that exist today

We recommend **new master data from the newest structural models**. The old dataset keeps its complete history, and old exports stay repeatable. A change of the names in place has a high risk. Old commits, links and rows of the register contain the old names and never change. An installation can also keep a dataset without a change. The special code for projects must then stay.

An administrator starts the change for a dataset without a type:

1. The administrator confirms the types of the profiles for the new master data. The old dataset gets no types, because its data does not fit.
2. A preview shows for each authority and profile the graphs with their times. The newest one until today becomes `main`, with all changes of users. A later one becomes a proposed project, and the user can refuse it.
3. The service makes the new master data. It copies the schemas, rules, permissions and register entries, and changes the names in the links.
4. An open project becomes a branch with its changes. The present [transfer](../design/projects.md#transfer-of-changes) operates only in one dataset, thus it needs an extension. A project with a conflict stays in the old dataset, and a list names it.
5. If necessary, the service makes a study from the operating data of a period.
6. Programs continue to write into the old dataset until somebody changes their address. The page shows the last import, and the administrator then protects the old dataset.

A dataset with a recorded source is already a study. Its structural data keeps its times. Its projects stay readable, and the service rejects new ones.

When no dataset with projects contains times, the code for newer models and complete models can go away. Two parts of it must stay: `10` and `10.0` are equal, and blank nodes are equal if their contents are equal. ADR 35 puts them into the transfer of a project, and not into the import. The content of a registered model must stay the same as its file.

## Steps

The sizes are rough estimates: S is small, M is medium, L is large. The place in the sequence is in [Sequence of the next work](next-steps.md#g-master-data-and-studies).

| Step | Content | After it, the user can | Size | Needs |
|---|---|---|:-:|---|
| TY0 | Complete: [renaming](#renaming) from scenario to study | Read one clear word | L | – |
| TY1 | [Complete](../design/studies.md#selection-of-a-type): type of a dataset and of a profile, with the proposal. A user selects the type of a dataset when the user makes it. The pages show it. No new projects in a study. The type master data waits for TY2 and TY3 | See if a dataset is a study | M | – |
| TY2 | Master data without times: names, rule for each change, sequence of the versions, time in the export, files with the wrong type | Import a new EQ and see one history of the equipment | L | TY1 |
| TY3 | Study from typed master data, from a project and from a future grid. Older versions in the register. List of the objects without values | Calculate a project | L | TY2 |
| TY4 | Pages without a time in master data, demo with two datasets, and new text in the book | Learn the two types with the demo | M | TY3 |
| TY5 | "Propose for the master data" | Bring a correction back | M | TY3 |
| TY6a | Gate with profiles that are necessary only for some grids | See that a bus-branch grid has no TP | S | – |
| TY6b | Gates for each type, and coverage without operating data | Trust the status in the two types | S | TY1 |
| TY7 | Change of existing datasets. After it, removal of the special code for projects | Use the new rules with old data | L | TY2, TY3 |

[ADR 35](../adr/0035-keep-no-times-in-master-data.md) is the decision for TY2, and the [design](../design/master-data.md) contains the details. The names, the rule for each change, the sequence of the versions and the reads are in the code. The export, the files with the wrong type and the projects are not in the code yet. If TY2 is in a release without TY3, a planner has no way to calculate a project in typed master data. Thus the two steps are one release, or administrators give types only after TY3.

**Decision for TY1:** nobody can give the type master data before TY2 and TY3 are complete. Otherwise, each import would write times into a dataset with this type, and TY2 would find the old names there. TY7 could not change such a dataset, because it starts only for a dataset without a type. The setting `nmm.master-data-type` permits the type for tests. TY2 and TY3 do these things:

- They delete the setting. The page then offers "Master data" for a new dataset.
- The step that deletes the setting also deletes the type of each master data dataset whose graphs contain times. The dataset then operates as before, and TY7 can change it.
- The first steps in the book and in the client guide make two datasets.

## Renaming

The project owner decided to rename everything: the web interface, API paths, names of graphs, database, code, tests, identifiers of items, book and documents. Only "scenario time" stays. The renaming is complete. The design tells how the [stored data](../design/studies.md#data-with-the-old-name) changes. The [client guide](../client-guide.md#change-your-program-after-the-new-name-of-a-study) lists the old and the new paths.

One proposal is open. The files in `docs/studies` are concepts and analyses, and not studies. Some of them still use the old word in their texts. We propose to move them to `docs/concepts` and to change these texts.

## Open questions

There is no open question. The project owner answered the last one on 2026-12-29. A study uses the EQ of the master data, if the user does not select the delivery. See [one source for each authority](#deliveries-with-an-eq-of-their-own).

## Proposed terms

The word "study" is decided. The other terms are proposals:

| Term | Meaning |
|---|---|
| study | A dataset with times and its own copy of the structural data for a period |
| master data | A dataset without times, with structural data and projects |
| type of a profile | Structural, Schedule or Market Time Unit |
| structural data | Data that describes the grid and not its operation at one time |
| operating data | Data of the types Schedule and Market Time Unit |

## Not tested

- The size of a study from an EQ without a time. A small trial copied it and imported an SSH. If the SSH names an older EQ, the service reports a missing model, as this concept tells
- The effect on grids in CGMES 2.4.15. Their limits can be in a different profile
- The sizes of the steps, and the number of tests that contain times in graph names

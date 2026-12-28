# Concept: Master Data and Scenarios

Date: 2026-12-28

This study describes two types of datasets: master data without times, and scenarios with times. An agent wrote it. It is not a specification, and nothing of it is in the code.

- **Rules of the project owner** are only in the [next section](#rules-of-the-project-owner).
- All other content is a **proposal**. The [open questions](#open-questions) need an answer of the project owner.
- Statements about the present behavior come from reading the code. No test examined them for this study.

## Rules of the project owner

The project owner gave these rules on 2026-12-28:

| Subject | Master data | Scenario |
|---|---|---|
| Times in the data | No | Yes |
| Content | Structural data, usually with the Object Registry profile, and the mappings of time series | Copies of the structural data, and data of the types Schedule and Market Time Unit |
| Projects | Yes | No |
| Use | – | For example, studies |
| Store, branches, merges, history of the commits | Yes | Yes |

The types of the profiles come from the ENTSO-E NMM Implementation Guide, version 1.0, Figure 9 (page 30).

## Summary of the proposal

1. An administrator gives each profile of a dataset one of three types. The product proposes a type. The code contains no list of profiles.
2. In master data, the time in a header is not a part of the graph name. A new EQ is then a new version of the same graph, and not a second graph.
3. An import never puts operating data into master data. It offers a scenario as the other target.
4. A scenario starts from one version of the master data. This can also be the branch of a project, or a future grid.
5. A correction goes from a scenario to the master data as a proposed change, with a preview.
6. All calculations with operating data are in scenarios. Master data contains no example of an operating state.
7. Datasets without a type operate as today. Nothing changes them automatically.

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
  subgraph S[Scenario: with times]
    C[Structural data, no time]
    O[Schedule and Market Time Unit]
  end
  D[Deliveries, files, time series, other scenarios] --> O
  C -- proposed correction --> P
```

## What contradicts the rules today

| Fact | Source |
|---|---|
| The time of the header becomes a part of the graph name for each model, also for EQ. An EQ with a later time is a second graph | `CimXml.java`, `Part.java`, [ADR 13](../adr/0013-separate-working-data-from-exchanged-models.md) |
| Projects need special code for this | [Complete models](../design/projects.md#complete-models), [ADR 27](../adr/0027-keep-each-project-in-a-branch.md) |
| A user can make a project in a scenario | `Projects.java` examines only the branch |
| The marks "official", "test" and "scenario" do not limit the data. One mark answers two questions: the type, and if the data is official | `AccessController.java` |
| "Keep this grid" gives a future grid a scenario time, in the master data | [Copy to a different time](../design/contexts.md#copy-to-a-different-time) |

The first fact also causes two errors:

- **An old link hides a new EQ.** ER or CO refers to the old EQ graph by its name. A link is more important than a time, thus the context leaves out the new EQ.
- **A difference model with a later time loses changes of a person.** The [protection](../design/model-exchange.md#import-of-a-difference-model) compares only models with the same graph name.

Without a time in the name, the two errors cannot occur in master data. They stay possible in datasets with times.

## The type of a profile

| Type | Examples from the guide | In master data | In a scenario | Time resolution |
|---|---|---|---|---|
| Structural | EQ, ER, MA, OR, AE, RA, CO (Figure 9). SC, DY, GL and DL (Figure 7, our reading) | Yes | A copy without a time | None |
| Schedule | PS, AS, GD, SSHS, IAM, RAS, SM, SAR, SIS | No | One model for a period. The times are also in the content | Usually `daily` |
| Market Time Unit | SSH, TP, SV, SSI | No | One model for each time | `hourly` or `quarter-hourly` |

- **The type and the time resolution are different facts.** The type tells where data can be. The [time resolution](../design/scenarios.md#time-slots) tells how long one model applies. Structural data needs no resolution. The value `global` is then necessary only for old datasets.
- **Boundaries and common data** are always structural.
- **An independent profile**, today the mapping of time series, is always structural. Its [stricter rules](../design/schemas.md#independent-profiles) stay.
- **Proposal of the product.** The service examines the schema. A profile with points in time gets "Schedule". A result profile, or a profile that mainly describes objects of other profiles, gets "Market Time Unit". All others get "Structural". We did not test this. An administrator accepts or changes the type before the first import.
- **Change of a type.** The service rejects it if the dataset contains data of this profile that does not fit.

| Fact | Location | Reason |
|---|---|---|
| Type of a dataset | Table of the NMM service | It must not differ between two commits. It never changes after the first data |
| Type of a profile | Graph next to `cgmes:time-resolutions` | It has versions, and a scenario gets a copy |

"Official" stays a separate mark, only for master data. The right "Configure" is sufficient to give a type.

## Names of graphs

| Data | Name |
|---|---|
| Structural, in the two types of datasets | `cgmes:model:EQ:example.org_north` |
| Schedule and Market Time Unit | `cgmes:model:SSH:example.org_north:20260101T003000Z` |

The service accepts names without a time today, and the store does not know scenario times. Thus the change is mainly in the import, the export and the projects. The two types use the same name for a structural graph. This makes a comparison between a scenario and its source simple.

## Import and export of structural models

### Import

An `md:FullModel` always has a scenario time. The import into master data does this:

- It keeps the complete header in the register, and shows the time on the page "History".
- It writes no time into the graph name and none into the information about the data. The second part is necessary, because the time slots read the information.
- It uses the time only for the sequence of the versions: first `Supersedes`, then the scenario time, then the version number. Without the time, a new EQ with version 1 loses against an old EQ with version 3.
- It gives a warning if the time is in the future, because the data applies immediately. The user can import the file into a project.

The end of the period of a `dcat:Dataset` also stays only in the header.

### Export

A header needs a time again. `md:Model.scenarioTime` is mandatory in the shapes of ENTSO-E.

| Case | Time in the header |
|---|---|
| The data and its dependencies are the same as in an exchanged model | The registered header, as today |
| The user gives a time | This time |
| All other cases | The time of the commit that made the content |

The present moment is not suitable: each export would make a new model, and `req~same-export~1` prevents this. A disadvantage of the proposal is that the models of one export can have different times. A receiver that needs one time asks for it in the export.

### A file with the wrong type

| Target | Content of the file or archive | Reaction |
|---|---|---|
| Master data | Only structural | Import |
| Master data | Only Schedule or Market Time Unit | Reject. The page offers "Import into a scenario" and "New scenario" |
| Master data | Mixed, for example EQ and SSH | Nothing is saved at first. The page shows two lists. The user selects: only the structural part, a scenario with all files, or cancel |
| Scenario | Schedule or Market Time Unit | Import |
| Scenario | Structural, for an authority with a copy from the master data | A new version of the copy. The page warns that the master data does not change |
| Both | A profile without a type | Reject, with a link to the page for the types |

A program gets the same answer as an error with the list of the models. A parameter permits it to leave out the other types. The answer and the exchange log then name each file that is not in the dataset. Thus nothing disappears without a message.

## Make a scenario

### What the user selects

| Selection | Default |
|---|---|
| Version of the master data: a branch, a tag, a commit, the branch of a project, or a [future grid](../design/projects.md#calculation-of-the-future-grid) | `main` |
| Period | Tomorrow in the time zone of the dataset. The source has no times that can supply it |
| Authorities and structural profiles | All |
| Origin of the operating data: files, [deliveries](delivery-archive.md#a-scenario-from-deliveries), [time series](time-series.md), a different scenario, or nothing | Nothing |

**All structural profiles come from one version.** ER, CO and RA refer to EQ. Profiles from different versions can refer to objects that do not exist. To combine them, a user makes a branch in the master data and starts the scenario from it.

**From a project.** The page tells if the parent has newer data, and offers the [update](../design/projects.md#update-of-a-project) first. A future grid is a temporary branch, and the service rejects it as a source today. The scenario must copy its content and record its projects with their commits. "Make a scenario from this grid" replaces "Keep this grid".

**New equipment has no operating data.** The page lists the objects without values, for example a new load without power. The user completes them in the scenario. The product invents no values.

The new scenario shows what is missing for a calculation, and not only the table of the models. The page uses the [quality gates](#quality-gates-and-validation) for this.

### Deliveries with an EQ of their own

The rules tell that a scenario copies the structural data. The [archive](delivery-archive.md#decisions-of-the-project-owner) records that the grid models of the authorities are not in the master data. Then a delivery is the only source of their EQ. Thus we propose one source for each authority:

| Source of EQ and its structural profiles | Condition |
|---|---|
| Master data | The operating data names a version of this EQ that the register knows. If it is not the copied version, the page gives a warning |
| Delivery | All other authorities |

- If a delivery has one EQ for all hours, the scenario keeps it without a time.
- If two hours name different EQs, the scenario keeps each EQ with its time.
- One authority never has the two sources. Otherwise, the data with a time hides the data without one.

### Bus-branch grids

These grids have their connections only in TP. The guide calls TP "Market Time Unit". Without TP, such master data has no connections, no tree by connections and no useful diagrams of the network.

| Option | Assessment |
|---|---|
| TP is only in scenarios | It agrees with the guide. It is sufficient if the grids come from deliveries |
| **An administrator gives TP the type "Structural" in this dataset (recommended for own bus-branch grids)** | One topology applies to all times. The type applies to all authorities, thus node-breaker grids need a different dataset |

With the second option, the import removes the time of TP. It also removes the link to SSH, because the master data has no SSH. A TP that a calculation made stays out of the master data.

## From a scenario back to the master data

A user finds an error in EQ during a study. Today, the user must repeat the correction in the master data, see [ADR 15](../adr/0015-keep-each-scenario-in-its-own-dataset.md#consequences). We propose the function "Propose for the master data":

1. It compares the structural data with the **first commit** of the scenario. It never uses the present master data for this. Thus data that the scenario [omitted](delivery-archive.md#import-of-the-master-data) is not a deletion.
2. A preview shows the changes. The user selects objects.
3. The service writes the changes into a new branch of the source, which starts at the recorded source commit. The user selects if this is a usual branch or a project.
4. The usual merge finds the conflicts with newer master data. The usual review applies.

The function never transfers operating data. If the source was a project, its branch is the target. If the source was a future grid, the user selects the project. If EQ came from a delivery, the function is not available: the authority must correct its model. The user needs the right "Edit" for the profile in the master data.

The opposite direction, newer master data into an existing scenario, stays absent. The page only tells that the source has a newer version.

## Calculations in master data

The two calculation modules need SSH. In CGMES 3.0, the limits also have only their normal values in EQ, and the values for the operation are in SSH. Thus power flows, outages and loadings are not possible in master data.

| Option | Advantage | Disadvantage |
|---|---|---|
| **A. Calculate in a scenario (recommended)** | It follows the rules. Each result has a period and a known origin. Several studies can use one project | One more step for the user |
| B. A reference SSH without a time in the master data | A power flow starts immediately | It is operating data, thus it breaks the rule. Nobody knows for which time it applies |
| C. Calculate SSH from normal values, only in the memory | No stored operating data | EQ has no power of a load. The values are invented |

For A, the page "Calculations" stays in the menu. It contains one sentence and the button "Make a scenario to calculate". An installation can keep a small scenario with typical hours as the origin of the operating data. A project then needs the button, a selection of this scenario, and the values for new equipment.

These functions operate in master data: SHACL for structural profiles, conflicts between projects, rules for the normal limits, and data for short circuits.

### Quality gates and validation

- A [quality gate](workflows-and-modules.md#quality-gates) tells to which type of dataset it applies: master data, scenario or both. "Ready for power flow" needs SSH, thus it can never pass in master data.
- Master data has one result for each authority. A scenario has one for each authority and time.
- A scenario gets copies of all gates, and uses only its own.
- Rules for projects have no effect in a scenario, and the page hides their trigger.

## Object Registry and mapping of time series

**Object Registry.** The profile is structural data as any other, and operates with the general functions. In Figure 9, it depends on ER. If its header names an ER that is not there, the context reports a missing model. The [archive concept](delivery-archive.md#references-and-the-object-registry) describes its use. The [external names](../design/external-names.md) contain similar facts. We propose to keep the two until a user has real data.

**Mapping of time series.** Users edit it in the master data, and a scenario gets a copy. The import of values operates only in a scenario. Two parts of the present concepts need a change:

- **Coverage.** The page counts objects that have a value, and these values are in SSH. In master data, it must count all objects of the type, without a sum of the power.
- **Missing hours.** Their template cannot come from the master data, because it has no SSH. It comes from a file, a delivery or a different scenario.

## Permissions

No new right is necessary. The [permissions](../design/login.md#permissions-for-scenarios) of the source continue to apply to a scenario. The type of a dataset is a rule for all users, also for an administrator. `main` of official master data stays protected, and `main` of a scenario stays open.

## Datasets that exist today

| Option | Assessment |
|---|---|
| Rename the graphs in place | Old commits, links and rows of the register contain the old names and never change. The risk is high |
| **New master data from the newest structural models (recommended)** | The old dataset keeps its complete history. Old exports stay repeatable |
| Keep all without a change | Possible for a limited time. The special code for projects must then stay |

An administrator starts the change for a dataset without a type:

1. The administrator gives the types to the profiles.
2. A preview shows for each authority and profile the graphs with their times. The newest one until today becomes `main`. A later one becomes a proposed project, and the user can refuse it.
3. The service makes the new master data and copies the schemas, rules and permissions. The old dataset gets the mark "without a type".
4. An open project moves as a branch with its changes, through the present [transfer](../design/projects.md#transfer-of-changes). A project with a conflict stays in the old dataset, and a list names it.
5. If necessary, the service makes a scenario from the operating data of a period.

A dataset with a recorded source is already a scenario. Its structural data keeps its times. Its projects stay readable, and the service rejects new ones.

When no dataset with projects contains times, the code for newer models and complete models can go away. Two parts of it must move into the import: `10` and `10.0` are equal, and blank nodes are equal if their contents are equal.

## Steps

The sizes are rough estimates: S is small, M is medium, L is large. The place in the sequence is in [Sequence of the next work](next-steps.md#g-master-data-and-scenarios).

| Step | Content | After it, the user can | Size | Needs |
|---|---|---|:-:|---|
| TY1 | Type of a dataset and of a profile, with the proposal. The pages show it. No new projects in a scenario | See if a dataset is master data or a scenario | M | – |
| TY2 | Master data without times: names, sequence of the versions, time in the export, files with the wrong type | Import a new EQ and see one history of the equipment | L | TY1 |
| TY3 | Scenario from typed master data, from a project and from a future grid. List of the objects without values | Calculate a project | M | TY2 |
| TY4 | Pages without a time in master data, demo with two datasets, and new text in the book | Learn the two types with the demo | M | TY3 |
| TY5 | "Propose for the master data" | Bring a correction back | M | TY3 |
| TY6 | Gates for each type, and coverage without operating data | Trust the status in the two types | S | TY1 |
| TY7 | Change of existing datasets. After it, removal of the special code for projects | Use the new rules with old data | M | TY2, TY3 |

TY1 is useful alone. TY2 needs a new decision that replaces parts of ADR 13 and ADR 27. The requirements for working data, scenarios and projects then need new revisions.

## Scenario or study?

The project owner asked if a scenario must get the name "study". There is no decision. This study uses "scenario".

We recommend "study" for the dataset. "Scenario time" stays, because it is a term of CIM. The variants of a study are its branches. The word "scenario" alone then has no second meaning in the product.

A count found 853 uses of the word for the dataset in 99 files. A further 700 uses are "scenario time".

| Option | Content | Cost |
|---|---|---|
| A | Keep "scenario" | None. A user can think that a scenario is one time |
| **B (recommended)** | "Study" in the web interface, book, glossary and all new names. API paths, the graph `cgmes:scenario` and the identifiers of items stay | Small to medium. About 31 texts in 8 files of the web interface, the documents, and an alias for saved links with `view=scenarios`. The code keeps the old word |
| C | B, and new API paths and values. The old ones operate for some releases | Medium. Clients must change |
| D | C, and a new graph name | Large. The history keeps the old name, thus the code reads two names forever. The graph also controls permissions |

The documents in `docs/studies` already use the word "study". With option B or C, their texts must use "concept". The folder can stay. The decision is cheapest before the workflows, the archive and the notebooks add new names.

## Open questions

| Number | Question | Recommendation |
|---|---|---|
| 1 | Scenario or study? | "Study", with [option B](#scenario-or-study) |
| 2 | Can the EQ of a delivered grid come from the delivery and not from the master data? Your rules for the archive and for the scenarios do not agree here | Yes, with [one source for each authority](#deliveries-with-an-eq-of-their-own) |
| 3 | Can a user propose a structural change of a scenario for the master data? | Yes, [with a preview](#from-a-scenario-back-to-the-master-data) |
| 4 | Is it correct that master data has no power flow, and that a project gets its power flow in a scenario? | Yes, [option A](#calculations-in-master-data) |
| 5 | Can an administrator give TP the type "Structural" for own bus-branch grids, although the guide calls it Market Time Unit? | Yes, for [such a dataset](#bus-branch-grids) |
| 6 | Which time does an export of changed master data get? | The time of the user, or the [time of the commit](#export) |
| 7 | Must the server know since when a late correction is true in reality? The guide describes this case (page 61). It is also Q7 of the [review list](../review.md#questions) | Not at first. The history shows only the time of the commit. A comment can contain the date |

## Proposed terms

These terms are not decided:

| Term | Meaning |
|---|---|
| master data | A dataset without times, with structural data and projects |
| type of a profile | Structural, Schedule or Market Time Unit |
| structural data | Data that describes the grid and not its operation at one time |
| operating data | Data of the types Schedule and Market Time Unit |

## Not tested

- A scenario from an EQ without a time, and the import of an SSH into it
- The proposal of a type from the schema
- The effect on grids in CGMES 2.4.15. Their limits can be in a different profile
- The sizes of the steps, and the number of tests that contain times in graph names

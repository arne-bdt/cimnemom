# Plan

Each step starts with its [scenarios](scenarios.md) and ends with pages that the project owner can use. Then the owner decides about the next step. Each step tells what it deletes. One step in three only makes the system smaller.

## Step 1: the trial

The trial has two parts, with a stop after each one.

**Part A: Ada and Ben.** One small study, with import, edit, preview, conflict, undo and restart. It has two simple pages: the objects of the study, and the unsaved change with its preview. It uses the small core and the component `supply`. Scenarios 1, 2, 3 and 5.

At the same time, we measure the large import only in `core/store`, without pages.

Part A is complete. Its tests contain the scenarios 1, 2, 3 and 5. The [stop rule](#the-stop-rule) tells the result.

**Part B: many people and much data.** It adds the large import from files, permissions with the secret profile, an overview, a list with search, the history and the broken test component. Scenarios 4, 7 to 12, and 6 with full models only. In scenario 4, a job of the test component makes the result.

**Not in the trial.** Projects, the export of difference models, Keycloak, other components. The trial reads difference models, because the large measurement needs them. A test login supplies Ada, Ben and Carla.

### The measure

The large data has 35 copies of the public RealGrid of ENTSO-E in CGMES 3.0, with EQ, SSH and TP for 24 hours. One copy has 118 MB as CIMXML, of which EQ has 81 MB. The last hour is a full model, and the other 23 hours are difference models. Approximately 16,000 values of SSH change in each hour. The first system used the same data. We never publish this grid, and the files stay outside the repository.

| Measure on 12 threads | First system | Target | Stop |
|---|---|---|---|
| Import of everything, **saved** | 5.0 to 5.6 min | 2 min | more than 3 min |
| One grid with 24 hours, saved | 11.3 to 11.6 s | 6 s | more than 12 s |
| One EQ file of 808 MB | 124 s | 60 s | more than 124 s |
| Search for a name in 35 grids | 16.7 s | 0.5 s | more than 3 s |
| List of 50 objects | 35 to 45 ms | 50 ms | more than 200 ms |
| 300 users, save, 95 % of the requests | 24 to 31 s | 1 s | more than 3 s |
| Make a study | 0.2 s as a prototype | 0.5 s | more than 2 s |
| Restart until the first page | 34 to 39 s | 10 s | more than 40 s |

The target of 2 minutes is realistic. A prototype of the first system saved the same quantity of data in 57 to 103 s on 12 threads.

### The large measurement of part A

It examines only `core/store` and the reader of CIMXML, without pages, checks and HTTP. The computer has 6 cores with 12 threads, and other programs used it at the same time. [measure.py](../tools/measure/measure.py) repeats it.

| Measure | Result | Runs |
|---|---|---|
| Import of everything, saved | 51 s to 95 s, with a median of 63 s. Java needed 490 s to 560 s of processor time | 7 |
| One grid with 24 hours, saved | 4.0 s to 5.0 s in a new process | 3 |
| One EQ file of 797 MB | 27 s to 31 s | 3 |
| Make a study from it | 0.1 s, and 0.2 s to 0.3 s for the first one | 5 |
| Start of the store and the first value | 0.7 s to 1.1 s, and 1.7 s to 2.1 s without the files in the memory of the operating system | 5 and 3 |
| SPARQL query of one grid and one hour | 0.1 s to 0.4 s, and 1.0 s to 1.7 s for the first one | 8 |
| Memory for Java | 2 GB are sufficient (77 s), and 3 GB make the import as fast as 8 GB | 1 |
| Disk | 0.8 GB in the database and 2.5 GB of files, in 10 mapped files | 7 |

These cases have no old value:

| Case | Result | Runs |
|---|---|---|
| 24 full models for each grid | 120 s, and 5.6 s to 7.5 s for one grid. The saved data is the same as with differences | 1 and 3 |
| The difference from the last hour becomes larger with each hour | 70 s | 1 |
| 20 % of the values of SSH change in each hour | 81 s, 1.2 GB in the database | 1 |
| 100 % of the values change | 298 s, 2.2 GB in the database and 6.1 GB of files | 1 |
| 70,000 small versions of one week | 46 s to 51 s to write them, 3 s for the save, one mapped file | 2 |
| 3,650 daily versions of one EQ with 1,000 changes each | 45 s, 0.26 GB in the database | 1 |
| All files of the store are lost | First value after 1.5 s. One thread needs 37 s to 52 s to open all grids of one hour again | 3 |

Six grids needed 80 s with one thread, 19 s with four and 9.6 s with twelve. After these runs, the reader changed. Then six grids needed 10.4 s to 10.8 s, one grid 3.8 s to 4.0 s, and the EQ file 21 s to 22 s. Nobody repeated the import of 35 grids with the new reader. Nobody measured 64 cores, 35 grids with an EQ of 250 MB, or a week in quarter hours with real data. They need a larger computer.

The file `tools/budget.json` contains the maximum sizes, for example 8,000 lines of Java in the core.

### The stop rule

After each part, we stop and examine the design again if one of these points is true:

1. A value is in the column "Stop", and the measurement shows no clear correction.
2. A scenario needs a new basic concept or an exception from the [rules](rules.md).
3. The core contains a special case for the component `supply`, or for a profile.
4. The secret profile appears in one answer.
5. The project owner does not understand a page without an explanation.
6. The core needs more than its budget.

**The result after part A:**

| Point | Result |
|---|---|
| 1 | No measured value is in the column "Stop". Search, the list of 50 objects and 300 users have no measurement, because they belong to part B |
| 2 | The four scenarios need no new basic concept and no exception |
| 3 | The core contains no name of a component and of a profile. Two places know names of CIM: the symbols of the pages, and the name of an object |
| 4 | Not examined. Part A has no permissions. Only the filter and its test exist |
| 5 | Open. Only the project owner can answer this |
| 6 | The Java core uses approximately 70 % of its budget, and the pages use 40 %. Part B has approximately 2,300 lines of Java. This is sufficient only if it stays small |

If only the writing into the database is too slow, we change the storage of the bytes. We do not show data before it is saved.

### What we copy

The source is `backup/src`. "Clean" tells what we delete or change.

| Part of the trial | Copy | Clean |
|---|---|---|
| Graphs in files | `PackedGraph`, `GraphPacker`, `NodePool`, `GraphFiles`, `LazyGraph` | No global objects. No filters by name |
| Similar graphs | `GraphContent`, `BaseGraphs`, `GraphSeries`, `Replacement` | The caller tells which graphs are similar. No pattern for times |
| Parallel work | `OrderedTasks`, `GraphTasks` | No background queue |
| Merge | `Merge` as the frame, the three-way comparison of `Transfer`, `EqualValues` | One function without HTTP. No search for a common base |
| Queries | `Parameters`, `SparqlQuery`, `UnionGraph`, `WatchedExecutor` | A filter for subjects in `UnionGraph`. No accounting of memory |
| Corrections for Jena | The classes in the [list](../backup/docs/jena-workarounds.md) | Own package. Only if a query of the trial needs them |
| CIMXML | `CimXml`, `FileReading`, `HeaderReader`, `GraphComparison`, `Schemas`, `ProfileCatalog` | Split `CimXml` into header, read and write. Read directly into the packed form |
| Permissions | The idea of `ViewDataset` and `DeniedGraph` | Work with parts, not with patterns of names |
| Server | `Archives`, `BodyLimits`, `EventClients`, `Range` | Few settings |
| Pages | `src/ui/packages/cim`, `units.js`, `names.js`, `table.js`, `FormField.svelte`, `text.test.js` | All sentences in the catalogue of texts |
| Tests | The tests of these classes, `CutConnection`, `RandomImportsTest`, `load-test.py` | Only for functions that exist |

We do not copy `StoreClient`, `SaveQueue`, `UnsavedContents`, the model register, the package `context` or `Transfer` as a class.

## The order of growth

| Step | Content | Scenarios | Copy from `backup` |
|---|---|---|---|
| 2. Projects | Target date, agreement, the grid at a later date, a correction from a study | 13, 14, 15 | The tests of `ProjectTest` and `FutureGrids` |
| 3. Exchange | Export of difference models, boundaries, common data, receivers | 6 | The rules of `Exporter` and `ModelExport`, `ExportTest` |
| 4. Administration | Profiles, permissions, login with OpenID Connect, backup of the database, a shorter history of a study | 8, 16 without the migration | `LoginConfiguration`, `cimnemom-realm.json`, `backup-test.sh` |
| 5. First demo | The new system replaces the first one in the demo. We write the page of the book about cimnemom again, short and with the same address. Then nothing needs the folder `backup`, and we can delete it | all before | The ReliCapGrid data |

### Ideas for the later steps

These ideas are not in the code. Each step examines its ideas again before it uses them.

**Part B**

- One permission tells who, where (master data, projects or studies), authority, profile, and what: read, create, change, delete, agree. All other rights include "read".
- A component has own users, for example one for each workflow. Work for a person can do only what both can do.
- The interface gets jobs, which the test component needs for a result. A version then tells its `inputs`, which are the versions that the calculation used. The master data refuses such a version. A component keeps its own data in its own schema.
- A job can prepare an unsaved change for the person who started it. Thus no component needs an own state for proposals.
- Derived data belongs to a version, for example the sums of the overview. The system adds it after the permission filter.
- SPARQL is only for reading, with limits for the time and the size of the answer.
- The preview of an import names the edits that the file replaces.

**Step 2**

- Each entry of a project also contains its base. If the version and the base are equal, the project does not change this part. An entry without a version means "the project deletes this part".
- "Take" merges a different grid into the project, and this grid becomes the new base. "Complete" merges the difference between the base and the agreed version into the master data. The grid at a later date is the same as "complete" for each project in the sequence of the dates, but never saved.
- If two projects change the same value, the later one takes the grid at its date. Its author sees the conflict and decides.
- A study keeps its origin. A correction can thus go to the project that contains the object.
- The merge refuses two grids with different versions of a schema, and names the project.
- A review needs no own concept. A person with "agree" for all parts of a project puts it into the grid, and the checks then run again.

**Step 3**

- An export is a job. The identifier of a new model comes from its version, dependencies, time, kind and the model that it supersedes. If the newest sent model already has this content, the export sends it again.
- A difference model replaces the data with "its named model plus the difference". If the named model is absent, the message asks for a full model.

**Step 4**

- Jobs and their files stay after a restart.
- To shorten the history of a study, the present state becomes the first one. The master data and projects never lose their history.
- Code that needs much memory, or that we do not trust, operates in its own process. A key for each job gives it the same grids through HTTP.

## Components

A component returns only if the project owner asks for it. Possible ones are: power flow, rules, exchange in CGMES 2.4.15, diagrams, map, migration, workflow, archive, time series, moves, notebooks, add-ins and an assistant. This list is not an order.

If a component needs more than the [interface for components](architecture.md#the-interface-for-components), we examine the interface first. We do not add special cases.

## Open risks

We test the first two on paper after step 2, before a component depends on them.

- **New version of a profile with open projects.** Our idea: the same function migrates the version and the base of each entry. Today and each project migrate in their own saves, and the merge refuses to mix old and new schemas. We use one real difference between two versions of a profile.
- **Objects that move to a different authority.** An open project or the next delivery can change the object at its old place. The merge then shows a conflict without a good answer. Our idea: for such a conflict, the merge also looks in the other parts of the same profile.
- **CGMES 2.4.15.** The converter needs the original EQ of earlier days and reads no difference models. Its component must thus store the original files and make full models first.
- **Real deliveries.** Nobody measured how similar the hours of a real day are. The use of memory depends on this.

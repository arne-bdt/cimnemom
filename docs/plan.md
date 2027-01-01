# Plan

Each step starts with its [scenarios](scenarios.md) and ends with pages that the project owner can use. Then the owner decides about the next step. A step that makes the system smaller is a success.

## Step 1: the trial

**Content.** `core/api`, `core/store`, `core/grid`, `core/exchange`, `core/server` and a first `core/ui`, and the component `supply`. The pages are an overview, a list, an object, the unsaved change with its preview, and the history. There are studies with periods, but no projects. A test login supplies Ada, Ben and Carla.

**Not in the trial.** Projects, the export of difference models, Keycloak, other components. The trial reads difference models, because the large measurement needs them.

**Sequence.**

1. `core/store` with its tests, and immediately the large measurement without CIM pages.
2. `core/exchange` and `core/grid` with the permissions, and the measurement again with files.
3. `core/server`, the component `supply` and the test of the isolation.
4. The pages.

**Scenarios.** 1 to 5, 7 to 12, and 6 with full models only.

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
| Java code of `core`, without tests | approximately 60,000 lines in the complete system | 8,000 lines | more than 12,000 lines |

The target of 2 minutes is realistic. A prototype of the first system saved the same quantity of data in 57 to 103 s on 12 threads.

These cases have no old value. The trial measures them and reports them:

- 24 full models for each grid in place of differences
- changes of 20 % and 100 % of the values in each hour
- 35 grids with an EQ of 250 MB, and a week in quarter hours. They need a larger computer
- the same import with 64 cores

### The stop rule

After the trial, we stop and examine the design again if one of these points is true:

1. A value is in the column "Stop", and the measurement shows no clear correction.
2. A scenario needs a new basic concept or an exception from the [rules](rules.md).
3. The core contains a special case for the component `supply`, or for a profile.
4. The secret profile appears in one answer.
5. The project owner does not understand a page without an explanation.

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
| 4. Administration | Profiles, permissions, login with OpenID Connect, backup of the database | 8, 16 without the migration | `LoginConfiguration`, `cimnemom-realm.json`, `backup-test.sh` |
| 5. First demo | The new system replaces the first one in the demo and in the book | all before | The ReliCapGrid data |

## Components

A component returns only if the project owner asks for it. This is our proposal for the sequence, one at a time:

| Component | Copy | Clean |
|---|---|---|
| `powerflow` | `NmmTripleStore`, `NmmNetworks`, `WarmNetworks`, `Outages`, the Sparlectra module | Replace `NmmClient`. PowSyBl and Sparlectra are own processes |
| `rules` (SHACL) | `ShapePatterns`, parts of `Validations` | One set of rules uses several threads |
| `cgmes-2.4.15` | It uses the [converter](../components/converter/README.md) as a library | – |
| `diagrams`, `map` | `src/ui/packages` | Texts |
| `migration` | – | – |
| `workflow` | `Progress`, parts of `Runs` and `Worker` | A step is a job. No other states |
| `archive`, `time-series`, `moves`, `notebooks`, `add-ins`, `assistant` | To decide with the owner | – |

If the second or third component needs more than the [interface for components](architecture.md#how-a-component-joins), we stop and examine the interface. We do not add special cases.

## Later needs

No need below requires a new basic concept:

| Need | Way |
|---|---|
| CGMES 2.4.15 | `reads` recognises the files. A job converts them and starts the import. A second job exports |
| Rules with SHACL | A check, and a job for complete reports |
| Power flow | A job that reads a study and saves results with `madeFrom` |
| Workflow | It starts jobs by name with its own user, and its steps give the keys |
| Archive of deliveries | Original files in own tables. "Make a study" starts the import |
| Time series | A job that calculates SSH and saves it with periods |
| Moves between authorities | One draft that changes two parts |
| Diagrams, map, notebooks | Pages with queries. Only own texts and positions in own tables |
| Assistant, add-ins | Programs with an own user. They read, start jobs and prepare drafts of their own |
| New profile versions | One draft that replaces schemas and data |

**The most difficult need is the migration with open projects.** Our proposal: each open project first takes the grid of today. Then the same function migrates today and the projects. The migrated state of today becomes their new base, and the next merge is correct again. After step 2, we test this on paper before we depend on it. We use one real difference between two versions of a profile.

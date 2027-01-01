# Concept: New Profile Versions and Migration

Date: 2026-12-28

This document describes how cimnemom can change its data to new versions of the profiles. An agent wrote it. It is not a specification, and nothing of it is in the code.

**For later.** The project owner decided on 2026-12-31 that there is no migration for now, because nobody uses the NMM yet. But the profiles will change, and the system must support this later. Thus this concept stays valid. It applies to the two types of datasets, and the section [Master data and studies](#master-data-and-studies) contains the differences.

- **Facts** about the present state name a file.
- **Decisions of the project owner** are only in the [next table](#decisions-of-the-project-owner).
- All other content is a **proposal**. The [open questions](#open-questions) need an answer of the project owner.

## Summary of the proposal

1. The service compares two versions of a schema and shows the effect on the real data.
2. A **migration package** contains the new versions, a table of renamed names, further steps and two rule sets.
3. A person tries the package in a temporary branch and sees all changes. Then a person approves it.
4. After the **activation**, a branch with old versions is only readable. When somebody loads it, the package runs and makes one commit.
5. If a rule set does not conform, nothing changes. The data stays readable in the old version.
6. Incorrect old data has two ways: a correction step in the package, or a **correction branch** for work by hand.
7. Old commits never change. Each one keeps its own schemas.
8. The conversion between CGMES 2.4.15 and 3.0 stays a [separate function](frames-and-conversion.md).

## Decisions of the project owner

These decisions are of 2026-12-28:

| Topic | Decision |
|---|---|
| Valid versions | Usually, only the new versions apply from the moment of the change |
| Time of the migration | It runs when somebody loads data with old versions, before anybody can work with the data |
| Result | A new commit |
| Script | It is optional and stored |
| Rules after the migration | A package usually contains a set of SHACL rules. The result must conform to them, or the migration rolls back |
| Rules before the migration | A package can also contain a rule set for the preconditions. It runs before the migration |
| Failure | The data stays readable in the old version |
| Incorrect old data | Two ways: a correction step in the package, and a correction branch where permitted users correct the data by hand. For all others, the data stays only readable |
| Form | Many migrations need only SPARQL. Some need more than one step with SPARQL and Java programs |
| Interface | Possibly the same as, or similar to, the interface of the calculation modules |

## Present state

| Fact | Source |
|---|---|
| A dataset contains one version of each schema, in graphs such as `cgmes:schema:EQ` | [ADR 12](../adr/0012-keep-the-schemas-in-the-datasets.md) |
| ADR 12 already describes a migration as one commit with schemas, headers and models | The same |
| The service rejects a new schema if working data uses a profile that would then be missing. It compares only the IRI of the profile | `requireProfiles` in `src/nmm/java/io/github/arnebdt/cimnemom/nmm/model/CimXml.java` |
| It does not compare the names in the schema with the names in the data | The same |
| Each version of a dataset uses its own schemas for reading | `src/nmm/java/io/github/arnebdt/cimnemom/nmm/cache/SchemaCache.java` |
| Names of graphs contain the keyword of a profile, and no version | `src/nmm/java/io/github/arnebdt/cimnemom/nmm/model/Part.java` |
| `load` is a function of the store. The store does not know CIM | [Loaded branches](../design/versions.md#loaded-branches) |
| One SPARQL update has a time limit of 60 seconds by default | `src/store/java/io/github/arnebdt/cimnemom/store/StoreSettings.java` |
| The analysis of shapes already finds names that no schema contains. A second function does this for queries | `ProfileCatalog.java`, [vocabulary check](../design/validation.md) |

**One gap exists today.** A publisher can change a schema and keep the same `owl:versionIRI`. The service then accepts the schema without a message, also if data uses a deleted name. The [test](#test-with-real-versions) shows that publishers do this.

## Compare two versions

The comparison reads classes, properties and enumeration values from the two RDFS files. A set comparison finds new and deleted names completely. A changed name is only a guess.

| Difference | How the service finds it | Usual effect |
|---|---|---|
| New name | Set comparison | None, but see "now mandatory" |
| Deleted name | Set comparison | The statements need a new home, or they disappear |
| New namespace | The same local name in a different namespace | Mechanical, but it changes almost all statements |
| Probably renamed | Similar name, text, class, datatype and members | A person examines each proposal |
| Moved to a parent class | The same end of the name, and the new class is a parent | As a renamed name |
| Moved to a different profile | The same name in a different schema | The statement moves to a different graph. Other permissions then apply |
| Cardinality | `cims:multiplicity` | "Now mandatory" needs new values |
| Datatype, class of a link, unit | `cims:dataType`, `rdfs:range`, constant unit | A calculation is possibly necessary |
| Abstract or concrete | Stereotype | Objects of an abstract class need a different class |
| Changed definition | Text comparison | Only a person can see if the meaning changed |

The service calculates a hash value of the normalized content of each schema. Thus it finds a change behind the same version IRI.

We recommend an own comparison. It knows the CIM words for cardinality, units and use, and it can count statements. The alternative is a general tool, for example [ROBOT](https://robot.obolibrary.org/diff). It compares OWL ontologies, and its page describes no search for renamed names.

### Effect on everything that uses names

The page shows for each difference the number of affected statements, for each authority and profile. It also examines these parts:

| Part | Effect | Reaction |
|---|---|---|
| Shapes | A rule for a deleted name finds nothing and gives no error | The package brings new shapes. For own shapes, the service lists the unknown names |
| Rule sets | A disabled shape can have a new IRI. Then the shape is active again | List the IRIs that the new shapes do not contain |
| Mapping of time series (TSM) | A target contains the IRI of a property. A new unit makes the factor incorrect | The table of renamed names also applies here. A changed unit or sign needs a decision |
| Permissions, [choices for the profiles](../design/studies.md#choices-for-the-profiles), internal profiles | They use the keyword of a profile | No effect until a keyword changes. Then the page lists the entries |
| Settings of the users | `columns` contains the selected properties | Ignore unknown names, and use the table for the others |
| Workflows | A definition contains SPARQL updates, rule sets and profiles. After a rename, an update can change nothing and give no error | Examine each definition with the vocabulary check. A workflow with an unknown name does not start, and the page names the step |
| Modules and packages of the web interface | A data contract names versions, and a package contract names classes and properties. A module function also names its profiles | Tell which module or function does not support the new versions |
| Projects and open branches | They contain old names | See [Branches](#branches-merges-and-projects) |
| Queries | The service does not store queries today. It does not know the queries in other programs | Supply the table as a file, and use the vocabulary check. It can also examine the queries of notebooks later |

## Test with real versions

We compared official files with a script. No product code took part.

- Profiles: [ENTSO-E library](https://github.com/entsoe/application-profiles-library), tags `ncp-2.4.2`, `ncp-2.5.0`, `cgmes2.4` and `cgmes3.0`.
- Data: [ReliCapGrid](https://github.com/entsoe/ReliCapGrid), tag `cgmes-3.0_ncp-2.4_tc-1.1`, license CC BY-SA 4.0. The branch `cgmes-3.0_ncp-2.5_tc-2.1` contains the same grids after the work of ENTSO-E. Thus we could compare our result with the official one.
- CGMES 2.4.15 data: the small test grid of ENTSO-E with 130,767 statements.

| Count | Network codes 2.4.2 to 2.5.0 | CGMES 2.4.15 to 3.0 |
|---|--:|--:|
| Classes before / after | 624 / 730 | 482 / 525 |
| Classes deleted / new | 12 / 118 | 16 / 59 |
| Properties before / after | 1,235 / 1,710 | 3,324 / 3,387 |
| Properties deleted / new | 45 / 520 | 155 / 218 |
| Enumeration values deleted / new | 5 / 60 | 19 / 331 |
| Changed cardinality, of them now mandatory | 5, 2 | 72, 53 |
| Names in a new namespace | 1 | 3,969 |
| Proposed renames: classes / properties | 3 / 28 | 8 / 55 |

The counts contain all profiles together, after the change of the namespace. If more than one profile contains a property, the script compared the cardinality of the first one. "Deleted" and "new" do not contain the proposed renames.

**Lessons from the network codes:**

- Only 7 of 18 profiles have a new version IRI. The other 11 files also changed. Usually, this is only text. But the schedule for the steady state hypothesis made one class abstract with the same version IRI.
- The data uses 30 deleted names. The comparison found all of them, but it proposed the right new name for only 7. `AreaDispatchableUnit` became `AreaReserveResource`, and the names and texts are too different for the script. **Thus a person must complete the table.** The page shows the best candidates also below the limit.
- One proposal was correct in the schema, but ENTSO-E deleted these four values in its own data. Only an expert knows this.

### Test of a small migration

One SPARQL update with five operations changed the 54 network code files with 14,938 statements. Apache Jena 6.4.0 needed 0.3 s.

| Result | Value |
|---|---|
| Deleted names in the data before / after | 30 / 0 |
| Files with an official new version in which objects changed | 5 |
| New statements in these files | 45 |
| Of them equal to the official files | 41 |
| The other four | The values that ENTSO-E deleted |

The simple [SHACL shapes](https://github.com/entsoe/application-profiles-library) of the new version found more. Three schedules had no `interpolationKind`. This property was mandatory before, and ENTSO-E also added it in the new files. No comparison of schemas finds such an error. Thus the check must use the shapes, and it must compare the results before and after.

**The test also found an error in our script.** The rule for the version IRI had no limit to a profile. It changed ten statements in a file with reference data that lists versions. A preview shows this. The proposal below prevents it with a limit for each step.

## The migration package

A package is a ZIP archive. After its approval, nobody can change it. A correction is a new version.

| Part | Content |
|---|---|
| Manifest | Name, version, title, author, license, and the steps |
| From, to | For each profile: version IRI, `owl:versionInfo` and hash value |
| Schemas and shapes | The new files. For an [old import](#imports-with-an-old-version), also the old schemas |
| Table of names | Old name, new name, the kind of the name, and possibly a new profile |
| Steps | In sequence. Each step names its profiles. A step with `"correction": true` corrects old data and comes before the others |
| Rule set `before` | Optional. The preconditions, in the names of the old version |
| Rule set `after` | The rules for the result, in the names of the new version. Without it, the approval page shows a warning |
| Tests | Small data before and the expected data after |
| Losses | Each deleted name with the reason |

```json
{
  "format": 1, "name": "ncp-2.4-to-2.5", "version": "1.0.0",
  "from": [{"profile": "ER", "versionIRI": "https://ap-voc.cim4.eu/EquipmentReliability/2.4"}],
  "to": [{"profile": "ER", "versionIRI": "https://ap-voc.cim4.eu/EquipmentReliability/2.5"}],
  "steps": [
    {"id": "intervals", "type": "SPARQL", "correction": true, "profiles": ["SHS"], "file": "intervals.ru"},
    {"id": "names", "type": "NAMES", "file": "names.csv"},
    {"id": "identifiers", "type": "SPARQL", "profiles": ["OR"], "file": "identifiers.ru"},
    {"id": "ramps", "type": "MODULE", "profiles": ["ER"], "task": "example-module/ADD_RAMPS"}
  ],
  "before": {"file": "preconditions.ttl", "severity": "VIOLATION"},
  "after": {"file": "result.ttl", "severity": "VIOLATION"}
}
```

The example omits the hash values.

### Three types of steps

| Type | For | How it operates |
|---|---|---|
| `NAMES` | Renamed names and namespaces, and properties that move to a different profile | The service applies the table to each graph. It also shows the equal SPARQL text |
| `SPARQL` | New structures, default values, calculations | One update runs on one model at a time. The default graph is this model. With `"scope": "context"`, it sees all models with their graph names |
| `MODULE` | Java and all other programs | The module gets a [task](workflows-and-modules.md#modules) with a key and a temporary branch, as for a calculation |

The table is separate from SPARQL because the service can also apply it to TSM and to settings. It cannot reliably read a rename from a SPARQL text.

The **cut of a large profile** into smaller ones is also a migration package. Its table names the new profile of each property. Thus it applies to branches, projects and old studies. The [move of objects](frames-and-conversion.md#the-smallest-useful-function-move-objects) to a different authority is not a migration. The two use the same internal function.

The service itself changes the schemas, the version IRIs in the information about the data, and the links between the models. A step cannot forget them.

- **Links are critical.** A result such as SV names the exact commit of its inputs. After a migration, all inputs have a new commit. Without a correction, the context then leaves out all old results. The [copy for a study](../design/studies.md#copy-of-the-data) already solves the same problem. We use this method again.
- **Exchanged models stay in the register.** The next export makes a new model with the new profile. A difference from a model with old versions is not possible, thus this export contains a full model.

| Alternative for Java programs | Advantage | Disadvantage |
|---|---|---|
| **External module (recommended)** | It uses the decision of [ADR 28](../adr/0028-connect-calculation-modules-through-http.md). Each language is possible | The operator starts one more program for a complex migration |
| JAR file in the package | Easy to distribute | Uploaded code operates in the service with all its rights. An error can stop the service |

A module needs two additions to its present key: a SPARQL update in its temporary branch, and a limit to the named profiles. The concept for modules contains both.

### Where the packages are

| Alternative | Advantage | Disadvantage |
|---|---|---|
| **Table of the NMM service (recommended)** | One package applies to all datasets, also to unloaded ones. The backup contains it | A copied dataset does not contain its package. Thus the commit names the package and its hash value |
| Graph in each dataset | It has versions | Each old dataset first needs a change before it can migrate |

## Trial and approval

**Trial.** The service makes a temporary branch from a selected branch and runs the complete package, with its two rule sets. The preview shows:

- changed, deleted and new statements for each profile and step
- examples of objects before and after
- the reports of the two rule sets
- names that the new schemas do not contain. This number must be zero, or the package names them as losses
- the duration and the size

The user can use the temporary branch with all pages. The trial does not change saved data.

**Approval.** The right "Configure" is necessary to write a package. Its steps later change data without the permissions of the user who loads the branch. Thus a person with the right "Approve", and with permissions for all profiles of the steps, must approve it. The rule for [own changes](../design/login.md#approval-of-own-changes) also applies here: a person can approve the own package only with `approveOwn`. By default, a model manager has this permission. Thus a small operator needs only one person with the two roles. Without a login, no approval is necessary.

The approval applies to exactly this version of the package. A later run on a protected branch needs no new approval. The commit names the package, its author, the person who approved it, and the user who loaded the branch.

## When a migration runs

The activation sets the **active versions** for the installation.

| Data | Reaction after the activation |
|---|---|
| Unloaded branch | Nothing. The package runs at the next load, and the page shows the progress |
| Branch that is loaded already | It becomes read-only, and the package runs. `main` is first |
| Master data | `main` first, then the projects. See [Branches](#branches-merges-and-projects) |
| Study | Each study migrates alone, independent of its master data. A study that nobody loads stays old |
| New study from an old commit or tag | The package runs as the last part of the copy |
| Data with times from a [different study](../design/studies.md#data-with-times-from-a-different-study) | The package also runs on the copied data, if the other study is old |
| Restored backup | As each other branch |
| On request | An administrator can start it for selected datasets, for example at night |

| Alternative | Advantage | Disadvantage |
|---|---|---|
| **At load (decision of the owner)** | No work for data that nobody uses. All data that users change has one version | The first user waits. A failure occurs possibly months later, when nobody knows the package |
| All data at the activation | Failures are visible immediately | Long duration, and many old studies change without a need |
| Translation of names for each query | No commit | It cannot handle new structures. Each query becomes slower. Two versions stay for ever |

We reduce the disadvantage of the first way: the activation page first tries the package on all loaded branches. It also lists the versions of all unloaded datasets.

### Read-only in the old version

There is only one state for data that is not migrated: **read-only in the old version**. It applies before a migration, after a failure, and if no package exists. The NMM service compares the hash values of the schemas with the active versions.

- **Reads** operate with the old names. Each page shows a notice, and each answer has a header with the old versions.
- **Writes** through the name of the branch get the status 409 with the code `needs_migration`. This includes temporary branches, thus also calculations.
- The store does not know this rule, because it does not know CIM. Thus a client must not write directly into the store.

**Data without a package.** The script is optional. If no deleted or changed name occurs in the data, the service adopts the new schemas with one commit. If such names occur, the branch stays read-only, and the page names the missing package.

### One run

1. The service gets a lock in the database for the branch. It compares the versions again. If they are already active, the run ends without an error.
2. It notes the newest commit. The branch is read-only.
3. The **correction steps** run in a temporary branch, with the old schemas.
4. The rule set `before` examines the corrected data. If it does not conform, the run stops.
5. The other steps run. The service changes the schemas, the headers and the links.
6. The rule set `after` examines the result. If it does not conform, the run stops.
7. One merge puts the result into the branch as one commit. The clients get a message.

The correction comes before the preconditions. Otherwise, the validation would stop the step that corrects the error. A correction step must change nothing if the data is already correct.

**Which results stop a run?** By default, each result of the severity "Violation" stops it, also for an error that was in the data before. A warning goes into the report. A package can name a different lowest severity. The rule sets can use the severities of a [quality gate](workflows-and-modules.md#quality-gates).

Real grids often contain old errors. Thus we propose one exception: a package can contain `"onlyNew": true` for the rule set `after`. Then only new results stop the run, as in the present [rule sets](../design/validation.md#rule-sets). The approval page shows this exception clearly. The project owner did not decide it.

**After a stop**, the temporary branch disappears, and no commit exists. The data is unchanged and read-only in the old version. The report names the step, the rules and the objects. After a restart of a server, the run starts again from its beginning.

### Correction branch

A correction step is the best way if a script can correct the error in all datasets. For all other errors, a user corrects the data by hand:

1. A user opens a correction branch from the report. It starts at the newest commit of the branch and keeps the old schemas.
2. Users with the usual permissions change the data there. It is the only branch that accepts writes in the old version.
3. "Try the migration" runs the complete package on the correction branch, as a trial. The user corrects the data until the two rule sets conform.
4. The correction branch goes back into its source with a usual merge. An official branch needs the usual [review](../design/reviews.md). This merge is the only write that the source accepts.
5. The service then immediately starts the migration of the source.

The source is read-only, thus no other change can cause a conflict. The correction and the migration stay two separate commits, and the history shows what a person changed.

**Proposal for the right:** the right "Approve" opens a correction branch, and the right "Edit" is sufficient to change data in it. An alternative is "Configure". But this role usually cannot change data and does not know it.

### Way back

- **Before new work:** an administrator activates the previous versions and reverts the migration commit. A revert alone is not sufficient, because the migration then starts again.
- **After new work:** the revert can have conflicts. A corrected package that goes forward is usually better.
- **Losses:** a package has no automatic reverse. Deleted values are still in the old commits.

## Activation during work

**Unsaved work.** Temporary branches are only in memory. A notice tells the time of the activation to all users. At this time, the service saves the remaining work as usual branches, with the name of the user. Then the rules for [branches](#branches-merges-and-projects) apply.

**Workflows.** These rules prevent a failure that looks like an error in the data:

- An activation first waits for active [runs](workflows-and-modules.md), and no new run starts. At a time that the administrator selects, it stops the other runs with the reason "New profile versions".
- If a target needs a migration, a step waits for its end. The code `needs_migration` is not a failure of the step. If the migration fails, the step fails with the link to the report.
- The step that copies the master data into a study ends only after the migration of the copy.

**More than one server.** The database contains the activation, and each [scenario server](size-and-scenario-servers.md) reads it each second:

1. Each server makes its branches read-only, saves its own unsaved work, and records this in the database.
2. When all active servers did this, one server gets the lock and migrates. The others see that the versions are active and do nothing.
3. All servers read the new commit and permit writes again.

A server that gives no sign of life for one minute (assumption) does not count. Its unsaved work is lost, as after each failure. If it operates again, it reads the active versions first. [Drafts](size-and-scenario-servers.md#failure-and-unsaved-work) in the database would make step 1 simpler and safer.

## Branches, merges and projects

Two branches with different versions cannot merge. The service rejects this with a clear text. But the simple solution, a separate migration of each branch, causes **false conflicts**:

1. The common commit contains `old = 5`.
2. `main` migrates to `new = 5`.
3. A branch changed the value to `old = 7`, and migrates to `new = 7`.
4. The merge compares with the common commit. Both sides added a different value for `new`. This is a conflict, although only one person changed the value.

This follows from the rules of the [three-way merge](../design/versions.md#three-way-merge). We did not run it.

| Alternative | Advantage | Disadvantage |
|---|---|---|
| **Migrate the branch together with an update from its parent (recommended)** | The merge compares only the changes of the user. The [update of a project](../design/projects.md#update-of-a-project) already makes such commits | The branch gets the newest data of the parent |
| Migrate each branch separately | Simple | False conflicts for each edited property with a new name |
| Close all branches before the activation | No special case | Not possible for projects that run for months |

The recommended way uses three migrated states: the common commit, the parent and the branch. The service calculates the merge from them. The result becomes a commit after the migration commit of the parent. Correction steps and rule sets also apply to these states. If the common commit does not satisfy the preconditions, the service migrates the branch alone and tells the user about possible false conflicts.

```mermaid
gitGraph
  commit id: "common"
  branch project
  commit id: "edit"
  checkout main
  commit id: "new data"
  commit id: "migration"
  checkout project
  merge main id: "migrated edit"
```

The parent always migrates first. Real conflicts appear in the usual form, and the user decides. Until then, the branch is only readable. An agreement of a project stays valid if there was no decision, as today. Only master data has projects. A study has no parent, and its own branches follow the same rules.

## Master data and studies

A dataset is [master data or a study](../design/studies.md#type-of-a-dataset), and its type never changes. The package is the same for the two types. A step runs only on the profiles that the dataset contains. Thus a package for SSH has no step to do in master data.

| Subject | Master data | Study |
|---|---|---|
| Names of graphs | No time. One graph for each authority and profile | Data without a time and data with times, also of the same profile. A step runs on each graph |
| New profile in the new version | It has [no decision](../design/studies.md#choices-for-the-profiles), or the one from the setting of the operator. The package never decides where a profile lives. The preview names the profile, and an administrator decides before the activation | The same. An administrator decides only what one file applies to |
| Profile that exists | It keeps its decision | It keeps its decision |
| Property that moves to a different profile | If the other profile is in the master data, the statement moves. If not, the statement is a loss, and the preview names it. The administrator can permit the other profile, and it is then a [substitute](../design/studies.md#values-from-the-master-data) in studies | The statement moves to the graph without a time, and to the graph of each time that exists |
| Property that comes from a profile with times | If the master data does not contain the old profile, the value comes from a correction step or from a person | The times can have different values. If one file of the new profile applies to the whole study, the package needs a rule, for example the first time |
| Projects | They migrate together with an update from `main` | None |

**The rule for each change stays.** Master data accepts only the [permitted profiles](../design/master-data.md#rule-for-each-change), also from a step of a package. An incorrect package thus fails in the trial, and not in the data.

**A study and its master data can have different versions.** This is no error, because a study never reads its source after the copy. But two functions compare them: the proposed correction [from a study to the master data](master-data-and-scenarios.md#from-a-study-back-to-the-master-data), and the comparison of two studies. They need the same versions on the two sides. If a side is old, the page tells this and offers the migration. The correction compares with the first commit of the study. Thus the service applies the package also to this commit, as for the common commit of a project.

**The register** contains versions that [only the source has](../design/studies.md#versions-that-only-the-source-has). They have no content in the study, thus a migration does not change them. An SSH that names such an EQ stays out of date, as before.

## History

- An old commit keeps its data and its schemas. Reading, comparison and export of an old commit operate as today, with the old names.
- A comparison over the migration shows all renamed statements as changes. A second step can apply the table to the old side. The history gives the migration commit a special title.
- A query over the two versions must use both names.

## Imports with an old version

Partners do not change on the same day. After the activation, files with the old version still arrive.

| Alternative | Advantage | Disadvantage |
|---|---|---|
| **Reject, with an option for each dataset to convert (recommended)** | Simple and clear. The option uses the same package | The operator must select the option |
| Always convert | Users see no difference | A loss in the package becomes silent |
| Keep the two versions beside each other | No conversion | The opposite of the decision of the owner |

With the option, the service reads the file with the old schemas and puts it into a [commit beside the branch](../design/model-exchange.md#commits-of-an-import). The package runs on this model, and the result goes to the branch. The register keeps the original model.

- The two rule sets also apply to the file. If it does not conform, the import stops with the report.
- A step with `"scope": "context"` can need other models that are not in the file. Such a package cannot convert single files, and the manifest tells this.
- A difference model applies to its old full model first. The result then migrates. A direct change of a difference is incorrect for all steps that need other statements.
- An export in the old version is not possible after the activation. A partner who needs it gets an old commit, or an external converter does the work.

## Speed for large models

The target is 800 MB of CIMXML [for one profile](size-and-scenario-servers.md#targets-of-the-project-owner). The RealGrid model has 81 MB and [0.95 million triples](../adr/0026-read-large-graphs-from-files.md). Thus we made ten copies of its equipment with different identifiers in one graph, and ran updates with Jena 6.4.0.

| Change of 9.5 million statements in memory | Time |
|---|--:|
| Rename one property of the lines | 0.9 s |
| Rename one class | 1.0 s |
| Rename the property of all names | 3.5 s |
| Count the statements of each property, for the comparison | 4.1 s |
| New namespace for all names, as SPARQL | 60 s |
| The same with one pass of Java | 8.8 s |

Each value is one run, and other programs used the computer. The test does not contain the store: no load, commit, database, rules or transfer. For these parts, no value exists. The table of names is thus also useful for the speed.

Three facts of the present code need work before such a size:

- One update has a time limit of 60 seconds. A migration needs its own limit.
- A graph with a new namespace shares almost no statement with the old one. Thus the old and the new graph are in memory at the same time. In the test, one graph of this size needed approximately 2.2 GB. Thus we estimate more than 4 GB for the two, plus the changes.
- A study with 35 authorities and 24 times contains many similar graphs. Each one migrates. The store then searches for a [similar base](../design/versions.md#similar-graphs) again.

Thus the service migrates one graph after the other and releases each one. Graphs without an affected name need no step. A server migrates only one large branch at a time. An administrator can omit results such as SV, because a new calculation can replace them.

## Update of the product

A new release changes the tables of the database with the present Flyway scripts. An administrator changes the profile versions separately with a package. An update of the product still [does not change](../operator-guide.md) the schemas and the models. If a release contains a new version of a [supplied profile](../design/schemas.md#supplied-profiles) such as TSM, it also contains the package. The administrator tries and activates it as each other package.

## CGMES 2.4.15 and 3.0

In the small test grid, 133,692 places contain a name that is different in 3.0. Only 47 of them have no new name with the same local name. Thus the conversion looks mechanical, but it is not:

- 53 properties are now mandatory. Some values come from a different file or from a calculation.
- Some values keep their name, but the definition or the unit changed. A comparison of names cannot see this.
- The boundary, the header and the division into profiles are different.

| Question | Migration | Conversion |
|---|---|---|
| How often? | One time for each branch | For each file, each hour |
| Direction | Forward | Both |
| Unit of work | All data of a branch | One set of files from one partner |
| Dataset afterwards | Has the new versions | Does not change its versions |

**Proposal:** the converter is a library and a module of its own. A package can call it as a `MODULE` step, for one permanent change of an old dataset to 3.0. The preview, the trial and the preview then also apply. But the migration must not replace the converter for the daily exchange. The document about [conversion](frames-and-conversion.md) describes the converter.

## Steps

The size is relative: S is small, M is medium, L is large.

| Step | What a user can do after it | Size | Needs |
|---|---|:-:|---|
| MI1. Compare | See the differences of two versions and the affected data, shapes, mappings and workflows before the upload of a schema. The gap with an equal version IRI closes | M | – |
| MI2. Package by hand | Run a package with correction steps, names, SPARQL and the two rule sets in a temporary branch. See the preview, and save one commit | L | MI1 |
| MI3. Activation | Approve and activate a package. It runs at each load. Failed data is readable, and a correction branch is possible | L | MI2 |
| MI4. Branches and projects | Continue open work in the master data and in studies after the change, without false conflicts | M | MI3 |
| MI5. Module steps | Use an external program as a step | S | MI2, WF4 of the [workflows](workflows-and-modules.md#steps) |
| MI6. Old files | Convert files of partners who still use the old version | M | MI3 |
| MI7. Large models and several servers | Migrate 800 MB in a known time, also with several scenario servers. Measure the time already after MI2 | M | MI3, SZ2 and SZ6 of the [sizes](size-and-scenario-servers.md#steps) |
| MI8. More help | A draft of the package from the comparison, a sequence of several packages, and different active versions for single datasets | M | MI3 |

After MI2, an administrator can already migrate each dataset without branches. Before MI4, users must merge or close their branches. Until MI8, an activation is an error if data needs more than one package.

## Open questions

| Question | Recommendation |
|---|---|
| Can a package permit errors that were in the data before (`onlyNew`)? | Yes, as a visible exception for each package. Without it, all rules must conform |
| Who can open a correction branch? | A person with the right "Approve". The right "Edit" is sufficient to work in it |
| Must a second person always approve a package? | No. The rule for own changes applies: an administrator can demand it with `approveOwn` |
| Must files with an old version convert at import? | Not by default. An option for each dataset, and only for packages without losses |

These points are only defaults, and we change them if you do not agree. Unsaved work becomes a branch at the activation. Studies stay old until somebody loads them. There is no export in the old version.

## Proposed terms

These terms are proposals for the glossary: *migration package*, *active versions*, *activation*, *correction step*, *correction branch*, *table of names*. The term *migration* exists already. The word *package* alone already means a part of the web interface. Thus the glossary needs the full term.

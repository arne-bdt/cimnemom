# Design: Master Data without Times

The requirements are in [master-data.md](../requirements/master-data.md). The decision is in [ADR 35](../adr/0035-keep-no-times-in-master-data.md). The code is in the module `nmm`.

This design applies only to a dataset whose [selected type](studies.md#type-of-a-dataset) is master data. For a dataset without a type and for a study, nothing changes. The type stays [locked](studies.md#selection-of-a-type) until the step TY3 is complete, and tests use the setting `nmm.master-data-type`.

**One place decides.** The function `hasNoTimes(dataset)` in `DatasetTypes` compares the selected type. It is false for a dataset without a type. All sections below use this function. They do not use the function `of`, because it also returns master data for a dataset without a type.

### Names and Information in Master Data
`dsn~master-data-names~1`

Status: approved

An import into master data makes working data with a key without a time. This applies to full models, difference models, grids, boundaries and common data. `CimXml` makes the key for all of them, and gets the decision from the import.

| Place | Content |
|---|---|
| Name of the graph | `cgmes:model:EQ:example.org_north` |
| Description of the data in the information graph | No scenario time, no start and no end of a period |
| Received header in the information graph | The complete header under the identifier of the exchanged model, until the data changes. This is not a time of the data. After an interruption, the service makes the entry of the register from it. |
| Register | The complete header |

An incorrect time in a header stays an error. For a `dcat:Dataset`, the member `period` in the answer of `/models` is false, because the data has no period.

**History.** Each entry in the list `exchanged` of `GET /{dataset}/models` gets the member `scenarioTime` from the header in the register. The page "History" shows this time.

**Other functions.** A copy, a move and an offer for a border take the time of their source. Without a time in the source, the result has none. The [copy to a different time](contexts.md#copy-to-a-different-time) is an error with the status 400. Its text names a project for a later date and a study for an operating time. The page does not show "Keep this grid" in master data.

Tests:
- Import an EQ, and then an EQ with a later time. There is one graph, and the two headers are in the register with their times.
- Import a `dcat:Dataset` with a period. The description contains no start and no end.
- Do the same imports without a type. The names and the information are as before.

Covers:
- `req~master-data-names~1`

Needs: impl, utest

### Rule for Each Change
`dsn~master-data-rule~1`

Status: approved

One class examines master data. It gets the result of a change, and not the function that made it.

| Data | Rule |
|---|---|
| Name of a graph with working data | No time |
| Description in a new or changed information graph | No property for a time, in the two forms of the header |
| Grid | The profile has the confirmed type `structural`, or it is [independent](schemas.md#independent-profiles) |
| Boundary, common data | No rule for the type |
| Received header | No rule. Its subject must be the imported model that the description names. |

**Where the rule applies.** There are two cases:

1. **A new commit.** The function in `ModelChanges` that makes each commit also calls the rule for the independent profiles. The new rule comes directly after it. The names are examined before the service adds information, because a new graph often has no description. Without this, the error would tell only that the description is absent. This includes:
   - SPARQL Update, and `PUT`, `POST` and `DELETE` for data
   - Imports with their commits beside the branch
   - Merges with a new commit, reverts, moves, updates of projects and edit forms

   The commit of a future grid does not use this function, thus it calls the rule itself. The rule examines only the graphs that the commit changes. In a description, it examines only new statements.
2. **A branch gets an existing commit.** This applies to a new branch, a merge that only moves the branch, and each other function that moves a branch. An old commit can come from a time before the dataset had a type. The rule examines all names and descriptions of this commit in the memory of the service.

   A temporary branch can start at each commit, because a user can look at old data there. The merge into the branch then examines the result. A tag only names a commit, thus the rule does not apply.

If a change contains the graph `cgmes:profile-types`, the rule compares the new types with the names of the result. It gives an error for each profile with data that was structural before the change and is not structural after it. Thus nobody can make data incorrect with a change of its type. Data that was incorrect before does not stop the confirmation of the types. `PUT /{dataset}/profile-types` also rejects a request without a type for a profile that has data in master data.

A deletion is always possible. The rule reads no graph with objects and holds no lock.

**Errors.** The status is 400. The code is `wrong_type` for operating data and for a profile without a type, and `invalid` for a time.

| Cause | Solution in the text |
|---|---|
| Time in a name | The same name without the time, or a study |
| Time in the description | Delete the property, or use a study |
| Operating data | A study |
| Profile without a confirmed type | The page for the types of the profiles. An administrator can confirm the type. |

If the user cannot read the graph, the text names no graph, no authority and no profile.

**Paths without the rule.** A restore of a backup returns the complete dataset with its table, thus the result is as it was before. A program with direct access to the store can write all data. Such a commit is outside the service. The next change of the same graph then finds a time in the name or operating data. It does not find a time that is already in the description.

Tests: one test for each function in case 1 and case 2, with a graph with a time and with an SSH. Also a merge that changes TP from `structural` to `market-time-unit` while the other side has a TP. Also a user who cannot read the graph.

Covers:
- `req~master-data-content~1`

Needs: impl, utest

### Sequence of the Versions in Master Data
`dsn~master-data-sequence~1`

Status: approved

The service compares each file with the other files for the same graph, and the newest one with the **last exchanged model** of the branch. This is the model in `importedModel`, or a newer model that this service exported from a commit in the history of the branch. The first row that gives an answer decides:

| Step | Fact | Newer is |
|---|---|---|
| 1 | One model supersedes the other one, directly or through known models | The model that supersedes |
| 2 | The two headers have a scenario time or a start, and the times are different | The later time |
| 3 | The two headers have a version, and the versions are different | The higher version |
| 4 | Time of the creation. This applies only between the files of one request. | The later time |
| 5 | None | The file. In one request, the later file. |

The time of the last exchanged model comes from the register, because a change of a user deletes the received header from the information. The service reads these entries together with the identifiers of the files, in one request. A second request reads all exchanged models of the changed graphs. It supplies the exports and the known models between two versions. If the register does not contain the model, only the version from the information applies.

One commit can have more than one export. The oldest one then applies, because the others only have a different header for the same content.

**A model from before the type.** If the register has the model under a name with a time, the import is an error with the code `model_conflict`. The server cannot bring this data back without its time. The text asks for a new identifier.

The [rule for imports](model-exchange.md#commits-of-an-import) does not change: a newer file replaces the data with all changes of users.

**A file that is not the newest one** gets a commit [beside the branch](versions.md#commits-of-a-client), as today. The answer names it. A known model that is already in the history of the branch gets no new commit, but the answer also names it.

**Selection of the user.** The parameter `newest` of `POST /{dataset}/cimxml` contains the identifier of a model in the request. A client can repeat it, but only one model for each graph is possible. This model goes to the branch, and the steps above do not apply to it. This also operates if the server knows the model already, for example from the first attempt. An identifier that is not in the request is an error. The parameter is also an error if the dataset is not master data.

**Difference models.** The rules of a [difference model](model-exchange.md#import-of-a-difference-model) apply. In master data, the start and the result are always the same graph. Thus the exception for a series never applies, also if the two times are different. Two differences from the same version are an error with the status 409. The text also names the parameter `newest`. If the user selects the difference model with this parameter, the service accepts that other changes disappear.

**Answer.** These lists are new members next to the members of the commit. Without an entry, a list is absent.

| Member | Content |
|---|---|
| `notNewest` | The files that did not go to the branch, each with `file`, `model` and `scenarioTime` |
| `later` | The files with a [time in the future](#files-for-a-later-time-in-master-data), with the same members |
| `omitted` | The [omitted files](#files-with-operating-data), each with `file`, `model`, `profile` and `type` |

If an import changes neither the branch nor the register, the body contains only the lists, and the status is 200. Without an entry in a list, the status is 204. For all other datasets, the answer does not change.

**Many versions in one request.** An archive with one EQ for each hour now contains many versions of one graph. The branch gets only the newest one. All others need commits beside the branch, one after the other, and an import in the background is then [not possible](model-exchange.md#save-an-import-in-the-background). The service compares the content of all versions with the present content at the same time, with the [common threads](versions.md#work-on-many-graphs). @@MEASURE@@

Tests: each step alone, and each pair of steps that contradict each other. Also:
- A change of a user between two imports, and an export between two imports
- A chain of three differences with three times
- Two differences from one version, with and without `newest`

Covers:
- `req~master-data-sequence~1`

Needs: impl, utest

### Files for a Later Time in Master Data
`dsn~master-data-later-file~1`

Status: approved

The service compares the scenario time of each file with the present time. This applies to all branches without a [project](projects.md#records-of-projects). An import with such a file is successful, and the member `later` of the answer names the file.

With the parameter `later=reject`, the service saves nothing. The status is 409, the code is `later_time`, and the list [`problems`](model-exchange.md#problems-in-the-files) names the files with their `scenarioTime`. This list is also there for a single file. The service examines this after it read the files, thus before the calculation of the changes. In other datasets, the parameter has no effect. A difference model without a time gets no warning.

The web interface always sends this parameter for master data. After the error, the user selects "Import now", "Import into a project" or "Cancel". The first one sends the files again without the parameter. The second one opens the page "Projects". There, the user makes a project with its target date, and then sends the files into its branch.

Tests: a file for tomorrow with and without the parameter, and the same file in the branch of a project.

Covers:
- `req~master-data-later-file~1`

Needs: impl, utest

### Export from Master Data
`dsn~master-data-export~1`

Status: proposed

The parameter `scenarioTime` of `GET /{dataset}/cimxml` is the time from the user. In master data, it selects no data. It only goes into the headers.

| Case | Header |
|---|---|
| No time from the user, and the register contains a model with the same commit and the same dependencies | The registered header. If there is more than one, the oldest entry applies. |
| A time from the user, and the register contains such a model with this time | This registered header |
| A time from the user, and no such model | A new header with this time |
| All others | A new header with the time of the content |

**Time of the content.** This is the time in the identifier of the commit in `revision`, without the part below one second. If the previous version in the register has a later time, this later time applies. Thus the service needs no request to the store.

The oldest entry is necessary. Otherwise, an export with a time from a user would change the result of all later exports without a time.

The time from the user applies only to grids. Boundaries and common data keep their registered header, because a different organization is responsible for them.

A new header of a `dcat:Dataset` contains the time as the start, and no end. The other rules for [identifiers](model-exchange.md#identifiers-of-an-export) do not change. The time of creation is the time of the export.

**Difference models** use the previous version of the same graph. The new header contains the time as each full model does. The parameters `base` and `exchange` do not change.

**File names.** The first part of the [name](model-exchange.md#names-of-exported-files) is the time in the exported header.

The parameter `until` is an error in master data, because an export of a period needs times. The text names a study.

Tests:
- Export the same data two times. The files are equal.
- Export without a time, then with a time, then without a time. The first and the last header are equal.
- Import an EQ for tomorrow, change it, and export it. The time is not before the time of the import.
- Export a difference model and import it into a different master data dataset.
- Examine the header with the shapes of ENTSO-E, if they are available.

Covers:
- `req~master-data-export-time~1`

Needs: impl, utest

### Files with Operating Data
`dsn~master-data-wrong-files~1`

Status: proposed

The service finds the type of each file after it read all headers, and before it calculates changes. A difference model without a profile has the type of the model that it changes. The [rule for each change](#rule-for-each-change) examines the result again.

| Content of the request | Without the parameter | With `omit=operating` |
|---|---|---|
| Only structural data | Import | Import |
| Structural data and operating data | Error `wrong_type`, nothing is saved | Import of the structural data. The member `omitted` names the other files. |
| Only operating data | Error `wrong_type` | Error `wrong_type` |
| A profile without a confirmed type | Error `wrong_type` | Error `wrong_type` |

The error has the status 400 and the list [`problems`](model-exchange.md#problems-in-the-files). The member `profiles` contains one entry for each profile of the request, with its type and the number of its files. The page makes its two lists from it. All names come from the files of the user.

A header can name an omitted model. The service reports it as a missing model, as for each unknown model.

**Exchange log.** The member `detail` of the entry contains the names of all omitted files with their profiles. An omitted model is not in the member `models`, because the register does not know it. An import in the background must keep this text when its result changes from `SAVING` to `DONE`. The deliveries and the workflows use the same import. They do not set the parameter, thus they get the error.

**Page "Files".** After the error, the page shows the profiles in two lists. The user selects one of these:

- "Import only the structural part". The page sends the files again with the parameter. It is absent if there is no structural file.
- "Import into a study". The user selects an existing study or makes a new one. The page then sends all files there.
- "Cancel"

For a profile without a type, the page shows a link to the types of the profiles.

Tests: each cell of the table. Also an archive with a structural difference model without a profile. Also an import in the background with an omitted file, and a user who cannot read the profile of an omitted file in the dataset.

Covers:
- `req~master-data-wrong-files~1`

Needs: impl, utest

### Projects in Master Data
`dsn~master-data-projects~1`

Status: proposed

A new model has the same name in the project and in its parent. Thus the [transfer](projects.md#transfer-of-changes) compares three versions of one graph: the common commit, the project and the parent. It never searches for a newer graph, and the findings `NEWER_MODEL`, `COMPLETE_MODEL` and `COMPLETE_MODEL_OLD` do not occur.

| Function | Behavior in master data |
|---|---|
| Newer model in the parent | A usual change of the parent. Only a property with different changes on the two sides is a conflict. |
| Complete model in a project | Its differences from the common commit are the changes of the project. |
| Update of a project | As in the [design](projects.md#update-of-a-project). The project then has the last exchanged model of the parent. |
| Merge into the parent | The service uses the transfer, and not the merge of the store. The status 412 for a newer model does not occur. The result is always a new commit with two parents. |
| Comparison in the background, and future grid | The same transfer |

**Last exchanged model.** The parent keeps its values of `importedModel` and `importedVersion`. The merged data has no received header, because it is not the content of an exchanged model. The next export makes a new header. This is necessary: a planned model for 2031 would otherwise be newer than each delivery before 2031.

**Equal values.** Two numbers with the same value are equal in this comparison, also in a different form. Two blank nodes with the same content are equal. If only the form is different, the parent keeps its value. The comparison reads only the changed objects. The import itself does not change a value. If it did, the same file would later be different from the registered content.

**Too many differences.** The limit [`nmm.projects.max-differences`](../server-settings.md#comparisons-projects-and-events) also applies to a graph that a complete model replaced in the project. Above the limit, the finding `DIFFERENT_MODEL` stays, and the merge needs a decision for the complete graph.

**A complete model from an old grid.** After an update, a planning program can send a complete model that does not contain the new data of the parent. The import overrides, thus the project then deletes this data. The comparison with the parent shows it. The service does not hide it.

The function `hasNoTimes` selects the behavior one time at the start of the transfer. In master data, the search for new graphs in `CompleteModels` and the test for newer data in `ProjectGuard` do not run. They stay for all other datasets. The other parts of `ProjectGuard` stay for all datasets, for example the error for a cancelled project.

All merges of a branch use `ModelChanges`, also the merges of a review. The package `change` cannot use the package `project`. Thus the interface of `ProjectGuard` gets a function that supplies the result of the transfer.

Tests:
- The parent gets a new EQ, and a project changes a different object. The merge contains the two changes.
- A project gets a complete model, and the parent changes the same object and a different object.
- `10` in the parent, `10.0` in the project, then `11.5` in the parent. There is no conflict, and the value is 11.5.
- Merge a planned model for 2031, then import a delivery for 2027 without `Supersedes`. The delivery goes to the branch.
- Two agreed projects and a new EQ, then the future grid.
- All present tests of projects, without a type.

Covers:
- `req~master-data-projects~1`

Needs: impl, utest

### Reads and Calculations in Master Data
`dsn~master-data-reads~1`

Status: approved

Data without a time and without a period applies to each time. This is the present behavior of the [resolution](contexts.md#resolution-of-a-context), thus its code does not change. A request with `scenarioTime` gets the same data as a request without it. The report contains the time of the request, and each model has no time. The list of the times is empty.

`POST /{dataset}/calculations` returns the status 400 with the code `invalid`. The text tells that a calculation needs a study. The service examines this before it resolves a context. The start of a calculation contains the test, thus a workflow gets the same error.

A validation has one result for each authority, without a time.

Tests: a context with a time before and after all headers, a DL that names an old EQ, SPARQL with `scenarioTime`, a calculation, and a validation. Also the same requests without a type.

Covers:
- `req~master-data-reads~1`

Needs: impl, utest

## Items that change with the code

The sections for the names, the rule, the sequence, the files for a later time and the reads are in the code. For the other sections, the present items describe the present code. The commit with the code of a section also changes these items, and increases their revisions:

| Section | Items | Change |
|---|---|---|
| Export | `dsn~model-export~6`, `dsn~export-file-names~1`, `dsn~period-export~1` | A link to the new section |
| Files | `dsn~exchange-log~4`, `dsn~import-saving~2` | The text of a successful import |
| Projects | `req~project-update~1`, `dsn~project-transfer~3`, `dsn~project-update~1`, `dsn~project-complete-models~5`, `dsn~project-checks~4`, `dsn~info-merge~1` | Newer models only outside of master data |

If the meaning of an item does not change for other datasets, a link without a new revision is sufficient. The [client guide](../client-guide.md) gets the new parameters, members and codes.

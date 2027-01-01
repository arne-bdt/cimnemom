# Design: Master Data without Times

The requirements are in [master-data.md](../requirements/master-data.md). The decision is in [ADR 35](../adr/0035-keep-no-times-in-master-data.md). The code is in the module `nmm`.

This design applies to a dataset with the [type](studies.md#type-of-a-dataset) master data.

**One place decides.** All sections below use the function `hasNoTimes(dataset)` in `DatasetTypes`.

### Names and Information in Master Data
`dsn~master-data-names~2`

Status: approved

An import into master data makes working data with a key without a time. This applies to full models, difference models, grids, boundaries and common data. `CimXml` makes the key for all of them, and gets the decision from the import.

| Place | Content |
|---|---|
| Name of the graph | `cgmes:model:EQ:example.org_north` |
| Description of the data in the information graph | No scenario time, no start, no end of a period, and no `dcterms:temporal` with its blank node |
| Received header in the information graph | The complete header under the identifier of the exchanged model, until the data changes. This is not a time of the data. After an interruption, the service makes the entry of the register from it. |
| Register | The complete header |

An incorrect time in a header stays an error. For a `dcat:Dataset`, the member `period` in the answer of `/models` is false, because the data has no period.

**History.** Each entry in the list `exchanged` of `GET /{dataset}/models` gets the member `scenarioTime` from the header in the register. The page "History" shows this time.

**Other functions.** A copy, a move and an offer for a border take the time of their source. Without a time in the source, the result has none. The [copy to a different time](contexts.md#copy-to-a-different-time) is an error with the status 400. Its text names a project for a later date and a study for a different time.

Tests:
- Import an EQ, and then an EQ with a later time. There is one graph, and the two headers are in the register with their times.
- Import a `dcat:Dataset` with a period. The description contains no start and no end.
- Do the same imports in a study. The names and the information contain the times.

Covers:
- `req~master-data-names~1`

Needs: impl, utest

### Rule for Each Change
`dsn~master-data-rule~3`

Status: approved

One class examines the data of each dataset. It gets the result of a change, and not the function that made it.

| Data | Rule in master data | Rule in a study |
|---|---|---|
| Name of a graph with working data | No time | No time if one file of the profile [applies to the whole study](studies.md#choices-for-the-profiles) |
| Description in a new or changed information graph | No property for a time, in the two forms of the header | The same |
| Grid, boundary, common data | An administrator decided that the profile is in the master data. For a boundary, the profile for boundaries decides, for example EQBD, if the dataset has its schema. | No rule |
| Received header | No rule. Its subject must be the imported model that the description names. | The same |

**Where the rule applies.** The function in `ModelChanges` that makes each commit also calls the rule for the independent profiles. The new rule comes directly after it. The names are examined before the service adds information, because a new graph often has no description. Without this, the error would tell only that the description is absent. This includes:

- SPARQL Update, and `PUT`, `POST` and `DELETE` for data
- Imports with their commits beside the branch
- Merges with a new commit, reverts, moves, updates of projects and edit forms

The commit of a future grid does not use this function, thus it calls the rule itself. The rule examines only the graphs that the commit changes. In a description, it examines only new statements.

A branch can also get an existing commit, for example a new branch or a merge that only moves the branch. The rule does not examine this again. Each commit of the dataset obeyed the rule with the choices that it contains, and the type of a dataset never changes.

**Change of a choice.** If a change contains the graph `cgmes:profile-choices`, the rule compares the new choices with the names of all data of the result. It gives an error if the master data contains a profile that is not permitted after the change. The same applies if a study contains data with times of a profile whose files then apply to the whole study. The text names all this data, because the user must delete it or keep the choice. Thus nobody can make data incorrect with a change of a choice.

A deletion is always possible. The rule reads no graph with objects and holds no lock.

**Errors.** The status is 400. The code is `wrong_profile` for a profile that is not permitted or has no decision, and `invalid` for a time.

| Cause | Solution in the text |
|---|---|
| Time in a name | The same name without the time, or a study |
| Time in the description | Delete the property, or use a study |
| Profile that is not in the master data | A study, or an administrator who permits it on the page "Datasets" |
| Profile without a decision | An administrator who decides on the page "Datasets" |
| New choice that does not agree with the data | Delete the data, or keep the choice |

If the user cannot read a graph, the text names no graph, no authority and no profile of it. It tells only that there is data that the user cannot read.

**Paths without the rule.** A restore of a backup returns the complete dataset with its table, thus the result is as it was before. A program with direct access to the store can write all data. Such a commit is outside the service. The next change of the same graph then finds a time in the name or a profile that is not permitted. It does not find a time that is already in the description.

Tests: one test for each function, with a graph with a time and with an SSH. Also a boundary and common data with an SSH, and a revert that brings an SSH back after a change of the choices. Also a merge that changes the choice for TP while the other side has a TP. Also each new choice that does not agree with the data. Also a user who cannot read the graph.

Covers:
- `req~master-data-content~3`
- `req~profile-choice~1`

Needs: impl, utest

### Sequence of the Versions in Master Data
`dsn~master-data-sequence~3`

Status: approved

The service compares each file with the other files for the same graph, and the newest one with the **last imported model** of the branch. This is the model in `importedModel`. The first row that gives an answer decides:

| Step | Fact | Newer is |
|---|---|---|
| 1 | One model supersedes the other one, directly or through known models | The model that supersedes |
| 2 | The two headers have a scenario time or a start, and the times are different | The later time |
| 3 | The two headers have a version, and the versions are different | The higher version |
| 4 | Time of the creation. This applies only between the files of one request. | The later time |
| 5 | None | The file. In one request, the later file. |

**Exports do not decide.** A supplier does not know that this service exported the data, and a file of the supplier overrides changes of users. If an export decided, a user with only the right to read could stop all deliveries with an export for a far time. An exported model is only a known model in step 1: a file that supersedes an export also supersedes all models before this export.

The time of the last imported model comes from the register, because a change of a user deletes the received header from the information. The service reads these entries together with the identifiers of the files, in one request. A second request reads all exchanged models of the changed graphs. It supplies the known models between two versions. If the register does not contain the model, only the version from the information applies.

The [rule for imports](model-exchange.md#commits-of-an-import) does not change: a newer file replaces the data with all changes of users.

**A file that is not the newest one** gets a commit [beside the branch](versions.md#commits-of-a-client), as today. The answer names it. A known model that is already in the history of the branch gets no new commit, but the answer also names it.

**Selection of the user.** The parameter `newest` of `POST /{dataset}/cimxml` contains the identifier of a model in the request. A client can repeat it, but only one model for each graph is possible. This model goes to the branch, and the steps above do not apply to it. This also operates if the server knows the model already, for example from the first attempt. An identifier that is not in the request is an error. The parameter is also an error for data with a time. A study permits it for data that [applies to the whole study](studies.md#files-for-the-whole-study).

**Difference models.** The rules of a [difference model](model-exchange.md#import-of-a-difference-model) apply. In master data, the start and the result are always the same graph. Thus the exception for a series never applies, also if the two times are different. Two differences from the same version are an error with the status 409. The text also names the parameter `newest`. If the user selects the difference model with this parameter, the service accepts that other changes disappear.

**Answer.** These lists are new members next to the members of the commit. Without an entry, a list is absent.

| Member | Content |
|---|---|
| `notNewest` | The files that did not go to the branch, each with `file`, `model` and `scenarioTime` |
| `later` | The files with a [time in the future](#files-for-a-later-time-in-master-data), with the same members |
| `omitted` | The [omitted files](#files-that-are-not-for-the-master-data), each with `file`, `model`, `profile` and `scenarioTime` |

If an import changes neither the branch nor the register, the body contains only the lists, and the status is 200. Without an entry in a list, the status is 204. For all other datasets, the answer does not change.

**Many versions in one request.** An archive with one EQ for each hour now contains many versions of one graph. The branch gets only the newest one. All others need commits beside the branch, and an import in the background is then [not possible](model-exchange.md#save-an-import-in-the-background). The service compares the content of all versions with the present content at the same time, with the [common threads](versions.md#work-on-many-graphs). It then examines and sends the commits beside the branch at the same time, because each one starts from the newest commit of the branch. The store still writes the commits of one dataset one after the other. On a computer with 12 processors, the import of 24 versions with 70,000 objects each needs 5.5 seconds, and one version needs 1.1 seconds.

Tests: each step alone, and each pair of steps that contradict each other. Also:
- A change of a user between two imports, and an export between two imports. The second import overrides the change.
- An export by a user who can only read, with a far time, and then a delivery
- A chain of three differences with three times
- Two differences from one version, with and without `newest`

Covers:
- `req~master-data-sequence~2`

Needs: impl, utest

### Files for a Later Time in Master Data
`dsn~master-data-later-file~4`

Status: approved

The service compares the scenario time of each file with the present time. This applies to all branches without a [project](projects.md#records-of-projects). An import with such a file is successful, and the member `later` of the answer names the file.

With the parameter `later=reject`, the service saves nothing. The status is 409, the code is `later_time`, and the list [`problems`](model-exchange.md#problems-in-the-files) names the files with their `scenarioTime`. This list is also there for a single file. The service examines this after it read the files, thus before the calculation of the changes. In other datasets, the parameter has no effect. A difference model without a time gets no warning.

The web interface always sends this parameter for master data. After the error, the page asks one time for the complete import: "Does this file contain a planned change?" It tells the time, and that the master data is the grid of today. The answers are:

- "Yes, import into a project". This is the main button, because a file for a later time is usually a planned change. A list contains a new project, which is the default, and the open projects. For a new project, the page "Projects" opens with its form, and the import starts after the user makes the project. The form proposes the date of the file as the target date. For an open project, the import starts immediately in its branch. The user does not select the files again.
- "No, this is already the grid of today". The page sends the files again without the parameter.
- "Cancel"

The page does not name a project for the user, because only the user knows the plan.

Tests: a file for tomorrow with and without the parameter, and the same file in the branch of a project. Also many files with one question, and the proposed date of the project.

Covers:
- `req~master-data-later-file~2`

Needs: impl, utest

### Files for Many Times in Master Data
`dsn~master-data-many-times~1`

Status: approved

Master data keeps one version of each graph valid. Files for 24 hours thus become 24 versions, and only the [newest one](#sequence-of-the-versions-in-master-data) stays. Before the import, the page reads the headers of the selected files in the browser. If files of one profile and one authority have different times, and the master data contains this profile, the page asks one time. It names the profiles and the number of the times. Below this is the sentence "Only the newest version becomes valid." with a button to import the files. The other button imports nothing.

The browser reads XML files and ZIP archives. It does not read an archive in an archive or an archive above 4 GB, thus there is no question for them. The member `notNewest` of the answer then names the files, as for each program.

Tests: many times of a permitted profile, of a profile that is not permitted, and of two authorities. Also an archive.

Covers:
- `req~master-data-many-times~1`

Needs: impl, utest

### Export from Master Data
`dsn~master-data-export~3`

Status: approved

The parameter `scenarioTime` of `GET /{dataset}/cimxml` is the time from the user. The export of a study as an archive does not change. In master data, it selects no data. It only goes into the headers.

| Case | Header |
|---|---|
| No time from the user, and the register contains a model with the same commit and the same dependencies. An export with a user time does not count | The registered header. If there is more than one, the oldest entry applies. |
| A time from the user, and the register contains such a model with this time | This registered header |
| A time from the user, and no such model | A new header with this time |
| All others | A new header with the time of the content |

**Time of the content.** This is the time in the identifier of the commit in `revision`, without the part below one second. If the last exchanged model has a later time, this later time applies. A time from a user does not count here. Thus the service needs no request to the store for this time.

The column `has_user_time` of the register marks each export with a time from a user. Otherwise, such an export would change the time and the identifier of later exports without a time.

The time from the user applies only to grids. Boundaries and common data keep their registered header, because a different organization is responsible for them. Data of an [independent profile](studies.md) gets no scenario time. With a time, a study would reject it.

A new header of a `dcat:Dataset` contains the time as the start, and no end. The other rules for [identifiers](model-exchange.md#identifiers-of-an-export) do not change. The time of creation is the time of the export.

**Previous version.** This is the **last exchanged model** of the branch. It is the model in `importedModel`, or a newer export from a commit of the branch. A commit that came with a merge does not count, because it belongs to a project or a different branch. The previous version is not the highest version in the register. The highest version can be a planned model of a project. The receiver would then get a difference from data that it does not have. The number of the new version is still one higher than the highest one in the register. If one content has more than one header, the newest header is the previous version, also if it has a time from a user.

**A known model comes back.** If a user imports a model that this service exported from a project, this model becomes the last imported model of the branch. The next export without a change gives this model, and the next difference model starts from it.

**Difference models** start from this previous version. The new header contains the time as each full model does. The parameters `base` and `exchange` do not change.

**File names.** The first part of the [name](model-exchange.md#names-of-exported-files) is the time in the exported header.

The parameter `until` is an error in master data, because an export of a period needs times. The text names a study.

Tests:
- Export the same data two times. The files are equal.
- Export without a time, then with a time, then without a time. The first and the last header are equal.
- Export with a time for 2031 first, then without a time, also after a change and after a delivery. No usual header has the time of the user.
- Change a boundary and common data, and export two times. The model of the grid and all files stay.
- Import an EQ for tomorrow, change it, and export it. The time is not before the time of the import.
- Export a difference model and import it into a different master data dataset.
- Import the complete model of a project for 2031, merge it, and export. The previous version is the last delivery, and the time is the time of the merge.
- A boundary keeps its header, also with a time from the user.

Covers:
- `req~master-data-export-time~3`

Needs: impl, utest

### Files That Are Not for the Master Data
`dsn~master-data-wrong-files~6`

Status: approved

The service compares the profile of each file with the [choices](studies.md#choices-for-the-profiles) after it read all files, and before it examines the links between them. Thus an SSH difference with an unknown base is a file with the wrong profile, and not an unknown model. A difference model without a profile has the profile of the model that it changes. If nobody knows this model, the error for an unknown model applies. Boundaries and common data follow the same rule as grids. The [rule for each change](#rule-for-each-change) examines the result again.

| Content of the request | Without the parameter | With `omit=only-in-studies` |
|---|---|---|
| Only permitted profiles | Import | Import |
| Permitted profiles and others | Error `wrong_profile`, nothing is saved | Import of the permitted files. The member `omitted` names the other files. |
| No permitted profile | Error `wrong_profile` | Nothing is saved, and there is no commit. The member `omitted` names the files. |
| A profile without a decision | Error `wrong_profile` | Error `wrong_profile` |

In a study, the parameter has no effect.

The error has the status 400 and the list [`problems`](model-exchange.md#problems-in-the-files). The member `profiles` contains one entry for each profile of the request, with the number of its files and the member `inMasterData`. This member is true, false, or absent without a decision. `firstTime` and `lastTime` are the earliest and the latest scenario time in the headers of these files. They are null if no header contains a time. The page makes its texts from this member, and the period for a new study. All names come from the files of the user. In the list `problems` are all files that are not permitted. With the parameter, a file without a decision is the only problem, if there is one.

A header can name an omitted model. The service reports it as a missing model, as for each unknown model.

**Exchange log.** The member `detail` of the entry contains the names of all omitted files with their profiles. An omitted model is not in the member `models`, because the register does not know it. An import in the background keeps this text when its result changes from `SAVING` to `DONE`. Only the author and users who can read all data get the text, because it names data that is possibly secret. The deliveries and the workflows use the same import. They do not set the parameter, thus they get the error.

**Single files.** A client can send each file of a delivery in its own request, as the page does. Thus a request without a permitted profile is successful with the parameter. Without this, the result depends on the packing of the files. Each entry of `omitted` contains the file, its model, the profile and the scenario time.

**Page "Import and export".** The page waits for the answers about all selected files, because they arrive in any sequence. It then shows one question for the complete selection. It tells that nothing is imported, or it names the files that are already in the branch. It names the profiles that are not in the master data, their times, and the number of the files that the service did not examine. The single problems are in closed details. The user selects one of these:

- "Import only the files for the master data", with the names of these profiles. The page sends the remaining files again with the parameter. The button is absent if there is no such file. If these files are for a [later time](#files-for-a-later-time-in-master-data), the page asks its question here. Thus the user answers one time.
- "Import into a study". A list contains a new study, which is the default, and the studies of this master data with their periods. For a study of the list, its page "Import and export" opens and imports the files. For a new study, the [dialogue](web-interface-editing.md#studies-page) opens with the files. The study gets all selected files, and the user does not select them again. If the period of the selected study does not contain the times of the files, a text tells this.
- "Cancel"

**Profile without a decision.** The page asks for this decision first. An administrator gets the lines of these profiles from the [table "Profiles"](web-interface-editing.md#table-of-the-profiles) and the button "Save and import". The import then continues with the same files. All other users see the sentence that a model administrator can decide this on the page "Datasets".

After an import of a part, the page tells in words which files the user must keep. A button imports them into a study.

Tests: each cell of the table. Three files whose answers arrive in the reverse sequence. Also an archive with a difference model without a profile. Also an import in the background with an omitted file, and a user who cannot read the profile of an omitted file in the dataset. Also a decision during the import, with and without the right "Configure".

Covers:
- `req~master-data-wrong-files~2`

Needs: impl, utest

### Projects in Master Data
`dsn~master-data-projects~3`

Status: approved

A new model has the same name in the project and in its parent. Thus the [transfer](projects.md#transfer-of-changes) compares three versions of one graph: the common commit, the project and the parent. It never searches for a newer graph. There is no special code for newer and complete models.

| Function | Behavior in master data |
|---|---|
| Newer model in the parent | A usual change of the parent. Only a property with different changes on the two sides is a conflict. |
| Complete model in a project | Its differences from the common commit are the changes of the project. |
| Update of a project | As in the [design](projects.md#update-of-a-project). The project then has the last exchanged model of the parent. |
| Merge of a project into the parent, and of each branch with a model for a later time | The service uses the transfer, and not the merge of the store. The result is always a new commit with two parents. After a conflict, the status is 409 with the code `merge_conflict`, and the text names the update of the project as the solution. For a different branch, the user changes the data there. |
| Comparison in the background, and future grid | The same transfer |

**Last exchanged model.** The parent keeps its values of `importedModel` and `importedVersion`. The merged data has no received header, because it is not the content of an exchanged model. The next export makes a new header. This is necessary: a planned model for 2031 would otherwise be newer than each delivery before 2031.

A planned model can also come from one of these branches:

- A branch that started in the project
- A branch into which a user merged the project
- The branch of a project that a user deleted

Thus the service also uses the transfer for each branch with a planned model. This is an imported model with a time after the present time that the parent does not have. A delivery for tomorrow that comes through a usual branch thus also gets a new header at the next export.

**New authority.** If the parent does not have the graph, it gets the data of the project without a change. The imported model and the received header stay if the time of this model is not in the future. The next export then gives the received model. For a later time, the service deletes them.

**Equal values.** Two numbers with the same value are equal in this comparison, also in a different form. Two blank nodes with the same content are also equal. If only the form is different, the parent keeps its value. The comparison reads only the changed objects. If a blank node changed, it also reads the links to all blank nodes of the graph. It reads the objects in groups of 1000, at the same time for many groups and graphs, with the [common threads](versions.md#work-on-many-graphs). On the same computer, a merge with 100,000 changed objects needs 3.4 to 4.7 seconds. The import of this data needs 3 seconds. The change does not tell which object contains the node. The import itself does not change a value. If it did, the same file would later be different from the registered content.

**A complete model from an old grid.** After an update, a planning program can send a complete model that does not contain the new data of the parent. The import overrides, thus the project then deletes this data. The comparison with the parent shows it. The service does not hide it.

An update of a project is different: data that only the project changed stays exactly as it is, thus an agreement stays valid.

All merges of a branch use `ModelChanges`, also the merges of a review. The package `change` cannot use the package `project`. Thus the interface `BranchGuard` has a function that supplies the result of the transfer. All other branches still use the merge of the store.

Tests:
- The parent gets a new EQ, and a project changes a different object. The merge contains the two changes.
- A project gets a complete model, and the parent changes the same object and a different object.
- `10` in the parent, `10.0` in the project, then `11.5` in the parent. There is no conflict, and the value is 11.5.
- Merge a planned model for 2031, then import a delivery for 2027 without `Supersedes`. The delivery goes to the branch.
- The same with a branch from the project, a merge of the project into a different branch, and a deleted project.
- A new authority in a project, then a merge and an export. The export gives the received model.
- Two agreed projects and a new EQ, then the future grid.
- Two agreed projects that are correct alone, but not together: one decides that DL is not in the master data, and one adds a DL.
- A merge with more objects than one group.

Covers:
- `req~master-data-projects~2`

Needs: impl, utest

### Reads and Calculations in Master Data
`dsn~master-data-reads~2`

Status: approved

Data without a time and without a period applies to each time. This is the present behavior of the [resolution](contexts.md#resolution-of-a-context), thus its code does not change. A request with `scenarioTime` gets the same data as a request without it. The report contains the time of the request, and each model has no time. The list of the times is empty.

`POST /{dataset}/calculations` returns the status 400 with the code `invalid`. The text tells that a calculation needs a study. This is a rule for the type of the dataset, and not for its profiles. Thus it also applies if the master data contains load and generation. The service examines this before it resolves a context. The start of a calculation contains the test, thus a workflow gets the same error.

A validation has one result for each authority, without a time.

Tests: a context with a time before and after all headers, a DL that names an old EQ, SPARQL with `scenarioTime`, a calculation, and a validation.

Covers:
- `req~master-data-reads~1`

Needs: impl, utest

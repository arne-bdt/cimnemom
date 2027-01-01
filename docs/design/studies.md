# Design: Studies

The requirements are in [studies.md](../requirements/studies.md). The decision is in [ADR 15](../adr/0015-keep-each-study-in-its-own-dataset.md).
The code is in the module `nmm`.

### Mark for Official Data
`dsn~official-data~2`

Status: approved

The NMM service keeps the names of the official datasets in the table `official_dataset`. All other datasets contain test data or are studies.

`PUT /datasets/{name}/content` with the body `"OFFICIAL"` or `"TEST"` changes the mark. It needs the right "Configure", and the [security log](security-log.md) contains the change. The service rejects the request for a study with the status 400. For a dataset that does not exist, the status is 404. `GET /session?dataset=…` returns the mark in the member `content`: `OFFICIAL`, `TEST` or `STUDY`.

If somebody deletes a dataset, the mark disappears. In an official dataset, only the [protected branches](login.md#protected-branches) contain official data. A different branch is a proposal.

The web interface shows the mark next to the name of the dataset on each page. The page "Datasets" changes it.

Covers:
- `req~official-data~1`

Needs: impl, utest

### Type of a Dataset
`dsn~dataset-types~4`

Status: approved

A dataset is master data or a study. The column `type` of the table [`dataset_source`](login.md#permissions-for-datasets) contains the type. Only the class `DatasetTypes` in the package `nmm.access` reads it, and all other parts of the service ask this class. A dataset without an entry in the table does not exist for this service, and the status is 404.

The service writes the entry before it copies the data into a study. Thus a dataset is also a study if its copy failed. It has no protected branch, no move of objects is possible, nobody can mark it as official, and it has no projects. The entry also contains the user who made the study. Thus this user can also delete it after a failed copy, but only while nobody saved data in it. This right applies only to a study.

Without a database, a restart of the service deletes the table. The store then also needs a new start.

Covers:
- `req~dataset-type~3`
- `req~workflow-types~1`
- `req~official-data~1`
- `req~change-approval~2`

Needs: impl, utest

### Selection of a Type
`dsn~dataset-type-choice~3`

Status: approved

`PUT /datasets/{name}?type=MASTER_DATA` or `?type=STUDY` makes a dataset. Without the parameter, or with a different value, the status is 400, and the text names the two values. The type never changes. To correct a wrong selection, delete the dataset and make it again. A [copy](#copy-of-the-data) is always a study.

`GET /session?dataset=…` returns these members:

| Member | Content |
|---|---|
| `type` | `MASTER_DATA` or `STUDY` |
| `isCopy` | True for a study that is a copy of a different dataset, also if the copy failed |
| `isCreator` | True if the table contains this user as the creator of the study |

Covers:
- `req~dataset-type~3`

Needs: impl, utest

### Types of the Profiles
`dsn~profile-types~5`

Status: approved

The types are `structural`, `schedule` and `market-time-unit`. Structural data describes the grid. Operating data has one of the two other types. The type of a profile tells in which dataset its data can be. The [time resolution](#time-slots) tells for how long one model applies.

The graph `cgmes:profile-types` contains the types, thus each version of the dataset has its own. When a person adds schemas, the same commit gives each new profile the type that the service proposes. A profile that has a type keeps it, also with a new version of its schema. The first rule that applies gives the proposal:

| Rule | Type | Another type is possible |
|---|---|---|
| The profile is [independent](schemas.md#independent-profiles), or it is only for boundaries, for example EQBD | `structural` | No |
| The setting [`nmm.profile-types`](../server-settings.md#nmm-service) contains the profile | The type in the setting | Yes |
| The schema contains a property `atTime` | `schedule` | Yes |
| The profile contains the results of calculations | `market-time-unit` | Yes |
| More than half of the concrete classes have the stereotype "Description". Their objects belong to other profiles | `market-time-unit` | Yes |
| All others | `structural` | Yes |

The setting contains only the four profiles for which the schemas give a different type than the guide of ENTSO-E: SC, GD, IAM and SM. The code contains no list of profiles.

`GET /{dataset}/profile-types` returns the type of each profile, with the proposal and its reason. The member `isFixed` tells that no other type is possible:

```json
{"profiles": {"SSH": {"type": "market-time-unit", "proposal": "market-time-unit", "reason": "Most of its objects belong to other profiles.", "isFixed": false}}}
```

`PUT` replaces all types with one commit. It needs the right "Configure". Its body contains only the types, for example `{"profiles": {"TP": "structural"}}`. A profile that is not in the request gets its proposal again.

The service rejects a request in these cases:

- The dataset has no schema for a profile.
- Master data contains data with a profile that changes to a type for operating data.
- A study contains data without a time, and its profile changes to a type for operating data. Structural data in a study can have a time.

An administrator can give TP the type `structural`. Master data can then contain a bus-branch grid.

A program can also write the graph with SPARQL Update, with `PUT /{dataset}/data` or with a merge. The service rejects an unknown text and a second type for the same profile in all these changes. Only in master data, the [rule for each change](master-data.md#rule-for-each-change) also compares the types with the data.

**One list.** These types are the only list that tells what is structural. The [projects](projects.md#rules-for-the-future-grids) and the contexts use it. The delivery archives have no schemas, thus the setting `nmm.archive.structural-profiles` stays. It answers a different question: which models start no set. For example, a DL is structural, but no other model names it. If this setting contains a profile that a different setting describes as operating data, the service writes a warning at its start.

Covers:
- `req~profile-type~2`

Needs: impl, utest

### Time Slots
`dsn~time-slots~5`

Status: approved

The time resolution and the scenario time of a model give its time slot:

| Time resolution | Start of the time slot | Length |
|---|---|---|
| `daily` | The scenario time | `P1D` in the time zone of the dataset |
| `hourly` | The start of the hour that contains the scenario time | `PT1H` |
| `quarter-hourly` | The start of the quarter of an hour that contains the scenario time | `PT15M` |

All times in the service are in UTC. There is one exception: the service adds `P1D` to the start in the time zone of the dataset, and converts the result to UTC again. Thus a day in Brussels has 23, 24 or 25 hours, and no model needs an end.

A model applies to all times in its time slot. If more than one model of a series is possible, the last one that is not after the requested time applies. If all of them are later, the first one applies. Thus a request for 00:00 finds an hourly model for 00:30.

A `dcat:Dataset` with an end is valid for its period. Without an end, its period stops at the end of the time slot. A profile without a time resolution operates as [before](contexts.md#resolution-of-a-context): an `md:FullModel` is valid for exactly its scenario time.

Boundaries and common data have no time resolution. The best start applies in the same way.

Covers:
- `req~time-slot~1`

Needs: impl, utest

### Interface for Time Resolutions
`dsn~time-resolution-interface~4`

Status: approved

`GET` and `PUT` for `/{dataset}/time-resolutions` use this JSON object:

```json
{"timeZone": "Europe/Brussels", "profiles": {"EQ": "daily", "SSH": "hourly"}}
```

Without `timeZone`, the time zone is UTC. `PUT` replaces all settings with one commit. Each profile must have a schema in the dataset. The graph `cgmes:time-resolutions` contains the settings, thus each version of the dataset has its own.

Covers:
- `req~time-resolution~2`

Needs: impl, utest

### Copy of the Data
`dsn~study-copy~8`

Status: approved

`POST /{dataset}/studies` makes a new dataset. The usual parameters select the version of the source. The body is a JSON object:

| Member | Meaning |
|---|---|
| `name` | The name of the new dataset |
| `start`, `end` | The period. The end is not a part of it. |
| `mas` | The authorities. Without it, the study contains all authorities. |
| `omit` | The short names of the profiles that the service does not copy |
| `grid` | Optional: a [future grid](#study-of-a-future-grid) as the source, in place of the parameters |
| `operating` | Optional: a [different study with the operating data](#operating-data-from-a-different-study) |
| `workflow`, `inputs`, `key` | Optional: the [workflow](workflows.md#start-of-a-run) that makes the study in the background |

The source is master data or a study, and the version can be a branch, a tag, a commit or the branch of a project. Data without a time applies to the complete period, and its names get no time in the study.

The study contains the data of all [contexts](contexts.md#resolution-of-a-context) in the period. The service calculates a context for each time at which the selection can change. Thus results that do not agree with their inputs are not in the study. The service also copies the schemas, the [sets of shapes](web-interface-validation.md#sets-of-shapes-on-the-rules-page), the time resolutions and the [types of the profiles](#types-of-the-profiles). It copies the [workflows](workflows.md#definitions-of-workflows) and the [entries of the register](#versions-that-only-the-source-has). It also copies the [external names](external-names.md) of the selected authorities, if the user can read them. It does not copy other graphs.

The commits of the source do not exist in the study. Thus the first commit of the study becomes the revision of all data, and a link to copied data refers to it. A link to a different content becomes the identifier of the exchanged model, as after an import. If the register has no such model, the link keeps its commit. Thus an SSH that is [out of date](contexts.md#report) in the source is also out of date in the study. The study can also find [missing objects](contexts.md#missing-objects-of-a-boundary) of a boundary. All links from a result to grids refer to the first commit, because the service copies only results that agree with their inputs. If a client omits data that other data uses, the contexts of the study show it as missing.

The graph `cgmes:study` contains the origin, and `GET /{dataset}/study` returns it. This includes the [selected grid](#grid-of-a-study), and for operating data the other study with its commit. The member `operatingTimes` of this answer is the number of the times with operating data in the newest version of `main`. It is not a part of the origin. After this, the study is a usual dataset with branches and merges. The service does not transfer changes between a study and its source.

The service sends only the names of the graphs and the new information about the models. The store then [copies the graphs](versions.md#graph-copies) without a transfer of the triples.

The service calculates the full selection before it makes the dataset. If the store then rejects the data, an empty dataset stays. It is a [study](#type-of-a-dataset), but `GET /{dataset}/study` gives the status 404, because its period is absent.

Covers:
- `req~study~2`
- `req~study-isolation~1`
- `req~study-omit~1`
- `req~study-origin~2`

Needs: impl, utest

### Versions That Only the Source Has
`dsn~study-known-versions~2`

Status: approved

An SSH names the EQ to which it belongs. After a change in a project or after a newer delivery, this is an older version, and the study does not contain it. Thus the copy contains the entries of the [register](model-exchange.md#register-of-the-exchanged-models) for all versions of the copied data. An entry for the copied content gets the first commit of the study. Each other entry keeps the commit of the source and gets the type `SOURCE`. With the parameter `asOf`, later entries are absent.

| Function in the study | Behavior for an entry with the type `SOURCE` |
|---|---|
| [Context](contexts.md#report) | Data that names this model is out of date. The model is not missing, and the copy takes its place. |
| Import of the same model | The model is new. The server compares its header with the entry. The entry then gets the commit and the type of the import. |
| Import of a difference from this model | An error, because the study does not have the content |
| Previous version and version number of an export | The entry counts |
| List of the exchanged models | The entry is absent, because the study did not exchange it |

The model that the copied data had last stays in its information. An import of this model does not replace the data. Otherwise, the same file would delete the changes that the source made after it.

The source can have an export that is newer than this model. The receivers of the source have it. The copy then also names this export, in the property `exchangedInSource`. An export from the study uses it as the previous version. It does not decide about imports.

Covers:
- `req~study~2`

Needs: impl, utest

### Structural Data in a Study
`dsn~study-structure~1`

Status: approved

A study can contain structural data without a time for an authority. A file with [structural data](#types-of-the-profiles) for this authority then also gets no time, and becomes a new version of the copy. The source does not change. The [sequence of the versions](master-data.md#sequence-of-the-versions-in-master-data) and the parameter `newest` operate as in master data.

An authority without such data keeps the times of its files. Thus a study can contain two EQs of an authority for two hours. One authority never has the two forms, because data with a time would hide the data without one. Files with operating data always keep their times.

Covers:
- `req~study~2`

Needs: impl, utest

### Operating Data from a Different Study
`dsn~study-operating-data~1`

Status: approved

The member `operating` contains the name of a study in `study`, and optionally a `branch` or a `commit`. The default is the newest version of `main`. For example, an installation keeps a small study with typical hours, and each study of a project uses it.

- The two studies must have the same source in the table [`dataset_source`](login.md#permissions-for-datasets). Thus they have the same permissions. All other names give the same error.
- The structural data comes only from the version in the request. The operating data comes only from the other study, for the same period and for the authorities with structural data. Without such data, the status is 404.
- The results of the other study are not copied, because they belong to its grid.
- A link agrees with the new study if the exchanged model is the same, or if the two studies are copies of the same version. All other links are out of date. The data stays usable.
- The entries of the register come from the two sources. An entry for structural data of the other study has the type [`SOURCE`](#versions-that-only-the-source-has).

The service resolves the branch to a commit at the start. Thus a [workflow](workflows.md) that starts again makes the same study. For files, [deliveries](delivery-archive.md) and [time series](../studies/time-series.md), the user makes the study first and then imports the data.

Covers:
- `req~study~2`

Needs: impl, utest

### Study of a Future Grid
`dsn~study-future-grid~1`

Status: approved

The member `grid` has the members of the [calculation of a future grid](projects.md#calculation-of-the-future-grid). A request with this member has no parameter for a version. The study records the projects that the grid contains.

If the grid does not contain a selected project, the status is 409, and the text names these projects. Otherwise, the user would calculate a different grid than the selected one.

A future grid is in a temporary branch, and its commits disappear. The origin of the study must stay. Thus the service [keeps the commit](versions.md#kept-commits) in the source.

Covers:
- `req~study~2`
- `req~study-origin~2`

Needs: impl, utest

### Grid of a Study
`dsn~study-origin-grid~1`

Status: approved

The member `grid` of the origin tells which grid the user selected. Its texts are the names at the time of the copy, because a branch or a project can disappear later. For the present data of `main`, the member is null.

| Member | Content |
|---|---|
| `date` | The date of a [future grid](#study-of-a-future-grid), also if no project changes this grid |
| `branch`, `tag` | The selected branch or tag of the source |
| `project` | The title of the project, if the branch belongs to one |
| `leftOut` | The titles of the open projects up to this date that the grid does not contain |

The list `leftOut` contains projects with a conflict, projects without a necessary project, and projects that the request did not select. The bar of the study and the table of the studies show these facts. Thus a user does not read a result as an answer about the complete plan.

Covers:
- `req~study-origin~2`

Needs: impl, utest

### Files Outside of the Period of a Study
`dsn~study-outside-files~1`

Status: approved

A study accepts operating data for a time that is not in its period, because a user can need the hour before it. But the name of the study then tells a different day than its data. Thus the answer of an import into a study has the member `outside`. It names these files, as the member [`later`](master-data.md#files-for-a-later-time-in-master-data) does. Structural data is not in this list.

The page "Import and export" shows the number of these times as a warning, and a link to the page "Models". There, the user can delete data.

Covers:
- `req~study-origin~2`

Needs: impl, utest

### Missing Data for a Calculation
`dsn~missing-inputs~2`

Status: approved

`GET /{dataset}/study/missing` tells what a calculation in a study needs and does not find. The parameters `mas` and `scenarioTime` and the parameters for a version select the context. Without a time, the first time of the period with operating data applies, or the start of the period. In master data, the status is 400, and the text names a study.

| Member | Content |
|---|---|
| `commit`, `scenarioTime` | The version and the time of the answer |
| `isComplete` | True if the lists `profiles`, `models` and `withoutValues` are empty |
| `profiles` | The authorities without data for one of the profiles in the setting [`nmm.input-profiles`](../server-settings.md#nmm-service). An authority that has none of them is not in the list, if the request does not name it. |
| `models` | The models that other data names and that the server does not know |
| `outdated` | Data that belongs to an older version of other data. This is only a warning. |
| `withoutValues` | The objects without values: the class, the profile, their number, and the first objects |
| `limited` | True if the user cannot read all data of the context. The lists can then name data that exists. |

**Objects without values.** An input profile with operating data describes objects that the structural data creates. In the schema, their classes have the stereotype "Description". The service examines each such class that has a mandatory property, also from a class above it. All other classes are absent, because their objects can correctly have no values. An object of the structural data is in the list if the data of the profile does not contain it. If an authority has no data at all of this profile, the profile is in `profiles`, and its objects are not in the list. An example is a new load without its power. The names of the classes come only from the schemas.

The store counts the objects with queries, thus the service reads no complete graph. The setting [`nmm.objects-without-values`](../server-settings.md#comparisons-projects-and-events) limits the number of the objects in the answer, for each class. The product invents no values: the user completes them with a file, a form or SPARQL Update.

Covers:
- `req~missing-inputs~1`

Needs: impl, utest

### Delete and Load Models
`dsn~delete-models~1`

Status: approved

The NMM service has the same functions as the store to [delete](versions.md#delete-data) and to [load](versions.md#loaded-branches) datasets and branches. A study is a dataset, thus these functions also apply to it. When a client deletes a dataset, the service also deletes its entries in the register and in the list of the exchanges. When a client deletes the data of a branch, the service deletes the register entries of the deleted commits. A client can then import these models again.

Covers:
- `req~delete-data~2`
- `req~loaded-branches~1`

Needs: impl, utest

### Edit Models in a Temporary Branch
`dsn~edit-session~1`

Status: approved

Clients of the NMM service can also use [temporary branches](versions.md#temporary-branches). The service calculates the headers of the models for each change and for the merge. An export and a new study need permanent data, thus the service rejects a temporary branch for them. Only for a [future grid](#study-of-a-future-grid), the service keeps the commit itself.

An import into a temporary branch adds the models to the register. The commits of these models can disappear. Thus each import first deletes the register entries of its models whose commits do not exist. A client can then import these models again.

Covers:
- `req~temporary-branches~1`

Needs: impl, utest

### Archive of a Study
`dsn~study-export~5`

Status: approved

`GET /{dataset}/study/cimxml` returns an archive with the models of all [contexts](contexts.md#resolution-of-a-context) in the period of the study. Thus results that do not agree with their inputs are not in it. The response header `Cimnemom-Left-Out` and the exchange log contain the number of the other models in the dataset that the user can read.

**Times in the headers.** These rules apply to each export from a study:

| Case | Header |
|---|---|
| The register contains a model with the same commit and the same dependencies | The registered header |
| The data has a time | The time of the data |
| All others, thus changed data without a time | The start of the period of the study |

The time of creation is the time of the export. In a study, the parameter `scenarioTime` of `GET /{dataset}/cimxml` only selects the data, because the data of a study can have times. Data of [independent profiles](schemas.md#independent-profiles) gets no time. The previous version can be a model that [only the source has](#versions-that-only-the-source-has). Its time can be later than the start of the period. The link to the superseded model then gives the sequence, and not the time.

For [internal profiles](login.md#internal-profiles), the parameter `internal` and the header `Cimnemom-Left-Out-Internal` operate as in the [export of models](model-exchange.md#cimxml-interface).

Without a parameter, the identifiers follow the [usual rules](model-exchange.md#identifiers-of-an-export). With `difference=true`, the models with the same purpose, profile and authority are a series in the sequence of their times:

- The first model is a full model.
- Each later model is a difference model. The parameter `from` selects the model that it supersedes: with `previous`, the model of the time before, and with `first`, the first model. Without this parameter, the server uses `previous`.
- A difference model cannot contain a blank node. If a model or the model that it supersedes contains one, the archive contains a full model.
- A difference cannot change the [form of the header](model-exchange.md#two-forms-of-the-header). With `previous`, a model whose form is different from the form of the time before is a full model. With `first`, each form has its own first model.

A series can start later than the study, and it can have no data for some times. Its first model is then the first one that exists.

The receiver finds the base of a difference only through the superseded model. Thus a later model needs a new identifier if its header has a different predecessor. Models that depend on it then also get new identifiers. A repeated request gives the same models, also after an export with the other value of `from`. The model for the second time is the same with the two values, because it supersedes the same model. Only this export uses these models again. All other exports keep the usual identifiers, and do not name these models as the [previous version](model-exchange.md#identifiers-of-an-export). A receiver can later import a newer archive in each of the three forms.

Covers:
- `req~export-study~2`
- `req~export-internal~1`

Needs: impl, utest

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
`dsn~dataset-types~3`

Status: approved

A dataset is master data or a study. Only the class `DatasetTypes` in the package `nmm.access` decides this, and all other parts of the service ask it. The first rule that applies gives the type:

1. The column `type` of the table [`dataset_source`](login.md#permissions-for-datasets) contains the type that a user [selected](#selection-of-a-type).
2. The branch `main` contains the graph `cgmes:study`: study. This applies to a dataset that an old version of the service made.
3. In all other cases, the dataset has no type. It then operates as master data, as before the types existed.

The service writes the row before it copies the data into a study. Thus a dataset is also a study if its copy failed. It has no protected branch, no move of objects is possible, nobody can mark it as official, and it gets no new projects. The row also contains the user who made the study. Thus this user can also delete it after a failed copy, but only while nobody saved data in it. This right applies only to a study.

An update of the database gives the type "study" to each dataset with a different dataset as its source. All other datasets of that time have no type.

If the table contains a dataset without a type and the store cannot give the graph, the dataset operates as master data. An example is a branch `main` that is not loaded. Without an entry in the table, the store gives an error.

Without a database, a restart of the service deletes the table. Then only the graph tells the type, and typed master data has no type again.

Covers:
- `req~dataset-type~2`
- `req~workflow-types~1`
- `req~official-data~1`
- `req~change-approval~2`

Needs: impl, utest

### Selection of a Type
`dsn~dataset-type-choice~2`

Status: approved

`PUT /datasets/{name}?type=MASTER_DATA` or `?type=STUDY` makes a dataset with a type. Without the parameter, the dataset has no type. Older programs thus continue to operate. A [copy](#copy-of-the-data) is always a study.

**Master data is not available yet.** The import, the export and the names of graphs do not use the type at this time. An import into master data would write the time into the names of the graphs, and it would also accept SSH. After this, the type would be wrong, and it could not change. Thus the service rejects the type `MASTER_DATA` in all requests, until the steps TY2 and TY3 of the [concept](../studies/master-data-and-scenarios.md#steps) are complete. Until then, a dataset for a grid has no type. The setting [`nmm.master-data-type`](../server-settings.md#nmm-service) permits the type for tests.

`GET /session?dataset=…` returns these members. All other members keep their values:

| Member | Content |
|---|---|
| `datasetTypes` | The types that the service can give now, also without the parameter `dataset` |
| `type` | `MASTER_DATA`, `STUDY` or `null` |
| `isCopy` | True for a study that is a copy of a different dataset, also if the copy failed |
| `isCreator` | True if the table contains this user as the creator of the study |

These requests need the right "Configure":

| Request | Effect |
|---|---|
| `GET /datasets/{name}/type` | The member `type`, and the member `problems`. It tells for each other type why it is not possible. Without a type, also the members `proposal` and `reason`. With a type, `reason` tells how to correct a wrong selection if a change is not possible. |
| `PUT /datasets/{name}/type` with the body `"MASTER_DATA"` or `"STUDY"` | Record the type. The [security log](security-log.md) contains the change. |

The service examines the names of the graphs in all branches. If a branch is not loaded, there is no proposal, and the service rejects a type.

| Content of the dataset | Proposal |
|---|---|
| No operating data and no times | Master data, if the setting permits it. Otherwise none |
| [Operating data](#types-of-the-profiles), no projects, and no mark as official data | Study |
| All others, for example operating data together with projects, or an EQ with a time in its name | None. The reason tells why no type fits. |

- Master data is not possible if the dataset contains operating data or times.
- A study is not possible if the dataset contains official data. An administrator can make a study from a dataset with projects. The projects then [stay](projects.md#records-of-projects).
- The type can change only while the dataset contains no models. The type of a copy never changes, also if somebody deleted its models.
- An answer contains no names of authorities, graphs or objects, because an administrator possibly cannot read the data. The right "Configure" is sufficient to know which profiles have data. A rejected change of a [type of a profile](#types-of-the-profiles) names the profile.

Covers:
- `req~dataset-type~2`

Needs: impl, utest

### Types of the Profiles
`dsn~profile-types~3`

Status: approved

The types are `structural`, `schedule` and `market-time-unit`. Structural data describes the grid. Operating data has one of the two other types. The type of a profile tells in which dataset its data can be. The [time resolution](#time-slots) tells for how long one model applies.

The graph `cgmes:profile-types` contains the types that an administrator confirmed, thus each version of the dataset has its own. `GET` and `PUT` for `/{dataset}/profile-types` use the member `profiles`:

```json
{"profiles": {"EQ": "structural", "SSH": "market-time-unit"}}
```

`PUT` replaces all types with one commit. The answer of `GET` also has the member `proposals`, with the members `type`, `reason` and `isFixed` for each profile. The first rule that applies gives the proposal:

| Rule | Type | Another type is possible |
|---|---|---|
| The profile is [independent](schemas.md#independent-profiles), or it is only for boundaries, for example EQBD | `structural` | No |
| The setting [`nmm.profile-types`](../server-settings.md#nmm-service) contains the profile | The type in the setting | Yes |
| The schema contains a property `atTime` | `schedule` | Yes |
| The profile contains the results of calculations | `market-time-unit` | Yes |
| More than half of the concrete classes have the stereotype "Description". Their objects belong to other profiles | `market-time-unit` | Yes |
| All others | `structural` | Yes |

The setting contains only the four profiles for which the schemas give a different type than the guide of ENTSO-E: SC, GD, IAM and SM. The code contains no list of profiles.

The service rejects a request in these cases:

- The dataset has no type.
- The dataset has no schema for a profile.
- Master data contains data with a profile that changes to a type for operating data, or the request contains no type for it.
- A study contains data without a time, and its profile changes to a type for operating data. Structural data in a study can have a time.

A change is a difference from the confirmed type, or from the proposal if there is none. Thus an administrator can always confirm the proposals. If a request does not contain a profile, this profile gets its proposal again. This is also a change.

Master data can contain only data whose profile has the confirmed type `structural`. Thus an administrator confirms the types before the first import. An administrator can give TP the type `structural`. Master data can then contain a bus-branch grid.

A program can also write the graph with SPARQL Update, with `PUT /{dataset}/data` or with a merge. The service rejects an unknown text in all these changes. Only in master data, the [rule for each change](master-data.md#rule-for-each-change) also compares the types with the data. If the graph contains an unknown text, the profile has no confirmed type. Thus such a text does not stop the branch, and the page can replace it.

**One list.** These types are the only list that tells what is structural. If a profile has a confirmed type, the [projects](projects.md#rules-for-the-future-grids) and the contexts use it. There is one exception: data with the time resolution `global` applies to all times, thus it is always structure. An example is the topology of a bus-branch grid. The delivery archives have no schemas, thus the setting `nmm.archive.structural-profiles` stays. It answers a different question: which models start no set. For example, a DL is structural, but no other model names it. If this setting contains a profile that a different setting describes as operating data, the service writes a warning at its start.

Covers:
- `req~profile-type~1`

Needs: impl, utest

### Time Slots
`dsn~time-slots~4`

Status: approved

The time resolution and the scenario time of a model give its time slot:

| Time resolution | Start of the time slot | Length |
|---|---|---|
| `global` | None | No limit |
| `daily` | The scenario time | `P1D` in the time zone of the dataset |
| `hourly` | The start of the hour that contains the scenario time | `PT1H` |
| `quarter-hourly` | The start of the quarter of an hour that contains the scenario time | `PT15M` |

All times in the service are in UTC. There is one exception: the service adds `P1D` to the start in the time zone of the dataset, and converts the result to UTC again. Thus a day in Brussels has 23, 24 or 25 hours, and no model needs an end.

A model applies to all times in its time slot. If more than one model of a series is possible, the last one that is not after the requested time applies. If all of them are later, the first one applies. Thus a request for 00:00 finds an hourly model for 00:30.

A `dcat:Dataset` with an end is valid for its period. Without an end, its period stops at the end of the time slot. A profile without a time resolution operates as [before](contexts.md#resolution-of-a-context): an `md:FullModel` is valid for exactly its scenario time.

Boundaries and common data have no time resolution. The best start applies in the same way.

If a request contains no scenario time, the service ignores data with the resolution `global` during the search for the only time.

Covers:
- `req~time-slot~1`

Needs: impl, utest

### Interface for Time Resolutions
`dsn~time-resolution-interface~3`

Status: approved

`GET` and `PUT` for `/{dataset}/time-resolutions` use this JSON object:

```json
{"timeZone": "Europe/Brussels", "profiles": {"EQ": "global", "SSH": "hourly"}}
```

Without `timeZone`, the time zone is UTC. `PUT` replaces all settings with one commit. Each profile must have a schema in the dataset. The graph `cgmes:time-resolutions` contains the settings, thus each version of the dataset has its own.

Covers:
- `req~time-resolution~1`

Needs: impl, utest

### Copy of the Data
`dsn~study-copy~6`

Status: approved

`POST /{dataset}/studies` makes a new dataset. The usual parameters select the version of the source. The body is a JSON object:

| Member | Meaning |
|---|---|
| `name` | The name of the new dataset |
| `start`, `end` | The period. The end is not a part of it. |
| `mas` | The authorities. Without it, the study contains all authorities. |
| `omit` | The short names of the profiles that the service does not copy |
| `workflow`, `inputs`, `key` | Optional: the [workflow](workflows.md#start-of-a-run) that makes the study in the background |

The study contains the data of all [contexts](contexts.md#resolution-of-a-context) in the period. The service calculates a context for each time at which the selection can change. Thus results that do not agree with their inputs are not in the study. The service also copies the schemas, the [sets of shapes](web-interface-validation.md#sets-of-shapes-on-the-rules-page), the time resolutions and the [types of the profiles](#types-of-the-profiles). It copies the [workflows](workflows.md#definitions-of-workflows) and the entries of the [register](model-exchange.md#register-of-the-exchanged-models) for this content. It also copies the [external names](external-names.md) of the selected authorities, if the user can read them. It does not copy other graphs.

The commits of the source do not exist in the study. Thus the first commit of the study becomes the revision of all data, and all links refer to it. One exception is a link to a boundary or to common data that got a new content later. It keeps its commit, because the study can then find [missing objects](contexts.md#missing-objects-of-a-boundary). If a client omits data that other data uses, the contexts of the study show it as missing.

The graph `cgmes:study` contains the origin, and `GET /{dataset}/study` returns it. After this, the study is a usual dataset with branches and merges. The service does not transfer changes between a study and its source.

The service sends only the names of the graphs and the new information about the models. The store then [copies the graphs](versions.md#graph-copies) without a transfer of the triples.

The service calculates the full selection before it makes the dataset. If the store then rejects the data, an empty dataset stays. It is a [study](#type-of-a-dataset), but `GET /{dataset}/study` gives the status 404, because its period is absent.

Covers:
- `req~study~1`
- `req~study-isolation~1`
- `req~study-omit~1`
- `req~study-origin~1`

Needs: impl, utest

### Delete and Load Models
`dsn~delete-models~1`

Status: approved

The NMM service has the same functions as the store to [delete](versions.md#delete-data) and to [load](versions.md#loaded-branches) datasets and branches. A study is a dataset, thus these functions also apply to it. When a client deletes a dataset, the service also deletes its entries in the register and in the list of the exchanges. When a client deletes the data of a branch, the service deletes the register entries of the deleted commits. A client can then import these models again.

Covers:
- `req~delete-data~2`
- `req~loaded-branches~1`

Needs: impl, utest

### Data with the Old Name
`dsn~study-names~1`

Status: approved

Before 29 December 2026, a study had the name "scenario". The first start of a newer version changes the database one time:

- The graph `cgmes:scenario` gets the name `cgmes:study` in all commits, snapshots and events. The triples in it that name the graph also change. The identifiers of the commits stay.
- If a dataset already has a graph with the new name, the update stops with the name of the dataset. Nothing changes, because one graph must not get the contents of two.
- Other graphs do not change, also if they contain the old name as a value.
- The message of an old commit stays, because it is a text of that time.
- The values for the copy in the runs of workflows get the new name. Thus a run that waits continues after the update.

A definition of a workflow keeps its text, because an [approval](workflows.md#approval-of-definitions) applies only to exactly this text. The service reads `SCENARIO` and `NEW_SCENARIO` in it as `STUDY` and `NEW_STUDY`, and its answers contain only the new words. This also permits old files with a definition. If a client saves a definition that differs only in these words, nothing changes.

The web interface opens the page "Studies" for a saved link with `view=scenarios`. The old HTTP paths do not exist. The [client guide](../client-guide.md#change-your-program-after-the-new-name-of-a-study) lists the changes.

Covers:
- `req~study-origin~1`

Needs: impl, utest

### Edit Models in a Temporary Branch
`dsn~edit-session~1`

Status: approved

Clients of the NMM service can also use [temporary branches](versions.md#temporary-branches). The service calculates the headers of the models for each change and for the merge. An export and a new study need permanent data, thus the service rejects a temporary branch for them.

An import into a temporary branch adds the models to the register. The commits of these models can disappear. Thus each import first deletes the register entries of its models whose commits do not exist. A client can then import these models again.

Covers:
- `req~temporary-branches~1`

Needs: impl, utest

### Archive of a Study
`dsn~study-export~3`

Status: approved

`GET /{dataset}/study/cimxml` returns an archive with the models of all [contexts](contexts.md#resolution-of-a-context) in the period of the study. Thus results that do not agree with their inputs are not in it. The response header `Cimnemom-Left-Out` and the exchange log contain the number of the other models in the dataset that the user can read.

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

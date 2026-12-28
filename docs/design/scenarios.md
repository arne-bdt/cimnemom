# Design: Scenarios

The requirements are in [scenarios.md](../requirements/scenarios.md). The decision is in [ADR 15](../adr/0015-keep-each-scenario-in-its-own-dataset.md).
The code is in the module `nmm`.

### Mark for Official Data
`dsn~official-data~2`

Status: approved

The NMM service keeps the names of the official datasets in the table `official_dataset`. All other datasets contain test data or are scenarios.

`PUT /datasets/{name}/content` with the body `"OFFICIAL"` or `"TEST"` changes the mark. It needs the right "Configure", and the [security log](security-log.md) contains the change. The service rejects the request for a scenario with the status 400. For a dataset that does not exist, the status is 404. `GET /session?dataset=…` returns the mark in the member `content`: `OFFICIAL`, `TEST` or `SCENARIO`.

If somebody deletes a dataset, the mark disappears. In an official dataset, only the [protected branches](login.md#protected-branches) contain official data. A different branch is a proposal.

The web interface shows the mark next to the name of the dataset on each page. The page "Datasets and branches" changes it.

Covers:
- `req~official-data~1`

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
`dsn~scenario-copy~5`

Status: approved

`POST /{dataset}/scenarios` makes a new dataset. The usual parameters select the version of the source. The body is a JSON object:

| Member | Meaning |
|---|---|
| `name` | The name of the new dataset |
| `start`, `end` | The period. The end is not a part of it. |
| `mas` | The authorities. Without it, the scenario contains all authorities. |
| `omit` | The short names of the profiles that the service does not copy |
| `workflow`, `inputs`, `key` | Optional: the [workflow](workflows.md#start-of-a-run) that makes the scenario in the background |

The scenario contains the data of all [contexts](contexts.md#resolution-of-a-context) in the period. The service calculates a context for each time at which the selection can change. Thus results that do not agree with their inputs are not in the scenario. The service also copies the schemas, the [sets of shapes](web-interface-validation.md#sets-of-shapes-on-the-rules-page), the time resolutions, the [workflows](workflows.md#definitions-of-workflows) and the entries of the [register](model-exchange.md#register-of-the-exchanged-models) for this content. It also copies the [external names](external-names.md) of the selected authorities, if the user can read them. It does not copy other graphs.

The commits of the source do not exist in the scenario. Thus the first commit of the scenario becomes the revision of all data, and all links refer to it. If a client omits data that other data uses, the contexts of the scenario show it as missing.

The graph `cgmes:scenario` contains the origin, and `GET /{dataset}/scenario` returns it. After this, the scenario is a usual dataset with branches and merges. The service does not transfer changes between a scenario and its source.

The service sends only the names of the graphs and the new information about the models. The store then [copies the graphs](versions.md#graph-copies) without a transfer of the triples.

The service calculates the full selection before it makes the dataset. If the store then rejects the data, an empty dataset stays.

Covers:
- `req~scenario~1`
- `req~scenario-isolation~1`
- `req~scenario-omit~1`
- `req~scenario-origin~1`

Needs: impl, utest

### Delete and Load Models
`dsn~delete-models~1`

Status: approved

The NMM service has the same functions as the store to [delete](versions.md#delete-data) and to [load](versions.md#loaded-branches) datasets and branches. A scenario is a dataset, thus these functions also apply to it. When a client deletes a dataset, the service also deletes its entries in the register and in the list of the exchanges. When a client deletes the data of a branch, the service deletes the register entries of the deleted commits. A client can then import these models again.

Covers:
- `req~delete-data~2`
- `req~loaded-branches~1`

Needs: impl, utest

### Edit Models in a Temporary Branch
`dsn~edit-session~1`

Status: approved

Clients of the NMM service can also use [temporary branches](versions.md#temporary-branches). The service calculates the headers of the models for each change and for the merge. An export and a new scenario need permanent data, thus the service rejects a temporary branch for them.

An import into a temporary branch adds the models to the register. The commits of these models can disappear. Thus each import first deletes the register entries of its models whose commits do not exist. A client can then import these models again.

Covers:
- `req~temporary-branches~1`

Needs: impl, utest

### Archive of a Scenario
`dsn~scenario-export~3`

Status: approved

`GET /{dataset}/scenario/cimxml` returns an archive with the models of all [contexts](contexts.md#resolution-of-a-context) in the period of the scenario. Thus results that do not agree with their inputs are not in it. The response header `Cimnemom-Left-Out` and the exchange log contain the number of the other models in the dataset that the user can read.

For [internal profiles](login.md#internal-profiles), the parameter `internal` and the header `Cimnemom-Left-Out-Internal` operate as in the [export of models](model-exchange.md#cimxml-interface).

Without a parameter, the identifiers follow the [usual rules](model-exchange.md#identifiers-of-an-export). With `difference=true`, the models with the same purpose, profile and authority are a series in the sequence of their times:

- The first model is a full model.
- Each later model is a difference model. The parameter `from` selects the model that it supersedes: with `previous`, the model of the time before, and with `first`, the first model. Without this parameter, the server uses `previous`.
- A difference model cannot contain a blank node. If a model or the model that it supersedes contains one, the archive contains a full model.
- A difference cannot change the [form of the header](model-exchange.md#two-forms-of-the-header). With `previous`, a model whose form is different from the form of the time before is a full model. With `first`, each form has its own first model.

A series can start later than the scenario, and it can have no data for some times. Its first model is then the first one that exists.

The receiver finds the base of a difference only through the superseded model. Thus a later model needs a new identifier if its header has a different predecessor. Models that depend on it then also get new identifiers. A repeated request gives the same models, also after an export with the other value of `from`. The model for the second time is the same with the two values, because it supersedes the same model. Only this export uses these models again. All other exports keep the usual identifiers, and do not name these models as the [previous version](model-exchange.md#identifiers-of-an-export). A receiver can later import a newer archive in each of the three forms.

Covers:
- `req~export-scenario~2`
- `req~export-internal~1`

Needs: impl, utest

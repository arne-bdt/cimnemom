# Design: Scenarios

The requirements are in [scenarios.md](../requirements/scenarios.md). The decision is in [ADR 15](../adr/0015-keep-each-scenario-in-its-own-dataset.md).
The code is in the module `nmm`.

### Time Slots
`dsn~time-slots~3`

Status: approved

The time resolution and the scenario time of a model give its time slot:

| Time resolution | Start of the time slot | Length |
|---|---|---|
| `global` | None | No limit |
| `daily` | The scenario time | `P1D`, 24 hours |
| `hourly` | The start of the hour that contains the scenario time | `PT1H` |
| `quarter-hourly` | The start of the quarter of an hour that contains the scenario time | `PT15M` |

The service uses only UTC. A day in Brussels thus starts at 22:00 or 23:00 UTC. The last day of summer time has 25 hours. For the last hour of this day, use a `dcat:Dataset` with an end.

A model applies to all times in its time slot. If more than one model of a series is possible, the last one that is not after the requested time applies. If all of them are later, the first one applies. Thus a request for 00:00 finds an hourly model for 00:30.

A `dcat:Dataset` with an end is valid for its period. Without an end, its period stops at the end of the time slot. A profile without a time resolution operates as [before](contexts.md#resolution-of-a-context): an `md:FullModel` is valid for exactly its scenario time.

Boundaries and common data have no time resolution. The best start applies in the same way.

If a request contains no scenario time, the service ignores data with the resolution `global` during the search for the only time.

Covers:
- `req~time-slot~1`

Needs: impl, utest

### Interface for Time Resolutions
`dsn~time-resolution-interface~2`

Status: approved

`GET` and `PUT` for `/{dataset}/time-resolutions` use this JSON object:

```json
{"profiles": {"EQ": "global", "SSH": "hourly"}}
```

`PUT` replaces all settings with one commit. Each profile must have a schema in the dataset. The graph `cgmes:time-resolutions` contains the settings, thus each version of the dataset has its own.

Covers:
- `req~time-resolution~1`

Needs: impl, utest

### Copy of the Data
`dsn~scenario-copy~1`

Status: approved

`POST /{dataset}/scenarios` makes a new dataset. The usual parameters select the version of the source. The body is a JSON object:

| Member | Meaning |
|---|---|
| `name` | The name of the new dataset |
| `start`, `end` | The period. The end is not a part of it. |
| `mas` | The authorities. Without it, the scenario contains all authorities. |
| `omit` | The short names of the profiles that the service does not copy |

The scenario contains the data of all [contexts](contexts.md#resolution-of-a-context) in the period. The service calculates a context for each time at which the selection can change. Thus results that do not agree with their inputs are not in the scenario. The service also copies the schemas, the time resolutions and the entries of the [register](model-exchange.md#register-of-the-exchanged-models) for this content. It does not copy other graphs.

The commits of the source do not exist in the scenario. Thus the first commit of the scenario becomes the revision of all data, and all links refer to it. If a client omits data that other data uses, the contexts of the scenario show it as missing.

The graph `cgmes:scenario` contains the origin, and `GET /{dataset}/scenario` returns it. After this, the scenario is a usual dataset with branches and merges. The service does not transfer changes between a scenario and its source.

The service reads all data before it makes the dataset. If the store then rejects the data, an empty dataset stays.

Covers:
- `req~scenario~1`
- `req~scenario-isolation~1`
- `req~scenario-omit~1`
- `req~scenario-origin~1`

Needs: impl, utest

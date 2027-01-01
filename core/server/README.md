# The program

It answers the requests of the pages and of other programs. This page is the contract with the pages. The [architecture](../../docs/architecture.md) explains the words.

## Start

```bash
docker compose up -d --wait
(cd core/ui && npm ci && npm run build)
mvn package -DskipTests
java -jar core/server/target/cimnemom-core-server-0.1.0-SNAPSHOT-app.jar --login.test=Ada,Ben,Ines
```

Then open <http://localhost:8080>. Without the second command, the program operates but has no pages. To start with a small grid, drop the files of these two folders on the page: `core/server/src/test/resources/hammarvattnet` and `core/server/src/test/resources/schemas`.

The file [settings.properties](settings.properties) contains all settings with their defaults. You can set each one in the command, as `login.test` above.

## Rules of all addresses

- A request and its answer are JSON. An unknown parameter or field is an error.
- A time is in UTC, for example `2031-05-01T12:00:00Z`. A period does not include its end.
- `ref` is the address of a grid: `study:ID` is the newest state, `earlier:CHANGE` is the state after this change, and `unsaved:DRAFT` is the state with your unsaved change.
- An error has one of the statuses 400, 401, 403, 404, 405, 409, 413 and 500, and this form. The page makes the sentence:

```json
{"code": "wrong-value", "values": {"property": "Switch.open", "value": "maybe"}}
```

These small forms are in many answers:

```json
{
  "part": {"authority": "http://svedala.sd/CGMES", "profile": "SSH"},
  "object": {"id": "urn:uuid:7b87dfc6-4aa5-474d-939c-f6769c447758", "name": "FS50-ST3_L1-S", "type": "Breaker"},
  "property": {"id": "http://iec.ch/TC57/CIM100#Switch.open", "name": "Switch.open", "unit": null},
  "value": {"text": "true", "object": null},
  "change": {"id": "0b0c…", "at": "2031-05-01T12:05:00Z", "who": "Ada", "text": "Maintenance of line 1", "parts": []}
}
```

If a value is a reference, `object` contains the identifier of its object, and `text` contains the name. The name of an object can be null.

## Login

| Request | Answer |
|---|---|
| `GET /api/me` | `{"name": "Ada", "test": ["Ada", "Ben", "Ines"]}`. The name is null before the login |
| `POST /api/login` with `{"name": "Ada"}` | The same. A cookie keeps the name |

## Look at a grid

| Request | Answer |
|---|---|
| `GET /api/grids` | The studies: `[{"ref": "study:…", "title": "Week 18", "from": "…", "until": "…", "zone": "Europe/Stockholm", "changed": change}]` |
| `GET /api/grids/{ref}` | `{"state": "earlier:…", "title": "…", "from": "…", "until": "…", "zone": "…", "entries": [{"part": part, "from": "…", "until": "…", "version": "…"}]}`. `state` is the address of exactly this state |
| `GET /api/grids/{ref}/types?at=` | `[{"type": "Breaker", "count": 12}]` |
| `GET /api/grids/{ref}/objects?at=&type=&text=&to=&offset=` | `{"total": 12, "objects": [object]}`, in the sequence of the names. `text` is a part of the name. `to` gives the objects that refer to this object. Only `at` is necessary |
| `GET /api/grids/{ref}/values?at=&property=Switch.open&property=…` | For each property, its objects and their value: `{"Switch.open": {"urn:uuid:…": "false"}}`. A reference is an identifier. The answer has no limit, thus the page asks only for small grids |
| `GET /api/grids/{ref}/object?at=&id=` | One object, see below |
| `GET /api/grids/{ref}/history` | `[change]`, with the newest one first |

One object has all properties that its schema permits. `values` is empty if the property is absent:

```json
{
  "object": {"id": "urn:uuid:7b87…", "name": "FS50-ST3_L1-S", "type": "Breaker"},
  "parts": [{
    "part": {"authority": "http://svedala.sd/CGMES", "profile": "SSH"},
    "from": "2031-05-01T12:00:00Z",
    "until": "2031-05-01T13:00:00Z",
    "properties": [{
      "property": {"id": "http://iec.ch/TC57/CIM100#Switch.open", "name": "Switch.open", "unit": null},
      "about": "The attribute tells if the switch is considered open …",
      "kind": "boolean",
      "choices": [],
      "values": [{"text": "false", "object": null}]
    }]
  }]
}
```

`kind` is `boolean`, `number`, `text`, `time`, `choice` or `object`. For `choice`, the list `choices` contains all possible values.

## Change a grid

| Request | Answer |
|---|---|
| `POST /api/drafts` with `{"grid": "study:…"}` or `{"study": {"title": "…", "from": "…", "until": "…", "zone": "Europe/Stockholm"}}` | `{"id": "…", "of": "study:…", "grid": "unsaved:…"}` |
| `GET /api/drafts` | Your unsaved changes, in the same form |
| `DELETE /api/drafts/{id}` | Empty |
| `POST /api/drafts/{id}/edits` with `{"part": part, "from": "…", "until": "…", "object": "urn:uuid:…", "property": "http://…", "values": ["true"]}` | Empty. The period comes from the object. An empty list deletes the property |
| `POST /api/drafts/{id}/undo` with `{"change": "…"}` | Empty. The draft then takes this change back |
| `GET /api/drafts/{id}/preview` | See below |
| `POST /api/drafts/{id}/decisions` with `{"preview": 3, "conflict": 0, "mine": true}` | Empty. `conflict` is the position in the list of this preview |
| `POST /api/drafts/{id}/save` with `{"text": "…", "preview": 3}` | `{"grid": "study:…", "change": change}`. You can send it again after an error of the connection |

The preview tells what a save does at this moment:

```json
{
  "number": 3,
  "canSave": false,
  "changes": [{
    "part": {"authority": "http://svedala.sd/CGMES", "profile": "SSH"},
    "from": "2031-05-01T12:00:00Z",
    "until": "2031-05-01T13:00:00Z",
    "kind": "changed",
    "statements": 2,
    "more": 0,
    "objects": [{
      "object": {"id": "urn:uuid:d945…", "name": "FS50-ST3_L2-S", "type": "Breaker"},
      "kind": "changed",
      "properties": [{
        "property": {"id": "http://iec.ch/TC57/CIM100#Switch.open", "name": "Switch.open", "unit": null},
        "before": [{"text": "false", "object": null}],
        "after": [{"text": "true", "object": null}]
      }]
    }]
  }],
  "conflicts": [{
    "part": {"authority": "http://svedala.sd/CGMES", "profile": "SSH"},
    "from": "2031-05-01T12:00:00Z",
    "until": "2031-05-01T13:00:00Z",
    "object": {"id": "urn:uuid:3a6b…", "name": "HAMMARVATTNET_G1", "type": "SynchronousMachine"},
    "savedBy": {"id": "0b0c…", "at": "2031-05-01T12:05:00Z", "who": "Ada", "text": "…", "parts": []},
    "properties": [{
      "property": {"id": "http://iec.ch/TC57/CIM100#RotatingMachine.p", "name": "RotatingMachine.p", "unit": "MW"},
      "before": [{"text": "-4.20678", "object": null}],
      "saved": [{"text": "-2.5", "object": null}],
      "mine": [{"text": "-3.5", "object": null}]
    }]
  }],
  "checks": [{
    "check": "example/voltage",
    "required": true,
    "findings": [{"code": "too-high", "values": {"limit": "420"}, "objects": [{"id": "urn:uuid:090b…", "name": "HAMMARVATTNET ST3", "type": "Substation"}]}]
  }]
}
```

- `kind` is `new`, `changed` or `deleted`. A complete new or deleted part has no `objects`. `more` counts the changed objects that the answer does not contain.
- A conflict usually has one property. It has more if one side deleted the object.
- `checks` contains only checks with findings. Two codes belong to the core: `check-absent` and `check-failed`.
- A save that stops has the status 409. The answer contains the new preview, which replaces the old one:

```json
{"code": "not-saved", "values": {"reason": "conflicts"}, "preview": {"number": 4}}
```

The reasons are `conflicts`, `required-check`, `new-preview` (the grid changed, and a check finds something new), `no-changes` and `busy`. If only the grid changed, the save continues. The change then contains only your part, and the history contains both.

## Import files

1. `POST /api/files?name=EQ.xml` with the bytes of one file. The answer is `{"id": "…"}`. CIMXML files and the RDFS files of the profiles are possible.
2. `POST /api/jobs` with this request. `grid` can replace `study`. The same `key` never imports two times:

```json
{"kind": "import", "key": "any text", "input": {"study": {"title": "…", "from": "…", "until": "…", "zone": "…"}, "files": ["…"], "save": false, "text": null}}
```

3. `GET /api/jobs/{id}` tells the state: `running`, `done`, `failed` or `stopped`. `DELETE` stops it. If `save` is false, `draft` names an unsaved change. If it is true, `saved` has the same form as the answer of a save:

```json
{"id": "…", "kind": "import", "state": "done", "progress": 1.0, "result": {"draft": "…", "saved": null, "unknown": []}, "error": null}
```

`unknown` contains the properties that no schema describes. The import keeps them. `error` has the form of all errors.

## Other addresses

| Request | Answer |
|---|---|
| `GET /api/events` | Server-sent events: `saved` with `{"grid": "study:…", "change": change}`, and `job` with your job. `ready` is the first one. After a new connection, read the data again, because events can get lost |
| `GET` or `PUT /api/admin/profiles` | `[{"profile": "EQ", "applies": "study"}, {"profile": "SSH", "applies": "hour"}]`. Possible values are `study`, `day`, `hour`, `quarter` and `moment`. An import needs a line for each of its profiles |
| `GET` or `PUT /api/admin/checks` | `[{"check": "example/voltage", "required": true, "available": true}]`. `PUT` needs only the names of the required checks: `["example/voltage"]` |
| `GET /api/components` | `[{"name": "example", "texts": {"en": {"too-high": "The voltage is higher than {limit} kV."}}, "pages": true}]` |
| `GET /api/components/{name}/ui.js` | The [part of the pages](../ui/README.md#the-part-of-a-component), if `pages` is true |
| `GET /api/components/{name}/{path}?…` | An address of the component. Its `README.md` describes it |

## All codes of errors

| Code | Values | Meaning |
|---|---|---|
| `not-logged-in`, `unknown-person` | | Log in first. The test login does not know this name |
| `not-permitted` | `authority`, `profile` | You have no permission to change this part |
| `not-found` | | The address, the object or the draft does not exist, or you cannot see it |
| `unknown-parameter` | `name` | The address does not have this parameter |
| `wrong-request` | `field` | This field is absent or has an incorrect form |
| `too-large` | `bytes` | The file is larger than the setting `upload.size` |
| `decide-first` | | Decide the conflicts before the next edit |
| `outdated-preview` | | The number is not the number of the last preview |
| `not-saved` | `reason` | See the save of a draft |
| `only-the-newest-state` | `grid` | A change starts from `study:…` |
| `wrong-value`, `unknown-property`, `no-schema` | `property`, `value`, `profile` | The schema in the study does not permit this edit |
| `no-time`, `wrong-time`, `outside-the-study` | `time` | The time of the file does not agree with the study |
| `profile-not-decided` | `profile` | The administrator did not set how long a file of this profile applies |
| `no-header`, `no-profile`, `no-authority` | | The header of the file is not complete |
| `difference-model`, `not-xml`, `not-cimxml`, `not-a-schema` | `reason` | The import supports full models in CIMXML, and RDFS files |
| `internal` | | An error of the program. The log of the server contains the details |

An error of an import also has the value `file`.

## Texts of a component

The file `texts.json` in the resources of a component contains a sentence for each code and language. `{limit}` is a value of the finding. `{at, time}` is a time in UTC, and the page shows it in the time zone of the user.

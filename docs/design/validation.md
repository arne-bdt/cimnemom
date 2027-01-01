# Design: Validation

The requirements are in [validation.md](../requirements/validation.md). Apache Jena validates the data.

### SHACL Interface
`dsn~shacl-interface~3`

Status: approved

`POST /{dataset}/shacl` contains the shapes in the body, or the parameter `shapes` selects a graph with shapes. The parameter `graph` selects a graph for the validation, and a client can repeat it. The server validates the selected graphs together. Without the parameter, the store returns an error, because an empty default graph conforms to all shapes. The NMM service then selects all graphs of the [context](contexts.md). If there are no shapes, the server returns an error.

Covers:
- `req~validate~1`
- `req~stored-shapes~1`
- `req~no-shapes~1`

Needs: impl, utest

### Time Limit for SHACL
`dsn~shacl-time-limit~2`

Status: approved

Jena has no time limit for a validation. The store ends it after the time limit for queries, in the same way as a [query](sparql-access.md#end-of-a-query). The validation examines the end at three places:

- when it reads a triple of the data
- at each step of the validator, for example before each constraint
- during the comparison of a text with `sh:pattern`, after each 1024 characters. For this, the store has its own version of this constraint. The results are the same.

Covers:
- `req~validation-time-limit~1`

Needs: impl, utest

### Open Validations of a User
`dsn~open-validations~1`

Status: approved

A user can start validations until 50 of them are open (`nmm.max-validations`). An open validation waits or operates. For the next one, the answer has the status 429 and the code `too_many`. Without the login, all clients together are one user.

The limit does not apply to the validations that the [rule sets](#rule-sets) start after a change. A large import needs many of them, and without them the data would have no reports.

Covers:
- `req~concurrent-work~2`

Needs: impl, utest

### Validation of an Import
`dsn~import-validation~3`

Status: approved

The parameter `shapes` of an import selects a graph of the branch. The NMM service sends the changes and this parameter to the store. The store calculates the new state and validates the imported data together with all data that it uses. If there is a result with the severity `sh:Violation`, it makes no commit. It returns the status 422, the number of violations and the first 100 violations. Warnings have no effect. During the validation, other clients can read but not change the dataset. A client of the store can validate each RDF Patch in the same way.

Covers:
- `req~validate-import~1`

Needs: impl, utest

### Disabled Shapes
`dsn~disabled-shapes~2`

Status: approved

The parameter `disable` contains the IRI of a shape, and a client can repeat it. If the parameter `shapes` selects the shapes, the client can also send `disable` as a form in the body, because an address has a limit. The server sets `sh:deactivated` in a copy of the shapes. If the IRI is not in the shapes, the server returns an error. A shape without an IRI cannot be disabled.

Covers:
- `req~disable-shape~1`

Needs: impl, utest

### Vocabulary of a Query
`dsn~vocabulary-check~2`

Status: approved

`POST /{dataset}/vocabulary-check` accepts a query or an update as its body. The usual parameters select the version of the schemas. The service does not execute the query. The library `cimvocabcheck-core` of OpenCGMES examines it.

To limit the time, the service accepts a maximum of 102,400 characters (`nmm.max-check-size`). For a longer query, the answer has the status 413 and the code `too_large`.

The answer is a JSON object. `isValid` is false if there is an error. `findings` contains for each problem the severity, a code, a message, the position and the name.

The service accepts a name if one of the schemas contains it, or if it is a name of the [report](contexts.md#report). It does not compare the name with the graph in the query. The reason is that one graph can contain the data of more than one profile, for example EQ, OP and SC.

Covers:
- `req~vocabulary-check~1`

Needs: impl, utest

### Descriptions of Profiles
`dsn~profile-descriptions~1`

Status: approved

Each description is in the graph `cgmes:profile:NAME`, for example `cgmes:profile:SSH`. Thus it has versions, the same as the schemas. OpenCGMES reads one `prof:Profile` with its resources ([ADR 24](../adr/0024-move-dx-prof-to-opencgmes.md)). `prof:hasRole` tells if a resource contains the vocabulary, constraints or validation rules. `prof:isProfileOf` contains the necessary profiles without a version. The server finds the applicable version in the dataset.

The identifier of a resource is the `owl:versionIRI` of the file with the shapes. If this is not equal, the name of the file is sufficient.

Covers:
- `req~profile-descriptions~1`

Needs: impl, utest

### Analysis of Shapes
`dsn~profile-analysis~2`

Status: approved

The class `ProfCatalog` of OpenCGMES reads the names of the classes and properties in the shapes, also in their SPARQL queries. It compares them with the schemas:

- A set belongs to the profile whose schema contains all names. If two profiles contain them, the IRI of the shapes can select one of them. Otherwise, the set belongs to the two.
- If three or more profiles contain all names, the set belongs to all data together.
- If only some schemas together contain the names, the set belongs to the profile that needs the others.
- A profile also needs the schema with the subclasses of the classes that the shapes select.

A description has priority over this analysis. The service keeps the results for the last versions [in memory](../server-settings.md#caches-of-the-nmm-service).

Covers:
- `req~profile-shapes~1`
- `req~profile-generation~1`

Needs: impl, utest

### Findings about Descriptions
`dsn~profile-findings~1`

Status: approved

Each finding has a code:

| Code | Meaning |
|---|---|
| `PROF-001` | The description and the schema have different versions. |
| `PROF-002` | The dataset does not contain shapes of the description. |
| `PROF-004` | The dataset has no schema for a necessary profile. |
| `PROF-010` | The shapes use names of a profile that the description does not contain. |
| `PROF-011` | A different profile supplies necessary subclasses. |
| `PROF-012` | No shape uses a name of a necessary profile. |
| `PROF-013` | Two profiles need each other. |
| `PROF-014` | Shapes in the description belong to a different profile. |

For each set of shapes, the list also contains the names that no schema contains.

Covers:
- `req~profile-findings~1`

Needs: impl, utest

### Interface for Profiles
`dsn~profile-interface~1`

Status: approved

`GET /{dataset}/profiles` returns all profiles and all sets of shapes with these facts. `POST` adds a description or a ZIP archive with descriptions. `GET /{dataset}/profiles/{name}` returns one description as RDF/XML. If it does not exist, or with `generate=true`, the service makes it. A client can change the result and send it with `POST`.

Covers:
- `req~profile-descriptions~1`
- `req~profile-generation~1`
- `req~profile-findings~1`

Needs: impl, utest

### Plan of a Validation
`dsn~validation-plan~1`

Status: approved

For each set of shapes, the service selects the graphs of the [context](contexts.md):

- the graphs of its own profile, the boundaries and the common data
- the graphs of the profiles whose names the shapes use
- for the role `validation`, also all profiles that the own profile needs
- the headers, if the shapes use them

Sets for all data get all graphs. The service adds only the statements `rdfs:subClassOf` of the schemas. Thus a rule for `cim:Switch` also applies to a breaker. If the shapes use only names of operating data, they do not examine the structural data. They then cannot find a new load without a power. Such a set also needs a name from the structural data, for example `cim:Equipment.EquipmentContainer`. The report names each set that did not operate, and the cause. The names `NotSolvedMAS` and `SolvedMAS` select if a set is for data with the result of a power flow. The setting `NMM_SOLUTION_PROFILE` contains the profile with this result.

Covers:
- `req~profile-shapes~1`

Needs: impl, utest

### Rule Sets
`dsn~rule-sets~4`

Status: approved

The graph `cgmes:rule-sets` contains the rule sets of a dataset. `GET` and `PUT /{dataset}/rule-sets` read and replace them as JSON. `PUT` needs the [right "Rules"](login.md#right-for-the-rules). Each rule set has these members:

| Member | Meaning |
|---|---|
| `name`, `title` | The names for a program and for a person |
| `profiles` | Use all sets of shapes that apply to the profiles of the data |
| `shapes` | The names of more sets of shapes |
| `severities` | The [own severities](#own-severities) of single rules |
| `gate` | The rule set is a [quality gate](#quality-gates). The default is `false`. |
| `needs` | For a quality gate: the profiles whose data must exist, for example `SSH` |
| `appliesTo` | The [type of the datasets](studies.md#type-of-a-dataset) in which the rule set operates: `MASTER_DATA` or `STUDY`. Without it, the rule set operates in the two types. |
| `edit`, `commit`, `branch`, `merge` | `OFF`, `BACKGROUND` or `REQUIRED` |
| `project` | `OFF` or `BACKGROUND`, for the [open projects](projects.md#rules-for-the-future-grids) |
| `onlyNew` | Only new results stop an action. This is the default. |
| `severity` | The lowest severity that stops an action: `VIOLATION`, `WARNING` or `INFO` |

`edit` applies to temporary branches, and `commit` to all other branches. Without a configuration, the service validates each commit and the open projects in the background with all sets that apply. A study gets a copy of all rule sets, and only this copy applies to it. A rule set for the other type starts no validation, stops no action and is not in the list of the gates. A gate for a power flow thus applies only to studies. `GET /{dataset}/rule-sets` returns all rule sets, and a user can start each one. The version before a change contains the applicable rules, thus a change cannot disable its own validation.

**Deleted sets of shapes:** `PUT` rejects a name in `shapes` that the dataset does not contain. It accepts the name if one of the present rule sets already has it. Otherwise one deleted set would stop each change of all rule sets.

**Incorrect graph:** a client can change the graph with SPARQL Update, or with a merge. The service examines the result before the commit, and rejects a graph that it cannot read. The reason is that nobody knows the applicable rules after such a commit, and that each later change of the data must stop. A program can write such a graph directly into the store. Then the service accepts only a change that corrects the graph, and the new rule sets apply to this change.

Covers:
- `req~rule-sets~2`
- `req~rule-triggers~1`

Needs: impl, utest

### Own Severities
`dsn~own-severities~1`

Status: approved

An entry of `severities` contains:

| Member | Meaning |
|---|---|
| `shape` | The IRI of a node shape or a property shape |
| `severity` | `VIOLATION`, `WARNING`, `INFO` or `OFF` |
| `reason` | The reason, with a maximum of 200 characters |
| `author`, `time` | The service writes them. It ignores the values of the client. |

**Meaning:** the entry has the same effect as a changed `sh:severity` or `sh:deactivated` at this shape. It applies in all sets of the rule set.

- A result names its rule in `sh:sourceShape`. The severity of a node shape has no effect on its property shapes. A property shape in a node shape needs its own entry.
- `OFF` for a node shape also stops its property shapes. The service uses the parameter `disable` for `OFF`.
- A result of a rule without an IRI refers to a blank node. Its name is different in each report, thus the rule always keeps its published severity. A user can only stop the node shape around it, or leave out the set.

**Time of the calculation:** `OFF` applies before the validation. All other values apply when the service reads the stored report. Thus a changed severity needs no new validation. A change to or from `OFF` needs one. The reason is that a stopped rule has no results, and that a rule can be slow or give an error.

**Storage:** each entry is one resource in the graph `cgmes:rule-sets`, and it refers to its rule set. Its name contains the name of the rule set and a hash of the IRI. Thus the entries have versions, and a merge finds different entries for the same rule as a conflict. One graph also needs only one [permission](login.md#right-for-the-rules).

**Input:** the service rejects a new or changed entry without a reason, and two entries for the same IRI in one rule set. All rule sets of a dataset together can have 2,000 entries. The service sends the rules with `OFF` to the store in the body of a request, and this body has the [smallest limit](operation.md#limits-for-requests). An equal entry in the rule set with the same name keeps its author and time.

An IRI that the shapes do not contain is no error, because new shapes can leave out a rule. The [web interface](web-interface-validation.md#severities-of-many-rules) names it.

A person with the right can write a different author with SPARQL Update. The [history](versions.md) always contains the correct login name.

The own severities do not apply to `POST /{dataset}/shacl` and to the [validation of an import](#validation-of-an-import), because these requests use no rule set.

Covers:
- `req~own-severities~1`
- `req~severity-reason~1`
- `req~rule-sets~2`

Needs: impl, utest

### Quality Gates
`dsn~quality-gates~3`

Status: approved

The service calculates the status of a gate for one or more authorities at one time. It uses the rule set in the selected version of the data. The first row that applies gives the status:

| Status | Condition |
|---|---|
| `LIMITED` | The user cannot read all data of the context |
| `NOT_PASSED` with the cause `NO_DATA` | The context has no data for a profile in `needs`, or this data depends on a model that the server does not know. This also applies if the data uses an [object that the valid boundary does not contain](contexts.md#missing-objects-of-a-boundary). |
| `RUNNING` | A validation of this input waits or operates. A validation whose end the service [could not save](#reports) does not count. |
| `NOT_PASSED` with the cause `ERROR` | A set of shapes gave an error, the validation failed, or the service cannot make the context |
| `NOT_PASSED` with the cause `RESULTS` | A result has the severity of the member `severity`, or a higher one |
| `NOT_EXAMINED` with the cause `NO_SHAPES` | There is a report, but no set of shapes applies to the data. With the member `profiles`, also if no set operated for a profile in `needs`. |
| `PASSED` | There is a report about this input |
| `OUT_OF_DATE` | There is only a report about a different input, for the same rule set, branch, authorities and time, and the user can read it |
| `NOT_EXAMINED` | There is no such report |

**Necessary data:** only the member `needs` tells which data a gate cannot do without. If a set of shapes does not operate because its data is absent, the gate can pass. The reason is that a gate for a power flow can contain sets for TP, but a node-breaker model has no TP. The answer contains the number of these sets. An unknown model has an effect only if the data of a profile in `needs` depends on it. An example is an SSH without its EQ. A header that names a [different version of a boundary](contexts.md#versions-of-boundaries-and-common-data) does not stop a gate.

**Necessary shapes:** with the member `profiles`, the service selects the sets. A person with the right "Configure" can delete a set, and nothing would name it. Thus each profile in `needs` must have a set that operated. If the gate names its sets in `shapes`, a deleted set gives an error. The author of the gate then decides which profiles they examine.

The member `onlyNew` has no effect here. A validation that failed gives no `OUT_OF_DATE`. `OUT_OF_DATE` needs a branch without the parameter `asOf`. For all other versions, the status is then `NOT_EXAMINED`, because the last report about the branch can be newer than the version.

**Input of a validation:** the service makes a hash of all facts that can change the results:

- the authorities and the scenario time. If a request gives no time and the data has only one, the service uses this time.
- the name, the revision and the identifier of the exchanged model of each graph in the context. The header of an exchanged model never changes.
- the last change of the schemas, the shapes and the descriptions of the profiles
- the members `profiles` and `shapes`, and all rules with `OFF`
- the setting `NMM_SOLUTION_PROFILE`

The table `validation` contains this hash in a column with an index. A second column identifies the rule set, the branch, the authorities and the time. Thus the service finds all reports for an answer with three queries, and reads no results. A validation gets its hash when it starts. Before this, the service compares the commit, the authorities, the time and the rules. The member `rules` of the [report](#reports) is sufficient for the comparison with the severities.

A report applies to each commit and each branch with the same input. Two gates with the same input also use the same report. The newest one has priority.

**Permissions:** the scopes come only from data that the user can read. `LIMITED` does not tell if there is a report, its result or the names of the hidden data. It gives the same information as the value `limited` of a [context](contexts.md#report).

A change of a rule set starts no validation. If a rule changes to or from `OFF`, the gate is out of date until the next validation.

Covers:
- `req~quality-gates~1`
- `req~gate-permissions~1`

Needs: impl, utest

### Interface for Quality Gates
`dsn~gate-interface~2`

Status: approved

`GET /{dataset}/gates` returns the status of all gates for a version. It needs the right "Read", and it starts no validation.

| Parameter | Meaning |
|---|---|
| `branch`, `commit`, `tag`, `asOf` | The version |
| `mas`, `scenarioTime` | One context, the same as for a validation. The answer then contains one scope. |
| `times` | `newest` (the default) or `all`: each authority at its newest time, or at each of its times. Do not use it together with one context. |
| `from` | With `times=all`: the first time in the answer |
| `ruleSets` | `gates` (the default) or `all`: also the rule sets that are no quality gate. For them, `needs` has no effect. |

```json
{"commit": "0197...", "isLimited": false, "next": null, "gates": [
  {"name": "power-flow", "title": "Ready for power flow", "isGate": true, "severity": "VIOLATION", "status": "NOT_PASSED", "scopes": [
    {"mas": ["http://north.example/CGMES"], "scenarioTime": "2026-01-01T10:00:00Z", "status": "NOT_PASSED", "cause": "RESULTS",
     "missing": [], "models": [], "objects": [], "report": "0197...", "finished": "2026-01-01T11:00:00Z", "message": null, "violations": 3, "warnings": 12, "infos": 0,
     "changed": 9, "off": 2, "sets": 14, "skipped": 2}]}]}
```

`missing` contains the profiles of `needs` without data, or without shapes for the cause `NO_SHAPES`. `models` contains the unknown models that the necessary data depends on. `objects` contains the objects that the necessary data uses and that the context does not contain. The members of an entry are the same as in the [report about the context](contexts.md#report). `severity` is the lowest severity that stops the gate. `off` is the number of rules with `OFF` in the sets that operated. Such a rule has no results, thus the other numbers do not tell that it exists. `message` contains the reason for the cause `ERROR`, if the user can read all data. `sets` is the number of sets that operated, and `skipped` is the number of sets that did not. For `OUT_OF_DATE`, `report` is the old report. For `LIMITED`, all members after `status` are empty.

The status of a gate is the first of these that one of its scopes has: `NOT_PASSED`, `RUNNING`, `OUT_OF_DATE`, `NOT_EXAMINED`, `LIMITED`, `PASSED`. If the user cannot see all authorities, `isLimited` is `true`, and no gate has the status `PASSED`. A gate without a scope is `NOT_EXAMINED`.

With `times=all`, the answer contains a maximum of 200 scopes for each gate, but always one complete time. `next` is the time for the parameter `from` of the next request, or `null`. The status of a gate then applies only to the scopes in the answer.

Covers:
- `req~quality-gates~1`
- `req~gate-permissions~1`

Needs: impl, utest

### Queue of Validations
`dsn~validation-queue~3`

Status: approved

The setting `NMM_VALIDATION_THREADS` contains the number of validations at the same time. After a change, the service finds the authorities and scenario times that the change has an effect on. It starts one validation for each of them. A changed EQ applies to the newest scenario time of its authority. A changed boundary applies to all authorities. Without times, for example in [master data](master-data.md#reads-and-calculations-in-master-data), there is one validation for each authority.

A deleted model is also a change. The service validates the other data of its scenario time. If there is no such data, or if the model was an EQ, it validates the newest time. Many deleted times can leave the same data, for example only an EQ for all times. Then one validation is sufficient. If this data also applies to the newest time, the service uses the newest time. An authority without data gets no validation.

In an edit, a new change replaces the validations that a change started and that did not start to operate. The new validations also examine the authorities and times of the replaced ones. The validations that a user started stay. After a restart, the service continues the open validations. An error in the validation has no effect on the change.

Covers:
- `req~background-validation~1`
- `req~rule-triggers~1`

Needs: impl, utest

### Validation before an Action
`dsn~validation-gate~3`

Status: approved

The service makes the new commit beside the branch and validates it. If the rules permit the change, it moves the branch to this commit. If a different client changed the branch, the service does all steps again. For a new branch, it validates the start of the branch. The deletion of a complete model is also a change.

If the rules do not permit the action, the answer has the status 422 and the code `rules`. It contains the commit and the identifiers of the reports. If the commit saves a temporary branch, it exists only [as long as this branch](versions.md#temporary-branches). The action also stops if a set of shapes gave an error, also if a different set has only old results. It continues if no set applies to the data.

The [own severities](#own-severities) of the version before apply to the two sides of each comparison. The member `needs` of a quality gate has no effect on an action.

With `onlyNew`, the service compares the results with the report about the version before. Two results are equal if they have the same object, path, value, shape and message.

Covers:
- `req~validation-gate~1`
- `req~old-violations~1`

Needs: impl, utest

### Reports
`dsn~validation-reports~3`

Status: approved

The table `validation` contains the reports with their commits. The results are N-Triples with gzip. Each result refers to its set of shapes. If a client deletes commits or a dataset, the service deletes their reports. The end of a validation does not bring a deleted report back.

If the database gives no answer at the end of a validation, the service cannot save the result. The report then has the status `FAILED`, and its message tells the user to start the validation again. The statuses are `QUEUED`, `RUNNING`, `CONFORMS`, `VIOLATIONS`, `INCOMPLETE`, `FAILED`, `NOTHING` and `REPLACED`. `INCOMPLETE` means that a set of shapes gave an error. `NOTHING` means that no set applies.

The results always contain the published severity. The status and the numbers `violations`, `warnings` and `infos` apply after the [own severities](#own-severities). A report also has these members:

| Member | Meaning |
|---|---|
| `rulesCommit` | The commit whose rule sets applied. It also contains the reasons of the own severities. |
| `changed` | The number of results whose own severity is different from the published one |
| `off` | The number of rules with `OFF` in the sets that operated |
| `rules` | One entry for each rule with results: `shapes`, `shape`, `published`, `severity` and `results` |

`shapes` is the name of the set, and `shape` is the IRI of the rule. All rules of a set without an IRI and with the same published severity are one entry, and its `shape` is `null`.

In `steps`, each set that did not operate has the member `reason`: `NO_DATA`, `DATA_IS_SOLVED` or `DATA_IS_NOT_SOLVED`.

Covers:
- `req~validation-reports~1`

Needs: impl, utest

### Interface for Validations
`dsn~validation-interface~2`

Status: approved

`POST /{dataset}/validations?rules=NAME` starts a validation and immediately returns its identifier. The version parameters, `mas` and `scenarioTime` select the data. `GET /{dataset}/validations` lists the reports from new to old, and `commit` selects one commit. The list does not contain the member `rules`. `GET /{dataset}/validations/{id}` returns one of them, and `/report` returns the results as RDF.

The last two requests accept the parameter `rules=NAME` together with a version. The service then applies this rule set of this version to the stored results. The status, the numbers and the own severities in the answer change, but the stored report does not. If the rule set needs a [new validation](#own-severities), the member `needsValidation` is `true`.

At its end, the RDF report names each rule with results whose own severity is different from the published one. The statement has the IRI of the rule as its subject, and the property `ownSeverity` from the vocabulary of cimnemom. The value is the IRI of the severity in SHACL. For `OFF`, it is `Off` from the vocabulary of cimnemom.

Covers:
- `req~validation-reports~1`
- `req~background-validation~1`

Needs: impl, utest

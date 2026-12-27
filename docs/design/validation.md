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
`dsn~shacl-time-limit~1`

Status: approved

Jena has no time limit for a validation. Thus the server gives Jena a graph that examines the time when Jena reads a triple. After the time limit for queries, this graph stops the validation with an error.

Covers:
- `req~validation-time-limit~1`

Needs: impl, utest

### Validation of an Import
`dsn~import-validation~3`

Status: approved

The parameter `shapes` of an import selects a graph of the branch. The NMM service sends the changes and this parameter to the store. The store calculates the new state and validates the imported data together with all data that it uses. If there is a result with the severity `sh:Violation`, it makes no commit. It returns the status 422, the number of violations and the first 100 violations. Warnings have no effect. During the validation, other clients can read but not change the dataset. A client of the store can validate each RDF Patch in the same way.

Covers:
- `req~validate-import~1`

Needs: impl, utest

### Disabled Shapes
`dsn~disabled-shapes~1`

Status: approved

The parameter `disable` contains the IRI of a shape, and a client can repeat it. The server sets `sh:deactivated` in a copy of the shapes. If the IRI is not in the shapes, the server returns an error. A shape without an IRI cannot be disabled.

Covers:
- `req~disable-shape~1`

Needs: impl, utest

### Vocabulary of a Query
`dsn~vocabulary-check~1`

Status: approved

`POST /{dataset}/vocabulary-check` accepts a query or an update as its body. The usual parameters select the version of the schemas. The service does not execute the query. The library `cimvocabcheck-core` of OpenCGMES examines it.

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
`dsn~profile-analysis~1`

Status: approved

The class `ProfCatalog` of OpenCGMES reads the names of the classes and properties in the shapes, also in their SPARQL queries. It compares them with the schemas:

- A set belongs to the profile whose schema contains all names. If two profiles contain them, the IRI of the shapes can select one of them. Otherwise, the set belongs to the two.
- If three or more profiles contain all names, the set belongs to all data together.
- If only some schemas together contain the names, the set belongs to the profile that needs the others.
- A profile also needs the schema with the subclasses of the classes that the shapes select.

A description has priority over this analysis. The service keeps the result of the last 8 versions in memory.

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

Sets for all data get all graphs. The service adds only the statements `rdfs:subClassOf` of the schemas. Thus a rule for `cim:Switch` also applies to a breaker. The report names each set that did not operate, and the cause. The names `NotSolvedMAS` and `SolvedMAS` select if a set is for data with the result of a power flow. The setting `NMM_SOLUTION_PROFILE` contains the profile with this result.

Covers:
- `req~profile-shapes~1`

Needs: impl, utest

### Rule Sets
`dsn~rule-sets~2`

Status: approved

The graph `cgmes:rule-sets` contains the rule sets of a dataset. `GET` and `PUT /{dataset}/rule-sets` read and replace them as JSON. Each rule set has these members:

| Member | Meaning |
|---|---|
| `name`, `title` | The names for a program and for a person |
| `profiles` | Use all sets of shapes that apply to the profiles of the data |
| `shapes` | The names of more sets of shapes |
| `disabled` | The IRIs of shapes that the validation ignores |
| `edit`, `commit`, `branch`, `merge` | `OFF`, `BACKGROUND` or `REQUIRED` |
| `project` | `OFF` or `BACKGROUND`, for the [open projects](projects.md#rules-for-the-future-grids) |
| `onlyNew` | Only new results stop an action. This is the default. |
| `severity` | The lowest severity that stops an action |

`edit` applies to temporary branches, and `commit` to all other branches. Without a configuration, the service validates each commit and the open projects in the background with all sets that apply. A scenario gets a copy. The version before a change contains the applicable rules, thus a change cannot disable its own validation.

Covers:
- `req~rule-sets~1`
- `req~rule-triggers~1`

Needs: impl, utest

### Queue of Validations
`dsn~validation-queue~1`

Status: approved

The setting `NMM_VALIDATION_THREADS` contains the number of validations at the same time. After a change, the service finds the authorities and scenario times that the change has an effect on. It starts one validation for each of them. A changed EQ applies to the newest scenario time of its authority. A changed boundary applies to all authorities.

In an edit, a new change replaces the validations that did not start. After a restart, the service continues the open validations. An error in the validation has no effect on the change.

Covers:
- `req~background-validation~1`
- `req~rule-triggers~1`

Needs: impl, utest

### Validation before an Action
`dsn~validation-gate~1`

Status: approved

The service makes the new commit beside the branch and validates it. If the rules permit the change, it moves the branch to this commit. If a different client changed the branch, the service does all steps again. For a new branch, it validates the start of the branch.

If the rules do not permit the action, the answer has the status 422 and the code `rules`. It contains the commit and the identifiers of the reports. If the commit saves a temporary branch, it exists only [as long as this branch](versions.md#temporary-branches). The action also stops if a set of shapes gave an error. It continues if no set applies to the data.

With `onlyNew`, the service compares the results with the report about the version before. Two results are equal if they have the same object, path, value, shape and message.

Covers:
- `req~validation-gate~1`
- `req~old-violations~1`

Needs: impl, utest

### Reports
`dsn~validation-reports~1`

Status: approved

The table `validation` contains the reports with their commits. The results are N-Triples with gzip. Each result refers to its set of shapes. If a client deletes commits, the service deletes their reports. The statuses are `QUEUED`, `RUNNING`, `CONFORMS`, `VIOLATIONS`, `INCOMPLETE`, `FAILED`, `NOTHING` and `REPLACED`. `INCOMPLETE` means that a set of shapes gave an error. `NOTHING` means that no set applies.

Covers:
- `req~validation-reports~1`

Needs: impl, utest

### Interface for Validations
`dsn~validation-interface~1`

Status: approved

`POST /{dataset}/validations?rules=NAME` starts a validation and immediately returns its identifier. The version parameters, `mas` and `scenarioTime` select the data. `GET /{dataset}/validations` lists the reports from new to old, and `commit` selects one commit. `GET /{dataset}/validations/{id}` returns one of them, and `/report` returns the results as RDF.

Covers:
- `req~validation-reports~1`
- `req~background-validation~1`

Needs: impl, utest

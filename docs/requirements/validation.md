# Requirements: Validation

The language for the rules is SHACL.

### Validate a Version
`req~validate~1`

Status: approved

When a client sends SHACL shapes, the server must validate the selected version and return a SHACL validation report.

Covers:
- `feat~validation~1`

Needs: dsn

### Use Stored Shapes
`req~stored-shapes~1`

Status: approved

When a client selects a graph with shapes, the server must validate with these shapes.

Rationale: All clients then use the same rules.

Covers:
- `feat~validation~1`

Needs: dsn

### Reject a Validation without Shapes
`req~no-shapes~1`

Status: approved

If there are no correct shapes, the server must report an error.

Rationale: Without shapes, the report always tells that the data conforms.

Covers:
- `feat~validation~1`

Needs: dsn

### Stop a Slow Validation
`req~validation-time-limit~1`

Status: approved

If a validation is slower than the configured limit, the server must stop it and report an error.

Rationale: One slow rule must not block the computer.

Covers:
- `feat~validation~1`

Needs: dsn

### Validate an Import
`req~validate-import~1`

Status: approved

If a client selects shapes for an import and the new data has a violation, the server must reject the import and list the violations.

Rationale: Incorrect data must not enter the store without a decision.

Covers:
- `feat~validation~1`
- `feat~model-exchange~1`

Needs: dsn

### Disable a Rule
`req~disable-shape~1`

Status: approved

The server must ignore the shapes that the client disables for one validation.

Rationale: Some published rules are not applicable to all models.

Covers:
- `feat~validation~1`

Needs: dsn

### Find Incorrect Names in a Query
`req~vocabulary-check~1`

Status: approved

The server must tell for a query or an update which classes and properties are not in the schemas of the dataset.

Rationale: A query with an incorrect name returns an empty answer, and this looks like a correct answer.

Covers:
- `feat~schemas~1`
- `feat~sparql-access~1`

Needs: dsn

### Find the Shapes for a Profile
`req~profile-shapes~1`

Status: approved

The server must know for each set of shapes the profiles that it applies to and the other profiles that it needs.

Rationale: A rule about loads can need the equipment. Without this data, the report is incorrect.

Covers:
- `feat~validation~1`

Needs: dsn

### Use Descriptions of Profiles
`req~profile-descriptions~1`

Status: approved

A client can load, read and replace the descriptions of the profiles in the format DX-PROF of the W3C.

Rationale: ENTSO-E publishes such descriptions for CGMES.

Covers:
- `feat~validation~1`

Needs: dsn

### Make a Missing Description
`req~profile-generation~1`

Status: approved

If a profile has no description, the server must make one from the schemas and the shapes.

Rationale: Many profiles have no published description.

Covers:
- `feat~validation~1`

Needs: dsn

### Find Errors in a Description
`req~profile-findings~1`

Status: approved

The server must tell where a description does not agree with the schemas and the shapes.

Rationale: An incomplete description causes incorrect reports.

Covers:
- `feat~validation~1`

Needs: dsn

### Define Rule Sets
`req~rule-sets~2`

Status: approved

A client can define rule sets for different tasks, for example for a power flow or for a short-circuit calculation. A rule set can apply to master data, to studies or to both. This includes quality gates.

Covers:
- `feat~validation~1`

Needs: dsn

### Select the Time of a Validation
`req~rule-triggers~1`

Status: approved

For each rule set, a client can select if the server validates changes in an edit, commits, new branches and merges. The choices for each action are: off, in the background, and before the action.

Covers:
- `feat~validation~1`

Needs: dsn

### Continue During a Validation
`req~background-validation~1`

Status: approved

During a validation in the background, the server must accept other requests and changes.

Rationale: Usual editing must not wait for the rules.

Covers:
- `feat~validation~1`

Needs: dsn

### Stop an Action with Violations
`req~validation-gate~1`

Status: approved

If a rule set must pass before an action and it does not pass, the server must reject the action and name the reports.

Covers:
- `feat~validation~1`

Needs: dsn

### Ignore Old Violations
`req~old-violations~1`

Status: approved

A client can select that only new violations stop an action.

Rationale: Imported data often contains violations that the user of a small change cannot correct.

Covers:
- `feat~validation~1`

Needs: dsn

### Keep the Reports
`req~validation-reports~1`

Status: approved

The server must keep each report together with the commit that it is about.

Covers:
- `feat~validation~1`

Needs: dsn

### Own Severity of a Rule
`req~own-severities~1`

Status: approved

A user with the [necessary right](login.md) must be able to give a rule an own severity in a rule set: violation, warning, info, or off. The server must not change the published shapes. A report must show the published severity and the own severity.

Rationale: Some published rules are too strict for some tasks.

Covers:
- `feat~validation~1`

Needs: dsn

### Reason for an Own Severity
`req~severity-reason~1`

Status: approved

The server must keep the reason, the person and the time of each own severity.

Rationale: Nobody can then hide a published rule without a trace.

Covers:
- `feat~validation~1`

Needs: dsn

### Quality Gates
`req~quality-gates~1`

Status: approved

A client can mark a rule set as a quality gate. For each version of the data, the server must tell which quality gates it passes. The possible answers are: passed, not passed, out of date, not examined, and running.

A gate is not passed if a result has the severity that stops an action, or a higher one, after the own severities. It is also not passed if a set of shapes gave an error. Results that the data had before also count.

Rationale: A user then sees if the data is ready for a task, for example for a power flow.

Covers:
- `feat~validation~1`

Needs: dsn

### Quality Gates and Permissions
`req~gate-permissions~1`

Status: approved

If a user cannot read all data that a quality gate examines, the server must not tell this user that the data passes. It must also not disclose a result about this data.

Covers:
- `feat~validation~1`
- `feat~permissions~1`

Needs: dsn

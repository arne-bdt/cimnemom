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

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

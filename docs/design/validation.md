# Design: Validation

The requirements are in [validation.md](../requirements/validation.md). Apache Jena validates the data.

### SHACL Interface
`dsn~shacl-interface~1`

Status: approved

`POST /{dataset}/shacl` contains the shapes in the body, or the parameter `shapes` selects a graph with shapes. The parameter `graph` selects one graph for the validation. Without it, the server validates all graphs together. If there are no shapes, the server returns an error.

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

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

# Requirements: Schemas

### Schemas from the User
`req~own-schemas~1`

Status: approved

The server must operate with each RDFS file of a CIM profile that the operator or a client supplies.

Rationale: CGMES, the network codes and national profiles have new versions at different times. The program must not contain them.

Covers:
- `feat~schemas~1`
- `feat~model-exchange~1`

Needs: dsn

### Versions of Schemas
`req~schema-versions~1`

Status: approved

The server must return for each version of a dataset the schemas that describe its models.

Rationale: The meaning of an old model must not change when a new schema arrives.

Covers:
- `feat~schemas~1`
- `feat~versions~1`

Needs: dsn

### Reject a Model without a Schema
`req~unknown-profile~1`

Status: approved

If a dataset has no schema for a profile of a model, the server must reject the model.

Rationale: Without the schema, the server knows neither the datatypes nor the name of the graph.

Covers:
- `feat~schemas~1`

Needs: dsn

### List the Schemas
`req~schema-list~1`

Status: approved

The server must list the identifiers of the schemas for each version of a dataset.

Rationale: A module that needs a special schema can then find out if it can use the data.

Covers:
- `feat~schemas~1`

Needs: dsn

### Profiles from the Program
`req~supplied-profiles~1`

Status: approved

The program must supply a schema and its rules for each kind of data that it defines itself. An administrator must be able to add them to a dataset with one action.

Rationale: Nobody else publishes a profile for the mapping of time series. The [concept](../studies/time-series.md#the-profile) tells what it contains. The schemas of the grid still come from the user.

Covers:
- `feat~schemas~1`

Needs: dsn

### Data That Applies to All Times
`req~independent-profiles~1`

Status: approved

A schema must be able to tell that its data applies to all times and to all versions of the grid. The server must then reject such data if it has a time, a period or a link to a different model.

Rationale: In a test, a mapping with a start time hid the mapping without a time, and no message told it.

Covers:
- `feat~schemas~1`
- `feat~model-exchange~1`

Needs: dsn

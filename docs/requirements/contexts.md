# Requirements: Contexts

The terms are in the [glossary](../glossary.md). The decision is in [ADR 13](../adr/0013-separate-working-data-from-exchanged-models.md).

### Working Data
`req~working-data~1`

Status: approved

The server must keep the data of each authority, profile and scenario time apart. For master data, there are [different rules](master-data.md#names-without-times).

Rationale: A server contains many grids and many hours.

Covers:
- `feat~contexts~1`
- `feat~versions~1`

Needs: dsn

### Links between Working Data
`req~links~1`

Status: approved

The server must record which version of which other data the working data uses.

Rationale: An SSH has a meaning only together with its EQ.

Covers:
- `feat~contexts~1`

Needs: dsn

### Select a Context
`req~context~1`

Status: approved

The server must execute each query, update, validation and export for the authorities and the scenario time that the client selects.

Rationale: The same query then operates with each grid and each hour.

Covers:
- `feat~contexts~1`
- `feat~sparql-access~1`

Needs: dsn

### Resolve the Dependencies
`req~context-dependencies~1`

Status: approved

The server must add all data to a context that the selected data uses directly or indirectly.

Rationale: The SSH of an hour tells which EQ applies.

Covers:
- `feat~contexts~1`

Needs: dsn

### Versions of Boundaries and Common Data
`req~shared-versions~1`

Status: approved

For a boundary and for common data, the server must select the version that is valid at the scenario time. A header that names a different or an unknown version must not cause an error.

If data uses an object that the selected version does not contain, the server must name this object and this data.

Rationale: Not all authorities use a new boundary on the same day. A merged grid can contain only one version of each boundary. ENTSO-E uses the official version, and the header does not decide.

Covers:
- `feat~contexts~1`

Needs: dsn

### Newest Inputs
`req~newest-inputs~1`

Status: approved

If the client does not select a start, the server must use the newest inputs, and only results that agree with them.

Rationale: A result that does not agree with its inputs gives incorrect conclusions.

Covers:
- `feat~contexts~1`

Needs: dsn

### Start from a Profile
`req~context-start~1`

Status: approved

If the client selects a profile as the start, the server must use its newest data and exactly the versions that this data uses.

Rationale: The newest SV can belong to an older SSH.

Covers:
- `feat~contexts~1`

Needs: dsn

### Contexts of Exchanged Models
`req~context-exchanged~1`

Status: approved

The server must make a context from the version or the identifier of an exchanged model.

Rationale: A partner refers to models with these values.

Covers:
- `feat~contexts~1`
- `feat~model-exchange~1`

Needs: dsn

### Earlier Knowledge
`req~context-as-of~1`

Status: approved

The server must resolve a context for each earlier commit and time.

Rationale: A person can then repeat a study.

Covers:
- `feat~contexts~1`
- `feat~versions~1`

Needs: dsn

### Show the Result of the Resolution
`req~context-report~1`

Status: approved

The server must tell for each context which data it selected, which data it left out, which dependencies are missing, and why.

Rationale: The user can then examine the view.

Covers:
- `feat~contexts~1`

Needs: dsn

### No Silent Gaps
`req~context-gaps~1`

Status: approved

If a query names a graph with a result that was left out or a dependency that is missing, the server must return an error.

Rationale: An empty answer looks like a correct answer.

Covers:
- `feat~contexts~1`
- `feat~sparql-access~1`

Needs: dsn

### Compare Two States
`req~compare-states~1`

Status: approved

A user must be able to compare two contexts of a dataset. They can have different scenario times, versions or authorities. One of them can also contain the result of a calculation.

The server must show which properties have different values, and which objects exist only in one context. For numbers, the user must see the largest difference first.

The server must also tell which profiles exist only in one context.

Rationale: After a calculation without a solution, an engineer asks what is different from the last hour. The same question occurs after a new version, and for two results with different parameters.

Covers:
- `feat~contexts~1`

Needs: dsn

### Copy Data to a Different Time
`req~time-copy~1`

Status: approved

A user must be able to copy the inputs of a context to a different scenario time. The copies must refer to each other, and not to the data of the first time.

If there is already data for the new time, the server must return an error. The same applies to master data, because it [has no times](master-data.md#names-without-times).

Rationale: A grid of the future needs its own time before an export. The data of today is also a good start for the next day.

Covers:
- `feat~contexts~1`
- `feat~projects~1`

Needs: dsn

### Topology as an Input
`req~input-topology~1`

Status: approved

If the equipment of an authority has a connection only through its topology (TP), the server must treat this topology as an input. If the equipment has its own connections, the topology must stay a result.

One context can contain the two types of grids. The server must find the type without the help of a user.

Rationale: In a bus-branch grid, nobody can calculate the topology. Without it, no equipment has a connection.

Covers:
- `feat~contexts~1`

Needs: dsn

### Messages about Changes
`req~context-events~2`

Status: approved

The server must let a client subscribe to a context that does not name a version. When the data of this context changes, the server must send the names of the changed graphs. These are the names in the context.

If the client gives no scenario time, the server must use the newest one. A client can also subscribe to all working data of a branch.

After an interruption, the client must get the changes that it missed. The server must not tell a user about data that the user cannot read.

Rationale: A user interface can then show which parts are possibly not current, or read them again.

Covers:
- `feat~contexts~1`

Needs: dsn

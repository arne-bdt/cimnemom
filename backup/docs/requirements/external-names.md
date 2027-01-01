# Requirements: Names in Other Systems

The [analysis for TSO and DSO](../studies/tso-dso-use-cases.md) describes the need.

### Lists of External Names
`req~external-names~1`

Status: approved

The server must keep the external names of objects for each different system and each authority. A list must have versions, in the same way as the grid data.

An object can have more than one name in a system, and more than one object can have the same name.

Rationale: A geographical information system (GIS), a control system and the asset management use different names for the same object. With their names, a planner can compare the systems.

Covers:
- `feat~external-names~1`

Needs: dsn

### Exchange of External Names
`req~external-names-exchange~1`

Status: approved

A client must be able to load, read and delete a list as a table that a spreadsheet can open. If a line is not correct, the server must reject the complete table and tell the number of the line.

Rationale: Each of these systems can export a table. A nightly job can then send it.

Covers:
- `feat~external-names~1`

Needs: dsn

### Permissions for External Names
`req~external-names-permissions~1`

Status: approved

An administrator must select who reads and who changes the external names of each system and each authority.

Rationale: The names of a control system can be secret, also for a user who reads the grid data.

Covers:
- `feat~external-names~1`

Needs: dsn

### External Names in the Web Interface
`req~ui-external-names~1`

Status: approved

The search of the web interface must also find objects with their external names. The page of an object must show these names.

For each list, the web interface must show the names without an object in the selected data, and the names with more than one object.

Rationale: These two results show the gaps between the grid model and the other system.

Covers:
- `feat~external-names~1`
- `feat~web-interface~1`

Needs: dsn

# Requirements: Power Flow with External Modules

An external module calculates the power flow. The decision is in [ADR 28](../adr/0028-connect-calculation-modules-through-http.md).

### Binary Results of Queries
`req~jelly-results~1`

Status: approved

If a client requests the binary format Jelly, the server must supply the result of each query in this format.

Rationale: A large table in JSON is seven times larger, and its conversion needs much more time.

Covers:
- `feat~power-flow~1`
- `feat~sparql-access~1`

Needs: dsn

### One Graph for Each Model
`req~file-view~1`

Status: approved

The server must show a context as one graph for each model. Each graph must contain the header and the objects of the model.

Rationale: Programs that read CGMES files expect this structure.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Import of Models without XML
`req~jelly-import~1`

Status: approved

The server must import full models in the binary format Jelly. The result must be the same as for CIMXML files with the same statements.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Results Refer to Their Inputs
`req~result-inputs~1`

Status: approved

The server must import a result that refers to the exact version of the data that a calculation used. The inputs can contain changes that nobody exported.

If the branch does not contain an input, the server must return an error.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Network for PowSyBl
`req~powsybl-network~1`

Status: approved

The PowSyBl module must read a grid of the server without CIMXML files. The network must be the same as the network that PowSyBl reads from the files of this grid.

If data is missing, the module must return an error.

Covers:
- `feat~power-flow~1`

Needs: dsn

### New Values for a Loaded Network
`req~powsybl-update~1`

Status: approved

If only steady state data (SSH) changed, the PowSyBl module must put the new values into the network that it loaded before. The network must be the same as a new network from the server, without the results of earlier calculations.

Rationale: Users repeat a calculation many times with small changes, and they expect the result almost immediately.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Result of PowSyBl
`req~powsybl-result~1`

Status: approved

The PowSyBl module must send the state of the network to the server without XML.

Covers:
- `feat~power-flow~1`

Needs: dsn

# Requirements: Power Flow with Sparlectra

A second module calculates the power flow with Sparlectra. The decision is in [ADR 30](../adr/0030-calculate-with-sparlectra-in-a-second-module.md). The requirements for all modules are in [power-flow.md](power-flow.md).

### Calculations with Sparlectra
`req~sparlectra-calculations~1`

Status: approved

A module must calculate power flows and outages with Sparlectra. It must read the grid from the server and send its results without CIMXML files.

If the grid contains no topology (TP), the module must calculate it. If the topology is an input, the module must not replace it.

Rationale: The project owner wants a second library for calculations, and a comparison with PowSyBl.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Comparable Results of the Modules
`req~sparlectra-comparison~1`

Status: approved

The results of PowSyBl and Sparlectra must agree for a sample grid. A test must compare the voltages, the power flows, the violated limits and the outages.

Rationale: A user can trust a result more if two independent programs calculate it.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Optional Module
`req~sparlectra-start~1`

Status: approved

The usual start of the system must not include the Sparlectra module. If an operator adds it, the first calculation after the start must need only some seconds more than the next ones.

Rationale: Most users need only one module. Julia usually compiles a program at its first use. The user would wait [much longer](../adr/0030-calculate-with-sparlectra-in-a-second-module.md#comparison-of-the-speed).

Covers:
- `feat~power-flow~1`

Needs: dsn

# Design: Power Flow with Sparlectra

The requirements are in [sparlectra.md](../requirements/sparlectra.md). The decision and the measurements are in [ADR 30](../adr/0030-calculate-with-sparlectra-in-a-second-module.md).
The code is in `src/sparlectra`, and its tests are in `tests/sparlectra`. The module has the [interface of all modules](power-flow.md#interface-of-a-module). It has the functions `POWER_FLOW` and `OUTAGES`, but not `CAPACITY`.

### Data of the Grid
`dsn~sparlectra-data~1`

Status: approved

The module asks for the models of the context. Then it reads each graph of EQ, SSH and TP with one query in Jelly. A small decoder makes the objects of Sparlectra from it. Sparlectra usually makes them from CIMXML. The module does not read SV, because this is an older result.

- **Memory:** the equipment of the last two grids stays in memory. The key contains the exact links to the data. SSH comes from the server for each calculation.
- **Topology:** if a terminal has no connectivity node, the TP model is an input. Without this model, the calculation fails. In all other cases, the module ignores the TP model and calculates the nodes from the switches.
- **Boundary:** a boundary of CGMES 3.0 contains no nominal voltage. The module then uses the voltage of the connected equipment.
- **Identifiers:** the identifier of a new node depends on its connectivity nodes. Thus the same grid always gives the same nodes.

Covers:
- `req~sparlectra-calculations~1`

Needs: impl, utest

### Voltages and Reactive Limits
`dsn~sparlectra-power-flow~1`

Status: approved

Sparlectra solves the equations. The module controls the generators, because Sparlectra 2.1.2 has these problems:

- Its import makes the reactive limits symmetrical. For example, 0 to 350 Mvar becomes -350 to 350 Mvar. The module sets the limits of the data again. If both limits are equal and not 0, the generator supplies this reactive power, but not at a reference node.
- Its solver can keep a generator at the wrong limit. The module examines the result. If a voltage is wrong by more than 0.01 per unit, it uses its own method.
- It cannot use a generator with remote voltage control as the reference. The module itself changes the voltage of these generators.
- It moves transformers independently if they control the same voltage with different controls. Then parallel transformers get very different positions, and a large current flows between them.

The method of the module calculates the power flow, and then examines each generator. A generator above its limit keeps the limit. A generator that could reach its voltage again gets its control back, but only one time. The better one of the two results applies.

In some grids, no result is correct for all generators. The result then contains the number of generators that do not reach their voltage.

All transformers that control the voltage of the same node are thus one group. The first one in operation controls the voltage, and the others make the same steps. If the node is at the opposite side of a transformer, this one keeps its position. The tap changers move only after the first solution. If they do not stop, there is no solution. The result contains the number of voltages that the tap changers do not reach.

A part of the grid without a generator gets no voltage. Each other part has its own reference node.

The start values come from a DC power flow. If there is no solution, the module tries neutral values, and then smaller steps.

Covers:
- `req~sparlectra-calculations~1`
- `req~sparlectra-comparison~1`

Needs: impl, utest

### Limits after a Power Flow
`dsn~sparlectra-limits~1`

Status: approved

The rules for loading, time and voltage are the same as for [PowSyBl](power-flow.md#limits-in-powsybl). All sets of limits apply.

Covers:
- `req~calculation-limits~1`

Needs: impl, utest

### Outages with Sparlectra
`dsn~sparlectra-outages~1`

Status: approved

The module calculates the power flow without an outage first. Then it makes a copy of the network for each outage and calculates it from the voltages before it. If there is no solution, it tries neutral start values. The number of threads is the number of parallel calculations.

The elements are lines, transformers and generators in operation. The rules for the violations and the sequence are the same as for [PowSyBl](power-flow.md#outages-with-powsybl). The exchange with other grids is not a lost load and not a lost generation. A part of the grid without a connection to the reference node before the outage does not count as supplied. The module makes only one report at a time.

It does not use the function of Sparlectra for outages. Its authors announced the license AGPL for this part.

Covers:
- `req~calculation-outages~1`
- `req~sparlectra-calculations~1`

Needs: impl, utest

### Results of Sparlectra
`dsn~sparlectra-results~1`

Status: approved

The result is an SV model in Jelly with voltages, power flows, tap steps, sections of shunts and islands. The tap steps contain no rounding errors. It has the links to the exact inputs. A TP model is only in the result if the module calculated the topology.

The SV model contains no power flows of switches, because Sparlectra does not calculate them.

If more than one result waits for the same branch, the module sends them together in one commit.

Covers:
- `req~sparlectra-calculations~1`

Needs: impl, utest

### Container of the Module
`dsn~sparlectra-start~1`

Status: approved

The file `compose.sparlectra.yaml` adds the module to the system. The usual file `compose.yaml` does not contain it.

The build of the image compiles Julia code to machine code. It uses a small example grid for this, with one part and with two parts. It also deletes the files of Sparlectra with the license AGPL, and it fails if a file with this license stays. `Manifest.toml` contains the exact version of each library, and the `Dockerfile` contains the SHA-256 value of Julia.

The compiled code operates on each processor of the type x86-64 or ARM64. On x86-64, there is a second form with AVX2.

Covers:
- `req~sparlectra-start~1`

Needs: impl

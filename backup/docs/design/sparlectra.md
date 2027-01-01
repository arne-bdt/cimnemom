# Design: Power Flow with Sparlectra

The requirements are in [sparlectra.md](../requirements/sparlectra.md). The decision and the measurements are in [ADR 30](../adr/0030-calculate-with-sparlectra-in-a-second-module.md).
The code is in `src/sparlectra`, and its tests are in `tests/sparlectra`. The module has the [interface of all modules](power-flow.md#interface-of-a-module). It has the functions `POWER_FLOW` and `OUTAGES`, but not `CAPACITY`.

### Data of the Grid
`dsn~sparlectra-data~3`

Status: approved

The module asks for the models of the context. Then it reads each graph of EQ, SSH and TP with one query in Jelly. A small decoder makes the objects of Sparlectra from it. Sparlectra usually makes them from CIMXML. The module does not read SV, because this is an older result. If a model or an [object of a boundary](contexts.md#missing-objects-of-a-boundary) is missing, the calculation fails, unless the client permits it.

- **Memory:** the equipment of the last grids stays in memory ([`sparlectra.networks`](../server-settings.md#module-sparlectra)). The key contains the exact links to the data. SSH comes from the server for each calculation.
- **Topology:** if a terminal has no connectivity node, the TP model is an input. Without this model, the calculation fails. In all other cases, the module ignores the TP model and calculates the nodes from the switches.
- **Boundary:** a boundary of CGMES 3.0 contains no nominal voltage. The module then uses the voltage of the connected equipment. If a terminal has no connectivity node, it gets the node of the boundary with the same topological node. With this node, Sparlectra finds the two sides of a boundary.
- **Identifiers:** the identifier of a new node depends on its connectivity nodes. Thus the same grid always gives the same nodes.

Covers:
- `req~sparlectra-calculations~1`

Needs: impl, utest

### Equipment out of Service in Sparlectra
`dsn~sparlectra-switch-service~1`

Status: approved

The rule is the [same as for PowSyBl](power-flow.md#equipment-out-of-service-in-powsybl). Sparlectra itself obeys the service status of the equipment that it imports. It does not know equivalent shunts.

The module calculates the topology itself. There, a switch that is out of service is open. Sparlectra knows only the values `true` and `false`. XML Schema also permits 1 and 0, thus the module changes them.

Covers:
- `req~switch-service~1`

Needs: impl, utest

### Voltages and Reactive Limits
`dsn~sparlectra-power-flow~3`

Status: approved

Sparlectra solves the equations. The module controls the generators, because Sparlectra 2.1.2 has these problems:

- Its import makes the reactive limits symmetrical. For example, 0 to 350 Mvar becomes -350 to 350 Mvar. The module sets the limits of the data again. If both limits are equal and not 0, the generator supplies this reactive power, but not at a reference node.
- Its solver can keep a generator at the wrong limit. The module examines the result. If a voltage is wrong by more than 0.01 per unit, it uses its own method.
- It cannot use a generator with remote voltage control as the reference. The module itself changes the voltage of these generators.
- It moves transformers independently if they control the same voltage with different controls. Then parallel transformers get very different positions, and a large current flows between them.

The method of the module calculates the power flow, and then examines each generator. A generator above its limit keeps the limit. A generator that could reach its voltage again gets its control back, but only one time. The better one of the two results applies.

If both methods have no solution, the tap changers and shunts keep their positions until the generators have a stable state. They move after that. Before each new method, the module sets the complete network back to its earlier state.

In some grids, the module finds no result that is correct for all generators. The result then contains the number of generators that do not reach their voltage. The name of the value is the same as for [PowSyBl](power-flow.md#voltage-targets-in-powsybl). The module counts all generators that control a voltage with an error of more than 0.001 per unit. Compensators and generators with a constant reactive power do not count.

All transformers that control the voltage of the same node are thus one group. The first one in operation controls the voltage, and the others make the same steps. If the node is at the opposite side of a transformer, this one keeps its position. The tap changers move only after the first solution. The result contains the number of voltages that the tap changers do not reach.

Some tap changers go up and down without an end. For example, a step moves generators to a limit, and the next step has the opposite effect. After the number of steps in `sparlectra.max-control-steps`, the module holds the tap changers that moved in both directions at their last position, and calculates again. If the others do not stop either, there is no solution. The next method starts with all tap changers free. The report about outages does not tell which tap changers the module held.

A part of the grid without a generator gets no voltage. Each other part has its own reference node.

The start values come from a DC power flow. If there is no solution, the module tries neutral values, and then smaller steps.

Covers:
- `req~sparlectra-calculations~1`
- `req~sparlectra-comparison~1`
- `req~voltage-targets~1`

Needs: impl, utest

### Distribution of the Imbalance
`dsn~sparlectra-imbalance~1`

Status: approved

Each generator with active power compensates a part of the imbalance. This also applies to a generator at its reactive limit, and to one without voltage control. The rule is the same for outages and for the control of tap changers. The exchange with other grids and the converters have a constant power.

Sparlectra uses only the generators that control a voltage at the start of a solution. Its documentation describes this. But the module changes generators at a limit and then starts a new solution. They would then compensate nothing. Thus the module calculates the factors itself, and gives them to Sparlectra with the mode `:imported`.

If the user selects the participation factors of the data, the module does not change them.

Covers:
- `req~sparlectra-calculations~1`
- `req~sparlectra-comparison~1`

Needs: impl, utest

### Static Var Compensators
`dsn~sparlectra-compensators~1`

Status: approved

A compensator controls its voltage if the SSH model enables this. Sparlectra stops the control if the target differs by more than 0.005 per unit from the start voltage. It expects the voltage of an SV model there. But the module reads no SV, thus it sets the control again.

In old data, the compensator has no object for its control. The module then uses the mode and the voltage of the compensator itself.

If the control object is off or controls a different value, the compensator does not control the voltage. This also applies if the compensator itself contains a mode and a voltage.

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
`dsn~sparlectra-outages~2`

Status: approved

The module calculates the power flow without an outage first. Then it makes a copy of the network for each outage and calculates it from the voltages before it. If there is no solution, it tries neutral start values. The setting [`sparlectra.report-threads`](../server-settings.md#module-sparlectra) contains the number of threads.

The elements are lines, transformers and generators in operation. The rules for the violations and the sequence are the same as for [PowSyBl](power-flow.md#outages-with-powsybl). The exchange with other grids is not a lost load and not a lost generation. A part of the grid without a connection to the reference node before the outage does not count as supplied. The setting `sparlectra.reports` limits the reports at the same time.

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

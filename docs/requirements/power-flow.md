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
`req~powsybl-network~2`

Status: approved

The PowSyBl module must read a grid of the server without CIMXML files. The network must be the same as the network that PowSyBl reads from the files of this grid. The only exception is [equipment out of service](#equipment-out-of-service).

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

### Grids with and without Connectivity Nodes
`req~mixed-topology~1`

Status: approved

The PowSyBl module must calculate a grid in which some authorities have connectivity nodes and others do not. The switch positions of the first type must have an effect.

If a terminal has no connection in the data, the module must return an error. A result must never replace a topology that is an input.

Rationale: With an old or missing topology, a power flow can have a solution that looks correct.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Equipment out of Service
`req~switch-service~1`

Status: approved

Equipment that is out of service must have no effect in a calculation. Equipment without a value for its service status is in service.

Rationale: Without this rule, a calculation can connect two separate parts of the grid. It can also use a line that is out of service.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Generators That Do Not Reach Their Voltage
`req~voltage-targets~1`

Status: approved

A generator can stay at a reactive limit although it could bring its voltage nearer to the target. If a power flow has such a solution, the result must contain the number of these generators.

Rationale: The library reports a success in this case. The user must know that the result can be wrong.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Calculations in Modules
`req~calculations~1`

Status: approved

The server must let a user start a power flow for a selected context. More than one module can be available, and the user selects the module for each calculation.

The server must tell the progress and the reason for a failure.

Rationale: Different modules have different functions, and a user can compare their results.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Result of a Calculation
`req~calculation-results~1`

Status: approved

The server must keep the result of each calculation separate from the results of other calculations. It must not change the selected branch until the user accepts the result.

The history must contain the module, its version, the parameters that the user changed, and the commit of the inputs.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Parameters of a Module
`req~calculation-parameters~1`

Status: approved

The user must see and change the parameters of a module before a calculation. The server must reject a value that the module does not permit.

The server must remember the module and the parameters for each user.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Limited Rights of a Module
`req~calculation-rights~1`

Status: approved

A module must not have more rights than the user of the calculation. It must only be possible to read the inputs and to write the result of this calculation. After the end of the calculation, the module must have no access.

Rationale: The modules come from different sources.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Internal Data and Calculations
`req~calculation-internal~1`

Status: approved

A module must not get data of an [internal profile](login.md#internal-profiles), also if the user of the calculation can read it. A change of this data must not make a result old, and must not make a new network necessary.

Rationale: The modules come from different sources. Internal data does not describe the grid.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Quick Repetition of a Calculation
`req~calculation-speed~1`

Status: approved

If only steady state data (SSH) changed after the last calculation of the same grid, the PowSyBl module must not read the grid again.

The user must see the values of the result before the server stores it.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Violated Limits
`req~calculation-limits~1`

Status: approved

After a power flow, the user must see each object that violates a limit in the data. This is an overload, or a voltage outside of its limits. The user must see the value, the limit, and how long the equipment permits this value.

For many times, the user must see the worst time of each object.

Rationale: The first question after a power flow is if the grid is safe.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Outages
`req~calculation-outages~1`

Status: approved

The server must let a user examine what happens if one element of the grid fails (N-1). The elements are lines, transformers and generators in operation. The user must have a selection by type and by nominal voltage.

The user must see each outage that violates a limit, that has no solution, or that leaves a load without a supply. The most serious outages must be first.

A violation is important only if the outage causes it, or makes it clearly larger.

Rationale: A transmission grid must stay safe after the failure of one element. A planner of a distribution grid also needs this answer.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Capacity for Connections
`req~calculation-capacity~1`

Status: approved

The server must let a user calculate how much power a new connection can have at each voltage level. The new connection is a load or a generation. The user must have a selection by nominal voltage, and control of the largest power and of the power factor.

The user must see the power, and the first limit that more power violates. The places with the smallest power must be first.

Rationale: A distribution system operator gets many requests for new connections, for example for solar plants, heat pumps and charging stations. The table gives a first answer without a detailed analysis for each request.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Calculation of Many Times
`req~calculation-times~1`

Status: approved

The server must let the user select one scenario time, the times of one day, or all times for one calculation. The server must calculate more than one time in parallel. A failure of one time must not stop the others.

Rationale: The data of a day has 96 times.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Critical Times of a Study
`req~critical-times~1`

Status: approved

After a power flow for many times, the user must see at which time the grid has the largest problem. The user must also see how long each limit is violated, with the start, the end and the worst value of each period.

If the result does not contain a value for a time, the user must see this. The server must not replace such a value.

Rationale: An overload for a quarter of an hour needs a different action than an overload for a complete day.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Loadings and Voltages in the Data
`req~grid-state~1`

Status: approved

The user must see the loadings, the violated limits, the voltages and the losses of the grid at one time or at many times. The web interface must read them from the present data. Each user who can read the data must see them, also for results that came from a file.

If the results of a power flow are absent or outdated at some times, the user must see these times. The user must never see such a time as a time without a violated limit. The same applies if the results contain no value for one of the limits, or if the user cannot read all data.

Rationale: The results are in the data. A separate report is an old copy after each change, and other users do not see it.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Results over Time
`req~results-over-time~1`

Status: approved

The user must see the loading and the voltage of many objects at many times in one table. Objects with a violated limit must come first. The user must be able to show the objects near their limit, the objects without a comparison, and all others.

- The user must be able to select one column for each hour or one column for each time. An hour must show the worst of its values. The user must be able to open all values of an hour.
- These states must look different, also without color: violated, near the limit, good, no result, and not compared.
- The user must see when the limit of the selected object is violated: the start and the end of each period, and the worst value.
- The authorities can have results at different times. The user must see at which times the results of an authority are absent.
- The table must be clear for 24 hours and for 96 quarter hours. It must also operate for one time, for irregular times, for gaps, and for days of 23 or 25 hours. With times for one week, the user must be able to select a part.
- The figures, the curve, the drawing and the table must show the same selected time and the same selected object.

Rationale: The user wants to see the largest problem first. The next questions are when it starts, how long it stays, and which other objects have the same pattern.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Drawing of the Problems
`req~results-drawing~1`

Status: approved

Next to the values of the selected time, the user must see a small drawing of the grid. It must show where the objects with a violated limit and the objects near their limit are. The user must be able to open each of them, and the large diagram or map.

The drawing must also help if the data contains no diagram and no locations, and if the grid is large. If an object with a violated limit is not in the drawing, the page must tell this.

Rationale: A list does not show that five problems have one cause in one area.

Covers:
- `feat~power-flow~1`

Needs: dsn

### Overview of the Calculations
`req~calculation-overview~1`

Status: approved

The user must see all own calculations of all datasets in one list. The list must show the status, the start, the duration, the number of times and the reason for a failure. The status is waiting, running, successful, failed or stopped.

The user must be able to stop a calculation at each moment before its end. The list must show later that the user stopped it.

Rationale: A calculation of many times needs much time, and the user does other work. A stop also makes the module free for other users.

Covers:
- `feat~power-flow~1`

Needs: dsn

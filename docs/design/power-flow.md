# Design: Power Flow with External Modules

The requirements are in [power-flow.md](../requirements/power-flow.md). The decision and the measurements are in [ADR 28](../adr/0028-connect-calculation-modules-through-http.md).
The code of the PowSyBl module is in `src/powsybl`. It is a service of its own.

The usual sequence of a calculation:

1. The user selects a context, a module and the parameters. The NMM service makes a temporary branch and a key, and sends the request to the module.
2. The module reads the context with the key and calculates.
3. The module writes the result into the temporary branch. The user then accepts or discards it.

### Results in Jelly
`dsn~jelly-results~1`

Status: approved

The store writes tables as `application/x-jelly-sparql` and graphs as `application/x-jelly-rdf`. The formats are the last ones in the list. Thus a client gets them only if its header `Accept` names them.

Covers:
- `req~jelly-results~1`

Needs: impl, utest

### One Graph for Each Model
`dsn~file-view~1`

Status: approved

With the parameter `view=files`, a query reads the [context](contexts.md) in a different form. Each selected model is one named graph with the header and the objects:

| Name | Content |
|---|---|
| `cgmes:file:EQ:north:20260101T000000Z` | A grid |
| `cgmes:boundary-file:EQ:border` | A boundary |
| `cgmes:common-file:EQ:common` | Common data |

The part after `file:` is the [key](model-exchange.md#names-of-graphs) of the working data. The default graph is the union of all models. A client can select other graphs with the parameters `default-graph-uri` and `named-graph-uri`. The other names of the context are not visible, but `cgmes:context` contains the report.

If data changed after its last exchange, it has no exchanged model. Its header then has the name of the working data and the commit as its identifier, for example `cgmes:model:SSH:north:20260101T000000Z#COMMIT`.

Nobody can change data through these names.

Covers:
- `req~file-view~1`

Needs: impl, utest

### Models in Jelly
`dsn~jelly-import~2`

Status: approved

`POST /{dataset}/cimxml` also accepts `application/x-jelly-rdf`. A document with triples is one full model. In a document with quads, each named graph is one full model, and the names of the graphs have no meaning. Each model contains one header and its objects. A ZIP archive can contain many documents with the suffix `.jelly`, and one commit then contains all of them.

The service then does the same as for CIMXML. If a value has no datatype, it gets the datatype of its property from the schema.

Covers:
- `req~jelly-import~1`

Needs: impl, utest

### Links to Working Data
`dsn~working-data-links~1`

Status: approved

A header can depend on [working data](contexts.md#working-data) and its commit. The form is the same as in the file view, and the [report](contexts.md#report) contains the two parts. Such a model is new working data:

- It replaces the current data with the same key.
- The register does not contain its identifier. An export makes an exchanged model with the usual version and dependencies.
- If one link leads to the data of a different link, the other link becomes an [exact dependency](contexts.md#exact-dependencies). Thus a program can name all data that it used.

If the branch does not contain the commit, or if the user cannot read the data, the service returns the status 409. If only newer data exists, the service accepts the result. The report then shows why the context does not contain it.

Covers:
- `req~result-inputs~1`

Needs: impl, utest

### PowSyBl Reads from the Service
`dsn~powsybl-queries~6`

Status: approved

PowSyBl sends SPARQL queries to its interface `TripleStore`. The class `NmmTripleStore` implements it and sends the queries to the service. The conversion of PowSyBl stays the same.

1. The module reads the report of the context. All queries then read the commit of this report.
2. It defines the prefixes, and then sends all queries without parameters at the same time. PowSyBl waits only for the result that it needs next. All calculations together send no more queries at the same time than the setting [`powsybl.query-threads`](../server-settings.md#module-powsybl).
3. Each query has one request, also if PowSyBl repeats it.

The class compensates these differences:

| PowSyBl expects | The service supplies |
|---|---|
| Text without a datatype | Numbers and booleans. The class changes the comparisons in the queries. |
| Identifiers with `#_` | Identifiers with `urn:uuid:` |
| The profile in the name of the graph, for example `_EQ_` | The names of the file view |
| No equal rows | All rows |

PowSyBl selects some data by the sequence of the rows, but SPARQL does not define it. The class sorts the rows. Thus the same data always gives the same network.

PowSyBl finds the nodes of a boundary with the profile in an `md:FullModel` header. A header with DCAT does not always contain this profile, and the boundary points then have a different class. Without these nodes, PowSyBl does not connect the grids, but the power flow can have a solution all the same. Thus the class finds a boundary with the name of its graph, and it reads the two classes. If a new version of PowSyBl uses a different query, an error occurs.

A move can make a [boundary point inside a substation](moves.md#new-boundary-points). Such a node connects a line with a switch. PowSyBl can join only two lines at a boundary point. The class thus gives PowSyBl a usual node if the selected grids contain a switch and other equipment at the node, without the injections. It also leaves out the injections there if the two sides are in the network, because they replace the other side. If the network contains only one side, the node stays a boundary point, and the injection applies.

PowSyBl does not use a tie flow at a switch if the network contains the two sides. The calculated interchange of a control area then does not contain this switch. The tie flow at the line on the other side is correct.

An error occurs if a model or an [object of a boundary](contexts.md#missing-objects-of-a-boundary) is missing. An error also occurs if there is no EQ or SSH, or if the header of a grid is not an `md:FullModel`. A client can permit missing models and objects. An error also occurs if terminals have neither a connectivity node nor a topological node.

Covers:
- `req~powsybl-network~2`

Needs: impl, utest

### PowSyBl Reads Only the Changes
`dsn~powsybl-updates~5`

Status: approved

A network in memory can get the values of a newer commit or of a different time. The module compares the [report](contexts.md#report) with the report of the last import:

| Difference | Result |
|---|---|
| SSH data | The same network with new values |
| SV data, and TP data that is a [result](contexts.md#role-of-a-topology) | None. They have no effect on the next calculation |
| An SSH value that disappeared, but not `Equipment.inService` | A new network, because PowSyBl keeps the previous value |
| All other data, or different authorities | A new network |

1. The module keeps all SSH statements in memory. It gets the [differences](versions.md) between the two commits. For a different time, or if the newer commit does not contain the older one, it reads all statements and compares them.
2. It keeps the rows of the queries that PowSyBl uses for an update. It puts the new values into these rows.
3. PowSyBl then does its usual update with these rows. The state of the [equipment out of service](#equipment-out-of-service-in-powsybl) changes only in the copy for PowSyBl.

The network also gets the scenario time of the new data, because PowSyBl writes this time into the results.

The class `ChangedRows` puts a value into a row only if the query shows this value and does not use it for a different purpose. It also needs one old value and one new value for each object. In all other cases, the service answers the query again.

Before an update, the module deletes the reference priorities of all generators. PowSyBl otherwise keeps the priority of a generator that was out of service.

PowSyBl makes a switch for each terminal that is not connected, and its search for these switches is slow. The module omits this step if no terminal has a new connection status and no equipment has a new service status.

If an error occurs, the network can contain old and new values. The client must then load it again.

Covers:
- `req~powsybl-update~1`

Needs: impl, utest

### Equipment out of Service in PowSyBl
`dsn~powsybl-switch-service~1`

Status: approved

PowSyBl ignores `Equipment.inService` of all equipment. It reads only the positions of the switches and the connections of the terminals. The class `ServiceStatus` thus finds the equipment that is out of service. It uses the SSH statements that the module keeps in memory, and needs no additional query.

**Rule:** the module obeys each value. Equipment without a value is in service.

The class of an object comes from the EQ model, because an SSH model can use only the general class `Equipment`. An object with `Switch.open` in SSH is a switch.

**Effect:** the class `NmmTripleStore` changes only the copy of the rows for PowSyBl:

- A switch is open.
- The terminals of other equipment have no connection.
- An equivalent injection also has no power and does not control the voltage.

The rows in memory keep the values of the data. Thus an [update](#powsybl-reads-only-the-changes) stays correct if a position, a connection or a service status changes. If a new version of PowSyBl reads these values with different columns, an error occurs.

**Known limit:** the service status of busbar sections and generating units has no effect.

Covers:
- `req~switch-service~1`

Needs: impl, utest

### PowSyBl Sends Its Results
`dsn~powsybl-results~4`

Status: approved

PowSyBl writes its results only with the Java interface for XML documents. The class `TripleWriter` implements this interface, but it makes statements and no text. An unknown call is an error.

The module sends the SV model. If the grid contains connectivity nodes, PowSyBl calculates the topological nodes, and the module also sends the TP model. In a grid without them, the voltages refer to the nodes of the input, and the module sends no TP. The two models are in one Jelly document, thus the branch gets one commit. The headers name the EQ, SSH and TP data that the module read.

PowSyBl gives a new random identifier to each object of the SV model. The module replaces it with an identifier that depends on the class and on the object with this state, for example the terminal. Thus only the values change between two results, and the services write approximately half of the statements.

**Voltage at a border:** the data does not always contain a topological node for the point between two grids. PowSyBl then makes one node in TP for the two halves of the line. But in SV, each half gets its own node, and TP does not contain these nodes. The class `BorderVoltages` puts the node of TP into SV.

Each node at a border gets the voltage that PowSyBl calculated for the end of the line there. If one half has no connection, the other half supplies the voltage. If PowSyBl calculated no voltage, the SV contains none for this node.

PowSyBl cannot read its injections for slack nodes again in such a grid. Thus the module does not write them.

Covers:
- `req~powsybl-result~1`

Needs: impl, utest

### Mixed Grids in PowSyBl
`dsn~powsybl-mixed-grids~1`

Status: approved

PowSyBl knows only one type for the complete network. If one EQ has no connectivity nodes, it takes the connections of all authorities from TP. After a change of the switches, this topology is old, and the result is incorrect.

The class `MixedModel` changes this if only some terminals have a connectivity node. PowSyBl then reads the complete network as a node-breaker grid. A terminal without a connectivity node uses its topological node. If a connectivity node belongs to this topological node, for example at a boundary, the terminal uses the connectivity node. Thus the grids have a connection. The class also applies if all terminals have a connectivity node, but the headers do not name the profile for operation.

The class also applies if no terminal has a connectivity node, but PowSyBl finds a node-breaker grid in the headers. This is usual in CGMES 3.0. PowSyBl alone then stops with an error. If the headers agree with the terminals, PowSyBl reads the grid without this class.

PowSyBl makes its own nodes for the complete network. The class `GivenTopology` corrects its results:

- **Authorities with an input topology:** the voltages refer to the nodes of the input. If PowSyBl joins two of these nodes, each one gets the voltage. The nodes of a boundary also get their voltage, and each flow keeps its terminal. The module writes no topology for these authorities.
- **All other authorities:** the TP model contains only their terminals and nodes.

The module returns an error in these cases:

- The selected authority of the result has an input topology, but other authorities need a calculated one. The new TP would replace the input.
- The switches divide a node of the input into two parts with a different voltage.

**Known limit:** one incorrect terminal without a connectivity node has the same effect in a node-breaker grid. Its topology becomes an input. Then these two errors can also occur there, for example after a change of the switches or after new equipment. The module cannot know which terminals are incorrect. Thus the message contains their number and one example. The user must correct EQ.

Covers:
- `req~mixed-topology~1`

Needs: impl, utest

### Modules in the Configuration
`dsn~calculation-modules~2`

Status: approved

Each setting `nmm.modules.NAME` contains the address of one module. If a module does not answer, the other modules stay available.

`GET /modules` supplies the description of each module: its name, its title, its version, its parameters, its [limits](#interface-of-a-module), and if it answers.

Covers:
- `req~calculations~1`
- `req~calculation-parameters~1`

Needs: impl, utest

### Interface of a Module
`dsn~calculation-module-interface~11`

Status: approved

Each module must supply this interface. It can use any language. A module that has only the function `CHECK` needs only `/description` and `/checks`. All others need no `/checks`.

| Request | Function |
|---|---|
| `GET /description` | The title, the version, the functions, the parameters and the limits |
| `PUT /calculations/{id}` | Start a calculation. The answer is 202, or an error with the member `detail` if a parameter is not correct. If the module already has a calculation with this identifier, the answer is 409, and the calculation continues. |
| `GET /calculations/{id}?after=STATUS` | The status, the reason for a failure, and the result. The answer waits until the status is different from `STATUS`, but not longer than the setting `status-wait` of the module. |
| `DELETE /calculations/{id}` | Stop the calculation if it did not end. The answer is 204. |
| `POST /checks` | Answer [one question of a workflow](workflows.md#checks-with-a-module) |

A parameter has a name, a title, a description, a group, a type, the usual value `initial`, the permitted values, and the mark `advanced`. Only the name, the title and the type are necessary. The types are `BOOLEAN`, `INTEGER`, `NUMBER`, `TEXT` and `LIST`. All values are texts. If the parameter has the member `function`, only this function uses it.

The list `limits` tells the limits that a client can notice. An entry has the members `setting` (the complete name, for example `powsybl.max-outages`), `value` and, for a time, `unit` with the value `s`. The part of the name after the first point is the same for each module: `max-violations`, `max-outages`, `max-outage-violations`, `calculations`, `reports`, `kept` and `status-wait`. A module without this list also operates, but the page then cannot tell which setting an administrator can increase. The settings of [PowSyBl](../server-settings.md#module-powsybl) and [Sparlectra](../server-settings.md#module-sparlectra) contain the meanings and the defaults.

The functions are `POWER_FLOW`, `OUTAGES`, `CAPACITY` and `CHECK`. A module without the list `functions` has only the power flow.

A request to `/checks` has this content. The list `authorities` is empty for all authorities. The list `scenarioTimes` contains the times of the study, and it can be empty.

```json
{"dataset": "tomorrow", "commit": "01a2c67b-dda7-7553-ba5d-b6b55cc19bc8",
 "authorities": [], "scenarioTimes": ["2022-06-16T23:30:00Z", "2022-06-17T00:30:00Z"],
 "parameters": {}, "key": "5f0c..."}
```

The answer has the status 200. The member `answer` is one of the names in the definition of the workflow. The members `text` and `values` are optional. They have the same visibility as the other texts and numbers of a module.

```json
{"answer": "missing", "text": "1 of 2 scenario times have a result that agrees with the present data.",
 "values": [{"name": "Scenario times", "value": "2", "unit": null},
            {"name": "With a result", "value": "1", "unit": null}]}
```

If the module cannot answer, it sends a different status with the member `detail`. The status 400 to 499 tells that a repetition does not help, except for 429. The setting [`nmm.calculations.max-check-answer`](../server-settings.md#calculations-in-the-nmm-service) limits the size of the answer. The other parts of this item are about calculations.

The request contains `dataset`, `commit`, `branch`, `authorities`, `scenarioTime`, `authority`, `incomplete`, `key`, `message`, `parameters` and `function`. The member `commit` is the version of the inputs, and `branch` gets the result. Only a power flow has a result for the model. For the other functions, `branch` is empty. The member `authority` is the authority of the result. If `incomplete` is true, a missing model is not an error.

The status is `WAITING`, `LOADING`, `CALCULATING`, `STORING`, `DONE` or `FAILED`. The result contains a list of values with their units, and the duration of each step. It is available from `STORING`. Thus the user does not wait for the storage. While a long calculation operates, the message of the status can tell the progress.

If the module examines limits, the result also contains the list `violations`, the largest ones first. The setting `max-violations` limits its length. An entry has the members `object` (the IRI), `name`, `kind`, `value`, `limit`, `unit`, `percent` and `permittedSeconds`. The usual kinds are `OVERLOAD`, `HIGH_VOLTAGE` and `LOW_VOLTAGE`. An empty list means that there is no violation. A result without this list tells that the module did not examine the limits.

For outages, the result also contains the list `outages`, the most serious ones first. The setting `max-outages` limits its length. An entry has the members `object` (the IRI), `name`, `kind`, `status`, `lostLoad`, `lostGeneration`, `count` and `violations`. The status is `SOLVED` or `NO_SOLUTION`. The list `violations` contains the largest ones of the `count` violations, up to the setting `max-outage-violations`. The violations of the result are those without an outage.

For the capacity, the result also contains the list `capacities`, the smallest ones first. A setting of the module can limit its length. An entry has the members `object` (the IRI of the voltage level), `name`, `nominalVoltage`, `capacity`, `limit` and `reason`. The member `limit` is the first violation with more power. The member `reason` tells why more power is not possible:

| Reason | Meaning |
|---|---|
| `LIMIT` | The new connection violates a limit. |
| `VIOLATED_BEFORE` | The limit is violated also without the new connection, and the value becomes worse. |
| `NO_RESERVE` | The generators cannot compensate more power. |
| `NO_SOLUTION` | The power flow has no solution with more power. |
| `LARGEST_POWER` | The place can carry the largest examined power. |

The result contains the number of all entries as a value, because a list can be shorter. For the violations, the name of this value starts with "Violated limits". For outages, the name of this value is "Outages with a problem". For the capacity, it is "Examined places".

A module must never write a TP for an authority whose topology is an input, and never an empty TP. The [report of the context](contexts.md#interface-for-contexts) contains `result` with the value false for such a topology. The voltages must refer to its nodes. The server does not examine this.

The service starts one calculation for each scenario time. The module decides how many of them operate at the same time.

The module keeps the last calculations in memory. The settings `kept` and `report-entries` limit their number and the entries of their lists. A module has no login. Only the NMM service can connect to it.

Covers:
- `req~calculations~1`
- `req~calculation-speed~1`
- `req~calculation-times~1`

Needs: impl, utest

### Calculations in the NMM Service
`dsn~calculations~10`

Status: approved

The service makes a [temporary branch](versions.md) from the commit of the inputs. The module reads the inputs from this commit and writes its results into the branch. Thus a new commit in the source branch has no effect on a calculation. Outages and the capacity are a report and not a state of the grid, thus they have no branch.

A calculation has one run for each scenario time, up to the setting `nmm.calculations.max-times`. All runs use the same commit, the same branch and the same key. Each run has a status, a result, and a reason for a failure. One result is sufficient for the status `DONE` of the calculation.

The message of the commit contains the module, its version, the commit of the inputs, the times, the authorities and the changed parameters. For a workflow, it does not contain the [inputs](workflows.md#visible-details-of-a-run). To accept a result, the user merges the temporary branch.

A run fails if the module gives no answer during the time in [`nmm.calculations.user-wait`](../server-settings.md#calculations-in-the-nmm-service), if it does not know the run, or after the time in `nmm.calculation-timeout`. This time starts when the run leaves the status `WAITING`. The service then stops the run in the module. If no run has a result, or if the module rejects the start, the service deletes the branch.

The calculation is in the list before the module gets the first run. Thus the user can stop it also during the start of many runs. A stop does these steps:

1. All open runs get the status `STOPPED`. If one run has this status, the calculation also has it. A later answer of the module does not change it.
2. The key of the calculation ends.
3. The service deletes the temporary branch. The values of the complete runs stay.
4. The service tells the module in the background. The user does not wait for a module that does not answer.

The list is only in memory, thus a restart of the service deletes it. This is not a loss for a power flow with a stored result. Each user can read its loadings, violated limits and voltages [from the data](web-interface-data.md#results-of-a-power-flow). Only the reports about outages and the capacity need a new calculation. At a planned end, the service stops all open calculations. It tells the modules in parallel, and then deletes the temporary branches of these calculations. The setting `nmm.calculations.stop-time` limits the two steps: five eighths of the time are for the modules, and the other part is for the branches. The branches of complete calculations stay until the store [deletes them](versions.md#temporary-branches). After a crash of the service, a module continues its open runs.

If somebody deletes a dataset, the service also deletes its calculations.

The step of a [workflow](workflows.md#tasks) uses the same class. It waits longer for a module without an answer (`nmm.calculations.workflow-wait`), and it has no limit for the number of open calculations. After its merge, the service deletes the temporary branch, and the entry of the calculation stays.

The setting `nmm.max-calculations` limits the open calculations of a user. The next start gets the status 429 and the code `too_many`. Each module also has a limit for the runs at the same time, and the other runs wait.

The service keeps the last calculations in memory (`nmm.calculations.kept`). The setting `nmm.calculation-entries` limits the entries of all reports together, and the oldest calculations go away first. An open calculation always stays. In a calculation with many times, each time gets an equal part of these entries. An outage counts with its violated limits.

If the report of a time is longer than its part, the service keeps the first entries. The first outage always stays. The member `leftOut` of the result contains the number of the outages or places that the service did not keep. Without this member, the service kept all entries of the module.

When the service reads the description of a module, it compares the setting `status-wait` of the module with `nmm.calculations.status-timeout`. It writes a warning into the log if the module can wait longer than the service.

Covers:
- `req~calculations~1`
- `req~calculation-results~1`
- `req~calculation-times~1`
- `req~calculation-overview~1`
- `req~concurrent-work~2`

Needs: impl, utest

### HTTP Interface for Calculations
`dsn~calculation-interface~8`

Status: approved

| Request | Right | Function |
|---|---|---|
| `GET /modules` | READ | The [modules](#modules-in-the-configuration) |
| `POST /{dataset}/calculations` | EDIT | Start a calculation. The parameters of the address select the version, the authorities and the scenario time. The body contains `module`, `function`, `authority`, `incomplete` and `parameters`. Without `function`, it is a power flow. For more than one time, it contains the list `scenarioTimes`. If the address selects one authority, `authority` is not necessary. |
| `GET /calculations` | READ | The overview: the calculations of the user in all datasets that the user can see, from new to old |
| `GET /{dataset}/calculations` | READ | The calculations of the user in one dataset, from new to old, without the lists `outages` and `capacities` |
| `GET /{dataset}/calculations/{id}?after=CHANGE` | READ | One calculation with its runs. The member `change` counts the changes. The lists `outages` and `capacities` are available after the end of all runs. The member `leftOut` tells [how many entries are absent](#calculations-in-the-nmm-service). The answer waits until the number is different from `CHANGE`, but not longer than `nmm.calculations.status-wait`. |
| `POST /{dataset}/calculations/{id}/stop` | EDIT | Stop the calculation. The answer is the calculation with its new status. If the calculation ended before, this has no effect. |
| `DELETE /{dataset}/calculations/{id}` | EDIT | Stop the calculation, and delete its entry and its temporary branch |

An entry of the overview has no runs and no results, thus it is small also for 1000 times. The member `times` contains the number of times with each status, and the first and the last time. The member `progress` is the message of the module for a calculation of one time. The member `problem` is the reason of the first failure.

The member `started` is the moment when the first run left the status `WAITING`, and `ended` is the end of the last run. The member `milliseconds` is the duration between them, or until now. Before the start, it is the time in the queue. The service calculates it, because the clock of the client can be wrong.

A user can see only the own calculations. A calculation of a [workflow](workflows.md#rights-of-a-run) belongs to the person who started the run. It has the member `workflow`, and this person sees it only with a permission to read all data of the dataset. A context with a start time, a version or a list of models is an error.

Covers:
- `req~calculations~1`
- `req~calculation-overview~1`

Needs: impl, utest

### Keys for Calculations
`dsn~calculation-keys~5`

Status: approved

The module does not get the login of the user. It gets a random key with 256 bits and sends it in the header `Cimnemom-Calculation`. A request with this key has the permissions of the user, or of the [workflow](workflows.md#rights-of-a-run) that started the calculation. But only these requests are possible:

- `GET /{dataset}/context` and `GET /{dataset}/version/changes` with the commit of the inputs
- `POST /{dataset}/sparql` with a query and the commit of the inputs
- `POST /{dataset}/cimxml` with the temporary branch of the calculation

A [check](workflows.md#checks-with-a-module) has no temporary branch. Thus its key can only read.

The service remembers if it answered a request with this key with a status of 500 or higher. A [workflow](workflows.md#tasks) needs this information.

The service rejects all other requests with the status 403, and the [security log](security-log.md) contains them. After the end of the calculation, the key is not valid, and the status is 401.

A module never gets the data of an [internal profile](login.md#internal-profiles), also if the user can read it and also without a login. The service resolves the context as if this data does not exist. Thus the list of models and the versions of the inputs stay the same after a change of internal data. A model with internal data from a module gets the status 403.

Covers:
- `req~calculation-rights~1`
- `req~calculation-internal~1`

Needs: impl, utest

### Parameters of PowSyBl
`dsn~powsybl-parameters~4`

Status: approved

The module describes ten parameters of PowSyBl with explanations of its own. The parameters of OpenLoadFlow come from its library with the mark `advanced`. Thus a new version of the library shows its new parameters without a change of the module.

Three parameters are only for outages: the types of the elements, the lowest nominal voltage, and the quick calculation. Five parameters are only for the capacity: load or generation, the largest power, the power factor, and the lowest and highest nominal voltage.

These parameters are not available: files for tests, the network cache, and the lists of switches and transformers for this cache. The module [does not use this cache](#powsybl-networks-in-memory).

The usual start value is `AUTOMATIC`. The module then uses the last result again if the data and the parameters did not change. In all other cases, a calculation starts with a DC power flow.

The value `PREVIOUS_VALUES` starts with the voltages (SV) of the data, and never with those of an earlier calculation. Thus the module makes a new network. If the data does not contain all voltages, the module starts with a DC power flow. The result then contains the value `Start values` with this reason.

Covers:
- `req~calculation-parameters~1`

Needs: impl, utest

### Limits in PowSyBl
`dsn~powsybl-limits~1`

Status: approved

After a power flow with a solution, the module compares the result with the limits of the network. It does not calculate anything again.

- **Loading:** the module examines each end of a line and a transformer. The current, the active power or the apparent power must not be more than the permanent limit. The entry contains the worst end.
- **Time:** the entry contains the duration of the first limit for a short time that is above the value. Without such a limit, the duration is empty. If the value is above all of them, it is 0. A limit for a short time that is below the permanent limit has no effect, because the data is not correct.
- **Voltage:** each bus must be in the limits of its voltage level.
- **Sets of limits:** if PowSyBl selected a set, only this set applies. If not, all sets apply, for example those for summer and winter. Thus the module can tell too many violations, but not too few.

The values of the result also contain the number of all violations and the highest loading.

Covers:
- `req~calculation-limits~1`

Needs: impl, utest

### Voltage Targets in PowSyBl
`dsn~powsybl-voltage-targets~1`

Status: approved

OpenLoadFlow can report a success although a generator stays at the wrong reactive limit. After a power flow with a solution, the class `VoltageTargets` counts the generators with voltage control in these two cases:

- The generator supplies its lowest reactive power, and the voltage is too low.
- The generator supplies its highest reactive power, and the voltage is too high.

The tolerances are 0.01 Mvar and 0.001 per unit. A generator with a constant reactive power does not count. A static var compensator does not count either.

The result contains the number as `Generators that do not reach their voltage`. If the number is 0, this value is absent. The reports about outages and the capacity do not contain it.

Covers:
- `req~voltage-targets~1`

Needs: impl, utest

### Outages with PowSyBl
`dsn~powsybl-outages~5`

Status: approved

The module first calculates the power flow of the grid. Without a solution, the calculation fails. Then OpenLoadFlow calculates each outage with its security analysis. The setting [`powsybl.report-threads`](../server-settings.md#module-powsybl) contains the number of threads. For fewer outages than `powsybl.parallel-from`, it uses one thread. Each thread needs its own model of the grid. Thus `powsybl.reports` limits the reports at the same time, and the next report keeps the status `WAITING`. Power flows do not wait for a report.

- **Elements:** lines, tie lines, HVDC lines, transformers and generators in operation. A transformer with three windings is in operation if two of them have a connection. Only the element fails. OpenLoadFlow can also open the next breakers, but in data without breakers this is a complete station.
- **Limits:** the same rules as [after a power flow](#limits-in-powsybl) apply. OpenLoadFlow examines only the selected sets of limits, thus the module first selects all sets of an end without a selection. The module leaves out an overload that is not more than 10 % larger than without the outage.
- **Types of limits:** a set can contain limits for the current and for the apparent power. OpenLoadFlow then keeps only one of the two violations, and possibly compares it with the other type before the outage. Thus the module compares each type itself. This is a [known error](https://github.com/powsybl/powsybl-network-analysis/issues/1587) of OpenLoadFlow.
- **Wrong limits:** a limit for a short time below the permanent limit has no effect. If not, it hides a new overload, because the flow was above it before the outage.
- **Lost load:** the load that has no supply after the outage. The exchange with a different grid is not a load, and the losses of a converter are not a load.
- **Sequence:** outages without a solution, then the highest loading, then the largest lost load.
- **Length of the report:** the values contain the numbers of all outages. The settings `powsybl.max-outages` and `powsybl.max-outage-violations` limit the lists.

OpenLoadFlow starts each outage with the state of the grid before it. There, a generator at its reactive limit does not control the voltage, and it frequently does not get this control back. In a grid with a high load, a quarter of the outages then had no solution, although a separate power flow has one. Thus the module gives each generator its control back before each outage. The results then agree with separate power flows.

This needs approximately three times the time. With the parameter `outageQuick`, the module does it only for an outage without a solution.

Covers:
- `req~calculation-outages~1`

Needs: impl, utest

### Capacity with PowSyBl
`dsn~powsybl-capacity~4`

Status: approved

The module first calculates the power flow of the grid. Then it adds a load without power to each bus of the selected voltage levels. For each bus, it searches the largest power. The search starts with 20 MW, and each step has three times the power until there is a violation. Then each step makes the possible range smaller. Two powers above the same limit tell approximately where the limit is. The search ends when the error is less than 2 % or 0.1 MW.

The search starts from below, because with more power, a violation can disappear again. For example, the control of a generator or a transformer changes. The result is then the smallest capacity that the search finds, and it does not depend on the largest power. A violation that occurs only between two steps can stay hidden.

- **Generation:** a new generation is a load with negative power. It does not control the voltage. With a power factor below 1, a load takes reactive power, and a generation supplies it.
- **Balance:** the generators compensate the new power, as they do in the power flow.
- **Limits:** the same rules as [after a power flow](#limits-in-powsybl) apply. A limit that is already violated only ends the search if the value becomes worse. The tolerance is 1 % for a loading and 0.1 % for a voltage.
- **Places:** only the largest synchronous part of the grid. If an open switch divides a voltage level, each part is a place. The name then contains the busbars, or without them a maximum of three connected elements. A level that only PowSyBl made, for example for a boundary point, is not a place.
- **Length of the report:** the report contains the places with the smallest capacity, up to the number in the setting `powsybl.places`. The value "Examined places" is the number of all places. Thus a client can see that the places with the most capacity are absent.
- **Threads:** the search uses the threads and the prepared equations of the examination of [outages](#outages-with-powsybl).

The result applies to one new connection at a time. Two new connections can have less power together. The calculation does not examine the failure of an element.

Covers:
- `req~calculation-capacity~1`

Needs: impl, utest

### PowSyBl Networks in Memory
`dsn~powsybl-networks~3`

Status: approved

The module keeps the last used networks in memory. A new calculation with the same dataset and the same authorities takes such a network and [reads only the changes](#powsybl-reads-only-the-changes). If possible, the network has the same scenario time. Only one calculation can use a network at the same time. The settings `powsybl.networks` and `powsybl.calculations` contain the limits.

| Case | Reaction |
|---|---|
| No value and no parameter changed, and the start value is `AUTOMATIC` | The module uses the last result again. |
| All other cases | The module calculates again. It starts with a DC power flow, or with the selected start values. |
| The user selected the start values | The module always calculates. |
| After outages or the capacity | The next power flow calculates again. |
| No solution | The status is `FAILED`, and the server stores no result. The network stays in memory. |
| Error during an update | The module discards the network. |

The storage of a result has its own thread, thus the next power flow does not wait for it. During an upload, the other results of the same calculation wait. The module then sends all of them in one archive. Two uploads into one branch at the same time disturb each other, because each one makes a commit.

The module does not use the class `NetworkCache` of OpenLoadFlow 3.0.2, because it gave [old or wrong results](../review.md#decisions) (R364):

- The cache ignores some changes, for example the position of a usual switch. OpenLoadFlow then writes only a warning and keeps the old model of the grid.
- PowSyBl writes the voltages and power flows of the SV input into the network. If nothing changes electrically, the cache does not write its own result again. The network then shows the input as a result.
- Also with correct data, a continued calculation can stop with different generators at their limits.

Thus the last calculation has no effect on the next one. Before each calculation, the module deletes the solved positions of tap changers and shunts. It also deletes the voltages, the power flows, the slack node and the angle reference. OpenLoadFlow can otherwise use the last slack node again. After it, the module deletes the voltages of nodes that OpenLoadFlow does not calculate, for example an isolated busbar.

Covers:
- `req~calculation-speed~1`
- `req~calculation-times~1`

Needs: impl, utest

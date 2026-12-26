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
`dsn~jelly-import~1`

Status: approved

`POST /{dataset}/cimxml` also accepts `application/x-jelly-rdf`. A document with triples is one full model. In a document with quads, each named graph is one full model, and the names of the graphs have no meaning. Each model contains one header and its objects.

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
`dsn~powsybl-queries~2`

Status: approved

PowSyBl sends SPARQL queries to its interface `TripleStore`. The class `NmmTripleStore` implements it and sends the queries to the service. The conversion of PowSyBl stays the same.

1. The module reads the report of the context. All queries then read the commit of this report.
2. It sends all queries without parameters at the same time, eight in parallel. PowSyBl waits only for the result that it needs next.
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

An error occurs if a model is missing, if there is no EQ or SSH, or if the header of a grid is not an `md:FullModel`. A client can permit missing models.

Covers:
- `req~powsybl-network~1`

Needs: impl, utest

### PowSyBl Reads Only the Changes
`dsn~powsybl-updates~2`

Status: approved

A network in memory can get the values of a newer commit or of a different time. The module compares the [report](contexts.md#report) with the report of the last import:

| Difference | Result |
|---|---|
| SSH data | The same network with new values |
| SV data. In a grid with connectivity nodes, also TP data | None. The network keeps its voltages as start values |
| All other data, or different authorities | A new network |

1. The module keeps all SSH statements in memory. It gets the [differences](versions.md) between the two commits. For a different time, or if the newer commit does not contain the older one, it reads all statements and compares them.
2. It keeps the rows of the queries that PowSyBl uses for an update. It puts the new values into these rows.
3. PowSyBl then does its usual update with these rows.

The class `ChangedRows` puts a value into a row only if the query shows this value and does not use it for a different purpose. It also needs one old value and one new value for each object. In all other cases, the service answers the query again.

PowSyBl makes a switch for each terminal that is not connected, and its search for these switches is slow. The module omits this step if no terminal has a new connection status.

If an error occurs, the network can contain old and new values. The client must then load it again.

Covers:
- `req~powsybl-update~1`

Needs: impl, utest

### PowSyBl Sends Its Results
`dsn~powsybl-results~2`

Status: approved

PowSyBl writes its results only with the Java interface for XML documents. The class `TripleWriter` implements this interface, but it makes statements and no text. An unknown call is an error.

The module sends the SV model. If the grid contains connectivity nodes, PowSyBl calculates the topological nodes, and the module also sends the TP model. The two models are in one Jelly document, thus the branch gets one commit. The headers name the EQ, SSH and TP data that the module read.

PowSyBl gives a new random identifier to each object of the SV model. The module replaces it with an identifier that depends on the class and on the object with this state, for example the terminal. Thus only the values change between two results, and the services write approximately half of the statements.

PowSyBl cannot read its injections for slack nodes again in such a grid. Thus the module does not write them.

Covers:
- `req~powsybl-result~1`

Needs: impl, utest

### Modules in the Configuration
`dsn~calculation-modules~1`

Status: approved

Each setting `nmm.modules.NAME` contains the address of one module. If a module does not answer, the other modules stay available.

`GET /modules` supplies the description of each module: its name, its title, its version, its parameters, and if it answers.

Covers:
- `req~calculations~1`
- `req~calculation-parameters~1`

Needs: impl, utest

### Interface of a Module
`dsn~calculation-module-interface~1`

Status: approved

Each module must supply this interface. It can use any language.

| Request | Function |
|---|---|
| `GET /description` | The title, the version and the parameters |
| `PUT /calculations/{id}` | Start a calculation. The answer is 202, or an error with the member `detail` if a parameter is not correct. |
| `GET /calculations/{id}?after=STATUS` | The status, the reason for a failure, and the result. The answer waits for a maximum of 20 seconds until the status is different from `STATUS`. |

A parameter has a name, a title, a description, a group, a type, the usual value `initial`, the permitted values, and the mark `advanced`. The types are `BOOLEAN`, `INTEGER`, `NUMBER`, `TEXT` and `LIST`. All values are texts.

The request contains `dataset`, `branch`, `authorities`, `scenarioTime`, `authority`, `incomplete`, `key`, `message` and `parameters`. The member `authority` is the authority of the result. If `incomplete` is true, a missing model is not an error.

The status is `WAITING`, `LOADING`, `CALCULATING`, `STORING`, `DONE` or `FAILED`. The result contains a list of values with their units, and the duration of each step. It is available from `STORING`. Thus the user does not wait for the storage.

The module keeps the last 1000 calculations in memory. A module has no login. Only the NMM service can connect to it.

Covers:
- `req~calculations~1`
- `req~calculation-speed~1`

Needs: impl, utest

### Calculations in the NMM Service
`dsn~calculations~1`

Status: approved

The service makes a [temporary branch](versions.md) from the commit of the inputs. The module reads the inputs from this branch and writes its result into it. Thus a new commit in the source branch has no effect on a calculation.

The message of the commit contains the module, its version, the commit of the inputs, the time, the authorities and the changed parameters. To accept a result, the user merges the temporary branch.

A calculation fails if the module does not answer, or after the time in `nmm.calculation-timeout`. The service keeps the last 1000 calculations in memory. A restart deletes this list and the temporary branches.

Covers:
- `req~calculations~1`
- `req~calculation-results~1`

Needs: impl, utest

### HTTP Interface for Calculations
`dsn~calculation-interface~1`

Status: approved

| Request | Right | Function |
|---|---|---|
| `GET /modules` | READ | The [modules](#modules-in-the-configuration) |
| `POST /{dataset}/calculations` | EDIT | Start a calculation. The parameters of the address select the version, the authorities and the scenario time. The body contains `module`, `authority`, `incomplete` and `parameters`. |
| `GET /{dataset}/calculations` | READ | The calculations of the user, from new to old |
| `GET /{dataset}/calculations/{id}?after=STATUS` | READ | One calculation. The answer waits for a different status, as in the interface of a module. |

A user can see only the own calculations. A context with a start time, a version or a list of models is an error.

Covers:
- `req~calculations~1`

Needs: impl, utest

### Keys for Calculations
`dsn~calculation-keys~1`

Status: approved

The module does not get the login of the user. It gets a random key with 256 bits and sends it in the header `Cimnemom-Calculation`. A request with this key has the permissions of the user, but only these requests are possible:

- `GET /{dataset}/context` and `GET /{dataset}/version/changes`
- `POST /{dataset}/sparql`
- `POST /{dataset}/cimxml` with the temporary branch of the calculation

The service rejects all other requests with the status 403, and the [security log](security-log.md) contains them. After the end of the calculation, the key is not valid, and the status is 401.

Covers:
- `req~calculation-rights~1`

Needs: impl, utest

### Parameters of PowSyBl
`dsn~powsybl-parameters~1`

Status: approved

The module describes ten parameters of PowSyBl with explanations of its own. The parameters of OpenLoadFlow come from its library with the mark `advanced`. Thus a new version of the library shows its new parameters without a change of the module.

These parameters are not available: files for tests, the network cache, and the lists of switches and transformers for this cache. The module controls them.

The usual start value is `AUTOMATIC`. A calculation then continues from the last one in memory. If this is not possible, it starts with a DC power flow.

Covers:
- `req~calculation-parameters~1`

Needs: impl, utest

### PowSyBl Networks in Memory
`dsn~powsybl-networks~1`

Status: approved

The module keeps the last used networks and their voltages in memory. A new calculation with the same dataset and the same authorities takes such a network and [reads only the changes](#powsybl-reads-only-the-changes). Only one calculation can use a network at the same time. The settings `powsybl.networks` and `powsybl.calculations` contain the limits.

| Case | Reaction |
|---|---|
| No value changed | The module uses the result in memory. |
| No solution from the last voltages | The module deletes the cache of OpenLoadFlow and starts again with a DC power flow. |
| Still no solution | The status is `FAILED`, and the server stores no result. The network stays in memory. |
| Error during an update | The module discards the network. |

OpenLoadFlow makes a new model of the grid after each change of a load that has the extension `LoadDetail`. The module deletes this extension if the distribution key does not need it.

Covers:
- `req~calculation-speed~1`

Needs: impl, utest

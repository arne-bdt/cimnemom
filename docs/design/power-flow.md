# Design: Power Flow with External Modules

The requirements are in [power-flow.md](../requirements/power-flow.md). The decision and the measurements are in [ADR 28](../adr/0028-connect-calculation-modules-through-http.md).
The code of the PowSyBl module is in `src/powsybl`. No service uses it.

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
`dsn~powsybl-queries~1`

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

An error occurs if a model is missing, if there is no EQ or SSH, or if a header is not an `md:FullModel`. A client can permit missing models.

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

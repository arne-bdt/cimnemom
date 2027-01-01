# 7. Deployment

The [README](../first-system.md) contains the commands. The file `compose.yaml` starts the first six containers:

| Container | Task | Access |
|---|---|---|
| `nmm` | The address for all clients | Port 8080, only from the same computer |
| `store` | SPARQL and versions | Only from `nmm`, with a [key](../design/operation.md#key-of-the-store) |
| `powsybl` | Calculates [power flows, outages and the free capacity](../design/power-flow.md) | Only from `nmm` |
| `cgmes`, `solution` | Answer two [questions of the supplied workflow](../design/supplied-workflows.md#modules-with-one-query) | Only from `nmm` and the other modules |
| `database` | PostgreSQL 18 with all permanent data | Only from `store` and `nmm` |
| `map-update` | Gets the background of the map, and then stops | Only to the source of the map. The operator [starts](../operator-guide.md#add-a-background-for-the-map) it |

The volume `map` contains the map file. `nmm` can only read it.

The file `compose.sparlectra.yaml` adds one container:

| Container | Task | Access |
|---|---|---|
| `sparlectra` | Calculates [power flows and outages](../design/sparlectra.md) with a second library | Only from `nmm` and the other modules |

The file `compose.login.yaml` adds two containers for the [login](../design/login.md):

| Container | Task | Access |
|---|---|---|
| `login` | Keycloak | Port 8180, only from the same computer |
| `login-database` | PostgreSQL with the accounts and settings of Keycloak | Only from `login` |

The file `compose.tls.yaml` adds the [encrypted access](../design/operation.md#encrypted-access) from the network:

| Container | Task | Access |
|---|---|---|
| `proxy` | TLS for `nmm` and `login` | Port 443, from the network |

With this file, `nmm` has no port on the computer. All other ports stay as they are.

Two more containers operate only when the operator starts them. They [save and restore](../design/operation.md#backup) the databases. All other PostgreSQL tools also operate.

The [modules have a network of their own](../design/operation.md#network-of-the-modules). They cannot connect to `store` and `database`.

## One active container

Use one active container of `store` and one of `nmm`. Important data is only in the memory of these containers:

| Container | Data in the memory | Effect of a restart |
|---|---|---|
| `store` | Temporary branches with unsaved work and with the results of calculations | They disappear. The store also deletes their [graphs in the database](../design/versions.md#graphs-of-unsaved-work). |
| `store` | Imports that the store [saves in the background](../design/versions.md#save-in-the-background) | A normal stop saves them first. After a crash, they disappear, and the exchange log names them. |
| `nmm` | Sessions, calculations and their keys | The users log in again. The list of the calculations is empty. |

A second active container does not know this data, thus requests to it fail. The saved data stays correct, because the database [accepts each event number one time](../design/versions.md#more-than-one-server).

If the computer fails, start the containers on a different computer with the same database. Before an update, stop the old containers, because an update can change the tables. For a second copy of the database itself, use the replication of PostgreSQL.

The book is a set of static files in `dist/book`. Each web server can supply them.

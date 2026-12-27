# 7. Deployment

The [README](../../README.md) contains the commands. The file `compose.yaml` starts the first four containers:

| Container | Task | Access |
|---|---|---|
| `nmm` | The address for all clients | Port 8080, only from the same computer |
| `store` | SPARQL and versions | Only from the other containers |
| `powsybl` | Calculates [power flows, outages and the free capacity](../design/power-flow.md) | Only from the other containers |
| `database` | PostgreSQL 18 with all permanent data | Only from the other containers |
| `map-update` | Gets the background of the map, and then stops | Only to the source of the map. The operator [starts](../operator-guide.md#add-a-background-for-the-map) it |

The volume `map` contains the map file. `nmm` can only read it.

The file `compose.sparlectra.yaml` adds one container:

| Container | Task | Access |
|---|---|---|
| `sparlectra` | Calculates [power flows and outages](../design/sparlectra.md) with a second library | Only from the other containers |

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
More than one container of `store` and `nmm` can use the same database. If one computer fails, containers on a different computer continue with this database. For a second copy of the database itself, use the replication of PostgreSQL.

The book is a set of static files in `dist/book`. Each web server can supply them.

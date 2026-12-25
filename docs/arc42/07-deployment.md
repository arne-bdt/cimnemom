# 7. Deployment

The [README](../../README.md) contains the commands. The file `compose.yaml` starts the first three containers:

| Container | Task | Access |
|---|---|---|
| `nmm` | The address for all clients | Port 8080, only from the same computer |
| `store` | SPARQL and versions | Only from the other containers |
| `database` | PostgreSQL 18 with all permanent data | Only from the other containers |
| `map-update` | Gets the background of the map, and then stops | Only to the source of the map. The operator [starts](../../README.md#add-a-background-for-the-map) it |

The volume `map` contains the map file. `nmm` can only read it.

To make a backup, use the usual PostgreSQL tools, for example `pg_dump`.
More than one container of `store` and `nmm` can use the same database.

The book is a set of static files in `dist/book`. Each web server can supply them.

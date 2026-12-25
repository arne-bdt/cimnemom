# cimnemom and the Semantic Guide for CIM/CGMES

This repository contains two projects about CIM (Common Information Model) and CGMES, the format for network models of European grid operators.

1. **Semantic Guide for CIM/CGMES**: an interactive book that operates fully in the browser. The reader can run and change each SPARQL and SHACL example.
2. **cimnemom** (CIM-based NEtwork MOdel Management): services that keep network models with all their versions. Their interfaces are SPARQL, SHACL and CIMXML.

Without the optional [login](#add-the-login), use the services only on your own computer. The project is not ready for productive use. The [roadmap](docs/roadmap.md) shows the plan.

## Read the book

The book is at <https://arne-bdt.github.io/cimnemom/>. To read it on your computer, you need Node.js 22 or later.

```text
npm ci
npm run book:dev
```

## Try the demo

You need Docker with Compose and a copy of this repository. One command starts cimnemom with a login, users and two sample grids:

```text
docker compose -f compose.demo.yaml up --build --wait
```

Open `http://localhost:8080`. The password of each user is `cimnemom-demo`:

| User | Role | Examples |
|---|---|---|
| `uma` | model user | See the grids, the diagrams and the map |
| `mona` | modeler | Change a line, save the change into a new branch, and ask for a review |
| `max` | model manager | Approve or reject the change of Mona |
| `ada` | model administrator | Change the permissions, and select the default settings for all users |

To use two users at the same time, open a private window. `docker compose -f compose.demo.yaml down` stops the demo. With the option `--volumes`, this command also deletes its data.

Everybody knows these passwords. Thus the demo accepts only connections from your computer. Do not use it for your own data.

## Start cimnemom

You need Docker with Compose. The system has three containers: the NMM service, the store and PostgreSQL.

First, write a password for the database into the file `secrets/database-password`. In PowerShell:

```text
mkdir secrets
Set-Content -NoNewline secrets/database-password "a long password"
```

In a Linux shell, use `mkdir secrets` and `printf 'a long password' > secrets/database-password`. Then start the system:

```text
docker compose up --build --detach --wait
```

The address is `http://localhost:8080`. To use a different port, set the environment variable `CIMNEMOM_PORT`.
`docker compose down` stops the system. The data stays in the volume `cimnemom_database`.

The program contains no CIM schemas. [Load them](#use-cimnemom) before the first import.

| Setting | Service | Meaning | Default |
|---|---|---|---|
| `STORE_DATABASE_URL` | store | The JDBC address of the database. `memory:` keeps no data. | none |
| `STORE_QUERY_TIMEOUT` | store | The time limit for a query, an update or a validation | `60s` |
| `STORE_SNAPSHOT_RETENTION` | store | The time after which the store can delete an old snapshot | `7d` |
| `STORE_TEMPORARY_BRANCH_TIMEOUT` | store | The time without use after which the store discards a temporary branch | `24h` |
| `STORE_FILES_DIRECTORY` | store | A directory for large graphs that are not in the memory of the store. Each store needs its own directory. The data in it is a copy of the data in the database, thus protect it equally. | all graphs in memory, but `compose.yaml` sets it |
| `STORE_FILES_LIMIT` | store | The maximum size of this directory. One SV graph with 180,000 triples needs approximately 8 MB. | `20GB` |
| `STORE_FILES_GRAPHS` | store | The starts of the names of the graphs in this directory | `cgmes:model:SV:` |
| `NMM_DATABASE_URL` | NMM service | The JDBC address of the database. `memory:` keeps no data. | none |
| `NMM_STORE_URL` | NMM service | The address of the store | `http://localhost:8081` |
| `NMM_SCHEMAS_DIRECTORY` | NMM service | A directory with RDFS files (`.rdf`) for each new dataset | no schemas |
| `NMM_MAP_DIRECTORY` | NMM service | A directory with the file `map.pmtiles` for the [background of the map](#add-a-background-for-the-map) | no background |
| `NMM_RESULT_PROFILES` | NMM service | The short names of the profiles that contain results of calculations | `TP,SV` |
| `NMM_SOLUTION_PROFILE` | NMM service | The short name of the profile with the result of a power flow | `SV` |
| `NMM_VALIDATION_THREADS` | NMM service | The number of validations at the same time | `2` |
| `NMM_MAX_IMPORT_SIZE` | NMM service | The size limit for one request | `4GB` |
| `NMM_LOGIN_ISSUER` | NMM service | The address of the login server and its realm. It starts the login. | no login |
| `NMM_LOGIN_INTERNAL_ISSUER` | NMM service | The same realm at an address that only the service uses | `NMM_LOGIN_ISSUER` |
| `NMM_LOGIN_CLIENT_ID` | NMM service | The name of cimnemom in the login server | `cimnemom` |
| `NMM_LOGIN_CLIENT_SECRET` | NMM service | The password of cimnemom in the login server | none |
| `NMM_LOGIN_PROTECTED_BRANCHES` | NMM service | The branches that only a model manager can change | `main` |
| `ACCESS_QUERY_ORIGINS` | the two services | The web sites that can send queries from a browser | the book |
| `ACCESS_ALLOWED_HOSTS` | the two services | More host names for the service | none |
| `SECURITY_LOG_SYSLOG` | the two services | The host and the port of a syslog server for the [security log](#read-the-security-log) | only the standard output |

### Add the login

[Keycloak](https://www.keycloak.org/) supplies the login. First, write three more passwords into the directory `secrets`: `login-database-password`, `login-admin-password` and `login-client-secret`. Then start the system with the two files:

```text
docker compose -f compose.yaml -f compose.login.yaml up --build --detach --wait
```

Open `http://localhost:8180/admin/` and log in as `admin` with the password from `login-admin-password`. Select the realm `cimnemom`. The next steps give a person access:

1. In "Users", make a user. In "Credentials", set a password. In "Role mapping", assign one or more of the [roles](docs/design/login.md) `model-user`, `modeler`, `model-manager` and `model-administrator`.
2. Log in at `http://localhost:8080` as a model administrator. The page with your name shows the permissions for each authority and each profile.
3. At the start, each role has access to all profiles. If a profile contains secret data, delete these entries. Then give each role only the profiles that it needs.
4. At the start, a model manager can approve own changes. If a second person must approve them, delete the entry and add it again without "Approve own changes".

The realm contains connections for other accounts. They are not active until you complete them:

| Accounts | What you do |
|---|---|
| Google | Make an OAuth client in the [Google Cloud console](https://console.cloud.google.com/apis/credentials). Copy its identifier and secret into "Identity providers", "google". Enter the domain of your organization in "Hosted Domain", and enable it. |
| Microsoft | Register an application in the [Entra admin center](https://entra.microsoft.com/). Copy its identifier, secret and tenant into "microsoft", and enable it. |
| LDAP, Active Directory | In "User federation", "active-directory", enter the address, the account for the search and the start of the search. Then enable it. |

Keycloak shows the redirect address that Google and Microsoft need. At the first login with Google or Microsoft, a user gets the role `model-user`. With the initial permissions, this role reads all data. A new user from LDAP has no role. To give one to many users, assign the role to a group.

For access from the network, [encrypt the connections](#encrypt-the-connections).

A program gets a token from Keycloak and sends it in the header `Authorization: Bearer`. For this, make a client with "Service accounts roles" in Keycloak, and assign a role to it.

### Encrypt the connections

With the file `compose.tls.yaml`, other computers can use cimnemom through port 443. All connections to this port are encrypted. First, [add the login](#add-the-login). Then write the two host names of your server into a file with the name `.env`:

```text
COMPOSE_FILE=compose.yaml:compose.login.yaml:compose.tls.yaml
COMPOSE_PATH_SEPARATOR=:
CIMNEMOM_HOST=cimnemom.example.org
CIMNEMOM_LOGIN_HOST=login.example.org
CIMNEMOM_TLS=/certs/server.pem /certs/server.key
```

Put the certificate and its key into the directory `secrets/tls`, with the names from the last line. The certificate must contain the two host names. Then start the system with `docker compose up --build --detach --wait`.

Without the last line, the proxy makes its own certificates. For a test on one computer, you can also omit the host names, and open `https://cimnemom.localhost`. The browser then shows a warning. To prevent it, add this file to the trusted authorities of the computer:

```text
docker compose cp proxy:/data/caddy/pki/authorities/local/root.crt .
```

The administration of Keycloak stays at `http://localhost:8180/admin/`, only on the computer of the server. If you used the login before, Keycloak keeps the old address of cimnemom. Change it there in "Clients", "cimnemom".

For a different port, set `CIMNEMOM_TLS_PORT=8443` and `CIMNEMOM_TLS_SUFFIX=:8443`.

### Keep the system safe

Get new versions regularly, because most vulnerabilities become known after a release. These commands load the current images and security updates:

```text
docker compose pull --ignore-buildable
docker compose build --pull --no-cache
docker compose up --detach --wait
```

The workflow [security](https://github.com/arne-bdt/cimnemom/actions/workflows/security.yml) compares all parts with the known vulnerabilities each week. Each run has the parts lists (SBOM) in the format CycloneDX as the file `sbom`. To do the same on a Linux computer:

```text
mvn package -DskipTests && docker compose build
sh src/security/sbom.sh
sh src/security/vulnerabilities.sh
```

### Save and restore the data

This command writes a backup into the directory `backups`. The system continues to operate:

```text
docker compose run --rm backup
```

To go back to a backup, stop the services, restore the data and start the services again. Without a name, `restore` lists the backups:

```text
docker compose stop nmm store
docker compose run --rm restore 20260101T120000Z
docker compose up --detach --wait
```

With the login, use the two files in each command, for example `docker compose -f compose.yaml -f compose.login.yaml run --rm backup`. Also stop the service `login` before a restore. If you do not use the second file, the backup does not contain the accounts.

- Copy the backups to a different computer. A backup contains all grid data and the names of the users, thus protect it. On Linux, the files belong to `root`.
- Keep a copy of the directory `secrets` in a different safe place. It is not in the backup.
- Start the command regularly, for example with cron or the Windows Task Scheduler. Delete old backups yourself.
- Use the same version of cimnemom for the restore, or a newer one.
- The restore keeps the old data in the database `cimnemom_before_restore` until the next restore. Thus you need free space for one more copy.
- After a restore, cimnemom does not know the models that it exported after the backup. A new export can use one of their version numbers again. Tell the receivers of these models.

You can also use the backup software of your organization for PostgreSQL. All data of cimnemom is in the database `cimnemom`, and all accounts are in the database `keycloak`.

### Read the security log

The [security log](docs/design/security-log.md) shows logins, rejected requests, changes of permissions and settings, approvals and deletions. This command shows the events of cimnemom:

```text
docker compose logs --no-log-prefix nmm store | grep '"logger":"security"'
```

Keycloak writes the events about passwords and accounts into its own log with the name `org.keycloak.events`. It can also send them to a [syslog server](https://www.keycloak.org/server/logging). The events contain names and network addresses of persons. Thus select who can read them and when your log system deletes them.

### Add a background for the map

The map of the web interface can show rivers, roads and towns from OpenStreetMap. The images contain no map data. This command gets the map for one area. The same command updates it, and the services do not stop:

```text
docker compose run --build --rm -e MAP_AREA=2.5,49.4,6.4,51.6 map-update
```

`MAP_AREA` contains the west, south, east and north limit in degrees. `MAP_ZOOM` is the level of detail from 0 to 15, and its default is 10. This example has 26 MB, or 144 MB with the level 12. Germany has 157 MB with the level 10.

This command connects to `protomaps.com`. That server sees the selected area, but no data of your grid. Later, the browser gets the map only from your own service. The map data has the [license of OpenStreetMap](https://www.openstreetmap.org/copyright), and the map shows this source.

To start the services without containers, you need Java 25 and Maven. This example keeps no data:

```text
mvn package -DskipTests
java -jar dist/store/cimnemom-store-0.1.0-SNAPSHOT-app.jar --store.database.url=memory:
java -jar dist/nmm/cimnemom-nmm-0.1.0-SNAPSHOT-app.jar --nmm.database.url=memory:
```

The store is also a complete SPARQL server with versions for other RDF data. Then you do not need the NMM service.

## Use cimnemom

These examples use the dataset `grid`. In PowerShell, write `curl.exe`.

First, get the RDFS files of your profiles. ENTSO-E publishes them for [CGMES 3.0](https://github.com/entsoe/CGMES-AP) and for the [network codes](https://github.com/entsoe/NC-AP). For CGMES 3.0, put the files from `CGMES/RDFS` with the ending `RDFS2020.rdf` into the archive `schemas.zip`. For the network codes, use the files from `NCP/RDFS`.

```text
curl -X PUT http://localhost:8080/datasets/grid
curl -X POST -H "Content-Type: application/zip" --data-binary @schemas.zip http://localhost:8080/grid/schemas
curl -X POST -H "Content-Type: application/zip" -H "SPARQL-VC-Author: Ada" --data-binary @models.zip http://localhost:8080/grid/cimxml
curl -H "Accept: text/csv" --data-urlencode "query=SELECT ?class (COUNT(*) AS ?n) { GRAPH <cgmes:model:EQ> { ?s a ?class } } GROUP BY ?class" http://localhost:8080/grid/sparql
curl http://localhost:8080/grid/version/history
```

The equipment is in the graph `cgmes:model:EQ`, its header in `cgmes:header:EQ` and the schema in `cgmes:schema:EQ`. EQ is the keyword in the RDFS file. The other profiles have the same form, for example `cgmes:model:SSH`.

A dataset can contain many grids and many hours. The query stays the same, and the parameters of the address select its [context](docs/design/contexts.md):

| Parameter | Meaning |
|---|---|
| `mas=http://belgovia.bo/CGMES` | The authority. You can repeat it. Without it, the context contains all authorities. |
| `scenarioTime=2022-06-16T23:30:00Z` | The scenario time. It is mandatory if the data has more than one. |
| `start=SV` | The newest SV and exactly the inputs that it used. Without `start`, the newest EQ and SSH apply. |
| `version=1` or `model=...` | The exchanged models with this version or this identifier |

With a [time resolution](docs/design/scenarios.md) for each profile, a request for 10:15 also finds the hourly data for 10:00. A scenario is a new dataset with a copy of the data for a period:

```sh
curl -X PUT -H "Content-Type: application/json" -d '{"timeZone":"Europe/Brussels","profiles":{"EQ":"global","SSH":"hourly"}}' http://localhost:8080/grid/time-resolutions
curl -H "Content-Type: application/json" -d '{"name":"study","start":"2022-06-16T22:00:00Z","end":"2022-06-17T22:00:00Z"}' http://localhost:8080/grid/scenarios
```

The start page `http://localhost:8080/` is the web interface. On the page "Files", you can make a dataset, add schemas, and import and export models. The other pages show the models, their objects, their versions and their dependencies. With "Edit", you change objects in a copy of a branch. "Save" makes one commit with all of your changes. On the page "Review", you propose the changes of a branch, and a different person approves or rejects them. On the page "Validation", you add SHACL files and see which objects violate them. The page "Diagrams" shows diagrams and a map if the data contains the profiles DL and GL. On the page "Scenarios", you make and compare copies for studies. The page "Context" shows how the server selected the data, and the address for SPARQL with the same parameters.

The server follows the dependencies between the models. `/{dataset}/context` shows which data it selected, which data it left out, and why. The same parameters apply to updates, validations and exports.

A change makes a new commit. Only an export makes a new model identifier and a new version. If nothing changed, the export contains the same models again.

All boundaries are in `cgmes:boundary:EQ`, and their headers are in `cgmes:boundary-header:EQ`. Common data, for example the base voltages of all grids, is in `cgmes:common:EQ` and `cgmes:common-header:EQ`. If a file has the header `dcat:Dataset`, its keyword tells this purpose. With the older header, the profile can be Core Equipment, the same as for a grid. Then import the file with the parameter `kind=boundary` or `kind=common`. If the older header contains no authority, give it with the parameter `mas`. To change one of two or more boundaries, use the name of its stored graph. The path `/grid/models` lists these names.

| Path | Function |
|---|---|
| `/datasets` | List the datasets. Make a dataset with `PUT /datasets/{name}`. |
| `/{dataset}/sparql` | SPARQL queries |
| `/{dataset}/update` | SPARQL updates |
| `/{dataset}/data` | Read and write graphs (Graph Store Protocol) |
| `/{dataset}/cimxml` | Import and export CIMXML files and ZIP archives. The parameter `shapes` validates an import |
| `/{dataset}/context` | The report about a context |
| `/{dataset}/context/data` | All graphs of a context as a file for [other RDF databases](#use-the-data-in-a-different-database) |
| `/{dataset}/vocabulary-check` | Find names in a query that are not in the schemas |
| `/{dataset}/time-resolutions` | Read and set the time resolutions of the profiles |
| `/{dataset}/scenarios` | Make a scenario. `GET /{dataset}/scenario` shows the origin of a scenario. |
| `/{dataset}/scenario/cimxml` | Export all models of a scenario. With `difference=true`, only the first time has full models |
| `/{dataset}/models` | List all working data with its exchanged models |
| `/{dataset}/cimxml/log` | List the imports and exports |
| `/{dataset}/schemas` | List the schemas of a version, or add RDFS files |
| `/{dataset}/shacl` | Validate with SHACL |
| `/{dataset}/change-sets` | Propose, comment, approve and reject the changes of a branch ([reviews](docs/design/reviews.md)) |
| `/{dataset}/version/...` | Branches, tags, commits, history, merge and revert |

To read an old version, add `?commit=`, `?tag=`, `?branch=` or `?asOf=` to a request. The [design](docs/design/versions.md) contains the details.

To edit data in many steps, make a [temporary branch](docs/design/versions.md#temporary-branches). It exists only in memory. A merge saves all steps as one commit, or it changes nothing if there is a conflict:

```sh
curl -H "Content-Type: application/json" -d '{"from":"main","temporary":true}' http://localhost:8080/grid/version/branches
curl -H "Content-Type: application/json" -d '{"into":"main","from":"temporary-..."}' http://localhost:8080/grid/version/merge
```

You decide which branches are in the memory of the server. To unload data deletes nothing:

```sh
curl -X POST http://localhost:8080/datasets/study/unload
curl -X POST "http://localhost:8080/datasets/study/load?branch=main"
```

`curl -X DELETE http://localhost:8080/datasets/study` deletes the dataset permanently from the database.

To use the examples of the book with your models, press **Use my endpoint** in the book and enter `http://localhost:8080/grid/sparql`.

### Send values with a query

Do not put values from a user into the text of a query. Send them as parameters. The name is `$` and the variable, and the value is one RDF term:

```text
curl http://localhost:8080/grid/sparql --data-urlencode 'query=SELECT ?name { GRAPH ?g { $object <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?name } }' --data-urlencode '$object=<urn:uuid:f1769b90-9aeb-11e5-91da-b8763fd99c5f>'
```

For many values, write an empty block `VALUES` and repeat the parameter:

```text
curl http://localhost:8080/grid/sparql --data-urlencode 'query=SELECT ?s ?name { VALUES ?name { } GRAPH ?g { ?s <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?name } }' --data-urlencode '$name="North"' --data-urlencode '$name="South"'
```

A value cannot change the structure of the query. The [design](docs/design/sparql-access.md#parameters-for-queries-and-updates) contains the rules.

### Get a message after a change

A client can subscribe to a context. It then gets the names of the graphs that changed:

```text
curl -N "http://localhost:8080/grid/context/events?mas=http://example.org/north"
```

The parameter `scenarioTime` selects one time. Without it, the messages follow the newest time. For all working data of a branch, use `/grid/models/events`.

In a browser, use `new EventSource(address)`. The [design](docs/design/contexts.md#messages-about-changes) explains the messages.

### Use the data in a different database

On the page "Files", select the format JSON-LD or Jelly and export the context. With `curl`:

```text
curl -OJ "http://localhost:8080/grid/context/data?format=jsonld&scenarioTime=2026-01-01T00:30:00Z"
```

You can upload the file `grid.jsonld.gz` to Apache Jena Fuseki without a change. For large grids, use `format=jelly`. Fuseki reads a full JSON-LD file into its memory, and 2 GB were not sufficient for a grid with 1.4 million statements. The same grid in Jelly needed 18 seconds. For Jelly, Fuseki needs the [Jelly plugin](https://w3id.org/jelly/jelly-jvm/).

Each profile is one named graph, for example `cgmes:model:EQ`. Thus a query needs `GRAPH`, `FROM` or a database that shows all named graphs as the default graph.

## Documentation

The [architecture](docs/arc42/01-introduction-and-goals.md) starts with the goals. The [review list](docs/review.md) contains the decisions of agents and the open questions.

The documentation tools need Python 3.10 or later, and Java 21 or later. The first command downloads approximately 220 MB into `tools/.cache/`.

```text
python tools/docs.py setup
python tools/docs.py check
```

If your system has only the command `python3`, change `python` in `.claude/settings.json` and `AGENTS.md`.

The project also uses a private knowledge base in the folder `resources`. It is not a part of this repository.

## Daily work

| Task | Command in Claude Code |
|---|---|
| Write requirements | `/new-requirement` |
| Record a decision | `/new-adr` |
| Implement an approved requirement | `/implement-item` |
| Compare documents and code | `/review-docs` |
| Rewrite difficult text | `/asd-ste100` |

To see the C4 model, the arc42 files and the ADRs in a browser, run this command. Then open `http://localhost:8080`. cimnemom uses the same port. Stop it first.

```text
java -jar tools/.cache/structurizr.war local docs/architecture
```

## Limits of the documentation tools

- The language function does not include the official ASD-STE100 dictionary. It cannot prove full compliance.
- A trace proves that a tag exists. It does not prove that the code is correct. A person must review the tags.

## Third-party software

- `.claude/skills/asd-ste100/` is a copy of [asd-ste100-skill](https://github.com/danyuchn/asd-ste100-skill), version 0.4.1, commit `d0840dc`, MIT license.
- `tests/nmm/resources/schemas/` contains RDFS files for the tests, from the [application-profiles-library](https://github.com/entsoe/application-profiles-library) of ENTSO-E, Apache License 2.0. These are CGMES 3.0 and the network codes, release 2.5.0. The license and the notice are in the same directories.
- `tests/nmm/resources/profiles/` and `tests/nmm/resources/shapes/` contain descriptions of profiles and SHACL files for the tests, from the [CGMES-AP](https://github.com/entsoe/CGMES-AP) of ENTSO-E, Apache License 2.0. The license and the notice are in the same directories.
- `lib/` contains a changed build of [OpenCGMES](https://github.com/SOPTIM/OpenCGMES), Apache License 2.0. [Its README](lib/README.md) contains the source and the changes.
- `setup` downloads [OpenFastTrace](https://github.com/itsallcode/openfasttrace), GPL-3.0 license, and [Structurizr](https://structurizr.com/). They are not part of this repository.

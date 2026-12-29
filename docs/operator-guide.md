# Guide for Operators

The [README](../README.md#start-cimnemom) tells how to start cimnemom. This guide contains the steps after it.

## Settings

Set these environment variables for the services in `compose.yaml`.

| Setting | Service | Meaning | Default |
|---|---|---|---|
| `STORE_DATABASE_URL` | store | The JDBC address of the database. `memory:` keeps no data. | none |
| `STORE_QUERY_TIMEOUT` | store | The time limit for a query, an update or a validation | `60s` |
| `STORE_MAX_QUERIES` | store | The number of queries, updates and validations [at the same time](design/operation.md#queries-at-the-same-time) | `32` |
| `STORE_CLIENT_SECRET` | store | The secret that the NMM service also has in `NMM_STORE_SECRET`. Without it, the store [accepts all requests](design/operation.md#key-of-the-store). | none, but `compose.yaml` uses the password of the database |
| `STORE_REFRESH_INTERVAL` | store | The time between two searches for new commits of a different store with the same database | `1s` |
| `STORE_VOCABULARY` | store | The start of the names of the graphs with schemas, for the search for [unknown names in a query](design/validation.md) | `cgmes:schema:` |
| `STORE_SNAPSHOT_RETENTION` | store | The time after which the store can delete an old snapshot | `7d` |
| `STORE_TEMPORARY_BRANCH_TIMEOUT` | store | The time without use after which the store discards a temporary branch | `24h` |
| `STORE_FILES_DIRECTORY` | store | A directory for large graphs that are not in the memory of the store. Each store needs its own directory. The data in it is a copy of the data in the database, thus protect it equally. | all graphs in memory, but `compose.yaml` sets it |
| `STORE_FILES_LIMIT` | store | The maximum size of this directory. One SV graph with 180,000 triples needs approximately 8 MB. | `20GB` |
| `STORE_FILES_GRAPHS` | store | The starts of the names of the graphs in this directory | `cgmes:model:SV:` |
| `STORE_UNSAVED_LIMIT` | store | The memory for the imports that the store [saves in the background](design/versions.md#save-in-the-background) | a quarter of the Java memory |
| `STORE_STOP_TIMEOUT` | store | The time to save these imports before a stop. The container needs a longer limit for its stop. In `compose.yaml`, this is `stop_grace_period`. | `2m` |
| `NMM_DATABASE_URL` | NMM service | The JDBC address of the database. `memory:` keeps no data. | none |
| `NMM_STORE_URL` | NMM service | The address of the store | `http://localhost:8081` |
| `NMM_STORE_TIMEOUT` | NMM service | The time limit for an answer of the store | `5m` |
| `NMM_EVENT_INTERVAL` | NMM service | The time between two searches for [changes of a context](design/contexts.md#messages-about-changes) | `1s` |
| `NMM_SCHEMAS_DIRECTORY` | NMM service | A directory with RDFS files (`.rdf`) for each new dataset | no schemas |
| `NMM_MAP_DIRECTORY` | NMM service | A directory with the file `map.pmtiles` for the [background of the map](#add-a-background-for-the-map) | no background |
| `NMM_RESULT_PROFILES` | NMM service | The short names of the profiles that contain results of calculations. The service finds [if a TP is an input](#grids-without-connectivity-nodes). | `TP,SV` |
| `NMM_INTERNAL_PROFILES` | NMM service | The short names of the [internal profiles](#keep-internal-data-in-the-system), with a comma between them | none |
| `NMM_SOLUTION_PROFILE` | NMM service | The short name of the profile with the result of a power flow | `SV` |
| `NMM_VALIDATION_THREADS` | NMM service | The number of validations at the same time | `2` |
| `NMM_MODULES_NAME` | NMM service | The address of a [module for calculations](design/power-flow.md#interface-of-a-module). Replace `NAME` with the name of the module. | none, but `compose.yaml` adds PowSyBl |
| `NMM_CALCULATION_TIMEOUT` | NMM service | The time limit for one calculation | `30m` |
| `POWSYBL_NMM_URL` | PowSyBl module | The address of the NMM service | `http://localhost:8080` |
| `POWSYBL_TIMEOUT` | PowSyBl module | The time limit for an answer of the NMM service | `5m` |
| `POWSYBL_CALCULATIONS` | PowSyBl module | The number of power flows at the same time. It is also the number of threads for outages and for the free capacity. Each thread needs its own model of the grid in memory. The module makes one such report at a time, together with the power flows | a third of the processors, but not less than 2 |
| `POWSYBL_NETWORKS` | PowSyBl module | The number of networks that stay in memory for the next calculation | `2` |
| `SPARLECTRA_NMM_URL` | Sparlectra module | The address of the NMM service | none, but `compose.sparlectra.yaml` sets it |
| `SPARLECTRA_TIMEOUT` | Sparlectra module | The time limit in seconds for an answer of the NMM service | `300` |
| `SPARLECTRA_CALCULATIONS` | Sparlectra module | The number of power flows at the same time, and of threads for outages | a third of the processors, but not less than 2 |
| `NMM_PROJECT_INTERVAL` | NMM service | The time between two examinations of the open [projects](design/projects.md#checks-in-the-background) | `5s` |
| `NMM_MAX_IMPORT_SIZE` | NMM service | The [size limit](design/operation.md#limits-for-requests) for one import, one graph or one patch | `4GB` |
| `NMM_MAX_QUERIES` | NMM service | The number of queries and validations of one user at the same time | `16` |
| `NMM_MAX_CALCULATIONS` | NMM service | The number of open calculations of one user | `50` |
| `NMM_WORKFLOW_THREADS` | NMM service | The number of steps of [workflows](design/workflows.md) at the same time | `8` |
| `NMM_WORKFLOW_LEASE` | NMM service | A step starts again if its server gives no sign of life during this time | `30s` |
| `NMM_WORKFLOW_RETENTION` | NMM service | The time after which the service deletes a run that ended. The maximum is 330 days. | `90d` |
| `NMM_MAX_WORKFLOW_RUNS` | NMM service | The number of open runs of workflows of one user | `20` |
| `NMM_STORE_SECRET` | NMM service | The same secret as in `STORE_CLIENT_SECRET` | none, but `compose.yaml` uses the password of the database |
| `NMM_LOGIN_ISSUER` | NMM service | The address of the login server and its realm. It starts the login. | no login |
| `NMM_LOGIN_INTERNAL_ISSUER` | NMM service | The same realm at an address that only the service uses | `NMM_LOGIN_ISSUER` |
| `NMM_LOGIN_CLIENT_ID` | NMM service | The name of cimnemom in the login server | `cimnemom` |
| `NMM_LOGIN_CLIENT_SECRET` | NMM service | The password of cimnemom in the login server | none |
| `NMM_LOGIN_PROTECTED_BRANCHES` | NMM service | The branches that only a model manager can change | `main` |
| `SERVER_SERVLET_SESSION_TIMEOUT` | NMM service | The time without activity after which a session ends | `30m` |
| `STORE_DATABASE_TIMEOUT`, `NMM_DATABASE_TIMEOUT` | store, NMM service | The time limit for one statement in the database | `5m` |
| `ACCESS_MAX_BODY_SIZE` | the two services | The size limit for a query, for shapes and for JSON. Use the same value for the two services. | `1MB` |
| `ACCESS_MAX_UPDATE_SIZE` | the two services | The size limit for an update, a revert, and the update of a project. Use the same value for the two services. | `64MB` |
| `ACCESS_QUERY_ORIGINS` | the two services | The web sites that can send queries from a browser | the book |
| `ACCESS_ALLOWED_HOSTS` | all services | More host names for the service | none |
| `SECURITY_LOG_SYSLOG` | all services. `compose.yaml` supplies it only to the NMM service | The host and the port of a syslog server for the [security log](#read-the-security-log) | only the standard output |

## Know the initial configuration

These parts operate after the start. The files `compose.yaml`, `compose.sparlectra.yaml`, `compose.login.yaml` and `compose.tls.yaml` contain the complete configuration.

| Container | File | Port in the container | Open for | Permanent data |
|---|---|---|---|---|
| `nmm` | `compose.yaml` | 8080 | This computer, port 8080. With encryption: no other computer | none |
| `store` | `compose.yaml` | 8081 | The container `nmm`, with a key | `graphs`, only a cache |
| `powsybl` | `compose.yaml` | 8082 | The container `nmm` | none |
| `sparlectra` | `compose.sparlectra.yaml` | 8083 | The container `nmm` and the other modules | none |
| `database` | `compose.yaml` | 5432 | The containers `nmm`, `store`, `backup` and `restore` | `database` |
| `login` | `compose.login.yaml` | 8080 | This computer, port 8180 | none |
| `login-database` | `compose.login.yaml` | 5432 | The container `login` | `login-database` |
| `proxy` | `compose.tls.yaml` | 443 | All computers | `certificates` |

- Without the login, each person on this computer has all rights. With the login, a new person has no role.
- `nmm`, `store`, `powsybl` and `sparlectra` cannot write to their own files, and they have no rights of an administrator in the container.
- All passwords are in the directory `secrets`. There is no initial password.
- A module for calculations cannot connect to `store` and `database`. If you add a module in a file of your own, use the network `modules`.
- Use only [one active container](arc42/07-deployment.md#one-active-container) of `store` and of `nmm`. A restart deletes unsaved work, and it ends the calculations. Tell the users before a restart.
- cimnemom contains no grid data and no schemas. A new dataset contains test data until an administrator marks it as official in "Datasets and branches".
- An administrator can write a notice in "Settings". Each user must confirm it after a login.

## Size the server

The memory of the store decides how much data you can use at the same time. Only the data of [loaded branches](design/versions.md#loaded-branches) needs memory. All versions are in the database, and they do not need memory.

| Part | Approximate need | Measurement |
|---|---|---|
| Store: grids, without SV | 0.16 GB for each million statements | [Grids of 20 authorities](arc42/11-risks.md#risks-and-technical-debt) |
| Store: a scenario, or one more hour of SSH | Only the values that are different | [Similar graphs](adr/0016-share-similar-graphs-in-memory.md#consequences) |
| Store: SV | Disk space in the volume `graphs`, and almost no memory | [Files for large graphs](adr/0026-read-large-graphs-from-files.md#result) |
| `powsybl` | 1.5 GB for a grid with 56 substations and four threads | [Comparison of the modules](adr/0030-calculate-with-sparlectra-in-a-second-module.md#comparison-of-the-speed) |
| `sparlectra` | 0.6 GB for the same grid | The same comparison |

To count the statements of a dataset, send this query to its address `/sparql`. It counts all hours and also SV, thus the real need is usually smaller:

```sparql
SELECT (COUNT(*) AS ?statements) WHERE { GRAPH ?g { ?s ?p ?o } }
```

An example: 10 grids with one million statements each need approximately 1.6 GB in the store. Imports, queries and unsaved work need more memory. Thus start with two times the value, and [watch the memory](#watch-the-system). The [test with many users](#test-with-many-users) shows that this is sufficient.

Java uses a maximum of 75 % of the memory that a container can have. Without a limit, each of the three Java containers can take 75 % of the computer. Thus set a limit for each one, for example in a file `compose.limits.yaml`:

```yaml
services:
  store: {mem_limit: 8g}
  nmm: {mem_limit: 2g}
  powsybl: {mem_limit: 4g, cpus: 4}
```

Add this file to each command, as for the [other files](#add-the-module-for-sparlectra). In this example, the store has 6 GB for its data and its work.

- **Processors:** the calculations need the most. The settings `POWSYBL_CALCULATIONS` and `SPARLECTRA_CALCULATIONS` limit them. More threads also need more memory.
- **Time of a calculation:** the study contains [measurements](studies/tso-dso-use-cases.md#experiments) with a small and a large grid.
- **Speed of the disk:** it is important for the database at the start, and for the SV files.

### Test with many users

This script makes a dataset and simulates its users. Use it on your computer before many people use the system. Do not use it with official data.

```sh
python3 tests/containers/load-test.py --grids 20 --hours 4 --users 30 --minutes 5
```

These values are from 2026-12-28. The dataset had 100 models with 2.27 million statements. The store and `nmm` had 1 GB each. A user made one step after some seconds, and each tenth step was a change.

| Step | Median | 95 % are faster than |
|---|---|---|
| Open a page | 6 ms | 13 ms |
| List of 50 objects | 11 ms | 20 ms |
| All facts of an object | 10 ms | 19 ms |
| Count the equipment of each substation | 21 ms | 37 ms |
| Change a value | 40 ms | 70 ms |
| Save into the branch | 42 ms | 73 ms |

All 9886 requests were successful. The store used a maximum of 461 MiB for its data, and `nmm` used 147 MiB. The slowest answer was a change after 1.5 seconds. All users saved into the same branch.

## Grids without connectivity nodes

In a bus-branch grid, the topology (TP) is an input and not a result. The service [finds this in the data](design/contexts.md#role-of-a-topology), thus no setting is necessary. Do not delete TP from `NMM_RESULT_PROFILES`. Otherwise, an old topology stays in the context of all other grids.

If a calculation tells that the topology of a node-breaker grid is an input, some terminals in EQ have no connectivity node. The message contains their number and an example. Correct EQ, and calculate again.

Usually, one topology of a bus-branch grid applies to all times. Then set the time resolution of the profile TP to `global` on the page "Datasets and branches". Without a time resolution, a topology applies only to exactly its scenario time, and [projects](design/projects.md) do not examine its changes.

This resolution applies to all authorities of the dataset. If the dataset also contains node-breaker grids of CGMES 2.4.15, give a topology for each hour, or delete the old ones. Such a topology does not name SSH. Thus with `global`, the context of a later time can contain it, although the switches changed.

## Keep internal data in the system

Some data must not go to partners, for example names of internal systems. Give the profiles of this data to the setting `NMM_INTERNAL_PROFILES`, before the start:

```sh
NMM_INTERNAL_PROFILES=TSM,OR docker compose up --detach --wait
```

You can also write the setting into the file `.env`. After this, [these rules](design/login.md#internal-profiles) apply. The names must agree with the keywords of the schemas, also in upper and lower case. The service accepts a name that no schema contains, because the schema can come later. Look for the names on the page "Permissions".

With a login, no usual entry permits changes of this data. A model administrator must add an entry on the page "Permissions" that names the profile. An administrator can always do this, because this right comes from the role in the login server.

The setting also applies to data that exists. It does not change files that a user exported before. The [backup](#save-and-restore-the-data) contains all data, thus protect its files.

## Add the module for Sparlectra

This optional [module](design/sparlectra.md) calculates power flows and outages with a second library. The first build of its image needs several minutes and approximately 3 GB of disk space.

```text
docker compose -f compose.yaml -f compose.sparlectra.yaml up --build --detach --wait
```

Use the two files together in each later command. Then the page "Calculations" shows both modules, and you can select one for each calculation.

When the container stops, its log shows a list of functions of Julia. This is not an error.

To compare the speed of the two modules on your computer, give them the same number of threads. The script needs Python and a system without a login:

```text
export POWSYBL_CALCULATIONS=4 SPARLECTRA_CALCULATIONS=4
export COMPOSE_FILE=compose.yaml:compose.sparlectra.yaml
docker compose up --build --detach --wait
python3 tests/containers/measure-modules.py
```

Without more options, the script uses the sample grid Svedala. The option `--help` shows how to measure your own grid.

## Use more than one installation

Use a different installation for tests, for example before an update. Each one needs its own name and its own ports. With an own name, Compose also makes separate volumes. In a Linux shell:

```text
CIMNEMOM_PORT=8090 docker compose -p cimnemom-test up --build --detach --wait
```

Use a second copy of the repository, with its own directories `secrets` and `backups`. With the login, also set `CIMNEMOM_LOGIN_PORT=8190`. To fill the test installation with real data, [restore a backup](#save-and-restore-the-data) in it.

## Add the login

[Keycloak](https://www.keycloak.org/) supplies the login. First, write three more passwords into the directory `secrets`: `login-database-password`, `login-admin-password` and `login-client-secret`. Then start the system with the two files:

```text
docker compose -f compose.yaml -f compose.login.yaml up --build --detach --wait
```

Open `http://localhost:8180/admin/` and log in as `admin` with the password from `login-admin-password`. Select the realm `cimnemom`. The next steps give a person access:

1. In "Users", make a user. In "Credentials", set a password. In "Role mapping", assign one or more of the [roles](design/login.md) `model-user`, `modeler`, `model-manager` and `model-administrator`.
2. Log in at `http://localhost:8080` as a model administrator. The page with your name shows the permissions for each authority and each profile. There you can also give the [right for the rules](design/login.md#right-for-the-rules) to more roles.
3. At the start, each role has access to all profiles. If a profile contains secret data, delete these entries. Then give each role only the profiles that it needs.
4. At the start, a model manager can approve own changes. If a second person must approve them, delete the entry and add it again without "Approve own changes".
5. A workflow does not get the permissions of the person who starts it. On the page of the workflow, select "Add a permission for this workflow" and add what the page shows as missing. Then select "Approve this definition". After each change of a definition, approve it again. After an update from a version without this function, do this for each workflow. The [design](design/workflows.md#rights-of-a-run) tells what happens to open runs.

The realm contains connections for other accounts. They are not active until you complete them:

| Accounts | What you do |
|---|---|
| Google | Make an OAuth client in the [Google Cloud console](https://console.cloud.google.com/apis/credentials). Copy its identifier and secret into "Identity providers", "google". Enter the domain of your organization in "Hosted Domain", and enable it. |
| Microsoft | Register an application in the [Entra admin center](https://entra.microsoft.com/). Copy its identifier, secret and tenant into "microsoft", and enable it. |
| LDAP, Active Directory | In "User federation", "active-directory", enter the address, the account for the search and the start of the search. Then enable it. |

Keycloak shows the redirect address that Google and Microsoft need. At the first login with Google or Microsoft, a user gets the role `model-user`. With the initial permissions, this role reads all data. A new user from LDAP has no role. To give one to many users, assign the role to a group.

For access from the network, [encrypt the connections](#encrypt-the-connections).

A program gets a token from Keycloak and sends it in the header `Authorization: Bearer`. For this, make a client with "Service accounts roles" in Keycloak, and assign a role to it.

## Encrypt the connections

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

## Update cimnemom

There are no releases yet, thus there is no list of changes. The branch `main` contains the newest version. Do these steps:

1. Try the new version in a [second installation](#use-more-than-one-installation) with a copy of your data.
2. Tell the users to save their work. The update deletes unsaved work and ends the calculations.
3. [Save the data](#save-and-restore-the-data).
4. Get the new version with `git pull`. Write down the commit that you had before. `git rev-parse HEAD` shows it.
5. Use the three commands in [Keep the system safe](#keep-the-system-safe).

At the start, the services update their tables. An older version [does not start](design/operation.md#older-version) with newer tables. Versions from before 28 December 2026 only write a warning, thus always restore the backup. To go back:

1. Stop the services with `docker compose down`. This keeps the data.
2. Use `git checkout` with the old commit.
3. Build the images with `docker compose build`.
4. [Restore the backup](#save-and-restore-the-data) from before the update, and start the services. All later changes are lost.

We tested the two directions with the version of 25 December 2026 and a grid of 138,000 triples. After each one, all data and the history were equal.

An update does not change the schemas and the models in your datasets.

## Keep the system safe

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

## Save and restore the data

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

## Watch the system

Each service tells its [health and its measurements](design/operation.md#health-and-measurements). A monitoring system such as Prometheus can read them. The NMM service is available from the computer of the server. The other services have no port there, thus start the command in the container:

```text
curl http://localhost:8080/actuator/health/readiness
curl http://localhost:8080/actuator/prometheus
docker compose exec store wget -qO- http://127.0.0.1:8081/actuator/prometheus
docker stats --no-stream
```

| What to watch | Where | What to do |
|---|---|---|
| A service is not ready | `readiness`, or `docker compose ps` | Read the log with `docker compose logs`. Frequently, the database does not answer |
| Memory of the store | `jvm_memory_used_bytes` and `jvm_memory_max_bytes` with the id `G1 Old Gen`. With less than 2 GB for the container, the id is `Tenured Gen`. | If it stays above 70 % for some hours, [unload data](#delete-data-that-you-do-not-need) or give more memory |
| Imports that the database does not contain | `cimnemom_commits_unsaved` and `cimnemom_commits_unsaved_age_seconds` of the store | If the age is more than some minutes, the database does not answer, its disk is full, or it accepts no changes. A restart of the store then deletes these imports |
| Slow or rejected requests | `http_server_requests_seconds`, with the status 503 | Look for large queries. Then compare the number of users with [the limits](#settings) |
| Free space on the disk | Your tool for the computer | The volumes `database` and `graphs`, and the directory `backups` grow |
| Age of the last backup | The names in the directory `backups` | Examine the task that starts the backup |

If Java has no more memory, the container stops, and Docker starts it again. This deletes unsaved work. The store then loads the same branches again. If it stops again, increase its memory first, and then unload data.

## Delete data that you do not need

The history grows with each import, and the server deletes no saved version automatically. These functions help:

- **Unload a branch** on the page "Datasets and branches". This makes memory free and deletes nothing. A user can load it again.
- **Delete a scenario or a dataset** on the page "Scenarios". This deletes all its versions. Only a backup can bring them back.
- **Delete a branch with its data** on the page "Datasets and branches". The versions that other branches use stay. The same step for a script:

```text
curl -X DELETE "http://localhost:8080/study/version/branches/draft?data=true"
```

The store itself deletes old [snapshots](design/versions.md#snapshots), files of SV graphs and forgotten unsaved work. The [settings](#settings) contain the times and the limit.

## Delete a branch with unsaved work

A deletion of a branch with its data can get the status 409 and the code `in_use`. Then a user has unsaved work that needs this data. The message tells the last use. Ask the users to save or discard their work.

A model manager can also delete the branch on the page "Datasets and branches". The page tells how much work would be lost, and asks a second time.

Forgotten work disappears after `STORE_TEMPORARY_BRANCH_TIMEOUT` without a use. To delete it immediately together with the branch, use the parameter `unsaved=true`:

```text
curl -X DELETE "http://localhost:8080/study/version/branches/draft?data=true&unsaved=true"
```

## Read the security log

The [security log](design/security-log.md) shows logins, rejected requests, changes of permissions and settings, approvals and deletions. This command shows the events of cimnemom:

```text
docker compose logs --no-log-prefix nmm store | grep '"logger":"security"'
```

With Compose, only the NMM service has a connection to other computers. The NMM service examines each request of a client, thus its events are the most important ones. To send the log of the store or of a module also, use a [logging driver of Docker](https://docs.docker.com/engine/logging/configure/). Docker then sends it, and the container does not need a connection.

Keycloak writes the events about passwords and accounts into its own log with the name `org.keycloak.events`. It can also send them to a [syslog server](https://www.keycloak.org/server/logging). The events contain names and network addresses of persons. Thus select who can read them and when your log system deletes them.

## Add a background for the map

The map of the web interface can show rivers, roads and towns from OpenStreetMap. The images contain no map data. This command gets the map for one area. The same command updates it, and the services do not stop:

```text
docker compose run --build --rm -e MAP_AREA=2.5,49.4,6.4,51.6 map-update
```

`MAP_AREA` contains the west, south, east and north limit in degrees. `MAP_ZOOM` is the level of detail from 0 to 15, and its default is 10. This example has 26 MB, or 144 MB with the level 12. Germany has 157 MB with the level 10.

This command connects to `protomaps.com`. That server sees the selected area, but no data of your grid. Later, the browser gets the map only from your own service. The map data has the [license of OpenStreetMap](https://www.openstreetmap.org/copyright), and the map shows this source.

## Start the services without containers

For this, you need Java 25 and Maven. This example keeps no data:

```text
mvn package -DskipTests
java -jar dist/store/cimnemom-store-0.1.0-SNAPSHOT-app.jar --store.database.url=memory:
java -jar dist/nmm/cimnemom-nmm-0.1.0-SNAPSHOT-app.jar --nmm.database.url=memory:
```

The store is also a complete SPARQL server with versions for other RDF data. Then you do not need the NMM service.

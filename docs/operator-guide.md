# Guide for Operators

The [README](../README.md#start-cimnemom) tells how to start cimnemom. This guide contains the steps after it.

## Settings

All settings have a default. Write other values into files in the folder `config`, or set environment variables. The page [settings of the services](server-settings.md) contains all names, the defaults and the sequence of the sources.

## Know the initial configuration

These parts operate after the start. The files `compose.yaml`, `compose.sparlectra.yaml`, `compose.login.yaml` and `compose.tls.yaml` contain the complete configuration.

| Container | File | Port in the container | Open for | Permanent data |
|---|---|---|---|---|
| `nmm` | `compose.yaml` | 8080 | This computer, port 8080. With encryption: no other computer | none |
| `store` | `compose.yaml` | 8081 | The container `nmm`, with a key | `graphs`, only a cache |
| `powsybl` | `compose.yaml` | 8082 | The container `nmm` | none |
| `cgmes`, `solution` | `compose.yaml` | 8084, 8085 | The container `nmm` and the other modules | none |
| `sparlectra` | `compose.sparlectra.yaml` | 8083 | The container `nmm` and the other modules | none |
| `database` | `compose.yaml` | 5432 | The containers `nmm`, `store`, `backup` and `restore` | `database` |
| `login` | `compose.login.yaml` | 8080 | This computer, port 8180 | none |
| `login-database` | `compose.login.yaml` | 5432 | The container `login` | `login-database` |
| `proxy` | `compose.tls.yaml` | 443 | All computers | `certificates` |

- Without the login, each person on this computer has all rights. With the login, a new person has no role.
- `nmm`, `store`, `powsybl`, `sparlectra`, `cgmes` and `solution` cannot write to their own files, and they have no rights of an administrator in the container.
- All passwords are in the directory `secrets`. There is no initial password.
- A module for calculations cannot connect to `store` and `database`. If you add a module in a file of your own, use the network `modules`.
- Use only [one active container](arc42/07-deployment.md#one-active-container) of `store` and of `nmm`. A restart deletes unsaved work, and it ends the calculations. Tell the users before a restart.
- cimnemom contains no grid data and no schemas. A new dataset contains test data until an administrator marks it as official in "Datasets and branches".
- A dataset of an older version has no [type](design/studies.md#selection-of-a-type), and it operates as before. An administrator can confirm the type "study" in "Datasets and branches". The type "master data" is [not available yet](design/studies.md#selection-of-a-type). If the page has no proposal, keep the dataset without a type.
- Each dataset shows the workflow "Basic steps for a study". Without a login, each user can start it. With a login, it can do nothing before an administrator gives it [permissions and an approval](#supplied-workflow).
- An administrator can write a notice in "Settings". Each user must confirm it after a login.

## Size the server

The memory of the store decides how much data you can use at the same time. Only the data of [loaded branches](design/versions.md#loaded-branches) needs memory. All versions are in the database, and they do not need memory.

| Part | Approximate need | Measurement |
|---|---|---|
| Store: grids, without SV | 0.16 GB for each million statements | [Grids of 20 authorities](arc42/11-risks.md#risks-and-technical-debt) |
| Store: a study, or one more hour of SSH | Only the values that are different | [Similar graphs](adr/0016-share-similar-graphs-in-memory.md#consequences) |
| Store: SV | Disk space in the volume `graphs`, and almost no memory | [Files for large graphs](adr/0026-read-large-graphs-from-files.md#result) |
| Store: results of calculations that nobody saved, also if they replace saved ones | Disk space in the volumes `database` and `graphs`, up to [a limit](design/versions.md#limits-for-unsaved-work), and almost no memory | Decisions R912 and R962 in the [review log](review.md) |
| Delivery archives | Only space in the database, and the memory in the [settings](server-settings.md#delivery-archives) | [Measurement](studies/delivery-archive.md#measurement-of-the-first-part) |
| `powsybl` | 1.5 GB for a grid with 56 substations and four threads | [Comparison of the modules](adr/0030-calculate-with-sparlectra-in-a-second-module.md#comparison-of-the-speed) |
| `sparlectra` | 0.6 GB for the same grid | The same comparison |

To count the statements of a dataset, send this query to its address `/sparql`. It counts all hours and also SV, thus the real need is usually smaller:

```sparql
SELECT (COUNT(*) AS ?statements) WHERE { GRAPH ?g { ?s ?p ?o } }
```

An example: 10 grids with one million statements each need approximately 1.6 GB in the store. Imports, queries and unsaved changes need more memory. Thus start with two times the value, and [watch the memory](#watch-the-system). The [test with many users](#test-with-many-users) shows that this is sufficient.

Java uses a maximum of 75 % of the memory that a container can have. Without a limit, each of the three Java containers can take 75 % of the computer. Thus set a limit for each one in the file `.env` beside `compose.yaml`:

```properties
STORE_MEMORY=8g
NMM_MEMORY=2g
POWSYBL_MEMORY=4g
POWSYBL_PROCESSORS=4
```

In this example, the store has 6 GB for its data and its work. The page with the settings contains [examples for large servers](server-settings.md#examples-for-large-servers) and all [variables of the containers](server-settings.md#containers).

- **Processors:** the calculations need the most. The settings `POWSYBL_CALCULATIONS` and `SPARLECTRA_CALCULATIONS` limit the power flows, and `POWSYBL_REPORT_THREADS` and `SPARLECTRA_REPORT_THREADS` limit the threads for outages and capacities. The two groups operate at the same time. Each thread needs its own model of the grid, thus more threads also need more memory.
- **Time of a calculation:** the analysis of the use cases contains [measurements](studies/tso-dso-use-cases.md#experiments) with a small and a large grid.
- **Imports into a dataset:** the server stops slow connections, and it limits the imports of each user. Files with unusual content also have [limits](design/operation.md#limits-for-the-content-of-a-file). The defaults permit usual deliveries. If the server rejects a correct file, the message names the setting that you can increase.
- **Imports into a delivery archive:** the compression uses `nmm.archive.threads`. One request reads its files one after the other. Thus tell the client to divide a large import into several ZIP archives.
- **Speed of the disk:** it is important for the database at the start, and for the SV files.

### Test with many users

This script makes a dataset and simulates its users. Use it on your computer before many people use the system. Do not use it with official data.

```sh
python3 tests/containers/load-test.py --grids 20 --hours 4 --users 30 --minutes 5
```

The test fails in these cases:

- A request has no correct answer.
- A user ended before the end of the test.
- There are too few correct answers. The option `--fewest-requests` changes the minimum of 30 for each user and minute.
- The median time of a step is longer than 1 second. The option `--longest-median` changes this time in milliseconds.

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

Usually, one topology of a bus-branch grid applies to all times. Then set the time resolution of the profile TP to `global` on the page "Datasets and branches". Without a time resolution, a topology applies only to exactly its scenario time, and [projects](design/projects.md) do not examine its changes. If the dataset has types for its profiles, also set the [type of TP](design/studies.md#types-of-the-profiles) to "Structural". The service proposes "Market Time Unit", because it cannot see in the schema that your topology is an input.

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

### Supplied workflow

The workflow [`basic-study`](design/supplied-workflows.md#basic-study) is a part of the installation. To permit it with a login, do step 5 for each dataset with master data. If you delete a dataset, its approvals end. The permission needs all four operations for the profiles of the grid, because the workflow also makes the study and saves its result. The entry and the approval of this dataset also apply to its studies.

To change the workflow for all datasets, copy the file `src/nmm/resources/workflows/basic-study.json` into the folder `config/workflows`. Then set [`nmm.engine.supplied-workflows`](server-settings.md#engine-of-the-workflows) to `file:./config/workflows/` and start the NMM service again. An empty value switches the supplied workflows off. If one of the containers `cgmes` and `solution` does not operate, a run waits for it and then fails. The other functions of the system do not need them. The [tutorial](module-tutorial.md) tells how to add a module of your own.

### Accounts of other services

The realm contains connections for other accounts. They are not active until you complete them:

| Accounts | What you do |
|---|---|
| Google | Make an OAuth client in the [Google Cloud console](https://console.cloud.google.com/apis/credentials). Copy its identifier and secret into "Identity providers", "google". Enter the domain of your organization in "Hosted Domain", and enable it. |
| Microsoft | Register an application in the [Entra admin center](https://entra.microsoft.com/). Copy its identifier, secret and tenant into "microsoft", and enable it. |
| LDAP, Active Directory | In "User federation", "active-directory", enter the address, the account for the search and the start of the search. Then enable it. |

Keycloak shows the redirect address that Google and Microsoft need. At the first login with Google or Microsoft, a user gets the role `model-user`. With the initial permissions, this role reads all data. A new user from LDAP has no role. To give one to many users, assign the role to a group.

For access from the network, [encrypt the connections](#encrypt-the-connections).

A program gets a token from Keycloak and sends it in the header `Authorization: Bearer`. For this, make a client with "Service accounts roles" in Keycloak, and assign a role to it.

### Give permissions for a delivery archive

On the page "Permissions", select "Archive of deliveries" as the type of the data, and then the archive. Without an archive, the page does not show this type. A program writes `archive:NAME` in place of the dataset. A program that sends files needs the role "modeler" and the operations "Read" and "Create". The design contains the [table with all rights](design/delivery-archive.md#permissions-of-an-archive).

**Before you make the first archive, examine the permissions with a star.** A star in the field for the dataset applies to all datasets and to all archives. It also applies to an archive that you make later. The permissions at the start have such stars. Thus a new archive immediately gives these permissions to existing users:

- Each user with the role "model user" or "model administrator" can read and download all files in it.
- Each user with the role "modeler" can also send files, for each authority.
- Each user with the role "model manager" can also delete imports.

The page "Archives" below "Deliveries" shows these permissions next to the form for a new archive. Must some of these users not see the files of other authorities? Then replace the star in their permissions by the names of the datasets first.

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

The administration of Keycloak stays at `http://localhost:8180/admin/`, only on the computer of the server. The proxy also does not forward the login of the administrator and the paths of other realms. If you used the login before, Keycloak keeps the old address of cimnemom. Change it there in "Clients", "cimnemom".

For a different port, set `CIMNEMOM_TLS_PORT=8443` and `CIMNEMOM_TLS_SUFFIX=:8443`.

## Update cimnemom

There are no releases yet, thus there is no list of changes. The branch `main` contains the newest version. Do these steps:

1. Try the new version in a [second installation](#use-more-than-one-installation) with a copy of your data.
2. Tell the users to save their work. The update deletes unsaved work and ends the calculations.
3. [Save the data](#save-and-restore-the-data).
4. Get the new version with `git pull`. Write down the commit that you had before. `git rev-parse HEAD` shows it.
5. Stop all services with `docker compose down`. This keeps the data. Never let services of two versions operate at the same time.
6. Use the three commands in [Keep the system safe](#keep-the-system-safe).

At the start, the services update their tables. An older version [does not start](design/operation.md#older-version) with newer tables. Versions from before 28 December 2026 only write a warning, thus always restore the backup. To go back:

1. Stop the services with `docker compose down`. This keeps the data.
2. Use `git checkout` with the old commit.
3. Build the images with `docker compose build`.
4. [Restore the backup](#save-and-restore-the-data) from before the update, and start the services. All later changes are lost.

We tested the two directions with the version of 25 December 2026 and a grid of 138,000 triples. After each one, all data and the history were equal.

An update does not change the schemas and the models in your datasets.

The version of 29 December 2026 changes the name "scenario" to "study" in the [stored data](design/studies.md#data-with-the-old-name). The settings and your files in `config` do not change. Tell the owners of other programs about the [new paths](client-guide.md#change-your-program-after-the-new-name-of-a-study).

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
- The [delivery archives](design/delivery-archive.md) are in the database. Each backup contains all of their files, thus it grows with them. The data is already compressed.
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
| Unsaved graphs in the database | `cimnemom_temporary_data_bytes` of the store | Compare it with `store.temporary-data.limit`. At the limit, users get the status 507 and the code `no_space`. Ask them to save or discard their results, or [increase the limit](server-settings.md#settings-that-must-agree) |
| Growth of the delivery archives | `cimnemom_archive_stored_bytes_total` and `cimnemom_archive_received_bytes_total` | If the stored size is more than a tenth of the received size for a long time, the files are not similar. Then calculate the space again |
| Files with a problem in the delivery archives | `cimnemom_archive_files_total` with the results `unreadable`, `damaged` and `conflict` | Look at the import, and ask the sender |
| Queries that need too much memory | The log of the store, with the words "The server ends a query" | The user got a message. If this occurs frequently with normal queries, give the store more memory. See the [design](design/sparql-access.md#memory-of-a-query) |
| Slow or rejected requests | `http_server_requests_seconds`, with the status 503, 413 or 429 | Look for large queries and slow imports. Then compare the number of users with [the limits](#settings) |
| Free space on the disk | Your tool for the computer | The volumes `database` and `graphs`, and the directory `backups` grow |
| Age of the last backup | The names in the directory `backups` | Examine the task that starts the backup |

The store ends [a query that needs too much memory](design/sparql-access.md#memory-of-a-query). But loaded data and imports can also fill the memory. If Java has no more memory, the container stops, and Docker starts it again. This deletes unsaved work. The store then loads the same branches again. If it stops again, increase its memory first, and then unload data.

## Import a new version of a boundary

Import a new boundary or new common data with its own start of validity. From this time, all contexts use the new version, also if the authorities still name the old one. Before this time, the old version applies. You do not need new models of the authorities.

- **Notes:** the page "Context" shows which headers name a different version.
- **Missing objects:** a grid can use an object that the new version does not contain. The page "Context" and the quality gates then name the object and the grid. The names stay after an edit, until the grid does not use the object. Import a boundary that contains the object, or ask the authority for a new model.
- **Same start:** if the new file has the same start as the old one, it replaces the content of the old version for all times.
- **End:** a boundary with an end does not apply after it, also if there is an older version. Then the boundary is missing until the next version starts.
- **Workflows:** a workflow calculates again at the start of the new version, also if no other input changes.
- **Results:** a stored power flow stays in the context after a change of the boundary. Calculate it again if the change has an effect on it.
- **Unknown boundaries:** a header can name a boundary that nobody imported. For the profiles in the setting [`nmm.boundary-users`](server-settings.md#nmm-service), the valid boundary takes its place.

## Prepare moves of objects between models

A user can [move objects](design/moves.md) to a different authority, a boundary or the common data. The user needs the permissions for the two places, for each profile that contains the objects. An internal profile with data about the objects also needs a permission.

- **Own profiles:** some links do not tell which object is the owner. Then a move leaves parts behind, or it takes too many. Add the property to the setting `nmm.moves.owners`. The setting replaces the default, thus repeat the default names.
- **Large substations:** if a move is too large, the message names the setting that you can increase.
- **Objects with very many users:** for example, a region can have some thousand substations. Above the setting `nmm.moves.max-users`, the preview shows only the number of the users and some examples. The user can then only leave their links open.
- **Boundary points:** the service makes them with a template. To change the new objects, copy the directory `src/nmm/resources/border-templates`, change the SPARQL updates, and write its new path into the setting `nmm.moves.templates-directory`. The [design](design/moves.md#templates-for-boundary-points) describes the comments and the variables. If a template gives an incorrect result, the preview shows a problem with its name, and the move is not possible. An incorrect template stops the start of the service with a message.
- **Boundaries:** a user also needs the permission for the boundary to make a point in it.
- **Imports:** an import can bring moved objects back to the old authority. The service does not examine this. Change the source system before its next delivery, or revert the import.

The page with the [settings](server-settings.md#moves-of-objects) contains all names and defaults.

## Delete data that you do not need

The history grows with each import and each saved calculation, and the server deletes no saved version automatically. An example for the SV of all 168 hours of a week, with 180,000 statements for each hour:

| Saved version | Space in the database |
|---|---|
| First results | 0.5 GB |
| Each later calculation that replaces them | 1.0 GB |
| The same calculation, after the store deleted its complete copies | 0.4 GB |

The store keeps the complete copies for at least `store.snapshot-retention`, and always those of the newest version. The values come from decision R963 in the [review log](review.md).

These functions help:

- **Unload a branch** on the page "Datasets and branches". This makes memory free and deletes nothing. A user can load it again.
- **Delete a study or a dataset** on the page "Studies". This deletes all its versions. Only a backup can bring them back.
- **Delete a branch with its data** on the page "Datasets and branches". The versions that other branches use stay. The same step for a script:

```text
curl -X DELETE "http://localhost:8080/study/version/branches/draft?data=true"
```

- **Delete an import of a delivery archive.** The service never deletes one automatically. It keeps the files that other imports need. The [permission](design/delivery-archive.md#permissions-of-an-archive) for this needs the role "model manager". Use the page "Deliveries", or a request:

```text
curl -X DELETE http://localhost:8080/delivery-archives/day-ahead/runs/RUN
```

PostgreSQL uses the free space again for new data, but the files of the database do not become smaller immediately.

The store itself deletes old [snapshots](design/versions.md#snapshots), files of SV graphs, forgotten unsaved work, and the unsaved graphs of a store that stopped with an error. The [settings](#settings) contain the times and the limit.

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

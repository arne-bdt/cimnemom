# Settings of the services

This page contains all settings for the administrator. The settings of a user are in [a different document](design/settings.md).

## Write a setting

Each service reads its settings from these sources. The first source with a value has priority:

1. An environment variable. Write the name in capital letters, and replace each point and each hyphen with `_`. For example, `store.query-timeout` becomes `STORE_QUERY_TIMEOUT`.
2. The file of the service in the folder `config`: `store.properties`, `nmm.properties`, `powsybl.properties` or `sparlectra.toml`.
3. The file `config/common.properties`. The three Java services read it. Use it for the settings that must be equal, for example `access.max-body-size`.
4. For the store and the NMM service: a file in `/run/secrets`. The name of the file is the name of the setting. Use it only for passwords, and do not write them into the other files.
5. The default of the service.

Docker Compose supplies the folder `config` to the containers. Set `CIMNEMOM_CONFIG` to use a different folder, for example for the demo or for a test installation in the same directory. Without a file, all defaults apply. An example for `config/store.properties`:

```properties
store.query-timeout=120s
store.files.limit=100GB
```

In `config/sparlectra.toml`, the names have no start `sparlectra.`:

```toml
calculations = 8
timeout = 600
```

Some values in `compose.yaml` are environment variables, for example the addresses of the services. Thus a file cannot replace them.

Start the service again after a change. A star in a name below is `store` or `nmm`. The unit of a time is `ms`, `s`, `m`, `h` or `d`, and the unit of a size is `B`, `KB`, `MB`, `GB` or `TB`.

A service does not start with a value that is not in the permitted range. The message contains the setting, the value and the range. If the text is not a number, a time or a size, the message can omit the range. A limit of a service has no value for "no limit". At its start, each service writes its limits into the log, but no texts and thus no passwords. If two settings do not agree, the log contains a warning.

## Database

| Setting | Service | Meaning | Default | Permitted |
|---|---|---|---|---|
| `store.database.url` | store | The JDBC address of the database. `memory:` keeps no data. | none |  |
| `nmm.database.url` | NMM | The JDBC address of the database. `memory:` keeps no data. | none |  |
| `*.database.user` | store, NMM | The name of the user in the database | none |  |
| `*.database.password` | store, NMM | The password of this user. Supply it as a file in `/run/secrets`. | none |  |
| `store.database.pool` | store | The number of connections to the database at the same time. The pools of all services [must agree with the database](#settings-that-must-agree). | half of `work.threads`, but not less than 10 | 1 to 10000 |
| `nmm.database.pool` | NMM | The same for the NMM service | half of `nmm.workflow-threads`, but not less than 10 | 1 to 10000 |
| `*.database.timeout` | store, NMM | The time limit for one statement in the database | `5m` | 1ms to 1d |
| `*.database.connect-timeout` | store, NMM | The time limit for a new connection | `10s` | 1s to 1h |
| `*.database.answer-reserve` | store, NMM | The service closes a connection without an answer after the time limit of a statement plus this time. | `15s` | 1s to 1h |
| `*.database.pool-wait` | store, NMM | The time that a request waits for a free connection | `30s` | 250ms to 1h |
| `*.database.min-idle` | store, NMM | The number of connections that stay open without work | the value of `*.database.pool` | 0 to `*.database.pool` |
| `*.database.idle` | store, NMM | The time after which the service closes a connection without work, if there are more than `*.database.min-idle` | `10m` | 10s to 1d |
| `*.database.lifetime` | store, NMM | The time after which the service replaces a connection | `30m` | 30s to 1d |
| `*.database.ready-timeout` | store, NMM | The time limit for the examination if the service is ready | `2s` | 1s to 1m |

## PostgreSQL

Write these settings into `config/postgresql.conf`. There are no environment variables for them. The documentation of PostgreSQL contains all other settings.

| Setting | Service | Meaning | Default | Permitted |
|---|---|---|---|---|
| `max_connections` | PostgreSQL | The largest number of connections. All pools together, with 5 more for a backup and your own work, must not be larger. If more than one store or NMM service uses the database, count each one. | `100`, but 3 are only for the administrator of the database |  |
| `shared_buffers` | PostgreSQL | The memory for data that PostgreSQL keeps. A quarter of the memory for the database is usual. | `128MB` |  |
| `max_wal_size` | PostgreSQL | The size of the log of changes. A small value makes large imports slower. | `1GB` |  |

## Threads and memory for large graphs

| Setting | Service | Meaning | Default | Permitted |
|---|---|---|---|---|
| `work.threads` | store, NMM | The number of threads that read, compare and write large graphs | the number of processors | 1 to 10000 |
| `work.background-threads` | store | The number of more threads for work that no user waits for, for example the save in the background | half of the processors, but not more than `work.threads` | 1 to `work.threads` |
| `work.free-threads` | NMM | The number of these threads that exports leave free for other work | `1` | 0 to `work.threads` |
| `work.requests` | NMM | The number of requests to the store that are open at the same time, for all exports together | the value of `work.threads` | 1 to 10000 |
| `work.result-memory` | NMM | The memory for results that wait for the result before them | a quarter of the Java memory | 1B to the Java memory |
| `work.tuning.open-parts` | NMM | The number of results that can wait. Usually, do not change this value. | 4 times `work.threads` | 1 to 1000000 |
| `work.tuning.locks` | store | The number of locks for the files of graphs and for their contents. Usually, do not change this value. | 8 times `work.threads`, but not less than 64 | 1 to 1000000 |

## Store

| Setting | Service | Meaning | Default | Permitted |
|---|---|---|---|---|
| `store.query-timeout` | store | The time limit for a query, an update or a validation | `60s` | 1ms to 1d |
| `store.max-queries` | store | The number of queries, updates and validations [at the same time](design/operation.md#queries-at-the-same-time) | `32` | 1 to 10000 |
| `store.client-secret` | store | The secret that the NMM service also has in `nmm.store-secret`. Without it, the store [accepts all requests](design/operation.md#key-of-the-store). | none, but `compose.yaml` uses the password of the database |  |
| `store.refresh-interval` | store | The time between two searches for new commits of a different store with the same database | `1s` | 1ms to 1d |
| `store.vocabulary` | store | The start of the names of the graphs with schemas, for the search for [unknown names in a query](design/validation.md) | `cgmes:schema:` |  |
| `store.snapshot-retention` | store | The time after which the store can delete an old snapshot | `7d` | 0 to 3650d |
| `store.temporary-branch-timeout` | store | The time without use after which the store discards a temporary branch | `24h` | 1ms to 3650d |
| `store.files.directory` | store | A directory for large graphs that are not in the memory of the store. Each store needs its own directory. The data in it is a copy of the data in the database, thus protect it equally. | all graphs in memory, but `compose.yaml` sets it |  |
| `store.files.limit` | store | The maximum size of this directory. One SV graph with 180,000 triples needs approximately 8 MB. | `20GB` | 1B to 1024TB |
| `store.files.graphs` | store | The starts of the names of the graphs in this directory | `cgmes:model:SV:` |  |
| `store.unsaved-limit` | store | The memory for the imports that the store [saves in the background](design/versions.md#save-in-the-background) | a quarter of the Java memory | 1B to the Java memory |
| `store.stop-timeout` | store | The time to save these imports before a stop. The container needs a longer limit for its stop, thus also change [`STORE_STOP_TIME`](#containers). | `2m` | 0 to 1d |
| `store.stop-time` | store | The time that the platform permits for the stop of the store. The store only compares it with `store.stop-timeout`. The file `compose.yaml` supplies it from `STORE_STOP_TIME`. | none | 1ms to 1d |

## NMM service

| Setting | Service | Meaning | Default | Permitted |
|---|---|---|---|---|
| `nmm.store-url` | NMM | The address of the store | `http://localhost:8081` |  |
| `nmm.store-secret` | NMM | The same secret as in `store.client-secret` | none, but `compose.yaml` uses the password of the database |  |
| `nmm.store-timeout` | NMM | The time limit for an answer of the store. It must be longer than `store.query-timeout`. | `5m` | 1ms to 1d |
| `nmm.event-interval` | NMM | The time between two searches for [changes of a context](design/contexts.md#messages-about-changes) | `1s` | 1ms to 1d |
| `nmm.project-interval` | NMM | The time between two examinations of the open [projects](design/projects.md#checks-in-the-background) | `5s` | 1ms to 1d |
| `nmm.schemas-directory` | NMM | A directory with RDFS files (`.rdf`) for each new dataset | no schemas |  |
| `nmm.map-directory` | NMM | A directory with the file `map.pmtiles` for the [background of the map](operator-guide.md#add-a-background-for-the-map) | no background |  |
| `nmm.result-profiles` | NMM | The short names of the profiles that contain results of calculations. The service finds [if a TP is an input](operator-guide.md#grids-without-connectivity-nodes). | `TP,SV` |  |
| `nmm.input-if.NAME` | NMM | For a profile `NAME` of the results: the [condition for data that is an input](design/contexts.md#role-of-a-topology) | one condition for `TP` |  |
| `nmm.internal-profiles` | NMM | The short names of the [internal profiles](operator-guide.md#keep-internal-data-in-the-system), with a comma between them | none |  |
| `nmm.solution-profile` | NMM | The short name of the profile with the result of a power flow | `SV` |  |
| `nmm.max-import-size` | NMM | The [size limit](design/operation.md#limits-for-requests) for one import, one graph or one patch | `4GB` | 1B to 1TB |
| `nmm.import-memory` | NMM | The memory for the files that the service [reads at the same time](design/model-exchange.md#read-files-at-the-same-time), for all imports together | a quarter of the Java memory | 1B to the Java memory |
| `nmm.parallel-imports` | NMM | The number of imports that read their files at the same time | an eighth of the processors, but not less than 4 | 1 to 10000 |
| `nmm.import-threads` | NMM | The number of threads that read the files of all imports | the number of processors | 1 to 10000 |
| `nmm.import-wait` | NMM | The time that an import waits for the end of other imports. Then the client gets the message that the server is busy. | `5m` | 1ms to 1d |
| `nmm.import-largest-file` | NMM | A larger file does not wait in the memory for a thread. One thread reads it as a stream. | an eighth of `nmm.import-memory`, but not more than 2047MB | 1B to 2047MB |
| `nmm.import-sequence-wait` | NMM | The time that an import waits for the request with the [import before it](design/model-exchange.md#sequence-of-several-imports). A slow network needs a longer time. | `1m` | 1ms to 1d |
| `nmm.import-sequence-kept` | NMM | The time after the end of an import in which a different import can name it | `1h` | 1ms to 1d |
| `nmm.page-imports` | NMM | The number of files that the page "Import and export" [sends at the same time](design/web-interface-data.md#several-imports-from-one-page-at-the-same-time). It must not be larger than `nmm.parallel-imports`. | 3, or `nmm.parallel-imports` if this is smaller | 1 to 10000 |
| `nmm.max-queries` | NMM | The number of queries and validations of one user at the same time | `16` | 1 to 10000 |
| `nmm.max-calculations` | NMM | The number of open calculations of one user | `50` | 1 to 10000 |
| `nmm.calculation-timeout` | NMM | The time limit for one calculation. It must not be shorter than `nmm.store-timeout`. | `30m` | 1ms to 30d |
| `nmm.calculation-entries` | NMM | The number of entries in the reports of all [calculations](design/power-flow.md#calculations-in-the-nmm-service) in memory together. One entry is a violated limit, an outage or a place, and needs less than 1 KB. All times of one calculation share this number, and the browser reads one complete calculation. | `200000` | 1000 to 100000000 |
| `nmm.project-references` | NMM | The number of objects for which the service searches the [links between a project and its parent](design/projects.md#transfer-of-changes). With more objects, the project gets a warning and no search. | `20000` | 1 to 10000000 |
| `nmm.ui.max-found` | NMM | The number of objects that a [page](design/operation.md#limits-of-the-pages) reads for one search. A large number needs memory in the browser. | `10000` | 1 to 1000000 |
| `nmm.ui.max-findings` | NMM | The page of an object does not read a report of a validation with more results. | `5000` | 1 to 1000000 |
| `nmm.ui.max-reports` | NMM | The number of reports that the page of an object reads | `20` | 1 to 1000 |
| `nmm.validation-threads` | NMM | The number of validations at the same time | a quarter of the processors, but not less than 2 | 1 to 10000 |
| `nmm.workflow-threads` | NMM | The number of steps of [workflows](design/workflows.md) at the same time | half of the processors, but not less than 8 | 1 to 10000 |
| `nmm.workflow-lease` | NMM | A step starts again if its server gives no sign of life during this time | `30s` | 1s to 1d |
| `nmm.workflow-retention` | NMM | The time after which the service deletes a run that ended | `90d` | 0 to 330d |
| `nmm.max-workflow-runs` | NMM | The number of open runs of workflows of one user | `20` | 1 to 10000 |
| `nmm.modules.NAME` | NMM | The address of a [module for calculations](design/power-flow.md#interface-of-a-module). Replace `NAME` with the name of the module. | none, but `compose.yaml` adds PowSyBl |  |

## Login

| Setting | Service | Meaning | Default | Permitted |
|---|---|---|---|---|
| `nmm.login.issuer` | NMM | The address of the login server and its realm. It starts the login. | no login |  |
| `nmm.login.internal-issuer` | NMM | The same realm at an address that only the service uses | `nmm.login.issuer` |  |
| `nmm.login.client-id` | NMM | The name of cimnemom in the login server | `cimnemom` |  |
| `nmm.login.client-secret` | NMM | The password of cimnemom in the login server | none |  |
| `nmm.login.protected-branches` | NMM | The branches that only a model manager can change | `main` |  |

## Requests and web server

| Setting | Service | Meaning | Default | Permitted |
|---|---|---|---|---|
| `access.max-body-size` | store, NMM | The size limit for a query, for shapes and for JSON. Use the same value for the two services. | `1MB` | 1B to 2147483647B |
| `access.max-update-size` | store, NMM | The size limit for an update, a revert, and the update of a project. Use the same value for the two services. | `64MB` | 1B to 2147483647B |
| `access.query-origins` | store, NMM | The web sites that can send queries from a browser | the book |  |
| `access.allowed-hosts` | store, NMM, PowSyBl | More host names for the service | none |  |
| `security-log.syslog` | store, NMM | The host and the port of a syslog server for the [security log](operator-guide.md#read-the-security-log). In `compose.yaml`, only the NMM service gets the variable. | only the standard output |  |
| `server.port` | store, NMM, PowSyBl | The port of the service | `8081` store, `8080` NMM, `8082` PowSyBl |  |
| `server.servlet.session.timeout` | NMM | The time without activity after which a session ends | `30m` | 1s to 365d |
| `server.max-http-request-header-size` | store, NMM, PowSyBl | The size limit for the header of a request. The keys of the NMM service are in the header for the store. | `256KB` store, `64KB` NMM, `8KB` PowSyBl | 1B to 2147483647B |
| `server.tomcat.max-http-response-header-size` | store, NMM, PowSyBl | The size limit for the header of an answer | `64KB` store and NMM, `8KB` PowSyBl | 1B to 2147483647B |
| `server.tomcat.max-http-form-post-size` | store, NMM, PowSyBl | The size limit for a form | `access.max-update-size` in the store and the NMM service, `2MB` PowSyBl | 1B to 2147483647B |
| `server.tomcat.max-swallow-size` | store, NMM, PowSyBl | The size that the service still reads after it rejected a request. Thus the client can read the message. It must not be smaller than `access.max-update-size`. | `100MB` store and NMM, `2MB` PowSyBl | 1B to 2147483647B |
| `server.tomcat.max-parameter-count` | store, NMM, PowSyBl | The number of parameters in an address or a form | `10000` store and NMM, `1000` PowSyBl | 1 to 2147483647 |
| `spring.lifecycle.timeout-per-shutdown-phase` | store, NMM, PowSyBl | The time for the open requests before a stop | `30s` | 1ms to 1d |

## Module PowSyBl

| Setting | Service | Meaning | Default | Permitted |
|---|---|---|---|---|
| `powsybl.nmm-url` | PowSyBl | The address of the NMM service | `http://localhost:8080` |  |
| `powsybl.timeout` | PowSyBl | The time limit for an answer of the NMM service | `5m` | 1ms to 1d |
| `powsybl.calculations` | PowSyBl | The number of power flows at the same time. It is also the number of threads for outages and for the free capacity. Each thread needs its own model of the grid in memory. The module makes one such report at a time, together with the power flows. `0` selects the default. | a third of the processors, but not less than 2 | 0 to 10000 |
| `powsybl.networks` | PowSyBl | The number of networks that stay in memory for the next calculation. The module keeps at least as many as `powsybl.calculations`. | `2` | 0 to 10000 |
| `powsybl.places` | PowSyBl | The number of places in a report about the [free capacity](design/power-flow.md#capacity-with-powsybl). The places with the most capacity are absent if there are more. | `20000` | 1 to 1000000 |

## Module Sparlectra

| Setting | Service | Meaning | Default | Permitted |
|---|---|---|---|---|
| `sparlectra.nmm-url` | Sparlectra | The address of the NMM service | `http://localhost:8080`, but `compose.sparlectra.yaml` sets it |  |
| `sparlectra.timeout` | Sparlectra | The time limit in seconds for an answer of the NMM service | `300` | 1 to 86400 |
| `sparlectra.calculations` | Sparlectra | The number of power flows at the same time, and of threads for outages. `0` selects the default. | a third of the threads of Julia, but not less than 2 | 0 to 10000 |
| `sparlectra.port` | Sparlectra | The port of the module | `8083` | 0 to 65535 |

## Containers

Docker Compose reads these values from environment variables or from the file `.env` beside `compose.yaml`. The files in `config` have no effect on them. Docker examines the values. With a different platform, use its own settings.

| Variable | Reader | Meaning | Default | Permitted |
|---|---|---|---|---|
| `STORE_MEMORY`, `NMM_MEMORY`, `POWSYBL_MEMORY`, `SPARLECTRA_MEMORY` | Docker | The memory of the container, for example `24g`. `0` is the memory of the computer. | `0` | 0, or 6m and more |
| `STORE_PROCESSORS`, `NMM_PROCESSORS`, `POWSYBL_PROCESSORS`, `SPARLECTRA_PROCESSORS` | Docker | The processors of the container. The service then calculates its threads from this number. `0` is all processors. | `0` | 0 to the number of processors |
| `STORE_JAVA_MEMORY`, `NMM_JAVA_MEMORY`, `POWSYBL_JAVA_MEMORY` | Docker | The part of this memory for the data of Java in percent. The threads and the native libraries need the other part. | `75` | 1 to 100 |
| `SPARLECTRA_JULIA_MEMORY` | Docker | The same for Julia. Above this value, Julia deletes unused data more frequently. | `60` | 1 to 100 |
| `SPARLECTRA_THREADS` | Docker | The number of threads of Julia for calculations | `auto`, one for each processor | `auto`, or 1 and more |
| `SERVICE_TMP_SIZE` | Docker | The size of the directory `/tmp`, which is in the memory | `256m` | 1 and more |
| `SERVICE_STOP_TIME` | Docker | The time that Docker gives the NMM service and the modules for their stop. It must be longer than `spring.lifecycle.timeout-per-shutdown-phase`. | `40s` | 1s and more |
| `STORE_STOP_TIME` | Docker | The same for the store. It must be 30 s longer than `STORE_STOP_TIMEOUT`. Write it with one unit, for example `150s`. The store compares the two values at its start. | `150s` | 1ms to 1d |
| `START_PERIOD` | Docker | The time until Docker reports that the NMM service or a module is not ready | `60s` | 0 and more |
| `STORE_START_PERIOD` | Docker | The same for the store, which first reads its data | `10m` | 0 and more |
| `DATABASE_START_PERIOD` | Docker | The same for the databases | `10m` | 0 and more |
| `LOGIN_START_PERIOD`, `DEMO_START_PERIOD` | Docker | The same for the login server and for the data of the demo | `180s` | 0 and more |
| `PROXY_START_PERIOD` | Docker | The same for the proxy | `30s` | 0 and more |
| `DATABASE_SHM_SIZE` | Docker | The shared memory for PostgreSQL. Queries with more than one process need it. | `64m` | 1 and more |

## Examples for large servers

**These two examples are not measured.** They come from calculations and from measurements on a computer with 12 threads. Start with them, and then [watch the memory](operator-guide.md#watch-the-system). [Size the server](operator-guide.md#size-the-server) tells how to calculate the memory for your data.

| Setting | File | 64 GB, 16 processors | 256 GB, 64 processors |
|---|---|---|---|
| `STORE_MEMORY` | `.env` | `24g` | `96g` |
| `NMM_MEMORY` | `.env` | `8g` | `32g` |
| `POWSYBL_MEMORY` | `.env` | `10g` | `48g` |
| `SPARLECTRA_MEMORY` (only with this module) | `.env` | `6g` | `16g` |
| `SERVICE_TMP_SIZE` | `.env` | default | `1g` |
| `DATABASE_SHM_SIZE` | `.env` | `256m` | `1g` |
| `shared_buffers` | `config/postgresql.conf` | `4GB` | `16GB` |
| `max_wal_size` | `config/postgresql.conf` | `4GB` | `16GB` |
| `max_connections` | `config/postgresql.conf` | default | `200` |
| `store.files.limit` | `config/store.properties` | `100GB` | `500GB` |
| Memory that stays for PostgreSQL, the files of the system and other programs | | 16 GB | 64 GB |

All numbers of threads stay at their defaults. The services then calculate these values:

| Value | 16 processors | 64 processors |
|---|---|---|
| `work.threads`, `nmm.import-threads` | 16 | 64 |
| `work.background-threads` | 8 | 32 |
| `store.database.pool` | 10 | 32 |
| `nmm.workflow-threads` | 8 | 32 |
| `nmm.database.pool` | 10 | 16 |
| `nmm.parallel-imports` | 4 | 8 |
| `nmm.validation-threads` | 4 | 16 |
| `powsybl.calculations`, `sparlectra.calculations` | 5 | 21 |

### Settings that must agree

- **Memory of the containers:** the sum must be smaller than the memory of the computer. PostgreSQL also needs memory.
- **Memory in a service:** `store.unsaved-limit` must not be more than three quarters of the Java memory of the store. `nmm.import-memory` and `work.result-memory` together must not be more than three quarters of the Java memory of the NMM service. The service warns about this.
- **Connections:** the pools of all services, and 5 more connections, must not be more than `max_connections`. The service warns about this. If `work.threads` is much larger than `store.database.pool`, threads wait for a connection.
- **Times:** `store.query-timeout` is shorter than `nmm.store-timeout`, and this is shorter than `nmm.calculation-timeout`. The NMM service warns about the second pair.
- **Imports:** `nmm.page-imports` is not larger than `nmm.parallel-imports`. The service warns about this. For many users who import at the same time, increase `nmm.parallel-imports`.
- **Stop:** `STORE_STOP_TIMEOUT` is shorter than `STORE_STOP_TIME`. The store warns about this.
- **Sizes of requests:** use the same `access.*` values for the store and the NMM service, thus write them into `config/common.properties`. `server.tomcat.max-swallow-size` must not be smaller than `access.max-update-size`. The service warns about this.

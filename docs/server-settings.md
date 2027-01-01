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
| `store.query-memory` | store | The Java memory in use, after a garbage collection, from which the store [ends the query with the most memory](design/sparql-access.md#memory-of-a-query) | three quarters of the Java memory | 1B to nine tenths of the Java memory |
| `store.memory-check-interval` | store | The shortest time between two complete garbage collections that the store requests before it [ends a query](design/sparql-access.md#memory-of-a-query). Each one uses much processor time. | `5s` | 1ms to 1d |
| `store.max-text-size` | store | The largest number of characters of one text that a [function in a query](design/sparql-access.md#limits-for-the-functions-of-a-query) makes. Here, `1MB` is 1,048,576 characters. | `16MB` | 1B to 2147483647B |
| `store.max-digits` | store | The largest number of digits of one number that a query makes, or reads from a text | `10000` | 1 to 2147483647 |
| `store.max-remembered-size` | store | The largest number of characters of a [value that Jena remembers](design/sparql-access.md#limits-for-the-functions-of-a-query) for later queries. Here, `1KB` is 1,024 characters. | `1KB` | 1B to 16KB |
| `store.max-queries` | store | The number of queries, updates and validations [at the same time](design/operation.md#queries-at-the-same-time) | `32` | 1 to 10000 |
| `store.client-secret` | store | The secret that the NMM service also has in `nmm.store-secret`. Without it, the store [accepts all requests](design/operation.md#key-of-the-store). | none, but `compose.yaml` uses the password of the database |  |
| `store.refresh-interval` | store | The time between two searches for new commits of a different store with the same database | `1s` | 1ms to 1d |
| `store.vocabulary` | store | The start of the names of the graphs with schemas, for the search for [unknown names in a query](design/validation.md) | `cgmes:schema:` |  |
| `store.snapshot-retention` | store | The time after which the store can delete an old snapshot | `7d` | 0 to 3650d |
| `store.temporary-branch-timeout` | store | The time without use after which the store discards a temporary branch | `24h` | 1ms to 3650d |
| `store.files.directory` | store | A directory for large graphs that are not in the memory of the store. Each store needs its own directory. The data in it is a copy of the data in the database, thus protect it equally. | all graphs in memory, but `compose.yaml` sets it |  |
| `store.files.limit` | store | The maximum size of this directory. One SV graph with 180,000 triples needs approximately 8 MB. | `20GB` | 1B to 1024TB |
| `store.files.graphs` | store | The starts of the names of the graphs in this directory | `cgmes:model:SV:` |  |
| `store.temporary-data.min-statements` | store | The number of statements from which a new or [replaced](design/versions.md#replaced-graphs) graph of a temporary branch goes [into the database immediately](design/versions.md#graphs-of-unsaved-work). A smaller number needs less memory, but more small write operations. | `1000` | 1 to 2147483647 |
| `store.temporary-data.limit` | store | The maximum size of these graphs [for all users and all stores](design/versions.md#limits-for-unsaved-work) with the same database. The disk of the database needs this space in addition. | `20GB` | 1B to 1024TB |
| `store.temporary-data.branch-limit` | store | The maximum size of these graphs for one temporary branch, thus also for one calculation. A grid with 180,000 SV statements needs approximately 3 GB for all quarter hours of a week. If the results replace saved ones, it needs 4 GB. | `5GB` | 1B to 1024TB |
| `store.temporary-data.owner-timeout` | store | The time without a sign of life after which a different store deletes the unsaved graphs of a store. It must be longer than an interruption of the database that you want to survive. | `5m` | 10s to 1d |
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
| `nmm.file-cache-time` | NMM | The time that a browser keeps a [file with a hash in its name](design/web-interface.md#delivery-of-the-web-interface) | `365d` | 0 to 365d |
| `nmm.result-profiles` | NMM | The short names of the profiles that contain results of calculations. The service finds [if a TP is an input](operator-guide.md#grids-without-connectivity-nodes). | `TP,SV` |  |
| `nmm.input-profiles` | NMM | The short names of the profiles that each calculation reads. A [workflow](design/workflows.md#rights-of-a-run) with a module needs the permission to read them. | `EQ,SSH` |  |
| `nmm.profile-types.NAME` | NMM | The [type that the service proposes](design/studies.md#types-of-the-profiles) for the profile `NAME`, if its schema does not tell it: `structural`, `schedule` or `market-time-unit`. An administrator selects the type in each dataset. The case of `NAME` is not important. | SC is `structural`. GD, IAM and SM are `schedule`. | `structural`, `schedule`, `market-time-unit` |
| `nmm.boundary-users` | NMM | The short names of the profiles whose headers usually name only boundaries and common data. For an unknown model in such a header, the service uses the [valid boundary](design/contexts.md#versions-of-boundaries-and-common-data). An empty value turns this off. | `EQ` |  |
| `nmm.input-if.NAME` | NMM | For a profile `NAME` of the results: the [condition for data that is an input](design/contexts.md#role-of-a-topology) | one condition for `TP` |  |
| `nmm.internal-profiles` | NMM | The short names of the [internal profiles](operator-guide.md#keep-internal-data-in-the-system), with a comma between them | none |  |
| `nmm.solution-profile` | NMM | The short name of the profile with the result of a power flow | `SV` |  |
| `nmm.max-import-size` | NMM | The [size limit](design/operation.md#limits-for-requests) for one import, one graph or one patch | `4GB` | 1B to 1TB |
| `nmm.import-memory` | NMM | The memory for the files that the service [reads at the same time](design/model-exchange.md#read-files-at-the-same-time), for all imports together | a quarter of the Java memory | 1B to the Java memory |
| `nmm.parallel-imports` | NMM | The number of imports that read their files at the same time | an eighth of the processors, but not less than 4 | 1 to 10000 |
| `nmm.max-imports` | NMM | The number of imports of [one user](design/operation.md#places-for-imports) that read their files at the same time. It has no effect without a login. | half of `nmm.parallel-imports`, but not less than `nmm.page-imports` | 1 to 10000 |
| `nmm.max-import-files` | NMM | The number of [files and folders](design/operation.md#files-of-an-archive) in the archives of one import, and the number of models in its Jelly files | `10000` | 1 to 10000000 |
| `nmm.min-import-speed` | NMM | The bytes that a client must send in each second. An import with a lower speed stops with the status 503. | `16KB` | 1B to 1GB |
| `nmm.import-speed-time` | NMM | The time for which the service calculates this speed. The service counts only the time in which it waits for data. | `1m` | 1ms to 1d |
| `nmm.import-threads` | NMM | The number of threads that read the files of all imports | the number of processors | 1 to 10000 |
| `nmm.import-wait` | NMM | The time that an import waits for the end of other imports. Then the client gets the message that the server is busy. | `5m` | 1ms to 1d |
| `nmm.import-largest-file` | NMM | A larger file does not wait in the memory for a thread. One thread reads it as a stream. | an eighth of `nmm.import-memory`, but not more than 2047MB | 1B to 2047MB |
| `nmm.import-sequence-wait` | NMM | The time that an import waits for the request with the [import before it](design/model-exchange.md#sequence-of-several-imports). A slow network needs a longer time. | `1m` | 1ms to 1d |
| `nmm.import-sequence-kept` | NMM | The time after the end of an import in which a different import can name it | `1h` | 1ms to 1d |
| `nmm.page-imports` | NMM | The number of files that the page "Import and export" [sends at the same time](design/web-interface-data.md#several-imports-from-one-page-at-the-same-time). It must not be larger than `nmm.parallel-imports`. | 3, or `nmm.parallel-imports` if this is smaller | 1 to 10000 |
| `nmm.max-queries` | NMM | The number of queries, updates and validations of one user at the same time | `16` | 1 to 10000 |
| `nmm.max-validations` | NMM | The number of [open validations](design/validation.md#open-validations-of-a-user) that one user started | `50` | 1 to 10000 |
| `nmm.max-check-size` | NMM | The number of characters of a query for the [vocabulary check](design/validation.md#vocabulary-of-a-query). Here, `100KB` is 102,400 characters. | `100KB` | 1B to 1MB |
| `nmm.max-calculations` | NMM | The number of open calculations of one user | `50` | 1 to 10000 |
| `nmm.calculation-timeout` | NMM | The time limit for one calculation. It must not be shorter than `nmm.store-timeout`. | `30m` | 1ms to 30d |
| `nmm.calculation-entries` | NMM | The number of entries in the reports of all [calculations](design/power-flow.md#calculations-in-the-nmm-service) in memory together. One entry is a violated limit, an outage or a place, and needs less than 1 KB. All times of one calculation share this number, and the browser reads one complete calculation. | `200000` | 1000 to 100000000 |
| `nmm.objects-without-values` | NMM | The number of objects that the list of the [missing data](design/studies.md#missing-data-for-a-calculation) contains for each class. The total number is always correct. | `100` | 1 to 1000000 |
| `nmm.project-references` | NMM | The number of objects for which the service searches the [links between a project and its parent](design/projects.md#transfer-of-changes). With more objects, the project gets a warning and no search. | `20000` | 1 to 10000000 |
| `nmm.missing-objects` | NMM | The number of [missing objects of a boundary](design/contexts.md#missing-objects-of-a-boundary) that one answer names for each data and version | `100` | 1 to 1000000 |
| `nmm.ui.max-found` | NMM | The number of objects that a [page](design/operation.md#limits-of-the-pages) reads for one search. A large number needs memory in the browser. | `10000` | 1 to 1000000 |
| `nmm.ui.max-findings` | NMM | The page of an object does not read a report of a validation with more results. | `5000` | 1 to 1000000 |
| `nmm.ui.max-reports` | NMM | The number of reports that the page of an object reads | `20` | 1 to 1000 |
| `nmm.ui.parallel-times` | NMM | The number of times that the page [Results](design/web-interface-data.md#data-of-the-results-over-time) reads at the same time | `6` | 1 to 100 |
| `nmm.ui.max-columns` | NMM | The number of times in the table of the page "Results". With more times, the page starts with one part of them, usually a day. | `100` | 1 to 1000 |
| `nmm.ui.max-values` | NMM | The number of values, objects multiplied by times, that the page "Results" keeps in the memory of the browser. One value needs 10 bytes. | `5000000` | 1 to 100000000 |
| `nmm.ui.max-substations` | NMM | The number of substations in a calculated drawing on the page "Results". A larger grid shows only the substations with a problem and those next to them. | `1000` | 1 to 10000 |
| `nmm.ui.near-days` | NMM | For a file of master data with a time in the next days, the page proposes the import. For a later time, it proposes a [project](design/master-data.md#files-for-a-later-time-in-master-data). | `7` | 1 to 3650 |
| `nmm.ui.grid-check-seconds` | NMM | The time in seconds between two questions of a page if somebody changed the [future grid](design/web-interface.md#date-of-the-grid-in-master-data) | `60` | 5 to 86400 |
| `nmm.validation-threads` | NMM | The number of validations at the same time | a quarter of the processors, but not less than 2 | 1 to 10000 |
| `nmm.workflow-threads` | NMM | The number of steps of [workflows](design/workflows.md) at the same time | half of the processors, but not less than 8 | 1 to 10000 |
| `nmm.workflow-lease` | NMM | A step starts again if its server gives no sign of life during this time | `30s` | 1s to 1d |
| `nmm.workflow-retention` | NMM | The time after which the service deletes a run that ended | `90d` | 0 to 330d |
| `nmm.max-workflow-runs` | NMM | The number of open runs of workflows of one user | `20` | 1 to 10000 |
| `nmm.modules.NAME` | NMM | The address of a [module for calculations](design/power-flow.md#interface-of-a-module). Replace `NAME` with the name of the module. | none, but `compose.yaml` adds PowSyBl |  |

### Caches of the NMM service

The service keeps data from the store in memory. If an entry is not there any more, the service reads or calculates it again. Thus a small value only makes the service slower. Increase a value only if the service has free memory.

| Setting | Service | Meaning | Default | Permitted |
|---|---|---|---|---|
| `nmm.cache.commits` | NMM | The number of commits whose list of models stays in memory | 16 for each GB of the Java memory, but not less than 16 | 1 to 1000000 |
| `nmm.cache.revisions` | NMM | The number of old versions of single models. An entry is small. | `100000` | 1 to 100000000 |
| `nmm.cache.profiles` | NMM | The number of different combinations of profiles and shapes | 2 for each GB of the Java memory, but not less than 8 | 1 to 100000 |
| `nmm.cache.schemas` | NMM | The number of different combinations of schemas | 2 for each GB of the Java memory, but not less than 16 | 1 to 100000 |
| `nmm.cache.rule-sets` | NMM | The number of commits with their rule sets | `256` | 1 to 1000000 |
| `nmm.cache.roles` | NMM | The number of answers to the question [if a model is a result](design/contexts.md#role-of-a-topology) | `100000` | 1 to 100000000 |
| `nmm.cache.missing-objects` | NMM | The number of answers to the question [which objects of a boundary are missing](design/contexts.md#missing-objects-of-a-boundary) | `10000` | 1 to 100000000 |
| `nmm.cache.query-texts` | NMM | The size of all queries whose names of graphs the service knows | `2MB` | 1B to 1GB |

### Comparisons, projects and events

| Setting | Service | Meaning | Default | Permitted |
|---|---|---|---|---|
| `nmm.comparisons.max-statements` | NMM | The number of different statements in one [comparison of two contexts](design/contexts.md#differences-between-two-contexts). With more differences, the user gets a message and no comparison. | `500000` | 1 to 100000000 |
| `nmm.comparisons.cache-statements` | NMM | The number of different statements in all comparisons in memory. The newest comparison always stays. | 250,000 for each GB of the Java memory, but not less than 500,000 | 1 to 1000000000 |
| `nmm.comparisons.kept` | NMM | The number of comparisons in memory | `100` | 1 to 10000 |
| `nmm.projects.check-threads` | NMM | The number of [projects](design/projects.md#checks-in-the-background) that the service compares at the same time. These threads also get work in the store. | an eighth of the processors, but not less than 1 | 1 to 10000 |
| `nmm.projects.rule-threads` | NMM | The number of datasets for which the service applies the rule sets to the future grid at the same time. In one dataset, there is always only one of these validations. | an eighth of the processors, but not less than 1 | 1 to 10000 |
| `nmm.projects.max-findings` | NMM | The number of findings that the page of a project shows. The page tells if there are more. | `1000` | 1 to 1000000 |
| `nmm.projects.future-grids` | NMM | The number of future grids that the store keeps, for all datasets together | `20` | 1 to 10000 |
| `nmm.projects.max-needs` | NMM | The number of other projects that one project can need | `100` | 1 to 10000 |
| `nmm.events.max-clients` | NMM | The number of open pages and programs that get [messages about changes](design/contexts.md#messages-about-changes) or [about runs](design/workflows.md#messages-about-all-runs), together | `5000` | 1 to 1000000 |
| `nmm.events.heartbeat` | NMM | The time without a message after which the service sends an empty one. It must be shorter than the time limit of a proxy. | `15s` | 1ms to 1d |
| `nmm.events.longest` | NMM | The time after which a client must connect again. If two times `server.servlet.session.timeout` is longer, that time applies. | `1h` | 1ms to 30d |
| `nmm.events.batch` | NMM | The number of entries that one search for messages about runs reads from the database | `500` | 1 to 10000 |

### Moves of objects

| Setting | Service | Meaning | Default | Permitted |
|---|---|---|---|---|
| `nmm.moves.owners` | NMM | The properties whose target is the [owner of an object](design/moves.md#content-of-a-move). Divide the names with commas, and leave out the namespace. The character `^` at the start marks a property of the owner. | `Equipment.EquipmentContainer,^RegulatingCondEq.RegulatingControl,^TapChanger.TapChangerControl` | Names of properties such as `Class.property` |
| `nmm.moves.max-objects` | NMM | The number of objects in one move | `10000` | 1 to 1000000 |
| `nmm.moves.max-statements` | NMM | The number of statements that the service reads for one move. Each statement needs memory in the NMM service. | `1000000` | 1000 to 100000000 |
| `nmm.moves.max-users` | NMM | The number of users of one object that a move examines one by one, for example the substations of a region. For more users, the preview shows only their number and some examples. It is also the number of open links in one list. | `1000` | 1 to 1000000 |
| `nmm.moves.max-candidates` | NMM | The number of objects of the target that the service compares with an object that stays | `1000` | 1 to 1000000 |
| `nmm.moves.max-proposals` | NMM | The number of objects that the service proposes in place of an object that stays. It is also the number of the examples for an object with very many users. | `10` | 1 to 1000 |
| `nmm.moves.templates-directory` | NMM | A directory with own [templates for boundary points](design/moves.md#templates-for-boundary-points). They replace all supplied templates. | None | A directory that the service can read |

### Calculations in the NMM service

The [design](design/power-flow.md#calculations-in-the-nmm-service) describes the calculations. The modules have [their own settings](#module-powsybl).

| Setting | Service | Meaning | Default | Permitted |
|---|---|---|---|---|
| `nmm.calculations.max-times` | NMM | The number of scenario times of one calculation. All days of a month with one time for each quarter of an hour are 2976 times. | `3000` | 1 to 1000000 |
| `nmm.calculations.kept` | NMM | The number of calculations in memory. An open calculation always stays. | `1000` | 1 to 1000000 |
| `nmm.calculations.status-wait` | NMM | The time that a request for the status waits for a change | `20s` | 1ms to 1h |
| `nmm.calculations.status-timeout` | NMM | The time limit for the answer of a module about the status. It must be longer than the setting `status-wait` of the module. | `40s` | 1ms to 1d |
| `nmm.calculations.start-timeout` | NMM | The time limit for all other answers of a module | `4s` | 1ms to 1d |
| `nmm.calculations.check-timeout` | NMM | The time limit for the answer of a module to a [question of a workflow](design/workflows.md#checks-with-a-module) | `5m` | 1ms to 1d |
| `nmm.calculations.max-check-answer` | NMM | The largest answer of a module to such a question. The database keeps the answer. | `20KB` | 100B to 10MB |
| `nmm.calculations.connect-timeout` | NMM | The time limit for a connection to a module | `3s` | 1ms to 1d |
| `nmm.calculations.user-wait` | NMM | The time that a module can give no answer. After it, the calculation of a user fails. | `30s` | 1ms to 1d |
| `nmm.calculations.workflow-wait` | NMM | The same for a calculation or a check of a workflow. A module can start again during this time. | `5m` | 1ms to 1d |
| `nmm.calculations.parallel-stops` | NMM | The number of requests to the modules at the same time that stop calculations | `20` | 1 to 10000 |
| `nmm.calculations.stop-time` | NMM | The time to stop all calculations and to delete their temporary branches when the service stops. It is a part of [`SERVICE_STOP_TIME`](#containers). | `8s` | 1ms to 1h |

### Engine of the workflows

The [design](design/workflows.md) describes the engine. More settings of the workflows are in the group [NMM service](#nmm-service).

| Setting | Service | Meaning | Default | Permitted |
|---|---|---|---|---|
| `nmm.engine.interval` | NMM | The time between two searches for steps that can start | `1s` | 1ms to 1h |
| `nmm.engine.steps-for-person` | NMM | The number of steps of one person at the same time, for each NMM service. The other threads stay free for other persons. | half of `nmm.workflow-threads`, but not less than 1 | 1 to 10000 |
| `nmm.engine.cleaners` | NMM | The number of old attempts that the service cleans at the same time | a quarter of `nmm.workflow-threads`, but not less than 4 | 1 to 10000 |
| `nmm.engine.batch` | NMM | The number of old attempts or old runs that one search reads | `100` | 1 to 10000 |
| `nmm.engine.cleanup-interval` | NMM | The time between two searches for runs that are older than `nmm.workflow-retention` | `1h` | 1ms to 30d |
| `nmm.engine.interruptions` | NMM | A step fails after its server stopped this number of times during the step. | `3` | 1 to 1000 |
| `nmm.engine.interruption-pause` | NMM | The pause of a step after an interruption | `10s` | 0 to 1d |
| `nmm.engine.longest-pause` | NMM | The longest pause before a step tries again, if the store or a module does not answer. The first pause is 1 s, and each one is two times as long as the one before. | `30s` | 1s to 1d |
| `nmm.engine.lock-wait` | NMM | The time that the action "Continue" waits for a different change of the same run | `2s` | 1ms to 1h |
| `nmm.engine.transaction-timeout` | NMM | The time limit for a lock in the database, and for a transaction without work | `10s` | 1ms to 1d |
| `nmm.engine.status-wait` | NMM | The time that a request for a run waits for a change | `20s` | 1ms to 1h |
| `nmm.engine.request-interval` | NMM | The time between two searches of such a request in the database | `500ms` | 1ms to 1h |
| `nmm.engine.max-runs` | NMM | The number of runs in one answer, and on the page "Runs" | `500` | 1 to 1000000 |
| `nmm.engine.max-workflows` | NMM | The number of own workflows of one dataset | `100` | 1 to 10000 |
| `nmm.engine.max-size` | NMM | The size of the definition of a workflow. This limit and the next five apply when a user saves a definition. A smaller value has no effect on stored workflows. | `256KB` | 1B to 100MB |
| `nmm.engine.max-steps` | NMM | The number of steps in a definition | `50` | 1 to 10000 |
| `nmm.engine.max-inputs` | NMM | The number of inputs in a definition | `50` | 1 to 10000 |
| `nmm.engine.max-attempts` | NMM | The largest number of attempts that a definition can give to a step | `10` | 1 to 10000 |
| `nmm.engine.max-problems` | NMM | The number of problems in one answer about an incorrect definition | `100` | 1 to 10000 |
| `nmm.engine.longest-time` | NMM | The longest time limit that a definition can contain, for a step and for a run | `24h` | 1s to 30d |
| `nmm.engine.supplied-workflows` | NMM | The folder with the [workflows that each dataset shows](design/supplied-workflows.md#workflows-from-files), for example `file:./config/workflows/`. An empty value switches them off. The service reads the files at its start. | `classpath:/workflows/`, a part of the program | a folder that exists, or empty |

### Delivery archives

The [design](design/delivery-archive.md) describes the archives for delivered grid models.

| Setting | Service | Meaning | Default | Permitted |
|---|---|---|---|---|
| `nmm.archive.threads` | NMM | The number of threads that compress files, for all uploads together | half of the processors, but not less than 1 | 1 to 10000 |
| `nmm.archive.memory` | NMM | The memory for the blocks that a thread compresses or decompresses, for all uploads and downloads together. Each upload and each download needs 4MB more. | an eighth of the Java memory, but not less than 16MB | 16MB to the Java memory |
| `nmm.archive.parallel-uploads` | NMM | The number of uploads at the same time | an eighth of the processors, but not less than 4 | 1 to 10000 |
| `nmm.archive.max-uploads` | NMM | The number of uploads of one user at the same time | half of `nmm.archive.parallel-uploads`, but not less than 1 | 1 to 10000 |
| `nmm.archive.min-upload-speed` | NMM | The bytes that a client must send in each second. An upload with a lower speed stops with the status 503. | `16KB` | 1B to 1GB |
| `nmm.archive.upload-speed-time` | NMM | The time for which the service calculates this speed. The service counts only the time in which it waits for data. | `1m` | 1ms to 1d |
| `nmm.archive.upload-wait` | NMM | The time that an upload waits for the end of others, and a download for the end of other downloads | `5m` | 1ms to 1d |
| `nmm.archive.max-upload-size` | NMM | The size of all files of one request after decompression | `64GB` | 1B to 100TB |
| `nmm.archive.max-file-size` | NMM | The size of one file after decompression | `2GB` | 1B to 1TB |
| `nmm.archive.max-files` | NMM | The number of files in one request | `100000` | 1 to 10000000 |
| `nmm.archive.max-header-size` | NMM | The size of the header of one file, of each text in a difference model, and of the comments at the end of a file | `1MB` | 1KB to 2MB |
| `nmm.archive.max-name-size` | NMM | The size of each identifier, authority and profile in a header | `1000B` | 100B to 1200B |
| `nmm.archive.max-xml-depth` | NMM | The number of XML elements in each other | `1000` | 10 to 100000 |
| `nmm.archive.max-chain` | NMM | The number of models in a chain of differences. A longer chain is a conflict. | `1000` | 1 to 100000 |
| `nmm.archive.max-difference` | NMM | The size of a difference to a base, in percent of the size without a base. After a larger one, a new base starts. | `50` | 1 to 100 |
| `nmm.archive.base-age` | NMM | The time after which a new file starts a new [base](design/delivery-archive.md#storage-with-a-base). A longer time needs less space, but the files become less similar. | `24h` | 0 to 3650d |
| `nmm.archive.run-timeout` | NMM | The time without a new file after which the service closes an open import | `24h` | 1ms to 3650d |
| `nmm.archive.max-runs` | NMM | The largest value of the parameter `limit` in the list of imports | `1000` | 1 to 1000000 |
| `nmm.archive.max-sets` | NMM | The number of sets in one answer | `10000` | 1 to 1000000 |
| `nmm.archive.max-times` | NMM | The number of times in one overview | `3000` | 1 to 1000000 |
| `nmm.archive.max-downloads` | NMM | The number of downloads of one user at the same time | `4` | 1 to 10000 |
| `nmm.archive.max-profiles` | NMM | The number of profiles that an archive can need for a complete set | `50` | 1 to 1000 |
| `nmm.archive.longest-set` | NMM | The longest period of a set that an administrator can select | `366d` | 1s to 3650d |
| `nmm.archive.max-validity` | NMM | The longest period of a model from its start until the end in its header. The service does [not trust](design/delivery-archive.md#sets-of-an-import) a later end. | `25h` | 0 to 3650d |
| `nmm.archive.compared-period` | NMM | The length of the parts of the time in which the service finds the [usual period](design/delivery-archive.md#marks-for-assumptions) of the sets | `1d` | 1m to 3650d |
| `nmm.archive.max-newer-imports` | NMM | The number of [imports with unknown files](design/delivery-archive.md#newer-imports-with-unknown-files) that one answer names | `10` | 1 to 1000 |
| `nmm.archive.max-text-length` | NMM | The number of characters of the parameters `process`, `name` and `mas` | `300` | 1 to 1000 |
| `nmm.archive.profiles.NAME` | NMM | The names of a profile in its IRI, for the short name NAME. Add a line for each profile that the service does not know. | the profiles of CGMES 2.4.15 and 3.0, in [nmm.properties](../src/nmm/resources/nmm.properties) | names with commas |
| `nmm.archive.structural-profiles` | NMM | The profiles that belong to a set only if a different model names them. They must be [structural](design/studies.md#types-of-the-profiles). | `EQ,OP,SC,EQBD,TPBD,CD` | short names with commas |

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
| `access.max-name-growth` | store, NMM | How many times longer than their text the [names](design/operation.md#growth-of-names) of a query, a file or a patch can be | `32` | 1 to 10000 |
| `access.max-warnings` | store, NMM | The number of [warnings about all texts of one request](design/operation.md#warnings-in-the-log) in the log | `100` | 1 to 10000 |
| `access.max-value-size` | store, NMM | The size of [one value in a file](design/operation.md#limits-for-the-content-of-a-file) | `16MB` | 256KB to 1GB |
| `access.max-xml-element-size` | store, NMM | The size of one start element of a CIMXML file, with its attributes | `64KB` | 16KB to 16MB |
| `access.max-xml-depth` | store, NMM | The number of levels of the elements in a CIMXML file | `500` | 10 to 1000 |
| `access.max-xml-names` | store, NMM | The number of different names of elements, attributes and prefixes in a CIMXML file | `20000` | 100 to 1000000 |
| `access.max-read-time` | store, NMM | The processor time to read and compare [all files of one request](design/operation.md#limits-for-the-content-of-a-file) | `30s` | 1ms to 1d |
| `access.min-read-speed` | store, NMM | For this number of bytes, the request gets one second more | `1MB` | 1KB to 1GB |
| `access.max-update-size` | store, NMM | The size limit for an update, a revert, the update of a project, schemas, descriptions of profiles and lists of names. The service keeps a graph or a patch up to this size in memory. Use the same value for the two services. | `64MB` | 1B to 2147483647B |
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
| `powsybl.calculations` | PowSyBl | The number of power flows at the same time. Each one needs its own model of the grid in memory. `0` selects the default. | a third of the processors, but not less than 2 | 0 to 10000 |
| `powsybl.networks` | PowSyBl | The number of networks that stay in memory for the next calculation. The module keeps at least as many as `powsybl.calculations`. | `2` | 0 to 10000 |
| `powsybl.places` | PowSyBl | The number of places in a report about the [free capacity](design/power-flow.md#capacity-with-powsybl). The places with the most capacity are absent if there are more. | `20000` | 1 to 1000000 |
| `powsybl.reports` | PowSyBl | The number of reports about outages or the free capacity at the same time, together with the power flows. The next reports wait. | `1` | 1 to 10000 |
| `powsybl.report-threads` | PowSyBl | The number of threads of one report. Each thread needs its own model of the grid in memory. | half of the processors, but not less than 2 | 1 to 10000 |
| `powsybl.parallel-from` | PowSyBl | A report with fewer outages or places uses only one thread. | `50` | 1 to 1000000 |
| `powsybl.query-threads` | PowSyBl | The number of queries to the NMM service at the same time, for all calculations together | `8` | 1 to 10000 |
| `powsybl.uploads` | PowSyBl | The number of branches that get a result at the same time | the value of `powsybl.calculations` | 1 to 10000 |
| `powsybl.waiting-results` | PowSyBl | The number of results in memory that wait for their storage. If there are more, the next calculations wait. | 2 times `powsybl.calculations`, but not less than 8 | 1 to 20000 |
| `powsybl.kept` | PowSyBl | The number of calculations in memory after their end | `1000` | 1 to 1000000 |
| `powsybl.report-entries` | PowSyBl | The number of entries in the reports of all these calculations | `200000` | 1000 to 100000000 |
| `powsybl.status-wait` | PowSyBl | The time that a request for the status waits for a change | `20s` | 1ms to 1h |
| `powsybl.progress-interval` | PowSyBl | The shortest time between two messages about the progress of a report | `1s` | 1ms to 1h |
| `powsybl.max-violations` | PowSyBl | The number of violated limits in the result of one time. The largest ones are in the result, and the page tells if some are absent. | `50` | 1 to 1000000 |
| `powsybl.max-outages` | PowSyBl | The number of outages with a problem in the report of one time. The most serious ones are in the report, and the page tells how many are absent. | `1000` | 1 to 1000000 |
| `powsybl.max-outage-violations` | PowSyBl | The number of violated limits for each of these outages | `10` | 1 to 1000000 |

## Module Sparlectra

| Setting | Service | Meaning | Default | Permitted |
|---|---|---|---|---|
| `sparlectra.nmm-url` | Sparlectra | The address of the NMM service | `http://localhost:8080`, but `compose.sparlectra.yaml` sets it |  |
| `sparlectra.timeout` | Sparlectra | The time limit in seconds for an answer of the NMM service | `300` | 1 to 86400 |
| `sparlectra.calculations` | Sparlectra | The number of power flows at the same time. `0` selects the default. | a third of the threads of Julia, but not less than 2 | 0 to 10000 |
| `sparlectra.networks` | Sparlectra | The number of grids whose equipment stays in memory for the next calculation | `2` | 1 to 10000 |
| `sparlectra.reports` | Sparlectra | The number of reports about outages at the same time, together with the power flows | `1` | 1 to 10000 |
| `sparlectra.report-threads` | Sparlectra | The number of threads of one report. Each thread needs its own model of the grid in memory. | the value of `sparlectra.calculations` | 1 to 10000 |
| `sparlectra.query-threads` | Sparlectra | The same as `powsybl.query-threads` | `8` | 1 to 10000 |
| `sparlectra.waiting-results` | Sparlectra | The same as `powsybl.waiting-results` | 2 times `sparlectra.calculations`, but not less than 8 | 1 to 20000 |
| `sparlectra.kept` | Sparlectra | The same as `powsybl.kept` | `1000` | 1 to 1000000 |
| `sparlectra.report-entries` | Sparlectra | The same as `powsybl.report-entries` | `200000` | 1000 to 100000000 |
| `sparlectra.status-wait` | Sparlectra | The same as `powsybl.status-wait`, in seconds | `20` | 1 to 3600 |
| `sparlectra.progress-interval` | Sparlectra | The same as `powsybl.progress-interval`, in seconds | `1` | 1 to 3600 |
| `sparlectra.max-violations` | Sparlectra | The same as `powsybl.max-violations` | `50` | 1 to 1000000 |
| `sparlectra.max-outages` | Sparlectra | The same as `powsybl.max-outages` | `1000` | 1 to 1000000 |
| `sparlectra.max-outage-violations` | Sparlectra | The same as `powsybl.max-outage-violations` | `10` | 1 to 1000000 |
| `sparlectra.max-passes` | Sparlectra | The number of repetitions of a power flow in which the module sets the generators to their voltages and limits. After them, the power flow has no solution. | `40` | 1 to 10000 |
| `sparlectra.max-control-steps` | Sparlectra | The number of steps of the tap changers and shunts in one of these repetitions | `20` | 1 to 10000 |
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
| `CHECKS_MEMORY`, `CHECKS_PROCESSORS` | Docker | The memory and the processors for each of the containers `cgmes` and `solution`. `0` is no limit. | `0` | As for the other containers |
| `CHECKS_TIMEOUT` | `cgmes`, `solution` | The number of seconds for one query of these modules | `60` | more than 0 |
| `CHECKS_LARGEST_REQUEST` | `cgmes` | The number of bytes of a request to this module. A study with many scenario times has a large request. | `1000000` | 1 and more |
| `SERVICE_TMP_SIZE` | Docker | The size of the directory `/tmp`, which is in the memory | `256m` | 1 and more |
| `SERVICE_ADDRESS_TIME` | store, NMM service, PowSyBl module | The seconds for which a service uses a network address again without a new question to the DNS. A new container can have a different address. | `1` | 0 and more |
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
| `nmm.engine.steps-for-person` | 4 | 16 |
| `nmm.engine.cleaners` | 4 | 8 |
| `nmm.archive.threads` | 8 | 32 |
| `nmm.archive.parallel-uploads` | 4 | 8 |
| `nmm.archive.max-uploads` | 2 | 4 |
| `nmm.projects.check-threads`, `nmm.projects.rule-threads` | 2 | 8 |
| `nmm.cache.commits` with the Java memory of this example | 96 | 384 |
| `nmm.comparisons.cache-statements` with the same memory | 1,500,000 | 6,000,000 |
| `powsybl.calculations`, `powsybl.uploads`, `sparlectra.calculations`, `sparlectra.report-threads` | 5 | 21 |
| `powsybl.waiting-results`, `sparlectra.waiting-results` | 10 | 42 |
| `powsybl.report-threads` | 8 | 32 |

### Settings that must agree

- **Memory of the containers:** the sum must be smaller than the memory of the computer. PostgreSQL also needs memory.
- **Memory in a service:** `store.unsaved-limit` must not be more than three quarters of the Java memory of the store. `nmm.import-memory`, `nmm.archive.memory` and `work.result-memory` together must not be more than three quarters of the Java memory of the NMM service. The service warns about this.
- **Memory of queries:** the loaded data and `store.unsaved-limit` together must be smaller than `store.query-memory`. If not, the store ends queries that sort, group or join many rows early.
- **Unsaved work:** `store.temporary-data.branch-limit` is smaller than `store.temporary-data.limit`. If not, one user can use all the space, and the store warns about this. `store.files.limit` needs space for the SV graphs of the unsaved work and of the loaded branches together. If the files need more, the store reads them again from the database, and queries become slower.
- **Connections:** the pools of all services, and 5 more connections, must not be more than `max_connections`. The service warns about this. If `work.threads` is much larger than `store.database.pool`, threads wait for a connection.
- **Times:** `store.query-timeout` is shorter than `nmm.store-timeout`, and this is shorter than `nmm.calculation-timeout`. The NMM service warns about the second pair.
- **Calculations:** `powsybl.query-threads` and `sparlectra.query-threads` are smaller than `nmm.max-queries`. If not, the NMM service rejects queries of the module. `powsybl.status-wait` and `sparlectra.status-wait` are shorter than `nmm.calculations.status-timeout`. The NMM service warns about these times when it reads the description of the module.
- **Checks of a workflow:** `CHECKS_TIMEOUT` is for one query. The module `solution` sends one query for each scenario time, and `nmm.calculations.check-timeout` is for all of them together.
- **Events:** `nmm.events.max-clients` is smaller than `server.tomcat.max-connections`, which has the default 8192. If not, open pages can use all connections.
- **Workflows:** `nmm.engine.steps-for-person` is not larger than `nmm.workflow-threads`. The service warns about this.
- **Imports:** `nmm.page-imports` is not larger than `nmm.parallel-imports` and `nmm.max-imports`. The service warns about this. For many users who import at the same time, increase `nmm.parallel-imports`.
- **Stop:** `STORE_STOP_TIMEOUT` is shorter than `STORE_STOP_TIME`. The store warns about this.
- **Sizes of requests:** use the same `access.*` values for the store and the NMM service, thus write them into `config/common.properties`. `server.tomcat.max-swallow-size` must not be smaller than `access.max-update-size`. The service warns about this.

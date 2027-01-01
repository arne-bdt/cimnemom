# Design: Operation

The requirements are in [operation.md](../requirements/operation.md).

### Database
`dsn~database-setting~3`

Status: approved

Each service has its own PostgreSQL schema, `store` or `nmm`, and updates its tables at the start. The setting `store.database.url` or `nmm.database.url` is mandatory, because a server that forgets its data must not start by accident. The value `memory:` keeps the data only until the end of the process.

A lost connection must not stop a dataset. Thus these limits apply:

- The database stops a statement after the time in `store.database.timeout` or `nmm.database.timeout`.
- If the connection gives no answer, the service closes it some time later (`*.database.answer-reserve`).
- A new connection has a limit (`*.database.connect-timeout`), and also a request that waits for a free connection (`*.database.pool-wait`).
- A request that must read new events waits for a different change of the same dataset for one minute. Then it gets the status 503 and the code `busy`. This also applies to each change, and then nothing changed.

The update of the tables at the start has no limit, because it can copy all data. A parameter in the JDBC address has priority over these limits.

Covers:
- `req~database~1`

Needs: impl, utest

### Connections of the Database
`dsn~database-limits~1`

Status: approved

The container of PostgreSQL starts with the file `src/database/postgresql.conf`. This file includes the one that PostgreSQL made for the new database, and then `config/postgresql.conf`. Thus an existing database continues with its values, and the values of the administrator have priority. PostgreSQL itself examines them. Its message contains the setting and the value.

The pools of all services together must not be larger than the database permits. A thread for large graphs calculates for more than half of its time. Thus the default for the pool of the store is half of these threads, but not less than 10. At its start, a service counts the connections of the other programs. If its pool and these connections are too many, it writes a warning.

No thread waits for a different thread while it has a connection or a lock of a content. Thus a pool that is smaller than the number of threads makes the work slower, but does not block it.

Covers:
- `req~database~1`
- `req~limit-settings~1`

Needs: impl, utest

### Health and Measurements
`dsn~health~2`

Status: approved

The paths `/actuator/health/liveness`, `/actuator/health/readiness` and `/actuator/prometheus` supply the health and the measurements. A service is ready only if it can use its database. If requests use all connections to the database, the service is also ready, because the database then operates. In a container, the log is JSON on the standard output. OpenTelemetry sends traces if the operator sets an address for them.

If a client ends a request too early, for example because a user leaves a page, this is not an error. The log then contains a line with the level `INFO`. A lost connection between two services stays an error.

Covers:
- `req~health~2`

Needs: impl, utest

### Threads of the Requests
`dsn~request-threads~1`

Status: approved

In the store and in the NMM service, each request has its own thread of the operating system. The operating system divides the processors between these threads. Thus some long calculations cannot stop short requests, for example the examination of the health.

Virtual threads do not have this property. They share few threads of the operating system, and a calculation does not release its thread. The services use them only for work that waits.

The number of connections limits the number of threads (`server.tomcat.max-connections`).

Covers:
- `req~health~2`
- `req~concurrent-work~2`

Needs: impl, utest

### Container Images
`dsn~container-images~2`

Status: approved

One `Dockerfile` makes the images `cimnemom-store`, `cimnemom-nmm` and `cimnemom-powsybl`. The matrix library of PowSyBl was built for the C library glibc, but these images use Alpine Linux. The file `src/powsybl/native/threads.c` supplies the one function that is missing. Without it, the locks of the library have no effect.

The optional image `cimnemom-sparlectra` uses Wolfi, because Julia needs glibc. It contains no BusyBox. The file `compose.sparlectra.yaml` starts it.

The images `cimnemom-cgmes` and `cimnemom-solution` contain the two [modules for checks](supplied-workflows.md#modules-with-one-query). They have only Alpine Linux, one language and one file.

The process has the user 10001 and does not need a writable file system, except `/tmp`. The file `compose.yaml` starts the three services, the two modules for checks, and PostgreSQL. Only the NMM service has a port on the computer.

The three Java services use `-XX:+UseCompactObjectHeaders`. This makes the header of each object smaller. Large graphs then need 3 to 5 % less memory (measured).

Covers:
- `req~container-images~1`

### Settings and Passwords
`dsn~settings~2`

Status: approved

A setting comes from an environment variable, from a file, or from the default in the program. The page [settings of the services](../server-settings.md#write-a-setting) contains the sequence of the sources and all settings.

The working directory of the images is `/app`. Thus Spring Boot reads `/app/config/store.properties` without more work. The packaged file of each service also imports `config/common.properties`. The module for Sparlectra reads `config/sparlectra.toml` with its own function. `compose.yaml` connects the folder `config` read-only. Git ignores the files in it.

A variable with an empty value has priority over the files. Thus `compose.yaml` supplies an optional variable only if the operator sets it.

Covers:
- `req~settings~1`
- `req~limit-settings~1`

Needs: impl, utest

### Limits in the Settings
`dsn~limit-settings~1`

Status: approved

The class `Range` examines each limit when a service reads its settings, before the service opens its port. The message tells the setting, the value and the permitted values. The ranges prevent a mistake, for example one zero too many. They also refuse a value that a library reads as "no limit": the web server reads a negative size in this way.

Some settings must agree with each other. If they do not, the service starts, but writes a warning. An earlier version accepted these values, thus an installation with them must still start.

After its start, a service writes its limits into one line of the log: numbers, times, sizes and switches. It omits all texts, because a text can be a password or an address. The module for Sparlectra writes its limits in the same way.

Covers:
- `req~limit-settings~1`

Needs: impl, utest

### Limits of the Pages
`dsn~page-limits~6`

Status: approved

A page reads its data into the memory of the browser. `GET /limits` supplies the limits that the administrator set for this. The user needs the right "Read". The settings are on the page [settings of the services](../server-settings.md).

| Member | Setting | Limit |
|---|---|---|
| `maxFound` | `nmm.ui.max-found` | The objects that a page reads for one search |
| `maxFindings` | `nmm.ui.max-findings` | The results in a report that the page of an object reads |
| `maxReports` | `nmm.ui.max-reports` | The reports that the page of an object reads |
| `maxRuns` | `nmm.engine.max-runs` | The runs that the page "Runs" reads |
| `maxImports` | `nmm.archive.max-runs` | The imports of deliveries that a page reads together |
| `maxTimes` | `nmm.archive.max-times` | The cells for one authority on the page "Deliveries" |
| `parallelUploads` | `nmm.archive.max-uploads` | The files that the page "Imports" sends at the same time |
| `parallelTimes` | `nmm.ui.parallel-times` | The times that the page [Results](web-interface-data.md#data-of-the-results-over-time) reads at the same time |
| `maxColumns` | `nmm.ui.max-columns` | The times in the table of this page |
| `maxValues` | `nmm.ui.max-values` | The values that this page keeps in memory |
| `maxSubstations` | `nmm.ui.max-substations` | The substations in its calculated drawing |
| `gridCheckSeconds` | `nmm.ui.grid-check-seconds` | The time between two questions about a [future grid](web-interface.md#date-of-the-grid-in-master-data) |

A page reads the limits one time at its start and does not wait for them. Until the answer arrives, the defaults of the service apply. They also apply if there is no answer, or if a value is not a positive integer.

If a limit has an effect, the page tells what is absent, and what the user or the administrator can do. Other limits of the pages do not have a setting yet.

Covers:
- `req~limit-settings~1`
- `req~visible-limits~1`

Needs: impl, utest

### Limits of the Capabilities
`dsn~capability-limits~1`

Status: approved

The limits for the caches, the comparisons, the projects, the calculations, the messages and the engine of the workflows are settings. Each group is one record of `NmmSettings`, for example `CacheLimits`, and the name of a setting starts with the name of its group. The modules for calculations have [equal names](power-flow.md#interface-of-a-module) for equal limits. The page [settings of the services](../server-settings.md) contains all of them.

- **Defaults from the computer:** the numbers of threads come from the processors, and the sizes of the caches come from the memory for Java. Each of these defaults has a smallest value, thus the service also operates well on a small computer.
- **Equal defaults:** all other limits protect the service or a user, and a larger computer does not change them.
- **Stored definitions:** the limits for a workflow apply only when a user saves it. A smaller limit thus does not stop a run that operates.
- **Visible effect:** if a limit rejects a request or hides a part of a result, the text for the user names the setting.
- **No setting:** the pause between two attempts of the same request, and the tolerances of a calculation. The size of the parts in which a program reads data has no setting either. They do not limit what a user or a server can do.

Covers:
- `req~limit-settings~1`
- `req~visible-limits~1`

Needs: impl, utest

### Limits of the Containers
`dsn~container-limits~1`

Status: approved

Each limit in the Compose files has a variable with a default. The operator writes other values into the file `.env`, thus an update of cimnemom does not replace them. The page with the settings contains [all variables](../server-settings.md#containers).

- **Memory and processors:** without a value, a container has no limit, as before. No single default agrees with all computers.
- **Memory of Java:** `compose.yaml` supplies the part of the memory in `JDK_JAVA_OPTIONS`. It has priority over the options in the image, and all other options in the image continue to apply. Java itself examines the value.
- **Memory of Julia:** Julia has no variable for this. Thus the start command of the image reads `SPARLECTRA_JULIA_MEMORY` and `SPARLECTRA_THREADS`.
- **Stop of the store:** the container gets the time in `STORE_STOP_TIME`. The store also gets this value and compares it with its own limit, `store.stop-timeout`. If its own limit is not shorter, it writes a warning.
- **Start:** the store reads all loaded branches before it is ready, and PostgreSQL possibly reads its log of changes. Thus Docker waits longer for them before it reports a problem. A service that is ready earlier does not wait.

Covers:
- `req~container-images~1`
- `req~limit-settings~1`

Needs: impl, utest

### Backup
`dsn~backup~1`

Status: approved

The service `backup` in `compose.yaml` starts the script `src/backup/backup.sh` in the image of PostgreSQL. It calls `pg_dump` for the database of the two services, and for the database of Keycloak if `compose.login.yaml` is active. One dump shows one point in time. The dumps of the two databases start some seconds apart. This has no effect, because cimnemom refers to users only by their names.

The script writes into a directory with the ending `.incomplete`. It reads each file again, writes the SHA-256 values and then removes the ending. Only the owner can read the directory, because it contains all grid data and the encrypted passwords of the users.

A backup does not contain the passwords in `secrets`, the settings and the map. It also does not contain the files of large graphs, because the store makes them again.

Covers:
- `req~backup~1`

Needs: impl, utest

### Restore
`dsn~restore~1`

Status: approved

The service `restore` first compares the SHA-256 values. It then examines if a program uses one of the databases. If yes, it stops.

It loads the backup into new databases with the ending `_new`. If all of them are complete, it exchanges the names. The old database gets the ending `_before_restore` and stays until the next restore. Thus the restore needs free space for one more copy of the data.

After the start, the services update the tables if the backup comes from an older version. The script does not find a backup from a newer version of cimnemom. A service [does not start](#older-version) if it does not know the tables.

Covers:
- `req~restore~1`

Needs: impl, utest

### Older Version
`dsn~newer-tables~1`

Status: approved

Each service examines its table `flyway_schema_history` before it opens the database. If the table contains a change that the service does not know, the service stops before it changes data. The log names the version of the tables and the two solutions: the newer version of cimnemom, or a backup from before the update.

A new version without changes of the tables does not cause this. The operator can then go back without a restore.

Covers:
- `req~newer-tables~1`

Needs: impl, utest

### Encrypted Access
`dsn~tls-proxy~2`

Status: approved

The file `compose.tls.yaml` adds the web server Caddy as a proxy. It is the only container with a port for other computers. It accepts TLS 1.2 and 1.3.

There are two host names, one for cimnemom and one for the login. The proxy answers with 404 for the measurements and the health. At the login, it forwards only the paths of the users: the realm `cimnemom` and the styles and images of the pages. All other paths get a 404, also the administration of Keycloak and the login of its administrator. An administrator uses the port 8180 on the computer of the server.

Without a certificate from the operator, Caddy makes its own authority. Browsers show a warning until they know this authority. The connections between the containers are not encrypted, because they do not leave the computer.

Covers:
- `req~encrypted-access~1`

Needs: impl, utest

### Lists of All Parts
`dsn~parts-lists~2`

Status: approved

The script `src/security/sbom.sh` writes the lists in the format CycloneDX into `dist/sbom`:

- `store` and `nmm`: the Java libraries. Maven also puts these lists into the programs.
- `ui` and `book`: the JavaScript libraries, also the tools that make and test them.
- `sparlectra`: Julia and its libraries. The script `src/security/julia.py` writes this list from `Manifest.toml`.
- `image-store`, `image-nmm`, `image-powsybl`, `image-sparlectra`, `image-cgmes` and `image-solution`: the content of the images, with the operating system.

GitHub Actions attaches the lists to each run of the workflow `security`.

Covers:
- `req~parts-lists~1`

Needs: impl

### Known Vulnerabilities
`dsn~vulnerability-check~2`

Status: approved

The script `src/security/vulnerabilities.sh` compares the lists with the database [OSV](https://osv.dev). This database includes the reports of GitHub, Alpine and other sources. The script fails if it finds a vulnerability of any severity. It must first find a famous vulnerability in a test list. Thus a defective scanner cannot look like a good result.

An exception is possible in `src/security/vulnerabilities.toml`, with a reason and an end date.

The scanner does not know Julia. Thus the script `src/security/julia.py` asks the same database about these libraries, with the same exceptions. It must also find a famous vulnerability first.

For the images of others, such as PostgreSQL, Keycloak and Caddy, the script only shows a warning. The project cannot correct them, but it can use a newer version.

An attack can also come through the tools of the test. Thus these rules apply:

- The workflow has no secrets and can only read the repository.
- Each action has the number of a commit, not a tag that its owner can move.
- Each program that the scripts load has a SHA-256 value in `src/security/tools.sh`.

Our images load the security updates of the operating system each time that the operator builds them without the cache.

Covers:
- `req~known-vulnerabilities~1`

Needs: impl

### Demo System
`dsn~demo~6`

Status: approved

The file `compose.demo.yaml` contains the usual system, the login and the file `src/demo/compose.yaml`. It has its own project name, thus it has its own volumes. All ports are open only at the address 127.0.0.1.

The container `demo` uses the image from the target `demo` in the `Dockerfile`. Its script does these steps:

1. It makes one user for each role in Keycloak.
2. It makes a program with a login of its own. The history shows the author of its data as "Sample data".
3. It makes the dataset `demo` with the [master data](master-data.md): schemas, rules, two grids from ReliCapGrid without load and generation, two diagrams, and three [projects](projects.md). The file `src/demo/profile-choices.json` contains its [choices for the profiles](studies.md#choices-for-the-profiles).
4. It makes the study `demo-study` from this master data, for one day. It imports the load, the generation and the supplied results of the same grids into it.
5. It then ends the access of this program, because this program has all rights.

| Sample | What it shows |
|---|---|
| Two projects for the same substation | A conflict between projects |
| A project with a second transformer next to CT31_T401 | In `demo-study`, this transformer carries too much. A study of the project has a power flow without a violated limit. Its new objects have no values for a time, thus the page also shows [missing data](studies.md#missing-data-for-a-calculation). |
| [Quality gate](validation.md#quality-gates) "Structure of the grid" | It applies to master data and to open projects |
| Quality gate "Ready for power flow" | It applies to studies. It finds equipment without load, generation or a position. |

**Equipment without values:** the rules of the gate examine the power of loads and machines. They also examine the position of switches and tap changers, and the state of terminals. The rules also use the container of the equipment. Without this name, a validation [does not read](validation.md#plan-of-a-validation) the equipment. A new load is only there.

The rule set `profiles` is the same as in a dataset without rule sets, because the supplied [workflow](supplied-workflows.md#basic-study) uses it.

The load and the generation in the study are the last step. After it, a start of the container changes nothing, also if a project is absent or a rule is different. Before it, a start does the steps that are not complete. An interrupted copy leaves a study without an origin. The script makes this study again. If the study is absent, the next start makes it again, together with the absent projects. The container then continues without work, because `docker compose up --wait` needs a container that operates.

`tools/demo_data.py` makes the archives with the grids. The diagrams come from the web interface, because ReliCapGrid contains none. The rules in `src/demo/rules.ttl` and `src/demo/power-flow-rules.ttl` are only examples. The license of the data is in `src/demo/LICENSE.txt`.

Covers:
- `req~demo~2`

Needs: impl, utest

### Limits for Requests
`dsn~request-limits~4`

Status: approved

A filter examines the size before the login and before all other code. There are three limits:

| Requests | Setting | Default |
|---|---|---|
| Queries, shapes, branches, tags, merges, settings and all other JSON | `access.max-body-size` | 1 MB |
| `/{dataset}/update`, `/{dataset}/version/revert`, `/{dataset}/projects/{id}/update`, `/{dataset}/rule-sets`, `/{dataset}/names/{system}`, `/{dataset}/schemas` and `/{dataset}/profiles` | `access.max-update-size` | 64 MB |
| Imports, graphs and patches | `nmm.max-import-size` | 4 GB |

The service keeps schemas, descriptions of profiles and lists of names completely in memory, thus they have the limit of an update. In an archive, this limit applies to the unzipped files.

The limits for [several imports at the same time](model-exchange.md#read-files-at-the-same-time) are `nmm.import-memory` and `nmm.parallel-imports`. The [sequence](model-exchange.md#sequence-of-several-imports) has its own times.

A path that the filter does not know has the smallest limit. Thus a new function cannot forget it. All requests with a larger limit need the right "Edit", "Configure" or "Rules".

- The answer has the status 413 and the code `too_large`. It names the setting. The filter counts the bytes if the request does not tell its size.
- A form without the header `Content-Length` gets the status 411, except for an update. The web server reads a form completely before the service sees it.
- The two services use the same filter. In the store, graphs and patches have no limit, because the store reads them as a stream.

An update from a table or a CSV file in the web interface needs 9 MB for one changed column of 50,000 objects. The design of the [CSV files](web-interface-editing.md#csv-files) contains more measurements.

The NMM service sends a graph or a patch to the store as a stream in two cases. The request is a trial, or the header `If-Match` names the expected commit. In the other cases, the service can need a second attempt. Thus it keeps a body up to `access.max-update-size` in memory. A larger body goes to the store as a stream, with only one attempt. If a different client changes the branch at the same time, the answer is the status 503 with the code `busy`, and nothing changed. A body in memory of more than `access.max-body-size` counts in `nmm.import-memory`.

A graph or a patch never waits for this memory, because an import can use it for many minutes. If the memory is full, the service does not keep the body. It sends the body to the store as a stream, with only one attempt. A smaller body does not count, thus it always gets a second attempt.

Covers:
- `req~request-limits~1`

Needs: impl, utest

### Queries at the Same Time
`dsn~concurrent-queries~3`

Status: approved

The store calculates 32 queries, updates and validations at the same time (`store.max-queries`). The next ones wait. After the time limit of a query, the answer has the status 503 and the code `busy`. A query that waits for an [identical query](sparql-access.md) does not count. An update that waits for a different change of its dataset, and a query that waits for its data, also do not count. The queries of the other datasets thus continue.

The store does not know the users. Thus the NMM service has a limit of 16 queries, updates and validations for each user (`nmm.max-queries`). The next ones wait for one minute at most. Without the login, all clients together are one user. A trial of an update also counts. A request that only writes a graph or a patch does not count, because the store does no query for it.

The validations in the background have a [limit of their own](validation.md#open-validations-of-a-user). The number of open calculations also has a [limit of its own](power-flow.md#calculations-in-the-nmm-service).

Covers:
- `req~concurrent-work~2`

Needs: impl, utest

### Growth of Names
`dsn~name-growth~3`

Status: approved

A prefix or a base can make a short name very long. While a service reads a text, it adds the lengths of all names. If the sum is more than 32 times the size of the text (`access.max-name-growth`), the answer has the status 400 and the code `invalid`. A text of less than one megabyte counts as one megabyte, thus a small query can have a few long names.

- **Texts:** queries, updates, RDF files, CIMXML files with their headers, Jelly files, patches, and the queries in shapes. The vocabulary check also examines this.
- **Statements:** a format such as Turtle does not repeat a subject or a predicate. Then the service counts it one time.
- **Bases in XML:** each different `xml:base` counts as 65,536 characters, because a reader makes a table for each one.
- **Values with XML in them:** a reader repeats the namespaces in such a value. The service counts each repetition.
- **Patches:** the service counts each [short name](versions.md#names-in-a-patch) in RDF Patch that it completes. In the binary format, Jelly divides each name into two parts. Thus the service counts these names also. All graphs of a request share the limit.
- **Datatypes:** Jena keeps the name of each unknown datatype until the end of the process. The services replace this list with one that forgets the unused names.

Covers:
- `req~text-growth~1`

Needs: impl, utest

### Limits for the Content of a File
`dsn~file-limits~2`

Status: approved

While a service reads and compares files, it examines these limits. It stops at the first one that a file does not obey.

| Limit | Setting | Applies to |
|---|---|---|
| The size of one value, for example a name, a comment or a part with XML | `access.max-value-size` | CIMXML, RDF/XML, Turtle, N-Triples |
| The size of one start element with its attributes | `access.max-xml-element-size` | CIMXML |
| The levels of the elements | `access.max-xml-depth` | CIMXML |
| The number of different names of elements, attributes and prefixes | `access.max-xml-names` | CIMXML |
| The processor time | `access.max-read-time`, `access.min-read-speed` | all formats |

- **Answer:** the status is 413 with the code `too_large`, and the text names the limit and its setting. In an archive, the limit of one file is a [problem of this file](model-exchange.md#problems-in-the-files).
- **Bytes:** the reader requests more bytes only after it used the earlier ones. Thus the service counts the bytes between two parts of the file. The encoding has no effect.
- **Time:** all files of a request share the time. It is `access.max-read-time`, and one more second for each `access.min-read-speed` bytes. The time in which the service waits for the client does not count. If the time is over, the complete request stops.
- **Work after the reading:** the same time also includes the calculations of an import that can become slow with unusual data. These are the making of the models, the comparison of two models with the same identifier, and the sorting of their versions. For a request, Java does not know the processor time. There, the usual time of the calculation counts.
- **Blank nodes:** the names of blank nodes are no difference between two models. The service finds the pairs of equal nodes from their statements. It compares separate groups of nodes one after the other, thus many equal groups are quick. All comparisons of graphs in the NMM service use this method and its limit, also those outside an import.
- **RDF/XML in Java:** the library for schemas and shapes has its own limits for the levels, the attributes and the length of a name. They are smaller than the ones in the table, and no setting changes them.
- **Header:** the early reading of the header has the same limits.

The store uses the same limits for a graph that it gets.

Covers:
- `req~text-growth~1`
- `req~file-limits~1`

Needs: impl, utest

### Files of an Archive
`dsn~import-files~1`

Status: approved

An import can contain `nmm.max-import-files` files. This applies to `/{dataset}/cimxml`, `/{dataset}/schemas` and `/{dataset}/profiles`. The number includes the folders, the archives in the archive, their files, and the files that the service does not use. The bytes of an unused file also count in the limit for the size. The models of all Jelly files of an import have the same limit for their number.

The answer has the status 413 and the code `too_large`. The [delivery archives](delivery-archive.md) have their own settings for this.

Covers:
- `req~file-limits~1`

Needs: impl, utest

### Places for Imports
`dsn~import-places~1`

Status: approved

An import into a dataset needs a [place](model-exchange.md#read-files-at-the-same-time) while the service reads it. These rules keep places free for other users:

- **Each user:** one user can have `nmm.max-imports` places. The next import waits for the time in `nmm.import-wait`. Then it gets the status 429 and the code `too_many`.
- **Sequence:** an import that waits for the import before it has no place. It first gets the place of the user, and then one of all users.
- **Workflows and modules:** each workflow has its own places for each person who started it. A module for calculations uses the places of its user or of its workflow.
- **Without a login:** all clients are the same user, thus only `nmm.parallel-imports` applies.
- **Slow clients:** a client must send `nmm.min-import-speed` bytes in each second. The service calculates this for each period of `nmm.import-speed-time` in which it waits for data. A lower speed gets the status 503 and the code `busy`. This also applies to schemas, descriptions of profiles, names, graphs and patches.

After an error, the service releases the place and the memory. It makes no commit and no temporary branch.

Covers:
- `req~file-limits~1`

Needs: impl, utest

### Warnings in the Log
`dsn~log-warnings~2`

Status: approved

The readers of RDF and CIMXML report unusual parts of a text as warnings, for example an incorrect character in an IRI. For each request, a service writes the first 100 warnings (`access.max-warnings`) into the log. This includes all files of an archive. One more line contains the number of the other ones. A line has a maximum of 500 characters.

The reader of SPARQL has no name for a text, and its warnings do not help an operator. Thus the log contains only its errors.

Covers:
- `req~log-size~2`

Needs: impl, utest

### Network of the Modules
`dsn~module-network~1`

Status: approved

The file `compose.yaml` has a network `modules` with the NMM service and all modules. The store and the database are in the network `internal`. The networks have no route to each other and no route to the outside.

With the login, a module needs the [key of its calculation](power-flow.md#keys-for-calculations) for each request to the NMM service. Without the login, the NMM service accepts all requests, also from a module.

Covers:
- `req~module-isolation~1`

Needs: utest

### Key of the Store
`dsn~store-key~1`

Status: approved

With the setting `store.client-secret`, the store accepts only requests with a key. The NMM service has the same secret in `nmm.store-secret`. The two services calculate the key from the secret with HMAC-SHA-256. The key is in the header `Authorization`. Thus the secret itself is never in a request.

The file `compose.yaml` uses the password of the database as the secret. Thus an operator needs no additional preparation. The paths below `/actuator` need no key.

Without the setting, the store accepts all requests. It can then operate alone as a SPARQL server.

If the secrets are different, the NMM service returns the status 502 with the reason.

Covers:
- `req~module-isolation~1`
- `req~standalone-store~1`

Needs: impl, utest

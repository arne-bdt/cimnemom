# Concept: Target Size, Users and Several Scenario Servers

Date: 2026-12-28

This document tells how much data and how many users cimnemom can serve now. It then proposes how several servers can work on the same scenario. "Scenario" is the old name of a [study](../glossary.md) in this document. An agent wrote it, and it is not a specification. Only the targets come from the project owner.

## Summary

- **The largest profile is possible now.** The import of one EQ file of 808 MB needed 2 to 4 minutes. A change of one value needed 0.2 s.
- **35 grids are possible.** 35 copies of a large test model operated on a computer with 23 GB of memory. They have half of the target size. The full size is a calculation.
- **A setting that exists saves most of the memory.** With all large grid graphs in files, 35 copies need 43 MB of Java memory instead of 6.2 GB. The usual queries stay as fast.
- **24 hours for 35 grids need one more step.** The differences between the hours need 5.1 GB of Java memory today. They must also go to files.
- **Reading has reserves, saving does not.** With 160 busy users on 3.5 cores, 95 % of the lists came in 0.5 s. But 95 % of the saves needed up to 31 s.
- **Two servers can already work on one database.** We tested this. A saved change of one server was visible on the other one after 0.5 s (median). Unsaved work stays on one server.
- **Proposal:** each scenario server is a complete pair of `store` and `nmm`. Each user stays on one server. All servers save into the same database. This needs little new code.
- **Two parts must become better first:** many saves at the same moment, and the search through all grids. More servers do not solve them.

## Targets of the project owner

The project owner gave these targets on 2026-12-28. They answer the earlier question Q44 of the review list.

| Target | Value |
|---|---|
| Largest single profile | 800 MB as CIMXML |
| Master data of a TSO | 1 GB, possibly in several smaller profiles |
| Scenario of a DSO | Its own grid and a maximum of two TSO grids |
| Scenario for Europe, today | 35 bus-branch grids, each approximately as large as the test model RealGrid, with EQ, SSH and TP and without SV. 24 hours as one full model and 23 difference models |
| Time to build this scenario | Less than 2 minutes, as a comparable system in production. 30 seconds are feasible |
| Scenario for Europe, in the future | 35 grids of 100 MB to 600 MB as node-breaker models, with an average of 250 MB, on a server with much more memory |
| Users of master data | Some dozens, with a maximum of 12 who work intensively at the same time |
| Users of one scenario | 300 open browsers with 100 intensive users, for example on several servers |

## Measurements

### The data and the computer

The large test model is RealGrid from the [conformity assessment of ENTSO-E](https://www.entsoe.eu/data/cim/cim-conformity-and-interoperability/). It has 118 MB as CIMXML: EQ 81 MB, SSH 14 MB, TP 9 MB and SV 14 MB. The service counts 1.32 million statements for each copy. The files contain 1.42 million. The probable reason is that SSH and TP repeat the type of approximately 113,000 objects, and a query counts an equal statement one time.

Each copy had its own authority, and all its identifiers were different. This is the worst case for the memory. The large single file contains the equipment of 10 copies in one EQ model of 808 MB.

Limits of these measurements:

- The computer had 12 cores and 23 GB of memory. The database and the simulated users also used it, and at times other programs. Thus the times are not exact.
- The test model has connectivity nodes, but no switches. The section [Test grids](#test-grids) contains an import of node-breaker grids.
- 35 copies are 4.1 GB of CIMXML. This is approximately half of the target of 8.75 GB.
- The section [Not tested](#not-tested) contains more limits.

### Test grids

The conformity tests and ReliCapGrid contain **no large node-breaker grid**. The largest ones are Svedala and SmallGrid, with an EQ of less than 5 MB. We made two large ones:

| Grid | EQ | Switches | Use | Limits |
|---|---|---|---|---|
| Open data of a real transmission grid, exported by PowSyBl | 249 MB | 85,706 | Size and topology, with 24 real hours | No values for loads and generators, and no `inService` in SSH |
| RealGrid with generated bays | 277 MB | 88,024 | Tests with a power flow | All couplers are closed, thus it does not test split busbars. The slack supplies 2,883 MW, as in RealGrid |

- **Test:** the power flow of the second grid has the same result as RealGrid on all 9,070 branches, with a maximum difference of 0.0003 MW. PowSyBl counts 6,051 buses in place of 5,806, and we do not know the cause.
- **Three copies with ties** have an EQ of 832 MB. Only their structure is tested.
- **Import with EQ, SSH, TP and SV:** 48 s for each of the two grids (413 MB and 458 MB, load average 3). 35 such grids need 28 minutes one after the other (calculated).
- **New problem:** PowSyBl needed 137 s to read RealGrid with bays, and 8 s for RealGrid.
- **Topology:** in one day of the real grid, all 24 hours were different. Usually, 14 to 194 voltage levels changed in an hour.

**License.** The [web page of ENTSO-E](https://www.entsoe.eu/data/cim/cim-conformity-and-interoperability/) tells CC BY-SA 4.0 for the test configurations. But the files in the package 3.0.3 tell CC BY-NC-SA 4.0, thus no commercial use. The project does not publish RealGrid or a grid from it. For public examples, it uses ReliCapGrid with Svedala. A script can make the grid on the computer of the tester. The open data has the license CDLA-Permissive-2.0. Its link is an [open question](next-steps.md#open-questions-for-the-project-owner).

### Many grids in one dataset

The default settings keep SV in [files](../design/versions.md#graph-files) and all other graphs in the memory.

| Copies | Statements | Java memory of the store | Database | Import of the last copy |
|---|---|---|---|---|
| 1 | 1.3 million | 0.2 GB | 26 MB | 18 s |
| 10 | 13 million | 1.9 GB | 181 MB | 12 s |
| 35 | 46 million | 6.2 GB | 609 MB | 11 s |

- The memory increases linearly: 157 MB for one million statements that are not in files.
- The time of an import does not depend on the data that exists.
- `nmm` needed 0.1 GB between the imports, and a maximum of 1.5 GB during an import.
- After a restart, the store loaded 35 copies in 18 s to 30 s. With the start of the services, the first answer came after 34 s to 39 s.

### One very large file

| Step with one EQ model of 808 MB, 9.5 million statements | Time | Largest Java memory |
|---|---|---|
| Import | 124 s | `nmm` 4.4 GB, `store` 4.0 GB |
| Import, if `nmm` can use only 3 GB of Java memory | 247 s | 3 GB |
| Keep the model in the memory | – | `store` 1.4 GB |
| Change one value in a temporary branch | 0.1 s to 0.2 s | – |
| Save (merge) | 0.2 s | – |
| Export as an archive, 85 MB | 66 s to 76 s | `nmm` 5.7 GB |
| First answer after a restart | 15 s | – |

The values for "largest" include memory that Java did not clean yet. **One failure:** with a limit of 1.5 GB for its container, `nmm` stopped with a lack of memory. This occurred when we imported the same copy of 118 MB again. With 2.5 GB, it operated.

### Typical requests

Each value is the median of five requests without other users. All times include `nmm`.

| Request | 5 copies | 20 copies | 35 copies | 35 copies, all in files |
|---|---|---|---|---|
| List of 50 objects, one authority | 45 ms | 35 ms | 37 ms | 39 ms |
| All links to an object, all authorities | 36 ms | 42 ms | 61 ms | 69 ms |
| Change one value | 73 ms | 50 ms | 50 ms | 84 ms |
| Save (merge) | 75 ms | 58 ms | 62 ms | 95 ms |
| Search for a part of a name, all authorities | 0.9 s | 6.3 s | **16.7 s** | 7.5 s with the change below |
| Count all statements, all authorities | 5 s | 47 s | **56 s** | 27 s with the change below, for 40 million statements |

Requests for one authority do not become slower with more grids. A request for all authorities can stop: the time limit of a query is 60 s.

**Reason:** a name in a context can show many stored graphs. The class `UnionGraph` in `src/store` shows each statement one time. For this, it looks for each statement in all earlier graphs. The work thus increases with the square of the number of grids.

**A tested solution:** a small filter remembers the subjects of the earlier graphs. Almost no statement then needs the search. This is a change of one class. The search needed 6.7 s instead of 16.7 s. The result stays exact, and a random test confirms this. A sorted list of 50 objects of all authorities did not become faster: 3.4 s before and 4.0 s after. Only three test classes ran with this change.

### All large graphs in files

[ADR 26](../adr/0026-read-large-graphs-from-files.md) introduced compact files for SV. The code already permits this with one setting: `STORE_FILES_GRAPHS=cgmes:model:`.

| 35 copies | Default | All grid graphs in files |
|---|---|---|
| Java memory of the store without work | 6.2 GB | 43 MB |
| Files | 0.3 GB, calculated | 1.5 GB |
| Memory limit of the container in the test | 11 GB to 13 GB | 4 GB |
| First answer after a restart | 34 s to 39 s | 28 s if the store makes the files, 21 s if they exist |

The tests "all in files" also contained the quicker search from the section above. The computer was not equally busy in all tests. Thus compare only large differences.

The computer also needs free memory for approximately the size of the files.

The file of 808 MB also operates in this mode. The store needed 36 MB of Java memory after the import, instead of 1.4 GB. But during the import, it still used up to 4.1 GB. The import needed 146 s, and the export 80 s to 100 s.

### Many users

We used the simulated users of `tests/containers/load-test.py`. Each user makes one step after 2 to 6 seconds, without a longer pause. A step has three to five queries. Each tenth step changes a value and saves it into the branch `main`. A person usually works more slowly. Thus we call this an **intensive user**.

The first two tests used the default settings and all 12 cores. The other tests had all grid graphs in files. There, each store could use 2.5 cores, and each `nmm` one core. Two servers thus had 7 cores in total.

| Dataset with 35 copies | 30 users, 12 cores | 300 users, 12 cores | 160 users, one server, 3.5 cores | 160 users, two servers, 7 cores |
|---|---|---|---|---|
| Requests in each second | 27 | 156 | 99 | 112 |
| Cores that the server used | 2.1 | 6.9 | 2.7 | 2.2 for the first server |
| List of 50 objects: median, 95 % | 0.05 s, 0.15 s | 0.75 s, 2.3 s | 0.14 s, 0.47 s | 0.11 s, 0.41 s |
| Change a value: median, 95 % | 0.08 s, 0.19 s | 0.75 s, 2.1 s | 0.57 s, 2.0 s | 0.35 s, 1.5 s |
| Save: median, 95 % | 0.11 s, 0.49 s | 0.87 s, **26 s** | 9.7 s, **31 s** | 0.66 s, **24 s** |

- One save with 300 users got a conflict, because two users changed the same value. No other request failed.
- With 300 users, all 12 cores were busy. The simulated users and the database needed a part of them.
- One core served approximately 60 users in the test with 160 users. We calculate with 30 users for each core, because real queries are different.

**Saves are the limit.** Only approximately two users saved in each second. All saves into one branch come one after the other. `nmm` first asks the store for the result of the merge, and then sends the commit. If a different save was faster, `nmm` starts again. After two attempts, a client takes a lock. But new clients without the lock can still be faster.

A second server did not solve this: 95 % of the saves still needed up to 24 s. A strict queue in one server also did not. In a test with 300 users, the slowest saves needed 20 s instead of 26 s, but the median became 16 s.

Thus the order of the clients is not the main cause. Probably, one save takes too long while the server also answers queries. We did not find the exact cause. SZ1 below starts with this analysis.

With a small dataset and no queries of others, one server completed 4 saves in each second for one client, and 18 for 32 clients. Two servers completed 15 for 32 clients, and one save got the status 503. If each of 300 users saves one time in two minutes, 2.5 saves in each second are necessary. The dataset with 35 copies did not reach this together with the queries.

## Sizes of the servers

This table separates measurements from calculations. The calculations use 11,500 statements for 1 MB of CIMXML, 157 MB of Java memory and 33 MB of files for one million statements. The memory limit of the container is two times the data, as in the [operator guide](../operator-guide.md). For files, it is 4 GB for the process and two times the size of the files. An import of 800 MB needs a minimum of 6 GB in the store.

| Target | CIMXML | Statements | `store`, graphs in the memory | `store`, graphs in files | `nmm` for the import | Basis |
|---|---|---|---|---|---|---|
| One profile | 0.8 GB | 9.5 million | 9 GB (6 GB is probably sufficient) | 6 GB | 4 GB to 9 GB | **Measured** |
| 35 copies of the test model | 4.1 GB | 46 million | 11 GB to 13 GB | 4 GB | 2.5 GB | **Measured** |
| Master data of a TSO | 1 GB | 12 million | 6 GB | 6 GB | 4 GB to 9 GB | Calculated |
| DSO with two TSO grids | 2 GB (0.8 + 2 × 0.6) | 23 million | 8 GB | 6 GB | 4 GB to 9 GB | Calculated |
| 35 grids, one time | 8.75 GB | 100 million | 32 GB | 11 GB | 4 GB | Calculated |

- **Cores:** calculate one core for each 30 intensive users, and add 4 cores for imports, validations and Java. A server for 30 users then needs 5 cores, and a server for 100 users needs 8 cores. Calculation modules need more.
- **Disk:** the database needs approximately 1.3 GB for the first version of 35 grids. SV for each hour needs more.
- **Time of the import:** 35 grids of 250 MB need approximately 16 to 23 minutes. With SV, this agrees with the [node-breaker grids](#test-grids).
- **24 hours:** the document about the archive contains the [time](delivery-archive.md#time-to-build-a-scenario) and the [memory](delivery-archive.md#memory-for-24-hours).

## What the present code permits

| Subject | Present state | Evidence |
|---|---|---|
| Two stores on one database | It operates. Each event number exists one time. The faster server wins, and the other one calculates again | [More than one server](../design/versions.md#more-than-one-server), `VersionStore.write`, and our test |
| Time until other servers know a commit | Median 0.5 s, maximum 1.0 s in 20 tests. Each store asks the database each second | `Datasets.refresh`, `store.refresh-interval` |
| Two users change the same value on two servers | The second save gets a conflict, the same as on one server | Our test: status 409 |
| Temporary branch on a different server | Status 404. The branch is only in the memory of one store | Our test, `VersionStore.temporary` |
| Loaded branches | One list for all servers. Thus each server loads **all** loaded datasets | Table `loaded_branch` |
| Sessions and keys of calculations | In the memory of one `nmm` | [Login](../design/login.md#sessions-of-a-browser), `CalculationKeys` |
| Calculations | A module knows one address of `nmm`. A calculation of a different `nmm` fails | `POWSYBL_NMM_URL` in `compose.yaml` |
| Messages about changes | Each `nmm` asks its own store each second. Thus a message comes after approximately 1 s to 2 s | `ContextEvents` |
| Validations | At its start, each `nmm` starts all open validations again, also those of a different server | `Validations.continueOpen` |
| Saves in a queue | The lock is only in one process | `ModelChanges.LOCKS` |
| Clean-up of old snapshots | Each store deletes them each hour. It keeps the contents that its **own** files use, but it does not know the files of other stores. Another store can then answer with the status 503 and must calculate a graph again. This is from the code, and no test shows it. We expect no loss of data | `Contents.inFiles`, `PostgresEventLogs.deleteSnapshots` |

Thus the [deployment view](../arc42/07-deployment.md#one-active-container) correctly permits only one active pair now. But the common history without lost changes exists.

## Options for several servers

| Option | Advantages | Disadvantages |
|---|---|---|
| **A. Equal servers.** Each server is a pair of `store` and `nmm` with all data of the scenario. Each user stays on one server. All servers save into one database | Uses the present code. Each server continues alone. A user always sees own work immediately | Each server needs its own memory. Others see a commit up to 1 s later. Saves from many servers can stop each other |
| **B. One writer, several readers.** All changes go to one server, and the others only answer queries | Simple rule for saves | An edit needs reads **and** writes on the same temporary branch, thus almost all work of an engineer goes to the writer. The writer is a single point of failure |
| **C. Divide the grids.** Each server has some authorities | Least memory for each server | Queries, contexts, borders and power flows need all grids. We would need a distributed query |
| **D. Divide the scenarios.** Each server has some scenarios | Simple. A busy scenario does not disturb others or the master data | Does not help if 300 users work on one scenario |
| **E. One larger server** | No new code. 300 intensive users need approximately 14 cores (calculated) | One failure stops all users. Not tested. The queue for saves can become the limit |

**Proposal: D and A together, and E until then.** A group of servers has a list of its datasets. A group can have one server or more. One group is for the master data. A large scenario gets a group of its own.

Option A has a cost: ten servers for 35 grids need ten times the memory. With graphs in files, this is 11 GB for each server and not 32 GB. Fewer and larger servers need less. Thus three servers with 8 cores for 100 users each are a better start than ten servers. One more server is the reserve for a failure.

```mermaid
flowchart TB
  U1[Users of the master data] --> P
  U2[300 users of one scenario] --> P
  P[Proxy: one host name for each group, a cookie for each user]
  subgraph G1[Group: master data]
    M1[nmm + store + modules]
  end
  subgraph G2[Group: scenario A]
    S1[nmm + store + modules<br/>server 1]
    S2[nmm + store + modules<br/>server 2]
    S3[nmm + store + modules<br/>server 3]
  end
  P --> M1
  P --> S1
  P --> S2
  P --> S3
  M1 --> D[(PostgreSQL)]
  S1 --> D
  S2 --> D
  S3 --> D
```

## The proposal in detail

### Each user stays on one server

The proxy Caddy is already a part of the [encrypted access](../design/operation.md#encrypted-access). Its [policy `cookie`](https://caddyserver.com/docs/caddyfile/directives/reverse_proxy#load-balancing) selects a server at the first request, and all later requests go there. If this server does not answer, Caddy selects a different one and replaces the cookie. Thus also a **short** failure moves a user permanently. The unsaved work is then on the first server, and the user cannot reach it.

- The session, the temporary branches, the caches and the calculations of a user are then on one server. They need no change.
- Each group has its own host name, for example `scenario-a.example.org`. Otherwise, the session cookies of two groups replace each other. The user logs in at Keycloak only one time.
- A program must also keep the cookie. A module gets the correct address [with each task](workflows-and-modules.md#who-calls-whom). For this, the proxy has one path for each server.

An alternative keeps all sessions and temporary branches in the database. Then each server can answer each request, but this is a large change of the store.

### What a user sees

| Case | Behavior |
|---|---|
| Own changes, and saved changes on the same server | Immediately |
| Saved changes of a colleague on a different server | After 1 s at most, and a message after 2 s at most |
| Unsaved changes of a colleague | Not visible, except with the name of the temporary branch, and only on the same server |
| Two users change the same value | The second user gets a conflict and selects the correct value |

**Proposal:** each server asks the database each second for new commits, as now. A shorter time is only a setting. The alternative is [`NOTIFY`](https://www.postgresql.org/docs/18/sql-notify.html) of PostgreSQL. It sends a message immediately after a commit. But each server then needs one more permanent connection, and it must still ask after a lost connection.

### Parallel saves of 300 users

The [three-way merge](../design/versions.md#three-way-merge) finds conflicts for each property of an object. Users who change different values thus have no conflict. But the queue is too slow. The proposal has four parts:

1. **A shorter save.** Measure each part of a save under load, and improve the slowest one. This comes first, because the other parts only divide the waiting time in a better way.
2. **One queue for all servers.** An [advisory lock](https://www.postgresql.org/docs/18/explicit-locking.html#ADVISORY-LOCKS) of PostgreSQL for each branch replaces the lock in the process. If a server stops, its connection ends, and PostgreSQL releases the lock. The disadvantage is one database connection for each save that waits.
3. **Reserve for saves.** Large queries must not take all cores. The number of [queries at the same time](../design/operation.md#queries-at-the-same-time) is 32 now, also on a computer with 4 cores. We propose two for each core.
4. **A measurement** of the waiting time, for the page of the operator.

### Failure and unsaved work

If one server stops, the proxy sends its users to the other servers. Usually, they log in again without a password. But their unsaved work is lost. This is also a [known risk](../arc42/11-risks.md#risks-and-technical-debt) of one server.

**Possible solution:** the store writes each unsaved commit also into the database, as a **draft**. It contains only the changes, thus it is small. A different server opens the draft when its author continues.

- Advantages: a failure or an update does not cause a loss of work. An operator can stop a server at any time.
- Disadvantages: each step of an edit writes into the database. The store must delete old drafts. Results of calculations are large, thus they stay without a draft at first.

The database stays a single point of failure. Its replication is a task of the operator.

### Start and stop servers

The unit is always the complete pair with its modules. A store that serves the `nmm` of a different pair would not know its temporary branches.

| Platform | How it operates |
|---|---|
| Docker Compose | A small file `compose.server.yaml` contains `store`, `nmm` and the modules. Each server is a [project](https://docs.docker.com/compose/how-tos/project-name/) with its own name: `docker compose -p scenario-a-2 -f compose.server.yaml up`. The proxy knows the names of a maximum of, for example, 10 servers. It ignores servers that do not answer |
| Kubernetes | One Pod contains the pair. A [StatefulSet](https://kubernetes.io/docs/concepts/workloads/controllers/statefulset/) gives each Pod a permanent name and a volume for the files. `kubectl scale` changes the number |

- **Start:** a new server needs approximately 30 s until it answers with 35 copies (measured). New users go to it. Present users stay on their server.
- **Stop:** new users must go to other servers, and present users stay until they saved. This is an **open technical point**: the policy `cookie` has no such state. One idea is a second list of servers for requests without a cookie. We must test this before SZ6. With drafts, the operator can stop a server immediately.
- **Not proposed:** the NMM service starts containers itself. For this, it needs the control of Docker or Kubernetes, and thus of the complete computer.

Each service opens a maximum of 10 database connections. Ten pairs thus need 200, but PostgreSQL usually permits [100](https://www.postgresql.org/docs/18/runtime-config-connection.html). The operator must increase this limit. All servers must have the same version of cimnemom, because an update can change the tables.

## Proposed numbers for the quality requirements

These numbers are proposals. "Reference" is a computer with 16 cores, 64 GB of memory and an SSD. An intensive user is a simulated user of the test above.

| Number | Requirement | Present value on 12 cores |
|---|---|---|
| 1 | Import one profile of 800 MB in 3 minutes | 124 s to 146 s |
| 2 | Export this profile in 2 minutes | 66 s to 100 s |
| 3 | Serve one dataset with 35 grids and 100 million statements with 64 GB of memory | 46 million with 4 GB |
| 4 | Answer again in 2 minutes after a restart with 35 grids | 39 s with 46 million statements |
| 5 | With 100 intensive users on one server, answer 95 % of the pages, lists and changes in 1 s | 160 users on 3.5 cores: lists 0.5 s, changes 2.0 s |
| 6 | With 100 intensive users, complete 95 % of the saves in 3 s | 0.5 s with 30 users, 31 s with 160 users on 3.5 cores |
| 7 | Search a part of a name in 35 grids in 3 s | 16.7 s, and 6.7 s with the tested change |
| 8 | Serve 300 open browsers with 100 intensive users of one scenario on several servers, with the times of 5 and 6 | Not measured |
| 9 | Show a saved change on all servers of the group in 2 s | 1.0 s |
| 10 | After the failure of one server, let its users continue in 1 minute, and without the loss of a complete step after SZ8 | Unsaved work is lost |
| 11 | Build a scenario with 24 hours of 35 grids like RealGrid. All hours are readable after 2 minutes from files, and after 30 seconds from prepared data | 5 minutes from files. See the [results](#results-of-the-quick-import) |
| 12 | Serve 12 intensive users of the master data on 4 cores with the times of 5 | Not measured |

## Steps

Each step gives a user something usable. The sizes are rough: S, M or L. Each step first needs approved requirements.

| Step | What a user or an operator gets | Size | Needs |
|---|---|---|---|
| SZ1. Quick saves | Shorter waiting times: find the cause of the slow saves, correct it, and make the queue fair | M | – |
| SZ2. Large graphs in files | 35 copies of the test model on a computer with 16 GB. Tests, one new default, and rules for the memory in the operator guide | S | – |
| SZ3. Quick search in all grids | The filter from this document with all tests, and several threads for the search | S to M | – |
| SZ4. Demonstration and numbers | Scripts that make the 35 copies with 24 hours, the large file and the node-breaker grids. A repeatable measurement, also with chains and with 24 full models. The approved quality requirements | M | SZ1, SZ2, SZ3, SZ7, SZ9 |
| SZ5. Servers for groups of datasets | The master data and a large scenario on different servers, and links between them in the list of the datasets | M | SZ2 |
| SZ6. Several servers for one scenario | The queue and the clean-up through the database, and a server name for each validation. Files for Compose and the proxy, with a tested stop. A test with 300 users | L | SZ1, SZ5 |
| SZ7. Quick import of 24 hours | Complete, also with the [sequence of several imports](#results-of-the-sequence-of-imports). See [below](#quick-import-of-24-hours) | M | – |
| SZ8. Drafts | A failure, an update or a stop of a server causes no loss of work | M to L | The decision of the project owner |
| SZ9. Differences in files | 35 grids with 24 hours on a computer with 16 GB, if the test shows it. The compact files also contain added and deleted statements | M | SZ2 |
| SZ10. Direct reader for CIMXML | A reader without a graph, in the external library. SZ7 did not reach its target, thus we [recommend](#next-steps-for-the-speed) this step | M | SZ7 |

SZ1 to SZ4, SZ7 and SZ9 also help an installation with only one server. Examples for Kubernetes and a page with all servers can follow if an operator needs them.

### Quick import of 24 hours

The import is approximately 2.5 times faster than before, but it does not reach the target of 2 minutes. 24 hours are only the example of the measurement. The design accepts any number of times.

| Subject | Design |
|---|---|
| Read files at the same time, with a limit for the memory | [Reading](../design/model-exchange.md#read-files-at-the-same-time) |
| Chains, missing models, circles and each sequence of the files | [Links](../design/model-exchange.md#links-between-the-files) |
| A difference model stays a difference. The last time of each group is complete | [Differences](../design/model-exchange.md#differences-stay-differences), [new graphs](../design/versions.md#new-graphs-with-a-base) |
| Data is readable before it is saved | [ADR 33](../adr/0033-save-imports-in-the-background.md), [queue](../design/versions.md#save-in-the-background) |
| Import of several grids at the same time, in the sequence of the client | [Sequence of imports](../design/model-exchange.md#sequence-of-several-imports) |

**Second reading.** The store reads each encoded content again and compares it. For 35 grids, this costs approximately 30 s to 45 s. It stays, and it occurs in the background.

**Large differences.** If more than one third of a graph changes, the time gets a complete graph, as before SZ7. The times before it then use this graph. For these times, the import is probably not quicker in the store. Nobody measured queries with larger differences.

**24 full models.** The service compares each full model with the last time. Only the differences go to the store. The reading of the larger files stays.

**Reading alone.** A test read 4 and 8 grids with the reader of the product. With 8 threads, it was 3.7 to 3.9 times faster than with one thread. For 35 grids, this gives 36 s to 40 s (calculated), on a computer with other work.

**A test of the calculation.** A program made 20,000 random structures with chains, branches and several full models. The combined differences were always equal to the direct ones. The program used small sets of numbers, and not CIM data.

#### Results of the quick import

The [data and the computer](delivery-archive.md#method) are the same as for the prototype. The client sent one archive for each grid through HTTP. Before SZ7, a client could only wait for the save. After SZ7, it used the save in the background.

| One grid with 24 hours, in a service that already operates | Before SZ7 | After SZ7 |
|---|---|---|
| Differences from the last hour: all hours readable | 21.0 s and 22.7 s | 7.8 s and 8.1 s |
| Differences from the last hour: all data saved | 21.0 s and 22.7 s | 11.3 s and 11.6 s |
| Chain from the hour before: all hours readable | 24.1 s and 24.4 s | 8.8 s and 9.0 s |
| Chain from the hour before: all data saved | 23.9 s and 24.4 s | 12.3 s and 12.5 s |

| 35 grids with 24 hours, new process | All hours readable | All data saved |
|---|---|---|
| Before SZ7, one archive after the other | 14 min, calculated from 10 grids with 3.9 min | the same |
| After SZ7, one archive after the other | 5.0 min, 5.0 min, 5.1 min and 5.6 min | 5.0 min, 5.0 min, 5.1 min and 5.6 min |
| After SZ7, chains, one archive after the other | 5.5 min and 6.1 min | 5.5 min and 6.2 min |
| After SZ7, four archives at the same time | 6.7 min and 6.7 min | 6.8 min and 6.8 min |

- **The last hour is not readable sooner than the others.** One import is one commit, thus all its hours become readable together. The first of the 35 grids was readable after 11 s.
- **The data is correct.** For three grids, all 147 graphs were equal to those of the import before SZ7, for the two forms of the files. For 35 grids, we compared the number and the sum of the loads in each hour with the files.
- **After a stop with `kill -9`** and a new start, all hours of the saved imports were correct. All answers came after 17 s.
- **Memory with 35 grids:** the graphs needed 4.1 GB of Java memory in the store, with the complete graphs in files. The maximum of the process was 9.0 GB with a limit of 8 GB for Java. The NMM service needed 3.6 GB with a limit of 3 GB.
- **The computer was not quiet.** The average load was 5 to 8 with one archive after the other, and 12 with four archives. Thus the repetitions differ by up to 12 %.

**Several archives at the same time were slower.** Each commit made the calculations of the other three imports invalid, and they started again. The service needed three times more processor time. The [sequence of imports](#results-of-the-sequence-of-imports) corrects this.

#### Results of the sequence of imports

The data was 12 copies of two grids of ReliCapGrid with different names. Each archive had one EQ and 12 hours with full models of SSH, TP and SV, 44 MB without compression. The client used the save in the background. The table shows the median and the range until the database contained all data.

| 12 archives | Repetitions | Time | Processor time |
|---|---|---|---|
| Before, one after the other | 4 | 14.7 s (13.2 s to 16.8 s) | 75 s (69 s to 88 s) |
| After, one after the other | 4 | 14.0 s (13.4 s to 15.8 s) | 72 s (70 s to 82 s) |
| After, 3 at the same time in their sequence | 4 | 12.0 s (11.8 s to 15.1 s) | 73 s (70 s to 85 s) |
| Before, 3 at the same time | 2 | 19.2 s and 20.6 s | 137 s and 148 s |
| Before, 4 at the same time | 2 | 18.9 s and 25.4 s | 143 s and 177 s |

- **The data is the same.** In all repetitions, the export of all 444 models was equal, byte for byte.
- **The gain is small here**, because the calculations and commits still go one after the other. More than 3 files at the same time gave no clear gain. The processor time does not increase any more.
- **The computer was not quiet.** The load was 10 to 17 with 12 threads. The first three rows come from alternate runs. The last two rows come from a different series, thus compare them only approximately.
- **Not measured:** a computer with many cores, a slow network, differences, and 35 grids. A test compares chains of differences with the import of one after the other, but not their speed.

#### Next steps for the speed

The import of 35 grids needed approximately 1,500 s of processor time. This computer has 12 threads. Thus 2 minutes are not possible here only with more parallel work, and the program must do less work. We recommend these steps:

1. **Sequence of imports.** This step is [complete](#results-of-the-sequence-of-imports). The service reads the next archive while the store calculates. For 35 grids, we estimated a gain of one minute, and nobody measured it.
2. **SZ10.** The reading uses half of the processor time of the NMM service and makes graphs that nobody needs later.
3. **No second encoding.** The store encodes graphs again that it received in the same format.
4. **More threads for the complete graphs.** In each import, one thread makes the graph of EQ after the other graphs. This costs 1 s to 2 s for each grid.

A computer with more cores is probably quicker. Nobody measured this. [Prepared data](delivery-archive.md#prepared-data) does not need this import.

**Not measured:** 24 full models, large differences, a week or quarter hours, and real deliveries.

## Effects on other subjects

- **Workflows and modules:** one server operates a [run](workflows-and-modules.md#restart-repetition-and-cancel). Its row in the database needs the name of the server.
- **Events for other systems:** each server finds each commit. The [events of the runs](workflows-and-modules.md#events-for-other-systems) thus come from one table with numbers.
- **Archive:** a study with 24 hours for 35 grids needs SZ7 and SZ9. It can combine [several imports](delivery-archive.md#combine-several-imports). With a common full model, the number of the imports has no effect on the memory. Without it, the files grow from 1.4 GB to 10.2 GB for 24 imports (calculated). The archive uses the [same limits](delivery-archive.md#parallel-work) for threads and memory as the quick import.
- **Migration:** the document about [new profile versions](schema-migration.md#activation-during-work) contains the sequence for several servers.

## Open questions for the project owner

| Question | Recommendation |
|---|---|
| Must unsaved work survive the failure of a server? | Not in the first version. Nobody asked for it, and SZ8 is large. Until then, tell the users to save frequently |

A saved change is visible on all servers after 1 s, and we do not plan a shorter time. We propose one database for the master data and all scenarios. A new scenario then needs no export and no import. The operator starts and stops the servers, with a command or a schedule.

## Proposed new terms

These terms are not in the [glossary](../glossary.md). They are proposals.

| Term | Meaning |
|---|---|
| scenario server | One store and one NMM service, with their modules, that serve the same users |
| server group | One or more scenario servers with the same list of datasets |
| draft | A copy of unsaved changes in the database, only for their author |
| intensive user | A user who makes one step each 2 to 6 seconds in a test |

## Not tested

- One server with more than 12 cores, and servers on more than one computer.
- 100 million statements in one dataset.
- The number of values that change in each hour of a real delivery.
- SHACL validations and power flows of 35 grids, also with graphs in files.
- Slow disks. All files were in the memory of the operating system.
- A proxy with several servers, a failure during the work, and the login with more than one `nmm`.

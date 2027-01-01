# Concept: Protection against Harmful Uploads, and a Public Demo

Date: 2026-12-30

This concept tells how cimnemom protects itself from harmful files and requests, and how a public demo can operate. An agent wrote it. It is not a specification. The protection (PD1 to PD4) is complete and applies to all installations. The public demo (PD5 to PD7) is not in the code.

- **Measured** values come from tests on one computer with 4 processors or fewer. Other work ran at the same time, thus they are approximate.
- All values for new settings are **proposals**. Nobody measured them with visitors.

## Statements of the project owner

- The demo is always an isolated installation of its own. Visitors need **no separate areas**.
- A reset of the demo is important.
- The delivery archive stays available in the demo. But the demo does not store files that nobody can use.
- A visitor gets access with a button, without a registration.

## Answer in short

1. **Is protection necessary?** Yes, and not only for the demo. Thus each installation has it.
2. **What does it cost?** Almost nothing. Thus it is always on, also in a trusted environment.
3. **What is missing for a public demo?** Limits for the total size, an access for guests, a reset, and an own Compose file.
4. **Virus scan:** no. The service does not execute files. The demo stores an original file only if it is a readable CIMXML model.
5. **Isolated container for unpacking:** no. The unpacking is not the dangerous part. A separate virtual computer protects better.
6. **Do not open the present [demo](../design/operation.md#demo-system) to the internet.** Everybody knows its passwords, also the password of the administrator.

## What exists

| Subject | Present protection |
|---|---|
| Memory and time of a query | A [guard for the memory](../design/sparql-access.md#memory-of-a-query), and [limits for functions](../design/sparql-access.md#limits-for-the-functions-of-a-query) |
| Content of a file | Limits for [names](../design/operation.md#growth-of-names), values, levels and [processor time](../design/operation.md#limits-for-the-content-of-a-file) |
| Imports | A number for each user, and a [minimum speed](../design/operation.md#places-for-imports) |
| Log | A limit for the [warnings](../design/operation.md#warnings-in-the-log) of one request |
| Size | [Three limits](../design/operation.md#limits-for-requests) for requests. The import also applies its limit after the decompression |
| ZIP archive | A [number of files](../design/operation.md#files-of-an-archive). One archive in another one, and not more levels. A path in an archive is only a text for messages |
| XML | The reader does not read external files or addresses |
| Remote access | [Disabled](../design/local-operation.md#no-remote-access) in queries and updates. JSON-LD is not an input format, because it can load addresses |
| Queries | A time limit, and a [limit for each user](../design/operation.md#queries-at-the-same-time) |
| Web pages | The pages show each value as text. The examiner found no way to execute a script |
| Containers | Read-only files, no additional permissions of the system, no administrator, internal networks |
| Libraries | An examiner compared 21 libraries with a public database. No version in use has a known vulnerability |
| Delivery archive | Its own limits for sizes, files, depth and speed. Only its total size has no limit |

## What protection costs

The base is a CIMXML file of 50 MB with 624,000 statements. Its decompression needs 82 ms, and the reading into a graph 1,200 ms, on one processor. A complete import needs more time, thus the real percentages are smaller.

| Protection | Additional time | Decision |
|---|---|---|
| Size before and after the decompression | 15 ms, 1 % | Exists, always on |
| Number of files, bytes of ignored files | Too small to measure, or not measured: only a counter | Always on |
| Time limit for one file | Not measured for a normal file: one look at the clock for each block of data | Always on |
| Depth, length of a text, size of an element | 80 ms to 95 ms, 7 % | Always on |
| Different XML reader (Woodstox) with limits of its own | 74 MB/s in place of 125 MB/s, for the reader alone | No. The two rows above are cheaper |
| Decompression in a separate process | 170 ms, 14 % | No |
| Virus scan with ClamAV | 4.6 s to 6.0 s for 101 MB of XML, and 11 s to 16 s for the same file in a ZIP archive. 1.0 GB of memory, and 2.2 GB at the highest point | No |

## Two levels of protection

The two levels use the **same code** and differ only in the values of the settings.

| Level | Values | For whom |
|---|---|---|
| Trusted | The defaults. They are large, and they stop only requests that no real grid needs | Each normal installation |
| Public | A supplied folder with small values, for example `src/public-demo/config` | The public demo |

- **No setting switches off the basic protection.** An administrator can increase a limit up to the end of its [range](../design/operation.md#limits-in-the-settings). There is no value for "no limit".
- There is no setting with the name "secure mode". A single switch hides what it changes, and somebody can forget it.
- The values of the public level are in one folder, and `CIMNEMOM_CONFIG` selects it. This function exists.

## Threats of a public demo

"Risk" is the risk without the proposal of this concept.

| Threat | Risk | Answer |
|---|---|---|
| A request stops a service | Low | PD1, PD2 and PD3 are complete. PD7 makes one more test |
| Known passwords, and one account for all visitors | High | Random passwords, and an own account for each visitor. Thus the limits for a user have an effect (PD6) |
| Visitors see, change or delete the data of others | Accepted | All visitors use the same data. The page tells this, and a reset makes the initial state again (PD6) |
| A visitor uploads illegal or personal data | High, because others can see it | A text at the start, a contact for reports, a reset with one command, and a reset each night (PD6) |
| The disk becomes full | High | Total size for each dataset and each delivery archive (PD5), and a disk with a size limit |
| Visitors use the delivery archive to exchange other files | Medium | The demo stores only readable CIMXML models (PD6), with a small limit for the size |
| A person gets access to the computer | Low, but with a large effect | A separate virtual computer without other data and passwords |
| Many calculations or validations fill the queues | Medium | Small limits for each user (the settings) |
| Too many requests from one address | Medium | A limit for new guests from one address (PD6). See [what remains](#what-remains) |
| A visitor opens the administration of the login server | Low with a random password | The proxy forwards no path of the administration (PD4, complete) |
| A file with a virus | Low | The demo stores and returns only readable CIMXML models |

## Decision about a virus scan

**No virus scan now.** The reasons are:

- The service reads files, but does not execute them. An import into a dataset keeps statements and not the original file. The delivery archive keeps original files, but in the demo only readable CIMXML models.
- A virus scanner finds known patterns in programs. It says little about a text in XML, and it does not find illegal content.
- A scanner is an additional risk. The project ClamAV corrected 26 vulnerabilities in four versions in 2026, and one of them was in its ZIP reader.
- By default, a file above its limit gets the answer "OK" without a scan. A user then trusts a result that has no meaning.

The [delivery archive](delivery-archive.md) keeps original files. An operator with a rule for virus scans can examine these files before the connector sends them. If a user needs a scan in cimnemom, we add a connection to the scanner of the operator. We do not supply a scanner.

## Decision about an isolated container

**No separate container for the unpacking.** The reasons are:

- The program decompresses a stream in memory. It writes no file, thus an archive cannot write to a wrong location.
- A container does not stop a ZIP bomb. The limit for the size does.
- The dangerous work comes after the decompression. A useful separation must thus include the complete reader, and it must send the graph back. This costs a second reading of each graph, and one more service with its own versions and tests (size L).

In place of it, the containers get limits for memory, processors and processes. The public demo gets an own virtual computer. Decide again if a public installation must keep valuable data.

## Measures in their sequence

S is small, M is medium, L is large. PD1 to PD4 are useful for all installations.

| Step | Content | Size | State |
|---|---|:-:|---|
| PD1 | **Safe queries and validations** | M | Complete |
| PD2 | **Safe reader** for files and archives | M | Complete |
| PD3 | **Fair imports**, with places for each user and a minimum speed | S | Complete |
| PD4 | **Small corrections** of limits, headers and paths | S | Complete, except for a limit of the processes in a container |
| PD5 | **Total size** for each dataset and each delivery archive, and a number of datasets for each user | M | Open |
| PD6 | **Public demo:** Compose file, folder with settings, guest button, reset, and the setting for files that nobody can use | M | Open |
| PD7 | **Test before the opening:** harmful files and requests as automatic tests. A person or an agent who did not write PD1 to PD6 also makes one test | S | Open |

PD6 needs PD5. The tests of PD7 for one step belong to the same change as this step.

### New settings

| Setting (proposed name) | Step | Trusted (default) | Public |
|---|---|---|---|
| `nmm.max-dataset-size`, all imports and versions of one dataset | PD5 | 1 TB | 500 MB |
| `nmm.max-datasets` of one user | PD5 | 1,000 | 2 |
| `nmm.archive.max-size`, all files of one delivery archive after the compression | PD5 | 1 TB | 1 GB |
| `nmm.archive.keep-unusable`, tells if an archive stores files that are not readable CIMXML models | PD6 | `true` | `false` |

### Present settings with values for the public level

| Setting | Default | Public |
|---|---|---|
| `access.max-read-time` | 30 s | 10 s |
| `access.max-value-size` | 16 MB | 1 MB |
| `store.max-text-size` | 16 MB | 1 MB |
| `nmm.max-import-files` | 10,000 | 100 |
| `nmm.max-imports` | Half of `nmm.parallel-imports` | 1 |
| `nmm.page-imports` | 3 | 1 |
| `nmm.max-validations` | 50 | 2 |
| `nmm.max-import-size` | 4 GB | 50 MB |
| `nmm.archive.max-upload-size` | 64 GB | 200 MB |
| `nmm.archive.max-file-size` | 2 GB | 50 MB |
| `nmm.archive.max-files` | 100,000 | 200 |
| `nmm.parallel-imports` | 4 or more | 4 |
| `access.max-update-size` | 64 MB | 5 MB |
| `store.query-timeout` | 60 s | 10 s |
| `nmm.store-timeout` | 5 min | 1 min |
| `store.max-queries` | 32 | 8 |
| `nmm.max-queries` | 16 | 4 |
| `powsybl.query-threads` | See the [settings](../server-settings.md) | 2 |
| `nmm.max-calculations` | 50 | 1 |
| `nmm.calculation-timeout` | 30 min | 2 min |
| `nmm.calculations.max-times` | 3,000 | 24 |
| `store.temporary-data.limit` | 20 GB | 2 GB |
| `store.temporary-data.branch-limit` | 5 GB | 200 MB |
| `store.temporary-branch-timeout` | 24 h | 2 h |
| `store.files.limit` | 20 GB | 5 GB |
| `STORE_MEMORY`, `NMM_MEMORY`, `POWSYBL_MEMORY` | No limit | `8g`, `4g`, `3g` |

## The public demo

### An own installation

- The file is `compose.public-demo.yaml`, with its own project name and its own volumes. It always contains the login and the proxy with TLS. It is not a mode of a normal installation.
- It operates on an **own virtual computer** without other data. We propose 8 processors, 24 GB of memory and a disk of 100 GB. The firewall permits only the port for HTTPS from outside. It stops connections of the services to the internet, except for the certificates.
- The start stops if a password is the known one of the local demo. A script makes random passwords.
- It makes no backup, because a backup keeps data that must disappear.

### Access for guests

A button "Try cimnemom" makes an account with a random name, for example `guest-4711`, and opens the start page. It asks for no name and no address. All guests have the role "modeler" and the same permissions. They work on the same data. Thus a visitor can see and change the work of a different visitor.

An own account for each guest is still useful. The history shows who changed something, and the [limits for a user](#new-settings) apply to each guest separately. An account without activity ends after 2 hours.

| Limit | Value |
|---|---|
| Guests at the same time | 50 |
| New guests from one address | 10 in a day |

A bar on each page tells: "Public demo. All visitors can see and change the data. The next reset is at 03:00 UTC." The page of the button asks the visitor to upload no confidential or personal data, and only data that the visitor can publish. It contains a contact for reports.

### Files that nobody can use

The delivery archive normally keeps each file, also a damaged one. It is evidence for a problem of the sender. The demo sets `nmm.archive.keep-unusable` to `false`. The import then still names the file and its problem, but the service stores no bytes of it. This applies to files with the results `UNREADABLE`, `DAMAGED` and `IGNORED`.

A readable model can also contain texts that do not belong to a grid. A program cannot find this reliably. The limits for the size and the reset limit the effect.

### Reset

The demo has a **prepared initial state**: sample grids, a study, a delivery archive, the settings and the permissions. The operator makes it one time with the present [demo data](../design/operation.md#demo-system).

- **By schedule:** each night at 03:00 UTC, a timer on the computer starts the reset. The operator can change the time or switch the timer off.
- **By command:** one command does the same at any time, for example after a report of illegal content.

The reset stops the services, deletes all volumes, makes the initial state again and starts the services. Uploads, changes, the history, calculations, files of the cache and all guest accounts disappear. The logs stay for seven days. The command examines the project name of Compose first, thus it can never delete a normal installation.

### What is switched off

| Function | Reason |
|---|---|
| Rights "Configure", "Rules" and "Approve", and all administration | A guest does not need them for a test. No guest can thus store shapes, change a workflow or delete an import from an archive |
| Password changes and logins with other accounts | The accounts live for only one day |
| Sparlectra module | One module is sufficient, and it saves memory |
| Export of the logs to other systems, and the measurements | Only the operator needs them |

Upload, the delivery archive, forms, own queries, own shapes in a request, studies, workflows, power flow and export stay available.

## What remains

- **A person can still make the demo slow or stop it.** The [risks](../arc42/11-risks.md) name the remaining cases. A container then starts again, and the guests lose their unsaved work. This is acceptable for a demo.
- **An attack with very many connections** needs a protection from the provider of the network. The proxy has no such function.
- **An unknown error in Java, in a library or in the system** can give access to the computer. The virtual computer limits the damage. Install updates each week.
- **Legal duties** of the operator, for example the contact and the text about privacy, need a person with legal knowledge.
- **Not tested:** the complete system with login and proxy under an attack, and the Sparlectra module.

## Open question

Who operates the demo? We recommend one named person with a contact address. The project owner agreed to the other proposals of this page.

# Architecture

This page follows the [rules](rules.md). The [glossary](glossary.md) explains the words. Nothing on this page exists in code before the [trial](plan.md#step-1-the-trial).

## The picture

```mermaid
flowchart TD
    browser[Browser] --> server
    programs[Other programs with an own user] --> server
    subgraph process [One process]
        server[core/server: HTTP and login] --> api
        components[components/NAME: optional] --> api[core/api: interfaces only]
        grid[core/grid: studies, projects, permissions, drafts, jobs] -.implements.-> api
        exchange[core/exchange: CIMXML and headers] --> grid
        grid --> store[core/store: versions, merge, graphs]
    end
    store --> db[(PostgreSQL)]
    grid --> db
    components --> own[(Own schema of the component)]
    components -.if necessary.-> external[Own process, for example PowSyBl]
```

| Module | Purpose | Can use |
|---|---|---|
| `core/api` | The complete public interface: types and interfaces, no logic | Jena |
| `core/store` | Immutable graphs, states, merge, files, database. It knows no CIM and no HTTP | Jena, Jelly, PostgreSQL |
| `core/grid` | The meaning: projects, studies, permissions, drafts, jobs. The only implementation of `core/api` | `api`, `store` |
| `core/exchange` | Read and write CIMXML, headers, schemas and the exchange log. Its log must be in the transaction of a save, so it is a part of the core | `api`, `grid`, OpenCGMES |
| `core/server` | HTTP, login, start, search for components. The only module with Spring | `api`, and the others only to start them |
| `core/ui` | The pages, with Svelte and Carbon | HTTP |
| `core/testkit` | Starts a core with an empty database for tests | `api`, `grid` |
| `components/NAME` | One optional solution | `api`, and `testkit` in its tests |

`components/converter` is a library with a command. It uses nothing of the core.

## The basic types

```java
record Part(String authority, String profile) {}
record Period(Instant from, Instant until) {}        // "until" is not included. ALWAYS in the master data
record Entry(Part part, Period period, UUID version, Set<UUID> madeFrom, boolean outdated) {}
record Change(UUID id, Instant at, String who, String text, Set<Part> parts) {}

sealed interface GridRef {
    record Today() implements GridRef {}
    record Later(LocalDate date, boolean withOpenProjects) implements GridRef {}
    record Project(UUID id) implements GridRef {}
    record Study(UUID id) implements GridRef {}
    record Earlier(UUID change) implements GridRef {}
    record Unsaved(UUID draft) implements GridRef {}
}

interface Grids {                                    // always for one caller: the only entry to all data
    Grid open(GridRef ref);
    Draft change(GridRef ref);                       // not for Later and Earlier
    UUID create(NewProject project);
    UUID create(NewStudy study);                     // from each GridRef that is saved or Later
    List<GridInfo> list();
}
interface Grid {                                     // never changes, contains only what the caller can read
    List<Entry> entries();
    Grid at(Instant time);                           // one version for each part, without periods
    DatasetGraph data();                             // one named graph for each entry, for SPARQL
    Difference compare(Grid other);
    List<Change> history();
    Summary summary();                               // counts and sums for the overview
    List<Found> search(String text);
}
interface Draft extends AutoCloseable {
    UUID id();
    Grid before();
    Grid after();
    void edit(Part part, Period period, GraphChange change);
    void replace(Part part, Period period, Graph content, Set<UUID> madeFrom);
    void remove(Part part, Period period);
    void apply(Grid from, Grid to);                  // puts the difference of two grids into this draft
    void undo();                                     // deletes the last step
    Preview preview();                               // changes, conflicts, findings
    void decide(UUID conflict, Choice choice);
    Change save(String text, String key);            // the same key never saves two times
}
```

**One operation for all merges.** `apply(from, to)` is a three-way merge with `from` as the base:

| Action | `from` | `to` |
|---|---|---|
| Save after another person saved | the state at the start of the draft | the draft |
| Undo a saved change | the state after it | the state before it |
| Put a project into the master data | the base of the project | the agreed state |
| A project takes the grid of today | its base | today, which becomes its new base |
| The grid at a later date | for each project in the sequence of the dates: its base | its agreed state |
| Correction from a study | the first state of the study at a time | its present state at this time |

- If only one side changed a part, the merge takes its version, with the same identifier. Thus, a result is current again after "undo".
- If both sides changed a part, the merge compares each property of each object. `10` equals `10.0`. A blank node belongs to its object. Delete against change is a conflict.
- Changes go from the master data into projects, and a project returns one time. A project can start from another project. Thus, each project has exactly one base, and nobody must search for it.

**Periods.** The setting of the profile gives the period when data arrives. It is the complete study, or the day, hour or quarter hour with the time of the file. "Exactly its time" is a period of one millisecond, and thus no special case. A new entry cuts older entries of the same part. A day follows the time zone of the study. The database contains UTC.

**A new study** contains only profiles that apply for the complete study. The user can also take the other profiles from the master data. They are then visible entries. If a project starts during the study, its parts get two entries with two periods.

**Schemas are entries too**, with the reserved authority `schema`. Each state thus knows the schemas of its data. A person sees a schema only with a right to read its profile.

## Tables

```sql
-- schema store
content(id, base, triples, fingerprint)          -- base: the content that this one is similar to
content_bytes(content, kind, block, bytes)       -- Jelly: all, added or removed statements
version(id, part, content, made_from)
history(id, closed)
change(id, history, number, base, at, who, text, key)     -- unique: (history, number), (history, key)
entry(history, part, from_time, until_time, version, since, ended)
-- schema grid
authority(id, name)             profile(id, in_master_data, applies)
project(history, title, target_date, status, agreed_change)
study(history, title, from_time, until_time, time_zone)
exchange(id, direction, model, header, version, change, partner, at)
permission(who, place, authority, profile, may)
required_check(name, place, effect)
job(id, kind, who, key, input, status, progress, result, started, ended)
```

- State number *n* of a history contains all entries with `since <= n` that did not end before or at *n*. One query reads each earlier state.
- A new study copies only rows: 35 grids with four profiles are 140 rows. A week in quarter hours has approximately 70,000 rows.
- A version exists while an entry uses it. The deletion of a study also deletes the versions that nobody else uses. The exchange log keeps their headers.
- A better `base` can replace the stored bytes, and the version stays the same.

## One save

1. **Prepare without a lock.** Several threads read, compare and encode the data, and write `content` and `version`. No entry names these rows, so nobody can see them.
2. **Merge and check without a lock.** The merge uses the newest state. The checks examine the complete result.
3. **Lock the history.** If another person saved after step 2, release the lock and repeat step 2. After the second repetition, keep the lock during step 2.
4. **One short transaction** writes the change, its entries, the exchange log and the status of the project.
5. **Replace the newest state in the memory.** Now others can see the change, and the browsers get an event.

An import also uses this way. Its `replace` steps win against edits, and the preview tells which ones. A difference model replaces the data with "its named model plus the difference".

If the answer to the commit gets lost, the process searches for the identifier of the change before it answers. A lock in PostgreSQL prevents a second process. At the start, the process deletes versions that no entry names. Only one process writes, and this is sufficient for the [measure](plan.md#the-measure).

## Memory and speed

- A complete graph is one packed file that the operating system maps into the memory. The files are a cache. The database can make them again.
- A similar graph is a base and two small packed graphs, never a chain. If more than one third is different, the graph is complete.
- One memory budget contains the graphs that people use frequently, with shared nodes.
- **Derived data belongs to a version.** Each version gets its counts, sums and a list of names one time, because it never changes. The system adds them **after** the permission filter. Thus, the overview of 35 grids with 24 hours needs no graph, and each person gets correct numbers.
- A text file `overview.json` tells which classes and sums the overview shows. The program contains no such names.

**Settings of the start:**

- memory for graphs, folder for files, number of threads
- largest upload, time of a query, size of its answer, number of queries at the same time
- life of an unsaved change, time of a check
- addresses of the database and of the login

 A new setting needs a reason from a person who runs a server.

## Permissions

- `Grids` is the only entry, and it always belongs to one caller. `open` leaves out the entries that the caller cannot read, before other code gets the grid. Hidden and absent data give the same answer.
- `save` compares before and after for each part, and demands the right to create, change or delete.
- One permission tells who, where (master data, projects or studies), authority, profile, and what: read, create, change, delete, agree. All other rights include "read". The login server supplies only the person and the groups.
- **A review needs no own concept.** A person without "change" for the master data makes a project, and a person with "agree" puts it into the grid.
- A component has an own user, `component:NAME`. When it works for a person, it gets only what both can read or change.
- Checks use the same filter. A finding thus never names hidden data. The price is that such a check can miss a problem. The person who agrees to a project must have the right to all its parts, and the checks then run again.
- If hidden parts prevent an action, the answer is always the same: "Another person must complete this."
- All identifiers in addresses are random. Nobody can count what is hidden.

## Unsaved changes

A draft is in the memory and belongs to one person. The bytes of large files can already be in the database, but no entry names them. It ends after its life without a request, or at a restart. Only its owner can open it. Jobs and external programs never get a draft of a person. To calculate an idea, the user saves it in a copy of the study.

## Background work

There is one job table. A job has one of five states: waiting, running, done, failed, stopped. After a restart, a running job is "failed" with the reason "the server stopped". A person or a workflow can start it again with the same key, and a change that it saved before does not occur again. Only the person who started a job, and its component, can see it.

## How a component joins

The server finds components with the Java `ServiceLoader`. This is the complete interface:

```java
public interface Component {
    String name();
    void start(Host host);
}
public interface Host {
    Grids grids();                                                     // as component:NAME
    Jobs jobs();                                                       // start each kind of job by its name
    <I extends Record> void job(String kind, Class<I> input, JobWork<I> work);
    void check(String name, Check check);                              // before, after -> findings
    void reads(FileKind kind);                                         // start of a file -> kind of job
    void route(String method, String path, Route route);               // below /api/components/NAME
    void onChange(Consumer<Change> hint);                              // can get lost, the history is the truth
    DataSource tables();                                               // own schema and own database role
    Settings settings();                                               // own file
}
```

- `JobWork` and `Route` get a `Grids` for the person who asked. The input of a job is a Java record, and the server makes its JSON schema. Workflows, scripts and an assistant can thus start each job without knowledge of the component.
- **A folder contains everything:** `pom.xml`, `src`, `db/*.sql`, `settings.yaml`, `ui` and a `README.md` of one page. `ui/index.js` lists its menu entries, tabs of an object and tiles. The build of the pages reads `components/*/ui/index.js`.
- **The only place outside of the folder** is one line in the main `pom.xml`. The start collects the built components from their folders.
- A component never uses another component in Java. It can start a job by its name.
- A component cannot write into the transaction of a save. It uses the key of the save to find its change after a failure.
- A part runs in its own process only if it needs a different language, much own memory or foreign code. Then it uses the same operations through HTTP.
- An error in a component ends its job or its page. If the administrator demanded an absent or broken check, a save stops and tells this.

## Addresses

```text
GET  /api/grids                                   projects and studies
GET  /api/grids/{ref}/summary | entries | objects | objects/{id} | search | history
GET  /api/grids/{ref}/compare/{ref}
POST /api/grids/{ref}/sparql?at=TIME              only reading, large answers as Jelly
POST /api/projects | studies                      POST /api/projects/{id}/agree | complete | withdraw
POST /api/drafts                                  {grid}
POST /api/drafts/{id}/edits | apply | undo | decisions | save
GET  /api/drafts/{id}/preview
POST /api/files                                   the kind of the file selects the job
POST /api/jobs   GET|DELETE /api/jobs/{id}        GET /api/events
GET|PUT /api/admin/profiles | permissions | checks | authorities
     /api/components/{name}/...
```

- `{ref}` is `today`, `later:2031-05-01`, `project:ID`, `study:ID`, `earlier:ID` or `unsaved:ID`. One function reads it.
- GET and SPARQL never change data. An unknown parameter is an error.
- An export is a job. The identifier of a new model comes from its version, dependencies and time. The log keeps the header, so a repeated export is equal.
- An error is a code with values. The pages make the sentence in the language of the user.

## How the build proves the isolation

`tools/isolation.py` runs before each merge into `main`:

1. Delete each component alone, then all of them. Build, test and start the rest, and run the basic scenario.
2. Maven Enforcer permits only the dependencies of the table above.
3. Search for the name of each component in `core` and in the other components.
4. Run the basic scenario with the broken test component of [scenario 11](scenarios.md#11-a-component-is-broken).
5. Call each registered address as Carla for [scenario 8](scenarios.md#8-a-secret-profile).
6. Count the public types of `core/api`. The maximum is 40.

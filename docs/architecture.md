# Architecture

This page follows the [rules](rules.md). The [glossary](glossary.md) explains the words. The [trial](plan.md#step-1-the-trial) fills the modules. Part A is complete. Until part B, there are no permissions, and jobs and files are only in the memory.

## The picture

```mermaid
flowchart TD
    browser[Browser] --> server
    programs[Other programs with an own user] --> server
    subgraph process [One process]
        server[core/server: HTTP, login, start] --> grid
        server --> exchange
        components[components/NAME: optional] --> api[core/api: the interface for components]
        grid[core/grid: the meaning of the data] -.implements.-> api
        exchange[core/exchange: CIMXML and headers] --> grid
        grid --> store[core/store: versions, merge, graphs]
    end
    store --> db[(PostgreSQL)]
    grid --> db
    components --> own[(Own schema of the component)]
    components -.if necessary.-> external[Own process, for example PowSyBl]
```

- The file `package-info.java` of each module tells its purpose. `DependenciesTest` in `core/server` contains the exact list of permitted modules and libraries, and stops the build if a class does not follow it.
- `core/ui` contains the pages, with Svelte and Carbon. They use only HTTP. Its [page](../core/ui/README.md) tells how.

## The interface for components

`core/api` is only the contract for components. The pages use more functions, and `core/server` gets them directly from `core/grid` and `core/exchange`.

The [types in the code](../core/api/src/main/java/io/github/arnebdt/cimnemom/core/api) are the description. The most important ones are:

- `Grids` opens a `Grid` or starts a `Draft`. It always belongs to one caller.
- A `Grid` never changes. It is a list of entries, and each `Entry` has a part, a period and a version. `lastChange` tells which change gave a property its value.
- A `Draft` has the grid before and after the change, a preview, the decisions about conflicts, and `save`.
- A `Component` gets a `Host` at the start. There it registers its jobs, addresses and checks.
- A `Difference` contains the new and the deleted statements of one part in one period. Thus a new part with a million statements is one item.

We add a method only if a component of the present step cannot operate without it. The test component uses each method, so each method has a test.

## One merge

`apply(from, to)` is a three-way merge, with `from` as the base. For "undo", `from` is the state after a change, and `to` is the state before it. For a correction from a study, it is the opposite.

**Projects.** Each entry of a project contains its version **and its base**, which is the version that it started from or took later. If both are equal, the project does not change this part.

| Action | For each part that the caller can read |
|---|---|
| A project **takes** a different grid: today, a later date or another project | Merge the version of this grid into the project. It becomes the new base |
| **Complete** a project | Merge the difference between the base and the agreed version into the master data |
| The grid at a later date | The same as "complete" for each project, in the sequence of the dates, but never saved |

- "Undo" restores the version and the base together, because they are in one row. If the project took a different grid again after this change, undo this first.
- If two projects change the same value, the later one takes the grid at its date. Its author sees the conflict and decides.
- If only one side changed a part, its version stays the same. Thus a result is current again after "undo".
- If both sides changed a part, the merge compares each property of each object. `10` equals `10.0`. A blank node belongs to its object. Delete against change is a conflict.
- A merged version has a new random identifier. Thus two drafts never share an unsaved version, and the end of one draft cannot damage the other one. Step 2 examines how the grid at a later date keeps its identifiers.
- The same merge applies if one side deleted a complete part.
- The merge refuses two grids with different versions of a schema, and names the project.

## Periods and profiles

- When data arrives, the setting of its profile gives the period. It is the complete study, or the day, hour or quarter hour with the time of the file. A day follows the time zone of the study, and the database contains UTC. "Exactly its time" is a period of one millisecond, and thus no special case.
- A new entry cuts older entries of the same part. The save joins neighbouring entries with the same version.
- **A new study** contains only profiles that apply for the complete study. The user can also take the other profiles from the master data. If a project starts during the study, its parts get two entries.
- A study keeps its origin: the change of the master data, and the agreed changes of its projects. A correction can thus go to the project that contains the object. It contains the changes of persons, without the imports.
- The master data refuses a version with `inputs`, because this is a result.
- **Schemas are entries too**, with the reserved authority `schema`. Each state thus knows the schemas of its data.

## Import and export

- **One file can contain several profiles**, for example EQ with operation and short circuit. The import splits it: each property goes to the profile whose schema has it for this class. If there are more, the first one in the list of the administrator gets it. The type of an object goes to each of its parts.
- An import is a job with one target, and its result is a prepared change. Programs can tell it to save immediately. The preview names the edits and the effects of projects that the file replaces. It also names times outside of the study and missing dependencies.
- If two files of one import have the same part and period, the one that supersedes the other applies. Without this information, the later time in the header decides, then the later creation. The sequence of the files has no effect.
- A difference model replaces the data with "its named model plus the difference". If the named model is absent, the message asks for a full model.
- An export is a job. The identifier of a new model comes from its version, dependencies, time, kind (full or difference) and the model that it supersedes. If the newest sent model already has this content, the export sends it again. The log keeps the headers.

## Tables

The file [store.sql](../core/store/src/main/resources/db/store.sql) contains the tables of the store: `version`, `version_bytes`, `change` and `entry`. A history is only an identifier, thus it has no table. Part A has `study`, `profile`, `required_check` and the log of received headers. The complete list is:

```sql
-- schema grid
authority(id, name)             profile(id, position, in_master_data, applies)
project(history, title, target_date, status, agreed_change)
study(history, title, from_time, until_time, time_zone, origin)
exchange(id, direction, model, header, change, at)
exchange_part(exchange, part, version)
permission(who, place, authority, profile, may)
required_check(name, place)                      -- a finding of this check stops the save
file(id, who, name, size, until)                 -- the bytes are in the folder for files
job(id, kind, who, key, input, status, progress, result, started, ended)
```

- State number *n* contains the entries with `since <= n` that did not end before or at *n*.
- Step 2 adds the base to the entries. In a project, an entry without a version then means "the project deletes this part". Outside of projects, `base` is empty.
- A version exists while an entry uses it as version or base, or while it is the newest received or sent model of its part. `core/grid` tells the store which unnamed versions it can delete.
- An identifier in `inputs` or in the table of a component can thus point to deleted data. The page then shows "deleted". The core never waits for a component before it deletes.
- **Shorten the history of a study:** the present state becomes the first one, and the older ones disappear. A person starts this, because results are the largest data. The master data and projects never lose their history.

## One save

1. **Prepare without a lock.** Several threads read, compare and encode the data, and write `version` and `version_bytes`. No entry names these rows, so nobody can see them.
2. **Merge and check without a lock.** A check gets the complete grid, for each time and authority with a change. The preview tells that the checks know only the data that this person can read.
3. **Lock the history and compare.** If another person saved after step 2, release the lock and repeat step 2, but only for the entries that changed since then. After some repetitions, the answer is "Other people saved at the same time", and the unsaved change stays. A job tries again.
4. **One short transaction** writes the change, its entries, a new project or study, the exchange log and the status.
5. **Replace the newest state in the memory.** Now others can see the change, and their browsers get an event.

- **Code of a component never operates while the core holds a lock or a transaction.** Thus, the checks are in step 2.
- `save` contains the preview that the person saw. If the repetition finds a new conflict, a new finding or a newly replaced value, nothing is saved, and the person sees the new preview. Programs can accept this in advance, except conflicts and findings of a required check.
- The same person and the same key never save two times, because the identifier of the change comes from them. Inside a job, the core makes the key from the key of the job and a number. A repeated job thus finds its saved changes again.
- If the answer to the commit gets lost, the process waits for the end of the old transaction. Then it searches for the change before it answers.
- A lock in PostgreSQL prevents a second process. At the start, and when an unsaved change ends, the process deletes versions that nothing names.

## Unsaved changes

- **A draft is a list of steps**, and each step is the difference between two lists of entries. The merge applies them to the newest saved state. An edit, an undo and `apply` are thus the same function, and the preview always contains the present data. A person decides the conflicts before the next edit.
- The identifier of a draft is also the identifier of its change.
- A draft is in the memory and belongs to one person. It ends after its life without a request, or at a restart. Calculations never see it. To calculate an idea, the user saves it in a copy of the study.
- **A job can prepare a draft for the person who started it.** The result of the job names the draft, and its life starts at the end of the job. No component needs an own state for proposals. Without a person, a component makes a project.

## Background work

- There is one job table with five states: waiting, running, done, failed, stopped. Only the person who started a job, and its component, can see it. After a restart, a running job is "failed" with the reason "the server stopped".
- The same key gives the running or completed job. After "failed" or "stopped", it starts a new one.
- The input and the result are Java records, saved as JSON. They contain only the identifiers of large files. The files stay after a restart.
- A job never waits for another job, so it cannot block the threads.

## Permissions

- `Grids` is the only entry, and it always belongs to one caller. `open` leaves out the entries that the caller cannot read, before other code gets the grid.
- An object is absent if all its parts are hidden: a change, a project, an authority, an event. If some parts are hidden, `inputs` and `DependentOn` do not contain them, and the system writes its usual text in place of the text of the author. A file with a secret profile gets the same message as a file with an unknown one.
- `save` compares before and after for each part, and demands the right to create, change or delete.
- One permission tells who, where (master data, projects or studies), authority, profile, and what: read, create, change, delete, agree. All other rights include "read". The login server supplies only the person and the groups.
- **A review needs no own concept.** A person without "change" for the master data makes a project, and a person with "agree" for all its parts puts it into the grid. The checks then run again with all its data.
- A component has the users `component:NAME/ROLE`, for example one for each workflow. Work for a person can do only what **both** can do. In a chain of jobs, the rights of all starters apply.

## Memory and speed

- The operating system maps packed graphs from files into the memory. The files are a cache that the database can make again from its bytes in the format Jelly. The graphs of one save go into a few large files, because Linux limits the number of mapped files.
- A similar graph is a base and two small packed graphs, never a chain. A new base starts if more than one third is different. It also starts if the difference is larger than the average size of a version on this base, with the base included. This keeps ten years of daily versions small.
- One memory budget contains the graphs that people use frequently, with shared nodes.
- **Derived data belongs to a version.** The system adds it **after** the permission filter. Thus, the overview needs no graph, and each person gets correct numbers. It shows only sums inside one profile.
- The text file `overview.json` contains the classes and sums of the overview. The program contains no such names.

**Settings of the start.** A new one needs a reason from a person who runs a server.

- memory for graphs, folder for files, number of threads
- largest upload, time of a query, size of its answer, number of queries at the same time
- life of unsaved changes and files, time of a check, repetitions of a save
- addresses of the database and of the login

## How a component joins

- **A folder contains everything:** `pom.xml`, `src`, `db/*.sql`, `settings.properties`, `ui` with its own libraries, `NOTICE` and a `README.md` of one page. The name has only small letters, digits and hyphens.
- **The only place outside of the folder** is one line in the main `pom.xml`. The start finds the built components in their folders, with the Java `ServiceLoader`. Each component has its own class loader, so two components can use different versions of a library. Only `core/api`, Jena and Java are common.
- A component adds its part of the pages with one file, `ui.js`. The pages of the core load it at run time. Until now, it can [mark objects](../core/ui/README.md#the-part-of-a-component). Menu entries and tabs come with the first component that needs them.
- A component never uses another component in Java, and never writes into the transaction of a save.
- An error in a component ends its job or its page. Code that needs much memory, or that we do not trust, operates in its own process.
- **An own process** gets the key of its job. The key operates only while the job runs, and gives through HTTP the same grids as `Work.grids()`. All its queries use the address of one saved state.
- If a required check is absent, fails or needs too much time, a save stops and tells this.

## Addresses

The [page of the server](../core/server/README.md) describes the present addresses. The complete list is:

```text
GET  /api/grids                                   projects and studies
GET  /api/grids/{ref}                             its entries
GET  /api/grids/{ref}/summary | types | objects | object?id= | values | history
GET  /api/grids/{ref}/compare/{ref}
POST /api/grids/{ref}/sparql?at=TIME              only reading, large answers as Jelly
POST /api/drafts                                  {grid} or {newProject} or {newStudy}
POST /api/drafts/{id}/edits | apply | take | undo | decisions | save
GET  /api/drafts/{id}/preview
POST /api/projects/{id}/agree | complete | withdraw
POST /api/files
POST /api/jobs   GET|DELETE /api/jobs/{id}        GET /api/events
GET|PUT /api/admin/profiles | permissions | checks | authorities
     /api/components/{name}/...
```

- `{ref}` is `today`, `later:2031-05-01`, `project:ID`, `study:ID`, `earlier:CHANGE` or `unsaved:ID`. Each answer contains the address of exactly its state.
- GET and SPARQL never change data. An unknown parameter is an error.
- An error is a code with values. The pages make the sentence in the language of the user.

## How the build proves the isolation

`tools/isolation.py` operates in a workflow after each push:

1. No file and no document outside of a component contains its address, user, package or job names.
2. The repository builds and passes its tests without a component, with each single component, and with all of them.

The trial adds the tests that need a server:

3. A component operates, saves data and has a waiting job. Then we delete it and start the server with the same database.
4. The test component breaks in all ways of [scenario 11](scenarios.md#11-a-component-is-broken).
5. Carla calls each registered address for [scenario 8](scenarios.md#8-a-secret-profile).

`tools/budget.py` stops the build if the core, its interface, its settings, its tables or the documents become too large.

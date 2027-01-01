# Architecture

This page follows the [rules](rules.md), and the [glossary](glossary.md) explains the words. It describes only what the code does today, which is part A of the [trial](plan.md#step-1-the-trial). The [plan](plan.md#the-order-of-growth) contains the ideas for the later steps.

## The picture

```mermaid
flowchart TD
    browser[Browser] --> server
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
```

- The file `package-info.java` of each module tells its purpose. `DependenciesTest` in `core/server` contains the exact list of permitted modules and libraries, and stops the build if a class does not follow it.
- `core/ui` contains the pages, with Svelte and Carbon. They use only HTTP. Its [page](../core/ui/README.md) tells how.
- The store knows no CIM. It knows a part only as a text, and a person only as a name.

## The interface for components

`core/api` is only the contract for components. The pages use more functions, and `core/server` gets them directly from `core/grid` and `core/exchange`.

The [types in the code](../core/api/src/main/java/io/github/arnebdt/cimnemom/core/api) are the description:

- A `Component` gets a `Host` at its start. There it registers its checks and its addresses.
- `Grids` opens a `Grid`. It always belongs to one caller, so a component cannot see more than this person.
- A `Grid` never changes. It supplies the grid at one time, its data for SPARQL, and the change that gave a property its value.
- A `Check` compares two grids, before and after a change, and returns its findings.

We add a method only if a component of the present step cannot operate without it, and each method has a test.

## One merge

There is one function: put the changes from `base` to `mine` into `now`. An edit, an import, "undo" and the save after a different person are all this merge. For "undo", `base` is the state after the change, and `mine` is the state before it.

- If only one side changed a part, its version stays the same.
- If both sides changed a part, the merge compares each property of each object. `10` equals `10.0`. A blank node belongs to its object.
- Delete against change is a conflict. The same applies if one side deleted a complete part.
- A merged version has a new random identifier. Thus two drafts never share an unsaved version, and the end of one draft cannot damage the other one.

## Periods and profiles

- When data arrives, the setting of its profile gives the period. It is the complete study, or the day, hour or quarter hour with the time of the file. A day follows the time zone of the study, and the database contains UTC. "Exactly its time" is a period of one millisecond, and thus no special case.
- A new entry cuts older entries of the same part. The system joins neighbouring entries with the same version.
- **Schemas are entries too**, with the reserved authority `schema`. Each state thus knows the schemas of its data.

## Import

- **One file can contain several profiles**, for example EQ with operation and short circuit. The import splits it: each property goes to the profile whose schema has it for this class. If there are more, the first one in the list of the administrator gets it. The type of an object goes to each of its parts.
- An import is a job, and its result is an unsaved change. A program can also tell it to save immediately.
- If two files of one import have the same part and period, the later time in the header decides, then the later creation. The sequence of the files has no effect.
- The same content makes no new version.
- The import reads only full models. The reader also knows difference models, because the large measurement needs them.

## Tables

| File | Tables |
|---|---|
| [store.sql](../core/store/src/main/resources/db/store.sql) | `version`, `version_bytes`, `change`, `entry` |
| [grid.sql](../core/grid/src/main/resources/db/grid.sql) | `study`, `profile`, `required_check` |
| [exchange.sql](../core/exchange/src/main/resources/db/exchange.sql) | `received`, the headers of the received models |

- A history is only an identifier, thus it has no table.
- State number *n* contains the entries with `since <= n` that did not end before or at *n*.
- A version exists while an entry names it. At the start, and when an unsaved change ends, the process deletes versions that nothing names.

## One save

1. **Prepare without a lock.** Several threads compare and encode the data, and write `version` and `version_bytes`. No entry names these rows, so nobody can see them.
2. **Merge and check without a lock.** A check gets the complete grid, before and after the change, for each time with a change.
3. **Lock the history and compare.** If another person saved after step 2, release the lock and repeat step 2. After some repetitions, the answer is "Other people saved at the same time", and the unsaved change stays.
4. **One short transaction** writes the change, its entries, a new study and the headers of the import.
5. **Replace the newest state in the memory.** Now others can see the change, and their browsers get an event.

- **Code of a component never operates while the core holds a lock of the database or a transaction.** Thus, the checks are in step 2.
- A save contains the number of the preview that the person saw. If the present preview has a new conflict or a new finding, nothing is saved, and the person sees the new preview.
- A save never occurs two times, because the identifier of the draft is also the identifier of its change. For an import, it comes from the person and the key.
- If the answer to the commit gets lost, the process searches for the change before it answers.
- A lock in PostgreSQL prevents a second process.

## Unsaved changes

- **A draft is a list of steps**, and each step is the difference between two lists of entries. The merge applies them to the newest saved state, so the preview always contains the present data.
- A person has one unsaved change for each study. All browser windows of this person show the same one.
- An edit contains the old value that the person saw. If a different person saved a different value at this moment, this is a conflict and no silent replacement.
- A person decides the conflicts before the next edit.
- A draft is in the memory and belongs to one person. It ends after its life without a request, or at a restart. Jobs are also only in the memory.

## Checks

- All checks of one preview operate at the same time, in own threads, and share one time limit.
- An error, no answer or a late answer is a finding of the core, `check-failed`. If a required check is not installed, the finding is `check-absent`. Thus a required check also stops the save in these cases.
- If a finding applies at several times, the preview shows it one time, with its periods.
- The preview also names the checks that found nothing.

## Hidden data

`Access` in `core/grid` is the only place that hides data. Other code gets the entries and the changes only after this filter, without the hidden parts and texts. Until part B, each person can read and change everything.

## Memory and speed

- The operating system maps packed graphs from files into the memory. The files are a cache that the database can make again from its bytes in the format Jelly. The graphs of one save go into a few large files, because Linux limits the number of mapped files.
- A similar graph is a base and two small packed graphs, never a chain. A new base starts if more than one third is different. It also starts if the difference is larger than the average size of a version on this base, with the base included. This keeps ten years of daily versions small.

The file [settings.properties](../core/server/settings.properties) contains all settings. A new one needs a reason from a person who runs a server.

## How a component joins

- **A folder contains everything:** `pom.xml`, `src`, and a `README.md` of one page. The name has only small letters, digits and hyphens.
- **The only place outside of the folder** is one line in the main `pom.xml`. The start finds the built components in their folders, with the Java `ServiceLoader`. Each component has its own class loader, so two components can use different versions of a library. Only `core/api`, Jena and Java are common.
- A component adds its part of the pages with one file, `ui.js`. The pages of the core load it at run time. Its contract is on the [page of the user interface](../core/ui/README.md#the-part-of-a-component).
- A component never uses another component in Java, and never writes into the transaction of a save.
- The start of a component has a time limit. If it fails, nothing of this component is registered, and the server continues.

## Addresses

The [page of the server](../core/server/README.md) is the contract. GET never changes data, and an unknown parameter is an error. An error is a code with values, and the pages make the sentence in the language of the user.

## How the build proves the isolation

`tools/isolation.py` operates in a workflow after each push:

1. No file and no document outside of a component contains its address, user, package or job names.
2. The repository builds and passes its tests without a component, with each single component, and with all of them.

The browser tests also use a program without components. `tools/budget.py` stops the build if the core, its interface, its settings, its tables or the documents become too large.

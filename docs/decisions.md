# Decisions

This file contains only the basic decisions. The newest one is at the top. The reasons for details are in the commits. The [decisions about the first system](../backup/docs/arc42/09-decisions.md) do not apply to the new one.

## 2027-01-01: Basic decisions of the new architecture

Decided by: agents, from three independent designs. The project owner approves the [rules](rules.md). The [architecture](architecture.md) contains the details.

| Decision | Reason | Rejected alternative |
|---|---|---|
| One process contains the core and the components. The store is a library | One action of a user is one transaction | A store with its own server: two transactions and repairs |
| A version has a random identifier and belongs to no study or project | Copies, "undo" and results can name the same version | A hash of the content: it tells that a secret model equals a known one, and blank nodes change it |
| The import decides the period of a version | Reading is only a search in a list | Calculate at each reading which files belong together |
| Each way to write uses one draft and one merge with a given base | Edits, imports, projects, "undo" and corrections behave equally | Own ways for imports and projects, and a search for the common base |
| Each entry of a project has its own base | "Undo" and a person without all rights cannot move the base without the data. A project can build on others | One base for each project: a later merge deletes changes of other people without a message |
| The code of a component never operates during the lock of a save | A slow component cannot stop the work of other people | The last repetition of the checks under the lock |
| A job can prepare an unsaved change for a person | Imports, moves and an assistant need no own state for proposals | A table of proposals in each component |
| Each component has its own class loader and its own libraries for pages | A component cannot change the libraries of the others | One common set of libraries |
| `tools/budget.json` limits the size of the core | The first system had only a sentence against growth, and it did not help | More rules for agents |
| Data is saved before others see it | No other function must know unsaved data | Show first and save in the background |
| A project is also the form for a small correction that needs an agreement. Its date is optional | One record and one page | A second record for reviews |
| The grid at a later date is calculated and never saved | It cannot become outdated | A saved branch for each date |
| Import and export of CIMXML belong to the core | Without them, the system is not useful, and the exchange log must be in the transaction of the save | An optional component: it would need a larger interface |
| A component finds its change with a key | The interface stays small, and the core stays safe | A component that writes into the transaction of the core |
| One job table with five states | One form of waiting, progress and stopping | An engine for each solution |
| Filter permissions when a grid opens | One place, and hidden data is the same as absent data | Filters in each function |
| One master data for each installation | No address, permission or page needs the name of a dataset | Several datasets. A test environment is a second installation |

## 2027-01-01: Make a fresh start

Decided by: the project owner

**Decision.** The first system moves into the folder [backup](../backup/README.md). We build a new one with a small core. Each solution around it, for example the power flow, the converter or the workflows, is an optional component with a clean interface.

**Reasons.**

- Each request became a permanent function immediately. After ten days, the system had approximately 60,000 lines of Java, 440 requirements and 185 rows of settings.
- Each function had its own states of the data, and all other functions had to know them. Thus each change became difficult.
- Two processes saved one action of a user in two transactions. Some functions repaired data while they read it.
- The users had to learn words such as branch, commit and context.
- The vision is clear now, and nobody uses the system. Thus we need no migration and no compatibility.

**Consequences.**

- The first system stays available for reading. We copy its good parts one at a time and clean them.
- A component comes back only if the project owner asks for it. You can delete each component, and the rest operates without it.
- The old process with items, traces and a long list of reviews ends. [AGENTS.md](../AGENTS.md) contains the new rules.
- The [book](book.md) and the converter in the folder `components` continue without a break, because they never depended on the first system.

# Decisions

This file contains only the basic decisions. The newest one is at the top. The reasons for details are in the commits. The [decisions about the first system](../backup/docs/arc42/09-decisions.md) do not apply to the new one.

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
- The [book](book.md) and the [converter](../components/converter/README.md) continue without a break, because they never depended on the first system.

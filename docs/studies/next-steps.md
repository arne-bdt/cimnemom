# Sequence of the Next Work

Date: 2026-12-28

This proposal puts the steps of all concepts into one sequence. An agent wrote it. The [roadmap](../roadmap.md) contains a summary. Each concept contains the details of its own steps.

The sizes are rough estimates and not measurements: S is small, M is medium, L is large.

## What the project owner decided

These decisions are of 2026-12-28:

- Quality gates come first, then the notebooks. After them come the limits for each role, Jelly-SPARQL in the web interface, and the CIM Graph Explorer.
- The project supplies notebooks for CGMES 3.0 and for the network code profiles (NCP) from the start.
- Time series come from files first.
- A merge that leaves a link to a deleted object gives a warning. It does not stop.
- A migration has rules before and after it. A failure changes nothing, and the data stays readable. A correction step and a correction branch are both necessary.
- The profile TSM is available for other services.
- The [targets](size-and-scenario-servers.md#targets-of-the-project-owner) for sizes, users and the time to build a scenario are known.
- The order of the blocks B to F is correct.
- cimnemom receives **and** sends CGMES 2.4.15.
- The present deliveries are bus-branch grids, and the test grids come from the conformity tests.
- Edge models get equivalent injections, with a method from the literature.

The steps in each block, their content and their sequence are a proposal.

## The sequence

The blocks A to F are in their order. Each row is a release. Work without a common dependency can also occur at the same time.

### A. Better daily work

| Step | Content | Size | Needs | Benefit for the user |
|---|---|:-:|---|---|
| LW | Warning before and after a merge that leaves a link to a deleted object | S | – | Nobody breaks the grid of a colleague without knowledge |
| QG | [Quality gates](workflows-and-modules.md#quality-gates) with own severities for single rules | M | – | See if the data is ready for a power flow or a short-circuit calculation |
| NB1 | Own notebooks: Markdown pages with SPARQL queries and their results. Import, export, and the first supplied collection | L | – | Get answers for usual questions without SPARQL |
| NB2 | Notebooks: sharing, inputs, and proposed changes with a preview. These are three releases | L | NB1 | Share knowledge, and change many values safely |
| LR | [Limit of the request size](workflows-and-modules.md#registration-identity-and-rights) for each role | S | – | Long queries operate, also for modules |
| JS | Measure Jelly-SPARQL against JSON in the browser. Use it in the web interface if it is quicker | S | – | Large tables appear sooner, if the measurement shows this |
| GX | CIM Graph Explorer, read-only: one object in the center, incoming links on the left, outgoing links on the right, in groups and with their profiles | M | – | Understand an unknown grid by following its links |

**First usable result:** LW and QG. After them, a user sees at each scenario for which purpose its data is ready.

### B. Large grids on one server

| Step | Content | Size | Needs | Benefit for the user |
|---|---|:-:|---|---|
| SZ2 | [Large graphs in files](size-and-scenario-servers.md#all-large-graphs-in-files) as the default | S | – | 35 test grids on a computer with 16 GB |
| SZ9 | Differences between hours in files | M | SZ2 | 24 hours of 35 grids on the same computer, if the test shows it |
| SZ7 | [Quick import of 24 hours](size-and-scenario-servers.md#quick-import-of-24-hours) | M | – | A scenario from files in approximately 2 minutes, and not in 12 |
| SZ3 | Quick search in all grids | S to M | – | A search in 35 grids needs some seconds |
| SZ1 | Quick saves with many users | M | – | No long wait after "Save" |
| SZ4 | Demonstration with 35 grids, 24 hours and node-breaker grids, and numbers for the quality | M | SZ1, SZ2, SZ3, SZ7, SZ9 | Anybody can repeat the proof |

**First usable result:** SZ2, because the setting exists already.

### C. The first example: a scenario prepares itself

| Step | Content | Size | Needs | Benefit for the user |
|---|---|:-:|---|---|
| TS6 | Series from a file: upload, import of the latest values into the times of a scenario, all tests of the values, preview and report | M | – | Schedules enter a scenario without a database |
| TS10 | Make the missing hours from a template | S | – | One incomplete SSH becomes 24 hours |
| WF1 | [Workflow engine](workflows-and-modules.md#steps), run list and cancel | L | QG | A new scenario starts its validation and power flow alone |
| WF2 | Diagram of the progress, and events of all runs | M | WF1 | See the progress. Other systems react to a status |
| WF3 | Hours, series and SPARQL update as tasks | S | WF1, TS6, TS10 | 24 hours with schedules, without work by hand |
| WF4 | Modules that ask for tasks, with accounts, a tutorial and a test kit | L | WF1, LR | Connect own systems, for example the planned outages |
| TP | Generate TP from EQ and SSH | M | – | The last missing task of the example |
| WF5 | Editor for workflows | M | WF2 | Configure a workflow as a diagram |

**First usable result:** TS6 with TS10. They operate by hand, before the engine exists. After WF1 to WF4 and TP, the first example is complete.

### D. New versions of profiles

| Step | Content | Size | Needs | Benefit for the user |
|---|---|:-:|---|---|
| MI1 | [Compare two versions](schema-migration.md#compare-two-versions) and show the effect on the data | M | – | Know the work before a new version arrives |
| MI2 | Migration package with the two rule sets and correction steps | L | MI1 | Migrate a dataset with one commit, after a preview |
| MI3 | Activation, run at load, readable old data, correction branch | L | MI2 | Only the new versions apply, and errors have a way out |
| MI4 | Branches and projects | M | MI3 | Projects continue without false conflicts |

**First usable result:** MI1. It also closes a gap: the service does not see a changed schema with an equal version IRI today. MI1 can come earlier if a new version is near.

### E. The second example: delivered grid models

| Step | Content | Size | Needs | Benefit for the user |
|---|---|:-:|---|---|
| C1 | [Converter](frames-and-conversion.md#steps-for-the-converter) for bus-branch grids, both directions. Library and command line | L | – | Convert the present deliveries with a command |
| C2 | Converter in the import and the export, also for difference models | M | C1 | Receive a day in 2.4.15, change it, and send the changes back |
| D1 | [Archive](delivery-archive.md#steps) with the overview of a week | M | – | See who delivered which hour |
| D2 | Connector with an own schedule | S | D1 | The archive fills itself |
| D8 | [Prepared data](delivery-archive.md#prepared-data) after the arrival, converted | L | D1, C2, SZ7, SZ9 | The next step becomes quick |
| D3 | Scenario from the archive, with a measurement of 35 grids | M | D8, WF1 | Start a scenario with selected hours and authorities in some seconds, if the measurement shows it |
| C3 | Converter for node-breaker grids, other identifiers, SV, DL, GL | M | C2 | Exchange all usual 2.4.15 grids |
| C4 | Speed of the converter | M | C2 | Files without preparation also reach the target time |
| C5 | Replacements for classes that exist only in 3.0 | S | C2 | Send grids with batteries and edge models |
| D5 | Import of own master data with a report | M | D3 | Costs and ramps are in the scenario, and missing links are visible |

**First usable result:** C2. It does not need the archive or the workflow engine. Thus C1 and C2 can start at the same time as block C. The example also needs external modules for DL and for the optimization.

### F. Many users of one scenario

| Step | Content | Size | Needs | Benefit for the user |
|---|---|:-:|---|---|
| SZ5 | Separate servers for master data and large scenarios | M | SZ2 | A busy scenario does not disturb the master data |
| SZ6 | [Several servers for one scenario](size-and-scenario-servers.md#the-proposal-in-detail) | L | SZ1, SZ5 | Up to 300 users work on one scenario, if the test shows this |

**First usable result:** SZ5.

### Later, when a user needs it

| Subject | Steps |
|---|---|
| Large profile in smaller ones | F2 (joined official export, M), together with a migration package. Then F1 (move objects between authorities, M) |
| Workflows | WF6 (times, commits, review), WF7 (webhooks), WF8 (`forEach`) |
| Migration | MI5 (modules), MI6 (old files), MI7 (large models, several servers), MI8 (drafts of packages) |
| Archive | D6 (validation, retention), D7 (registry) |
| Converter | C6 (DC, Dynamics) |
| Time series | TS7 (interface of a provider and TimescaleDB), TS8 (other selections of time), TS9 (connect an area) |
| Notebooks | NB3 (more help, reload of single queries, bars and maps) |
| Servers | SZ8 (drafts of unsaved work), SZ10 (direct reader for CIMXML, if SZ7 is not sufficient) |
| Frames | F3 (list of frames, S). Then the [edge models](network-equivalents.md#steps): F4a (injections) and F4b (quality test). F4c (module for better equivalents), F4d (24 hours) and F4e (short circuit) follow |

Retention (D6) becomes urgent when the connector operates each hour. Until then, a user deletes old files by hand.

## Common rules of the concepts

| Rule | Location |
|---|---|
| Rights of a step in a workflow | [Workflows](workflows-and-modules.md#registration-identity-and-rights) |
| A migration meets a workflow, unsaved work, or several servers | [Migration](schema-migration.md#activation-during-work) |
| A module and several servers | [Workflows](workflows-and-modules.md#who-calls-whom) |
| The hourly import is not a workflow | [Archive](delivery-archive.md#import-from-the-exchange-platform) |
| The cut of a profile is a migration. A move between authorities is not | [Migration](schema-migration.md#three-types-of-steps) |
| Identifiers after a conversion | [Conversion](frames-and-conversion.md#identifiers-and-the-conversion-record) |

## Series from a file (TS6)

This part is new. It changes the sequence in the study about [time series](time-series.md#steps).

| Option | Advantage | Disadvantage |
|---|---|---|
| **A file in the NMM service (recommended)** | No additional container and no database. A tester needs only a browser | The service must calculate the average of a time slot itself |
| A small provider that reads a directory | Uses the planned HTTP interface | One more container, and the operator must copy files to it |

The user uploads a CSV file with four columns: series, time, value and unit. The service reads it as one run of a provider with the name `file`. The mapping, the tests, the preview and the report stay as in the study. The transaction time is not available. The class that reads the file has the same internal interface as a later provider. Thus TS7 adds the HTTP interface without a change of the import.

A workflow gets the newest uploaded file of a group. Another program can upload it with a token.

## Open questions for the project owner

The numbers stay the same. A missing number has an answer, and [Decisions](#what-the-project-owner-decided) contains it.

| Number | Question | Recommendation |
|---|---|---|
| 3 | Which rights apply if a workflow uses a module: those of the module or those of the person who starts it? | Those of the module, limited to its confirmed profiles |
| 4 | Can users edit a scenario during its initialization? | Yes, with a notice |
| 5 | Who can stop the work of other users (also Q28)? | The person who started it, and "Configure" |
| 6 | Can a program in your network ask the service for its tasks, and in which language is the first module? | Yes. Planned outages in Python |
| 7 | Can a migration package permit errors that were in the data before? | Yes, as a visible exception. By default, all rules must conform |
| 8 | Who can open a correction branch? | The right "Approve". "Edit" is sufficient to work in it |
| 9 | Must a second person always approve a migration package or a scheduled workflow that changes data? | No. The present rule for own changes applies |
| 10 | Must files with old profile versions convert at import? | Only as an option for each dataset, and without losses |
| 12 | How long must delivered files stay? | All versions 14 days, the newest version 90 days, and files of a scenario as long as it exists |
| 13 | Why must the last hour be the full model: for the memory, or for an export? | For the memory, each hour is equally good. Only an export needs a rule |
| 15 | Is the cut of the large profile by class and property, or by region and team? | By class and property. Then F2 is sufficient |
| 16 | Must unsaved work survive the failure of a server? | Not at first. Decide again after SZ6 |
| 18 | Can the [proposed terms](#proposed-terms) go into the glossary? | Yes, when the first step of a subject starts |
| 19 | Do the files arrive as 24 full models or as difference models? If they are differences: do they start from the full model or from the hour before? How many values change in an hour? | We support all forms. The answer decides the size of SZ7 and D8 |
| 20 | Will users calculate outages with [edge models](network-equivalents.md)? Which error is acceptable? | Build F4a and F4b first. Use 5 % of the permitted load and 0.01 p.u. until grid engineers agree to other values |
| 21 | Under which authority do changes to a grid of a different organization go out? | Your own authority. A changed SSH of the other grid only if the process with this partner permits it |
| 22 | A converted bus-branch grid has [no connectivity nodes](frames-and-conversion.md#bus-branch-grids-get-no-connectivity-nodes). ENTSO-E demands them in 3.0. Do you agree? | Yes, because TP changes each hour. Each export as 3.0 to others makes the nodes |
| 23 | Can you ask ENTSO-E which [license](size-and-scenario-servers.md#test-grids) applies to the test configurations? | Yes. Until then, we publish no grid made from RealGrid |
| 24 | Can a document link to the open data of the real node-breaker grid? The address contains the name of a grid operator | Yes, because a license needs its source |

## Proposed terms

Each concept lists its terms at its end. Three words have two meanings today and need a decision:

| Word | Present meaning | New meaning | Proposal |
|---|---|---|---|
| run | The calculation of one scenario time, and one issue of a time series | One execution of a workflow | Use "workflow run" in the glossary |
| package | A part of the web interface | A migration package | Always use "migration package" in full |
| archive | A ZIP file | The place for delivered models | Always use "delivery archive" in the glossary |

# Sequence of the Next Work

Date: 2026-12-28

This proposal puts the steps of all concepts into one sequence. An agent wrote it. The [roadmap](../roadmap.md) contains a summary. Each concept contains the details of its own steps.

"Scenario" is the old name of a [study](../glossary.md) in this document. The sizes are rough estimates and not measurements: S is small, M is medium, L is large.

## What the project owner decided

These decisions are of 2026-12-28:

- Quality gates come first. The quick import and the delivery archive (D1, D2, D8, D3) follow, and then the notebooks. After them come the limits for each role, Jelly-SPARQL in the web interface, and the CIM Graph Explorer.
- The converter (C1, C2) starts at the same time as the archive, because the present deliveries are in CGMES 2.4.15.
- The project supplies notebooks for CGMES 3.0 and for the network code profiles (NCP) from the start.
- Time series come from files first.
- A merge that leaves a link to a deleted object gives a warning. It does not stop.
- A migration has rules before and after it. A failure changes nothing, and the data stays readable. A correction step and a correction branch are both necessary.
- The profile TSM is available for other services.
- The [targets](size-and-scenario-servers.md#targets-of-the-project-owner) for sizes, users and the time to build a scenario are known.
- The order of the blocks B to F is correct. The archive and the converter are the exception.
- Workflows use our [own engine](../adr/0032-operate-workflows-with-an-own-engine.md). They operate in master data and in scenarios.
- cimnemom receives **and** sends CGMES 2.4.15.
- The present deliveries are bus-branch grids, and the test grids come from the conformity tests.
- Edge models get equivalent injections, with a method from the literature.
- In exchanged data, a difference model often starts from the hour before. A scenario has a different structure: one full model and differences from it. See [Chains of differences](delivery-archive.md#chains-of-differences).
- An import can be saved in the background, but an edit of a user is confirmed only after the save. See [ADR 33](../adr/0033-save-imports-in-the-background.md).
- A changed model keeps its authority. A user can change only the data of the own organization.
- An export as CGMES 3.0 contains connectivity nodes, also for bus-branch grids. The working data does not need them.
- We publish nothing that is made from RealGrid.
- Master data and scenarios are two types of datasets, and a scenario gets the name "study". Only a study has a power flow. See the [rules](master-data-and-scenarios.md#rules-of-the-project-owner).
- Some imports go only into the archive, and one study can [combine several of them](delivery-archive.md#combine-several-imports). The latest one is the default.
- The last time is the full model, and each other time is one difference from it. The reason is quick access to the hours at the end of an import. This answers the earlier question 13.
- An authority needs no areas with [own permissions](move-between-models.md#statements-of-the-project-owner) inside it. It is sufficient to move objects and complete substations between authorities, boundaries and common data. The decision is of 2026-12-30. It answers the earlier question 15: the cut of a profile is by class and property, and not by region and team.

The steps in each block, their content and their sequence are a proposal.

## The sequence

The blocks A to F are in their order, with one exception that the project owner decided. The blocks G to J have their own rules for their places. Each row is a release. Work without a common dependency can also occur at the same time.

### Present order

The project owner decided this order on 2026-12-30 and changed it on 2026-12-31. If a table below shows a different place, this table applies.

| Place | Work | Steps |
|---|---|---|
| 1 | Basic workflow for studies with two small modules | Part of WF1 and WF4 |
| 2 | Move objects and substations. At the same time, the names test after the quicker test suite, and the versions of boundaries | F1a, F1c, SD1, BV1 |
| 3 | Diagram of a workflow and of its progress and the editor for workflows. Complete. | WF2, WF5 |
| 4 | Master data without times. Complete, with the pages, the demo and the book | TY1, TY2, TY3, TY4 |
| 5 | Archive: get deliveries automatically and delete old files | D2 |
| 6 | Converter in the import and export, prepared deliveries, studies from deliveries | C2, D8, D3 |
| 7 | Test use cases of ReliCapGrid | UC1, UC2 |
| 8 | Public demo: limits for the total size, access for guests and reset | PD5, PD6, PD7 |
| 9 | Languages of the web interface, and projects as bars | UL1, PJ1 |
| 10 | The other steps of the blocks A to H, first the notebooks | NB1 and more |
| 11 | Add-ins | AD1, SD2 |
| 12 | Results of a security analysis as an export | SR1 |
| 13 | Help from an AI model | AI1, AI2 |

### The exception: the archive comes before the notebooks

| Place | Steps | Reason |
|---|---|---|
| 1 | SZ7 | The archive uses its functions for chains and differences |
| 2 | D1, D2, D8, D3 | Decision of the project owner |
| At the same time as 2 | C1, C2 | D8 needs C2 for the present deliveries |
| At the same time as 2, before D3 (proposal) | SZ2, SZ9 | A study with 35 grids and 24 hours needs them |
| 3 | NB1 and the other steps of block A | – |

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
| SZ7 | [Quick import of 24 hours](size-and-scenario-servers.md#quick-import-of-24-hours) | M | – | Complete. A scenario from files in [approximately 5 minutes](size-and-scenario-servers.md#results-of-the-quick-import), and not in 12. The data is readable before the database contains it |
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
| WF2 | Diagram of the progress, and events of all runs. [Complete](workflows-and-modules.md#steps) | M | WF1 | See the progress. Other systems react to a status |
| WF6a, WF6b | [Proposal for a review](workflows-and-modules.md#sequence-of-wf6), decision of a person, and start with a submitted project | M | WF2 | A project gets its rules and its review without more work |
| WF3 | Hours, series and SPARQL update as tasks | S | WF1, TS6, TS10 | 24 hours with schedules, without work by hand |
| WF4 | Modules that ask for tasks, with accounts, a tutorial and a test kit | L | WF1, LR | Connect own systems, for example the planned outages |
| TP | Generate TP from EQ and SSH | M | – | The last missing task of the example |
| WF5 | Editor for workflows. [Complete](workflows-and-modules.md#steps) | M | WF2 | Configure a workflow as a diagram |

**First usable result:** TS6 with TS10. They operate by hand, before the engine exists. After WF1 to WF4 and TP, the first example is complete.

### D. New versions of profiles

The steps MI1 to MI8 are [for later](schema-migration.md). The profiles will change, thus the concept stays valid.

| Step | Content | Size | Needs | Benefit for the user |
|---|---|:-:|---|---|
| MI1 | [Compare two versions](schema-migration.md#compare-two-versions) and show the effect on the data | M | – | Know the work before a new version arrives |
| SD1 | Complete: [a test](../arc42/08-concepts.md#names-of-the-profiles) compares all supplied queries, rules and names in our code with the profiles. A list contains the permitted exceptions with their reasons | M | – | A new version of a profile shows immediately which parts of cimnemom need a change |
| MI2 | Migration package with the two rule sets and correction steps | L | MI1 | Migrate a dataset with one commit, after a preview |
| SD2 | Each module and the web interface declare the names that they need. After an import of profiles, the administrator sees which functions do not operate with them | M | SD1, AD1 | Know the effect of new profiles on the functions |
| SD3 | The same comparison for the stored queries, workflows and rule sets of the users | M | MI1 | Know which own contents need a change |
| MI3 | Activation, run at load, readable old data, correction branch | L | MI2 | Only the new versions apply, and errors have a way out |
| MI4 | Branches and projects | M | MI3 | Projects continue without false conflicts |

**First usable result:** MI1. It also closes a gap: the service does not see a changed schema with an equal version IRI today. MI1 can come earlier if a new version is near.

### E. The second example: delivered grid models

| Step | Content | Size | Needs | Benefit for the user |
|---|---|:-:|---|---|
| C1 | [Converter](frames-and-conversion.md#steps-for-the-converter) for bus-branch grids, both directions. Library and command line. **Complete** | L | – | Convert the present deliveries with a command |
| C2 | Converter in the import and the export, also for difference models | M | C1 | Receive a day in 2.4.15, change it, and send the changes back |
| BV1 | A context uses the boundary and the common data that are valid at the scenario time. The version in a header is only a note in the report. An object that the selected version does not contain is an error. **Complete** | M | – | Merge grids whose authorities used different versions of a boundary |
| D1 | [Archive](delivery-archive.md#steps) with overlapping imports and the overview of a week. **Complete** | L | – | See who delivered which hour in which import |
| D2 | Connector with an own schedule, and automatic retention | M | D1 | The archive fills itself and does not grow for ever |
| D8 | [Prepared data](delivery-archive.md#prepared-data) after the arrival, converted | L | D1, SZ7. C2 for files in 2.4.15 | The next step becomes quick |
| D3 | Study from the master data and [several imports](delivery-archive.md#combine-several-imports), with a measurement of 35 grids | L | D8. SZ9 for 35 grids | Start a study with selected hours, authorities and imports in some seconds, if the measurement shows it |
| C3 | Converter for node-breaker grids and other identifiers. SV, DL and GL are complete | M | C2 | Exchange all usual 2.4.15 grids |
| C4 | Speed of the converter | M | C2 | Files without preparation also reach the target time |
| C5 | Replacements for classes that exist only in 3.0 | S | C2 | Send grids with batteries and edge models |
| D5 | Import of own master data with a report | M | D3 | Costs and ramps are in the scenario, and missing links are visible |

**First usable results:** C2 and D1. They do not need each other or the workflow engine. The example also needs external modules for DL and for the optimization.

### F. Many users of one scenario

| Step | Content | Size | Needs | Benefit for the user |
|---|---|:-:|---|---|
| SZ5 | Separate servers for master data and large scenarios | M | SZ2 | A busy scenario does not disturb the master data |
| SZ6 | [Several servers for one scenario](size-and-scenario-servers.md#the-proposal-in-detail) | L | SZ1, SZ5 | Up to 300 users work on one scenario, if the test shows this |

**First usable result:** SZ5.

### G. Master data and studies

The [concept](master-data-and-scenarios.md#steps) contains the steps TY0 to TY6, their sizes and their dependencies. This block is a proposal. Its letter does not show its place in the sequence:

| Steps | Place | Reason |
|---|---|---|
| TY0 | Complete | The project owner decided this. New functions start with the new word |
| TY6a | At any time | It closes a gap of the present quality gates |
| TY1 | Complete | It is the base of the other steps |
| TY2, TY3 | Complete | D3, D5 and TS10 make or fill a study, and they can now use the types |
| TY4 | Complete | The pages, the [demo](../design/operation.md#demo-system) and the book show the two types |
| TY6b | The gates are complete. The coverage without operating data is open | It concerns the mapping of time series in master data |
| TY5 | Next step of this block | Users now have studies from their master data |

**First usable result:** TY3 with TY4. A user makes a study from the master data, a project or a later date, and calculates it. A delivery as a direct source of a study comes with D2 and D3, and time series come with TS10.

### H. Views over time

The [concept](time-axis.md#steps) contains the steps VT1 to VT8, their sizes and their dependencies. This block is a proposal, and it starts after the approval of the project owner. Its letter does not show its place in the sequence:

| Steps | Place | Reason |
|---|---|---|
| VT1 | Complete | It needed no new query and no types of datasets |
| VT2, VT3 | After SZ7 | A study with 24 hours from files is then quick to make, and one form replaces 24 |
| VT4 | Before SZ4 | The demonstration with 35 grids can then measure it |
| VT5, VT6 | After VT3 and VT4 | They use the same table and the same list of changes |
| VT7 | At the end | It becomes useful when there are several versions with results |
| VT8 | Complete | A page reads the loadings from the data, thus the modules do not change |

**First usable result:** VT1.

### I. Move objects between models

The [concept](move-between-models.md#steps) contains the steps F1a to F1f, their sizes and their dependencies. The project owner agreed to the function and answered the questions. Its letter does not show its place in the sequence:

| Steps | Place | Reason |
|---|---|---|
| F1a | The [service](../design/moves.md) and the [pages](../design/web-interface-moves.md) are built | It needs no other step |
| F1c | The [service](../design/moves.md#new-boundary-points) and the pages are built | Nobody must make the border by hand |
| F1b | After F1a | A receiver gets the two sides |
| F1d, F1e, F1f | When a user needs them | One person can do a move, and projects and the other profiles have a way by hand |

**First usable result:** F1a.

### J. Use cases of ENTSO-E, languages, projects, add-ins and AI

These steps come from requests of the project owner on 2026-12-30. The step UC1 is an examination. The other steps need a concept before the work starts.

| Step | Content | Size | Needs | Benefit for the user |
|---|---|:-:|---|---|
| UC1 | Do each [test use case of ReliCapGrid](https://github.com/entsoe/ReliCapGrid/tree/cgmes-3.0_ncp-2.5_tc-2.1/TestUseCases) in the system, with master data and studies. A table shows what operates, what is difficult and what is missing | M | TY3 | See if cimnemom does the work that ENTSO-E describes |
| UC2 | The calculation of outages reads the contingencies and the assessed elements from their profiles | M | UC1 | Calculate the official list of outages |
| UL1 | The web interface in English, German, Dutch and French. Texts of a schema or a rule appear in the language of the user if they exist, and in English if not | L | – | Work in the own language |
| PJ1 | [Projects](../design/projects.md) as bars from their creation to their target date, with zoom. States with dates, and import and export with the profile for power system projects (PowerSystemProject) | M | – | See the status, the dependencies and the dates of all projects together |
| AD1 | Add-ins: a module describes its functions, permissions, profiles, settings and pages in one package. An administrator approves the permissions. The modules for power flow become add-ins | L | WF4 | Add a function without a change of cimnemom |
| SR1 | Export of violated limits and outages with the profile SecurityAnalysisResult | S | UC2 | Send the results of a security analysis to other systems |
| AI1 | A guide for AI programs on how to use cimnemom and how to write a module, and an MCP server that only reads | M | – | Ask questions with an own AI program |
| AI2 | Assistant for notebooks. It writes and tests queries with the rights of the user. The user examines and saves each change. Only administrators manage the keys, and its use needs a permission | L | NB2, AI1 | Get a page with a view without knowledge of SPARQL |

The profile SecurityAnalysisResult does not replace SV. Its description tells this, and thus the service does not store its results in it. The other profiles for network codes stay normal data until a use case needs a function for them.

**First usable result:** UC1.

### Later, when a user needs it

| Subject | Steps |
|---|---|
| Large profile in smaller ones | F2 (joined official export, M), together with a migration package. The [move of objects](#i-move-objects-between-models) does not depend on it |
| Workflows | WF6c and WF6d (commits, times), WF7 (webhooks), WF8 (`forEach`) |
| Migration | MI5 (modules), MI6 (old files), MI7 (large models, several servers), MI8 (drafts of packages) |
| Archive | D6 (validation), D7 (registry) |
| Converter | C6 (DC, Dynamics) |
| Time series | TS7 (interface of a provider and TimescaleDB), TS8 (other selections of time), TS9 (connect an area) |
| Notebooks | NB3 (more help, reload of single queries, bars and maps) |
| Servers | SZ8 (drafts of unsaved work), SZ10 (direct reader for CIMXML, because SZ7 did not reach 2 minutes) |
| Frames | F3 (list of frames, S). Then the [edge models](network-equivalents.md#steps): F4a (injections) and F4b (quality test). F4c (module for better equivalents), F4d (24 hours) and F4e (short circuit) follow |

### K. Public demo

The [concept](public-demo.md) contains the protection of each installation (PD1 to PD4, complete) and the public demo.

| Step | Content | Size | Needs | Benefit for the user |
|---|---|:-:|---|---|
| PD5 | Total size for each dataset and each delivery archive, and a number of datasets for each user | M | – | One user cannot fill the disk |
| PD6 | Own Compose file, guest button, reset by schedule and by command | M | PD5 | Try cimnemom without an installation |
| PD7 | Harmful files and requests as automatic tests, and one independent test | S | PD6 | Open the demo with a small risk |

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

This part is new. It changes the sequence in the document about [time series](time-series.md#steps).

| Option | Advantage | Disadvantage |
|---|---|---|
| **A file in the NMM service (recommended)** | No additional container and no database. A tester needs only a browser | The service must calculate the average of a time slot itself |
| A small provider that reads a directory | Uses the planned HTTP interface | One more container, and the operator must copy files to it |

The user uploads a CSV file with four columns: series, time, value and unit. The service reads it as one run of a provider with the name `file`. The mapping, the tests, the preview and the report stay as in the study. The transaction time is not available. The class that reads the file has the same internal interface as a later provider. Thus TS7 adds the HTTP interface without a change of the import.

A workflow gets the newest uploaded file of a group. Another program can upload it with a token.

## Open questions for the project owner

The numbers stay the same. A missing number has an answer, and [Decisions](#what-the-project-owner-decided) contains it. The questions about the two types of datasets are in their [concept](master-data-and-scenarios.md#open-questions). The questions about views over time are in the [concept](time-axis.md#open-questions) for these views. The questions about the archive are in its [concept](delivery-archive.md#open-questions), and number 12 moved there.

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
| 16 | Must unsaved work survive the failure of a server? | Not at first. Decide again after SZ6 |
| 18 | Can the [proposed terms](#proposed-terms) go into the glossary? | Yes, when the first step of a subject starts |
| 19 | How many values change in an hour? | We assume 16,244 values in the SSH of each grid. The answer decides the size of SZ7 and D8 |
| 20 | Will users calculate outages with [edge models](network-equivalents.md)? Which error is acceptable? | Build F4a and F4b first. Use 5 % of the permitted load and 0.01 p.u. until grid engineers agree to other values |
| 24 | Can a document link to the open data of the real node-breaker grid? The address contains the name of a grid operator | Yes, because a license needs its source |

## Proposed terms

Each concept lists its terms at its end. Three words have two meanings today and need a decision:

| Word | Present meaning | New meaning | Proposal |
|---|---|---|---|
| run | The calculation of one scenario time, and one issue of a time series | One execution of a workflow | Use "workflow run" in the glossary |
| package | A part of the web interface | A migration package | Always use "migration package" in full |
| archive | A ZIP file | The place for delivered models | Always use "delivery archive" in the glossary |

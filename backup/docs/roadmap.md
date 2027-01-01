# Roadmap

This page shows the planned milestones of cimnemom, a server for CIM-based Network Model Management (NMM).

The IDs refer to the requirements list `NMMSolutionsRequirements.xlsx`. ENTSO-E supplies this list with the CIM-based Network Model Management Implementation Guide, version 1.0. Each ID occurs one time in the tables of this page.

Each requirement in the list has a priority:

- **S**: mandatory
- **B5**: high
- **B3**: medium
- **B1**: low

This page is a plan. It is not a specification. The approved items in [the requirements](requirements/features.md) tell you what cimnemom must do. A milestone can change until its items have the status `approved`. The tables describe the goal of a milestone. The text above each table tells which parts operate now and which parts are open.

The analysis [What can a TSO and a DSO do with cimnemom?](studies/tso-dso-use-cases.md) compares the state of 2026-12-26 with the work of grid engineers. It also proposes the next parts. This page contains the present state.

The numbers of the milestones are only names. They do not show an order, because parts of many milestones operate already.

## Sequence of the next work

The document [Sequence of the next work](studies/next-steps.md) contains all steps, their size and their dependencies. Its [present order](studies/next-steps.md#present-order) is of 2026-12-30. The project owner selected the sequence of block A and agreed to the order of the other blocks. The first steps of block E come [before the notebooks](studies/next-steps.md#the-exception-the-archive-comes-before-the-notebooks) of block A. Their steps are a proposal.

| Block | Content | Concept |
|---|---|---|
| A | Warning at a merge, quality gates, notebooks, limits for each role, Jelly-SPARQL in the web interface, CIM Graph Explorer | [Quality gates](studies/workflows-and-modules.md#quality-gates) |
| B | Large grids with 24 hours on one server | [Size and servers](studies/size-and-scenario-servers.md) |
| C | A study prepares itself: series from a file, missing hours, workflows, external modules, generated TP | [Workflows and modules](studies/workflows-and-modules.md), [time series](studies/time-series.md) |
| D | New versions of profiles, with a migration | [Migration](studies/schema-migration.md) |
| E | Conversion from and to CGMES 2.4.15, and an archive of delivered grid models | [Archive](studies/delivery-archive.md), [frames and conversion](studies/frames-and-conversion.md) |
| F | Many users of one study on several servers | [Size and servers](studies/size-and-scenario-servers.md) |
| G | Master data without times, and studies with times. The block has its [own place](studies/next-steps.md#g-master-data-and-studies) in the sequence | [Master data and studies](studies/master-data-and-scenarios.md) |
| J | Test use cases of ENTSO-E, languages of the web interface, projects as bars, add-ins, and help from an AI model | [Steps](studies/next-steps.md#j-use-cases-of-entso-e-languages-projects-add-ins-and-ai) |

## CGMES 2.4.15

Many grid operators still exchange models in CGMES 2.4.15. cimnemom has its main target in CGMES 3.0.

| Function | State for CGMES 2.4.15 |
|---|---|
| Import, versions, SPARQL and export | They operate after the user loads the schemas of this version. The project tests this only with a small model. |
| Power flow | The two modules read this version. All tests of the project use CGMES 3.0. |
| Structure of the grid and diagrams | They expect the names of CGMES 3.0. |
| Rules | ENTSO-E supplies the SHACL rules for CGMES 3.0. Own rules are possible. |
| Conversion from and to CGMES 3.0 | A [command](design/conversion.md#command) converts bus-branch grids in both directions, with a [description of all assumptions](../../components/converter/conversion-rules.md). The import and the export do not use it at this time. |

The project owner needs to receive and send this version, and prefers a separate converter to a full support in the server. See the [concept](studies/frames-and-conversion.md#steps-for-the-converter).

## Milestones

| Milestone | Result |
|---|---|
| M1 | A store for network models with versions, change sets, SPARQL and SHACL |
| M2 | Roles, approval and secure operation |
| M3 | Power system projects and future models |
| M4 | Frames, boundaries and model changes |
| M5 | Workspaces and branches |
| M6 | Topology and operating cases |
| M7 | Web interface |
| M8 | Integration, extension and large models |
| M9 | Graphical editor |

## M1: Versioned model store

Goal: A client can import, change, query, check and export network models, and each version stays available.

Almost all functions of M1 operate. These parts are open:

- the combination of two change sets into one (NP-55)
- statuses that an operator can configure (NP-53)
- the export of one change set by its identifier (IF-25)
- a free name for an import (IF-29), and its start and end time in the log (IF-6)
- a validation as a step of the export (MV-30), and a filter for the results of a validation (MV-43)
- a machine-readable description of the interfaces (NF-53, NF-76)
- one query for all logs (MV-9), and the earlier identifiers of an object (MV-49)
- a protection of the published rules against changes, with a function to copy them (MV-41)
- the export of a search result in CIMXML (IF-64)

| Area | What cimnemom does | NMM requirements (IDs) |
|---|---|---|
| Working data | It stores the data of each authority, profile and scenario time as a separate unit. It keeps official data apart from test data. | S: MV-1, NP-2, NP-4 |
| Boundary | It handles a boundary as working data, with the same history and functions. | S: NP-19, NP-20 |
| Versions | It adds a new version for each change. It never changes an old version. A client can read the state before or after each change set. | S: NP-10, NP-12, NP-14, NP-44 |
| History | It lists the changes of each version. It can find the version for a given date. It can go back to the previous version with a new version. | B5: NP-43, NP-45. B3: NP-11, NP-15, NP-16 |
| Network data | It keeps all CGMES data. This includes transformers, tap changer tables, ratings, short-circuit data and dynamic data. It accepts node-breaker and bus-branch data in one model. | S: MV-10, MV-11, MV-12, MV-13, MV-18, MV-20, MV-27. B5: MV-19 |
| Identifiers | It keeps the identifier of each object from import to export. A change of a property does not change the identifier. | S: MV-45, MV-55, IF-3 |
| Import | It reads full models and difference models in CIMXML. It reads one archive with all files, or one archive for each file. It records each import as a change set. | S: IF-1, IF-2, IF-5, IF-66. B5: MV-63. B3: IF-29 |
| Other profiles | It accepts each CIM profile after the user supplies its schema. Unknown properties stay as text, with a log entry. It can add classes and properties without a change of the store. | S: IF-36, IF-48. B5: IF-46, IF-68. B3: IF-69 |
| Export | It writes each version as a full model. It writes the difference between two versions as a difference model. It uses the same archive types as the import. | S: IF-15, IF-16, IF-22, IF-23, IF-24, IF-25, IF-67 |
| Change sets | It stores change sets with their status, author, dates and comment. It can calculate a change set from two full models. | S: NP-50, NP-52, NP-53, NP-82, WS-32. B5: NP-54. B3: NP-55 |
| Assembled models | It combines versions of working data into one context for queries. It keeps the source of each object. | S: WS-21. B5: NP-3. B3: NP-41, WS-17 |
| SPARQL and API | It answers SPARQL queries on each version and on each assembled model. All functions of M1 are available through documented HTTP interfaces. | S: IF-44, IF-49, IF-60, NF-53, NF-76. B5: IF-26, IF-27, IF-64 |
| SHACL rules | It checks data at import or on request. It uses the published CGMES rules and rules from the user. A user can disable a rule. | S: MV-28, MV-29, MV-31, MV-32, MV-38, MV-40, SEC-32. B5: MV-33 |
| SHACL reports | It gives a report with the rule, the object and the severity. The client selects if an import stops when the data has errors. | B5: IF-35. B3: MV-30, MV-37, MV-39, MV-41, MV-42, MV-43, IF-59, NP-22 |
| Audit trail | It records who changed working data, when, and with which change set. It records each import and export with its result. | S: NP-8, IF-6. B5: MV-9, MV-49, NP-9 |
| Language | It accepts the characters of all European languages. All documents and messages are in English. | S: NF-58, NF-59, NF-60 |

## M2: Roles, approval and secure operation

Goal: An organization can operate cimnemom safely, and only authorized persons can change official data.

[Login, sessions, roles and permissions](design/login.md) operate. [Reviews](design/reviews.md) operate with four statuses. An operator cannot configure other statuses or steps, and the server sends no messages about a review. These are open parts of M2. The change to a second instance (SEC-16) has no procedure and no test. The redundancy of the database (MV-2) is a task of the operator. Failed logins are only in the log of Keycloak (SEC-10). An import examines the format of a file, but nothing searches for viruses (SEC-30). There are limits for the [size](design/operation.md#limits-for-requests) and for [requests at the same time](design/operation.md#queries-at-the-same-time), but not for their number in a period (NF-68). The [security log](design/security-log.md), and [backup and restore](design/operation.md#backup) operate. The [encrypted access](design/operation.md#encrypted-access), the parts lists and the [weekly test for vulnerabilities](design/operation.md#known-vulnerabilities) also operate.

| Area | What cimnemom does | NMM requirements (IDs) |
|---|---|---|
| Roles | It gives each role only the necessary permissions. It applies the same permissions to the user interface, SPARQL and all other interfaces. | S: MV-7, IF-50, SEC-1, SEC-3, SEC-4, SEC-26. B5: MV-8, NP-5 |
| Login | It identifies each user and each program. The preferred solution is the identity service of the organization. That service controls passwords and login attempts. | S: SEC-5, SEC-18, SEC-19, SEC-20, SEC-21. B5: NF-45. B3: NF-46 |
| Sessions | It ends a session after logout or after a period without activity. It shows a configurable notice at login. | S: SEC-6, SEC-7, SEC-8, SEC-28 |
| Approval | It changes official data only with an approved change set or project. It supports configurable steps for the work. | S: NP-6, NP-7. B5: MV-6. B3: IF-56 |
| Security log | It records security events and sends them to an external log system. | S: SEC-9, SEC-10, SEC-11. B3: NF-22, NF-24 |
| Protection | It uses encrypted connections and only the necessary ports. It checks input for dangerous content. Error messages do not show internal data. | S: SEC-2, SEC-14, SEC-27, SEC-29, SEC-30, SEC-33. B3: NF-68 |
| Backup and recovery | It supports backup, restore and a second instance. An error in one request does not stop other requests. | S: MV-2, SEC-16, SEC-17. B5: NF-84. B3: NF-49 |
| Installation and documents | The project supplies a parts list, the default configuration and the manuals. One installation is possible for each environment. | S: SEC-12, SEC-13, SEC-15, NF-25, NF-47. B5: NF-43 |

## M3: Power system projects and future models

Goal: A planner can describe future changes as projects and get the network model for a future date.

[Projects](design/projects.md) operate, as decided in [ADR 27](adr/0027-keep-each-project-in-a-branch.md). These parts are open: attached files, alternatives, the division of a project, different views of a project, and a search in the text of projects. A selection of projects uses the date and the status, but no other property (NP-48). A managed list of types (NP-51), versions of a project (NP-76), an archive (NP-81) and the CIM form of a project (NP-59) are also open.

| Area | What cimnemom does | NMM requirements (IDs) |
|---|---|---|
| Projects | It stores a power system project (PSP) as change sets with dates and properties. Users can create, change and delete projects. After a project is part of the working data, nobody can change the project. | S: NP-62, NP-79, WS-30 |
| Relations | It stores groups of projects and the time relations between them. | S: NP-64, NP-65 |
| Future models | It builds a model from selected parts and projects. It can also select the projects by date or by property. | S: NP-46, NP-47, NP-48, WS-18, WS-20. B5: WS-19 |
| Types and versions | It supports types, versions, views and the division of a project. | B5: NP-51, NP-63, NP-69, NP-76. B3: IF-28 |
| Conflicts | It finds conflicts between projects when a date or a relation changes. It can check the resulting model. | B5: NP-67. B3: NP-68 |
| Additional project data | It supports alternatives, attached files, search and an archive. It follows the CIM standard for projects when that standard is available. | B5: NF-35. B3: NP-59, NP-60, NP-61, NP-80. B1: NP-81 |


## M4: Frames, boundaries and model changes

Goal: Model authorities can divide a network model into frames and change their parts independently.

These parts operate: [boundaries](design/contexts.md), new objects with permanent identifiers, and a [warning before a change breaks a link](design/web-interface-editing.md). A user can test names with own SHACL rules. All other parts are open. The concept for [network equivalents](studies/network-equivalents.md) describes edge models. The service can [move](design/moves.md) objects and substations to a different model, but the page for it is open. Areas with own permissions inside an authority are [not planned](studies/move-between-models.md#statements-of-the-project-owner). The web interface makes a UUID for each new object, but the server also accepts other identifiers (MV-3). A new line from an empty form gets no terminals, but a copy gets them (NF-91). Nothing keeps the limits at the two ends equal (MV-56).

| Area | What cimnemom does | NMM requirements (IDs) |
|---|---|---|
| Frames | It stores frames, boundaries and their relations. A frame can contain other frames. | S: NP-1, NP-34, NP-36 |
| Boundary points | It accepts a boundary point at each connectivity node, also in a substation. | S: NP-24 |
| Model specifications | It describes which frames, boundaries and parts make a target model. It can exchange these descriptions. | S: NP-26, NP-37, NP-38. B5: NP-39. B3: NP-27, NP-29 |
| Edge models | It can replace working data with a simplified edge model, and the opposite. | S: NP-23, NP-40 |
| Move objects | It moves objects from one authority to another. It records the move as related change sets. | S: NP-21 |
| Create and change objects | It gives each new object a permanent identifier. It creates the necessary terminals and nodes. It keeps the limits at the two ends of a line equal. | S: MV-3, MV-56, NF-91. B5: MV-4, MV-5 |
| Safe changes | It gives a warning before a change breaks a reference. It can check names against a pattern. | B5: MV-54, MV-57. B3: MV-62 |
| Object registry | It gives other systems an interface to find objects and their other names. The [lists of external names](design/external-names.md) operate. | S: MV-53 |

## M5: Workspaces and branches

Goal: Many users can prepare changes at the same time without an effect on shared data.

[Branches and temporary branches](design/versions.md) operate as work areas. A user can update them from their parent and solve conflicts. The page "Compare" compares any two of them. These parts are open: rules for a view (WS-60), shared temporary branches (WS-11), and a summary of a work area (WS-13). The complete trail of a work area and its export are also open (WS-15, WS-55, WS-56).

| Area | What cimnemom does | NMM requirements (IDs) |
|---|---|---|
| Workspaces | It gives each user one or more separate work areas. Data becomes shared only after a commit. | S: WS-1, WS-4, WS-7, WS-12. B5: WS-5 |
| Content | A workspace can contain many models, old versions, projects and change sets. A user can assemble models in it. | S: WS-16, WS-29, WS-62 |
| Changes | It records the changes in a workspace as a change set or a project. | S: WS-53 |
| Comparison and conflicts | It compares two workspaces. It updates a workspace with new shared data and shows conflicts. | S: WS-6, WS-10 |
| Views | It applies rules that make a view of a model, for example without the distribution network. | S: WS-60 |
| Branches | It can make a branch from a version, move it to a newer version and combine it again. | B5: NP-18, WS-74. B3: NP-17 |
| Workspace history | It records how a workspace got its current content. The audit trail refers to the model versions. | S: WS-14. B5: WS-33, WS-34. B3: WS-15. B1: WS-55, WS-56 |
| Shared work and summaries | Users can share a workspace and get a summary of its content. | B3: WS-11, WS-13 |

## M6: Topology and operating cases

Goal: A user can prepare the input for power system studies from a stored model.

The [studies](requirements/studies.md) operate. The [power flow](design/power-flow.md) also calculates the electrical nodes, but there is no function that calculates only these nodes. The bus-branch export, the data from time series and the cases are open. For the time series, the project owner agreed to a [concept](studies/time-series.md) with ten [steps](studies/time-series.md#steps). The first five need no database.

The project owner also wants a function that generates a missing TP from EQ and SSH, if possible as a part of OpenCGMES. Before a design, we look at existing open-source code: the class `TopologyExport` of PowSyBl, and the topology processor of Sparlectra.

| Area | What cimnemom does | NMM requirements (IDs) |
|---|---|---|
| Topology | It calculates the electrical nodes from the switch positions. It supplies the result to clients that show it. It generates a missing TP. | S: MV-34, WS-50 |
| Bus-branch export | It combines the ratings of components in series, for example with the lowest rating. | S: MV-23 |
| Data with times | It makes the data for each time from time series, for example planned generation, outages and switch positions. A user can edit the mapping and see what it covers. | S: WS-23, WS-24 |
| Power flow | [Modules](adr/0028-connect-calculation-modules-through-http.md) calculate it, also with outages. The first one uses PowSyBl, and an optional second one uses [Sparlectra](adr/0030-calculate-with-sparlectra-in-a-second-module.md). cimnemom supplies the case and stores the result. | S: MV-15, MV-35, MV-44, WS-51. B5: MV-14, MV-26 |
| Cases | It stores cases, finds them again and combines them with network models for export. | S: WS-25, WS-26, WS-27 |

## M7: Web interface

Goal: A user without SPARQL knowledge can find, read and change model data in a browser.

Steps W1 to W7 are complete, with the limits in the table of the steps. These parts are open:

- views that an administrator adds (IF-53), and a page that shows and controls the interfaces (WS-73)
- searches that a user saves (WS-37). A search with a pattern operates
- changes in a diagram (WS-59)
- values in per unit in tables and forms (MV-70). The base power has no effect on calculations and exports (MV-16)
- settings for the parts and the values that a copy contains (MV-60, MV-66)
- changes for all objects of one region or one substation (WS-58)
- a mark for a test system (NF-89)

See the [steps](#steps-of-the-web-interface) and the [requirements](requirements/web-interface.md).

The web interface shows trees, tables, text, diagrams and maps. It makes diagrams from the data of the grid. The graphical editor follows with M9.

| Area | What cimnemom does | NMM requirements (IDs) |
|---|---|---|
| Search and navigation | It finds objects by text, property or query. It shows all objects, also incorrect objects. | S: WS-37, WS-66. B5: WS-72. B1: WS-63 |
| Reports | It shows check results with links to the objects. It shows changes in tables and projects on a time line. | S: WS-65. B5: WS-59. B3: WS-52 |
| Values | It shows values in physical units and in per unit. It uses one configurable base power. | S: MV-16, MV-70 |
| Tables | It supports copy, paste and changes of many objects. It exchanges tables with CSV files. | B5: MV-58, MV-61, MV-65, MV-71, WS-54. B3: MV-60, MV-66, WS-58. B1: WS-68 |
| General behavior | It shows local time, long names and the progress of long tasks. It keeps user settings after an upgrade. | S: MV-73, NF-51, NF-81, NF-83. B1: WS-57 |
| Diagrams | It makes diagrams of a grid or of substations. It draws symbols, colors for voltages, and the results of a calculation. A user cannot change the list of the colors (a part of WS-70). | S: MV-64, WS-38, WS-39, WS-70. B5: MV-75. B3: WS-44 |
| Quality of use | It responds quickly, gives clear messages and includes help. It works with different screen sizes and after a network interruption. | B5: NF-3, NF-50, NF-52, NF-54, NF-55, NF-57, NF-82, NF-88. B3: NF-56, NF-89 |
| Extensions | An administrator can control interface functions and add new views. | B5: IF-53, WS-73 |

### Steps of the web interface

The web interface does not wait for the milestones before M7. It grows in steps, and each step is usable alone. A step starts with its requirements.

The sequence has three rules. A step first uses functions that the server already has. A user must find and understand data before the user changes it. Functions for more than one role wait for the login of M2.

| Step | What a user can do | What the server does not have |
|---|---|---|
| W1: Find data | Import and export files. Load and unload branches. Find an object by its name, type or identifier. Read its values with names, units and descriptions from the schema. Follow its links in the two directions, also in an old version. | Search in many large grids at the same time |
| W2: Edit and save | Change, create and delete objects in forms that the schema supplies. See all changes before "Save", and undo them. See a warning if a change breaks a link. Solve conflicts. | The values of the two sides in the report of a conflict |
| W3: Check | Start a check before "Save" or at any time. Go from a result to the object. Select rules and export the report. | – |
| W4: Studies and administration | Make, compare and delete studies. Decide about the profiles. Manage schemas and rules. | The progress of long tasks |
| W5: Review and approval | Save changes into a branch. Compare the old values with the new values. Propose, comment, approve or reject the changes. | – |
| W6: Many objects | Change many objects in one table. Copy, paste, and exchange tables with CSV files. | – |
| W7: Diagrams and maps | See objects on a diagram or a map from the DL and GL profiles, without an editor. Make diagrams from the grid, and see voltages, loadings and flows. Add a local background to the map. | – |

The pages for [projects](design/projects.md#pages-of-the-projects) and for the [power flow](design/web-interface-data.md#page-for-calculations) operate also. Views for frames follow with M4.

## M8: Integration, extension and large models

Goal: cimnemom operates as the central model source for many systems and for European network models.

These parts operate: [messages about changes](design/contexts.md#messages-about-changes), the [record of receivers](design/model-exchange.md#receivers-of-exports), the [interface for modules](design/power-flow.md#interface-of-a-module), and measurements for operators. All other parts are open. Single [measurements of the speed](arc42/10-quality.md) exist, but no test uses 30 users or models of the ENTSO-E size.

| Area | What cimnemom does | NMM requirements (IDs) |
|---|---|---|
| Integration | It exchanges data as specified in the IEC TC57 standards, with web services and messages. | S: NF-77. B5: NF-72, NF-74, NF-78. B3: NF-75. B1: NF-23 |
| Extension | A user can add services and scripts without a change of the cimnemom code. Each module tells with a data contract which schemas it needs. | S: IF-45. B5: IF-51, IF-52, IF-54, IF-61, IF-63. B3: IF-55, WS-9 |
| Record of exchanges | It records which system received which model version. | B5: WS-67 |
| Size | It stores and handles network models of the size of the ENTSO-E area. It keeps the versions of ten years. | S: NF-2. B5: NF-1, NF-63 |
| Speed | It keeps its speed with 30 users. The project measures import, comparison, checks and export with real models. | S: NF-62. B5: NF-4, NF-5, NF-85, NF-86, NF-87 |
| Operation | It supplies measurements for operators. Maintenance has a small effect on users. | B3: NF-39, NF-40, NF-41, NF-42, NF-44 |
| Upgrades | A new release keeps the data, the settings and the interfaces. A migration script converts the models and the schemas of a dataset to a new CIM version. See [ADR 12](adr/0012-keep-the-schemas-in-the-datasets.md). | S: NF-61, NF-71, NF-79, NF-80, NF-90. B5: IF-47 |
| Conformity | It passes the ENTSO-E conformity tests that apply to its functions. | S: MV-25 |

## M9: Graphical editor

Goal: A user can change the grid and its diagrams in a drawing.

The editor is a module of cimnemom. It uses the same diagrams, forms, temporary branches and permissions as the web interface.

| Area | What cimnemom does | NMM requirements (IDs) |
|---|---|---|
| Graphical editing | It lets a user place, connect and move objects in a diagram. It stores the diagram as DL data. | S: MV-67, MV-74, WS-46, WS-71. B5: MV-59, MV-72, WS-40, WS-42, WS-47, WS-48. B3: MV-68, MV-69, WS-41, WS-43, WS-69. B1: WS-45 |

### Events and faster queries

The project owner added these functions. They are not in the requirements list. Clients get [messages about changes](design/contexts.md#messages-about-changes) of a context. After a message, many clients can send the same query. Then the store [shares the result](design/sparql-access.md#shared-results) and uses [recent queries](design/sparql-access.md#recent-queries) again.

The web interface shows a notice, or it reloads the view automatically.

## Probably out of scope or a task for a different tool

These requirements are not in a milestone. Some of them are mandatory in the list. Thus cimnemom alone does not fulfill the full list. The project owner must make the decision for each group.

| Area | Reason and possible solution | NMM requirements (IDs) |
|---|---|---|
| Local work without a server | cimnemom is a server. A user can start a local instance, but there is no plan for automatic synchronization. | B3: WS-2, WS-3 |
| Services of a supplier: security | These requirements apply to a company and its processes. An open project can only publish its development rules, test results and security reports. | S: SEC-22, SEC-23, SEC-24, SEC-25, SEC-31 |
| Services of a supplier: support | A company that operates or sells cimnemom can supply incident management, service reports and training. | S: NF-6, NF-18, NF-26, NF-65. B5: NF-7, NF-8, NF-10, NF-16, NF-27, NF-48. B3: NF-11, NF-12, NF-13, NF-15, NF-17, NF-19, NF-33, NF-36. B1: NF-14, NF-20, NF-21, NF-32 |
| Services of a supplier: tests and plans | The project can publish its plan, its test method and a recommended computer configuration. Acceptance tests are a task for the supplier. | B3: NF-28, NF-29, NF-30, NF-31, NF-34 |

## Assumptions of the requirements list

The list contains two assumptions. They have no priority.

| Assumption | Effect on cimnemom | NMM requirements (IDs) |
|---|---|---|
| Users have access to all functions through a workspace interface. | cimnemom supplies its functions through SPARQL and HTTP first. Temporary branches and the [web interface](#m7-web-interface) now give access to most of them. | ASM-1 |
| The core product covers all requirements with priority S. | The milestones include most of these requirements. The section about the scope lists the exceptions. | ASM-2 |

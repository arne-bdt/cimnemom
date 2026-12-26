# Review List

This list contains decisions that an agent made without a person. A person can examine and change each of them.
Add new rows at the end. After the review, move the row to the [archive](review-archive.md).

## Decisions

| Number | Date | Decision | Reason | Where |
|---|---|---|---|---|
| R217 | 2026-12-26 | You decided: the restructuring of the server comes before new functions of the web interface. The older decisions are in an archive. | You approved all proposals of the review. | [Archive](review-archive.md) |
| R218 | 2026-12-26 | The module `nmm` has 12 packages in layers. A test permits only the listed dependencies. Many classes are now public, because Java has no visibility between packages. | One package with 63 files showed no structure. | [Building blocks](arc42/05-building-blocks.md) |
| R219 | 2026-12-26 | Each function that is not from the Spring framework must tell its right. Before, this test applied only to one package. | A class in a new package had no protection. The tests found this before the change was complete. | `RightsInterceptor` |
| R220 | 2026-12-26 | The context calculation completes the register in one step with a name of its own. It writes only if an import stopped between its commit and the register. | Reading a context wrote data at a location that a reader of the code did not expect. | `ContextResolution` |
| R221 | 2026-12-26 | The designs of the web interface are in five files. The README links to a guide for operators and a guide for clients. | The files were too long to find information. | [Web interface](design/web-interface.md) |
| R222 | 2026-12-26 | You decided: the menu entry has the name "Data", and each property shows the keyword of its profile. The list of the types contains all concrete classes. | You asked for these changes after the first draft. | [Pages with data](design/web-interface-data.md) |
| R223 | 2026-12-26 | The grid structure is a package with its own contract. It is a second view on the page "Data". Without regions, it still shows the substations and lines. | It depends on CGMES 3.0, but the other pages must operate with each schema. | [Grid structure](design/web-interface-data.md#grid-structure) |
| R224 | 2026-12-26 | The filter for a profile also finds the classes that the profile only describes, for example a breaker in SSH. | SSH and TP create only a small number of objects. A strict filter finds nearly nothing. | `allTypes` |
| R225 | 2026-12-26 | The pages contain a list of usual properties. It decides only the first columns, the preview and the path. | The schemas do not tell which properties are important. | `src/ui/lib/keys.js` |
| R226 | 2026-12-26 | Tables use one prefix for a complete column, for example mS. A form always uses the unit of the schema. | Different prefixes in one column are difficult to compare. In a form, the user enters the stored value. | [Units](design/web-interface-names.md#units-and-numbers) |
| R227 | 2026-12-26 | The first page shows the work of the user, the problems and the grids. The table with the models has its own menu entry. | The table answers a question of data managers, and not of planners. | [Start page](design/web-interface-data.md#start-page) |
| R228 | 2026-12-26 | The demo contains two calculated diagrams and three example rules, but no map. | ReliCapGrid has no locations. Invented locations look like facts. | `src/demo` |
| R229 | 2026-12-26 | You decided: the forms have one group for each profile. The heading shows the number of changed values and stays visible. | You asked for this. It helps users to find their way in a long form. | [Form](design/web-interface-editing.md#form) |
| R230 | 2026-12-26 | You decided: an external module calculates the power flow, and the graphical editor is a module of cimnemom. | This answers Q3. | [Roadmap](roadmap.md) |
| R231 | 2026-12-26 | A model administrator marks a dataset as official. All other datasets are test data or scenarios. | This answers Q13. A wrong mark can only be too careful. | `dsn~official-data~1` |
| R232 | 2026-12-26 | A user confirms the notice one time for each session and each text. The operator selects the period for the end of a session. | The NMM list needs the two functions. | `dsn~login-notice~1`, `dsn~login-session~2` |
| R233 | 2026-12-26 | You decided: a project is a branch with a target date. ADR 27 contains the proposal for the details, and nobody implemented it. | You want to see the concept first. | [ADR 27](adr/0027-keep-each-project-in-a-branch.md) |
| R234 | 2026-12-26 | You accepted ADR 27. A person merges a project. Findings only warn until the merge. Stages are a group with one date for each project. The agent wrote and approved the requirements and the design. | You answered "3x yes". | [Projects](design/projects.md) |
| R235 | 2026-12-26 | An update puts the changes of a project after the newest commit of its parent. The branch then moves there. | The store keeps only the own changes of each project. A disadvantage is that the history of the branch then contains the commits of the parent. | `dsn~project-update~1` |
| R236 | 2026-12-26 | A newer model in the parent stops the merge of a project. All other findings except conflicts only warn. | Without this limit, the newest model does not contain the project, and nobody sees it. | `dsn~project-update~1` |
| R237 | 2026-12-26 | The future grid is a temporary branch that a user asks for. It is not a parameter of each request, as the first draft of the ADR said. | All functions operate on it without a change. | `dsn~future-grid~1` |
| R238 | 2026-12-26 | The service does not apply rule sets to the future grids in the background. | Each validation of a large grid needs much time. The user can start it on the page of the grid. | [ADR 27](adr/0027-keep-each-project-in-a-branch.md) |
| R239 | 2026-12-26 | If an update needs no decision, the agreement also applies to the new version. | The project itself did not change. If not, each import needs a new agreement for all projects. | `dsn~project-update~1` |
| R240 | 2026-12-26 | The glossary has the new terms "project", "finding" and "future grid". | The approved concept uses them. | [Glossary](glossary.md) |
| R241 | 2026-12-26 | The demo contains three example projects. Two of them change the same name. | A user sees a conflict immediately. The changes are only examples. | `src/demo/projects.sh` |
| R242 | 2026-12-26 | The service applies rule sets to the grids of the future. This replaces R238. It examines agreed and planned projects together. | You agreed to complete M3. Planners must see a problem before the agreement. | `dsn~project-rules~1` |
| R243 | 2026-12-26 | A new SSH starts no validation of the future grids. | It arrives every 15 minutes, and it does not describe the grid of a later year. | `dsn~project-rules~1` |
| R244 | 2026-12-26 | A complete model in a project is a list of changes. An update removes the model and keeps the changes. | Otherwise it hides all later changes of the parent and of other projects. | `dsn~project-complete-models~1` |
| R245 | 2026-12-26 | Calculation modules are programs of their own and use HTTP. You can operate more than one module, and each calculation gets its own temporary branch. | You asked for PowSyBl, Sparlectra and other modules at the same time. They use different languages. | [ADR 28](adr/0028-connect-calculation-modules-through-http.md) |
| R246 | 2026-12-26 | The PowSyBl module keeps the queries of PowSyBl. | Our own queries save less than one second of approximately 6 s, and each new version can change them. | [ADR 28](adr/0028-connect-calculation-modules-through-http.md) |
| R247 | 2026-12-26 | A result of a calculation is working data, and not an exchanged model. | Its inputs can contain changes that nobody exported. An export then gives the identifiers. | `dsn~working-data-links~1` |
| R248 | 2026-12-26 | The module does not send the injections for slack nodes. | PowSyBl cannot read them again in a node-breaker grid. | `dsn~powsybl-results~2` |
| R249 | 2026-12-26 | The PowSyBl module keeps a network in memory and reads only new SSH values. Other changes give a new network. | Users expect the result almost immediately. The import of a large grid needs 5 s to 11 s, and this update less than 1 s. | `req~powsybl-update~1`, `dsn~powsybl-updates~2` |
| R250 | 2026-12-26 | PowSyBl keeps its library KLU. | CSparseJ was slower with the matrix of a real grid, and the matrix calculations are only 16% of a power flow. | [ADR 28](adr/0028-connect-calculation-modules-through-http.md) |
| R251 | 2026-12-26 | The identifiers of SV objects from PowSyBl depend on the terminal or the node, and not on chance. | Only the values change between two results. The services then need half of the time for a new result. | `dsn~powsybl-results~2` |
| R252 | 2026-12-26 | The store keeps the received blobs and does not make them again. | The two services use the same format. This was the largest part of the time for a commit. | `dsn~changes-transfer~2` |
| R253 | 2026-12-26 | The queries of PowSyBl stay the same, and the union continues to examine equal statements. | Other queries save only 4%, and without the examination there are too many rows. | [ADR 28](adr/0028-connect-calculation-modules-through-http.md) |
| R254 | 2026-12-26 | The first part of the calculation service is available: PowSyBl as a container, one time for each calculation, and a page with the parameters. | You asked for coexisting modules and a dialogue for the parameters. | `dsn~calculations~1`, `dsn~calculation-module-interface~1` |
| R255 | 2026-12-26 | Each module describes its parameters, and the page makes its form from this description. | A new module needs no change of the web interface. | `dsn~calculation-modules~1`, `dsn~ui-calculation~1` |
| R256 | 2026-12-26 | A module gets a key for one calculation, and not the login of the user. | An error in a module must not give access to other data. | `dsn~calculation-keys~1` |
| R257 | 2026-12-26 | A calculation needs the right EDIT, and only its author sees it. | It makes a branch, and it writes data with the permissions of the author. | `dsn~calculation-interface~1` |
| R258 | 2026-12-26 | A calculation without a solution stores no result. | Its values are not correct, and a user can think that they are. | `dsn~powsybl-networks~1` |
| R259 | 2026-12-26 | The module finds a boundary with the name of its graph. | PowSyBl did not find the boundaries of ReliCapGrid, because their headers use DCAT. It then calculated grids without a connection and showed no error. | `dsn~powsybl-queries~2` |
| R260 | 2026-12-26 | The last module and its parameters are a setting of the user. There is no default for each dataset. | This is sufficient for one module. An administrator can already select a default for all users. | `dsn~user-settings~3` |
| R261 | 2026-12-26 | The image of the PowSyBl module uses Alpine Linux, although its matrix library was built for a different C library. | The library uses only 25 usual functions of C, and a container test calculates a real grid. An image with Ubuntu had known vulnerabilities. | `dsn~container-images~1` |

## Questions

| Number | Date | Question | What the agent did until there is an answer |
|---|---|---|---|
| Q2 | 2026-12-23 | Can the GitHub token get write permission for pull requests and Actions? | The agent merges branches after CI passes. |
| Q7 | 2026-12-23 | Must the server store an effective time in addition to the commit time? | The scenario time is a part of the key of working data. The parameter `asOf` selects the time of the commit. There is no third time. |
| Q9 | 2026-12-23 | Can you examine the six prepared branches for OpenCGMES and make the pull requests? They contain Jena 6.4, the header `dcat:Dataset`, functions for headers, DX-PROF, and two corrections. | The branches are on your fork. The texts are in your local folder `resources/external_repositories/`. cimnemom uses its own build until there is a release. |
| Q10 | 2026-12-23 | The ENTSO-E documents disagree about the sign of `ControlArea.netInterchange`. Which sign must the book explain? | The book does not contain this property. |
| Q11 | 2026-12-23 | Can the agent report two errors to Comunica and one to shacl-engine? Comunica repeats rows with `FROM` and `CONSTRUCT`. shacl-engine ignores subclasses that are only in the data. | The examples avoid these cases. |
| Q14 | 2026-12-24 | Must GitHub publish the container images, and under which names? The store can become an artefact with its own name. | The images are `cimnemom-store` and `cimnemom-nmm`. Each user builds them. |
| Q15 | 2026-12-24 | Is the scheme `cgmes:` in the graph names correct for you? It is short, but it is not a registered scheme. | The services and the book use it. |
| Q16 | 2026-12-24 | Do you need files for Kubernetes, for example a Helm chart? | The project contains only a Compose file. |
| Q17 | 2026-12-24 | Do you want to report the unusual values in ReliCapGrid to ENTSO-E? One boundary point has a different mRID. One border has the same country code on both sides. 90 lines have a length of 0.01 km. Some short-time limits are lower than the permanent limits. | The book names them and explains how to find them. |
| Q18 | 2026-12-24 | Is the reference to ENTSO-E as the source of the data sufficient? | It is on the start page, on the page about the data, in the data files and below each example. |
| Q21 | 2026-12-24 | Must a schema with a new version enter a dataset before a migration exists, if models use the old version? | The service rejects it. A new dataset can use the new version. |
| Q24 | 2026-12-24 | In which form does the master data contain the headers of time series: a profile of its own, or properties in EQ? Which database supplies the values, and with which interface? | The server can omit a profile in a scenario. A client can replace each header with an update. There is no module for time series. |
| Q25 | 2026-12-24 | A scenario and its source can export the same authority, profile and time with the same version number and different content. Must a scenario use a different numbering? | Each dataset counts its versions separately. The identifiers are always different. |

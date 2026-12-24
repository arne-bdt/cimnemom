# Review List

This list contains decisions that an agent made without a person. A person can examine and change each of them.
Add new rows at the end. Remove a row after the review.

## Decisions

| Number | Date | Decision | Reason | Where |
|---|---|---|---|---|
| R1 | 2026-12-23 | ADRs 1, 2 and 5 are accepted. | The user does not want to accept ADRs. | [Decisions](arc42/09-decisions.md) |
| R2 | 2026-12-23 | An agent can accept ADRs. It can approve items only when the user permits it. | The user permitted the approval of items for the work until 2026-12-24, 08:30. | `AGENTS.md`, rule 3 |
| R3 | 2026-12-23 | One Maven project contains all Java code. Its output is in `dist/`, and not in `target/`. | The documentation tools read all files in `src/` and `tests/`. | `pom.xml` |
| R4 | 2026-12-23 | The endpoint client treats a redirect as an error. | A redirect can send the data of the reader to a different address. | `src/book/lib/endpoint-client.js` |
| R5 | 2026-12-23 | The comparison with Jena ignores a SHACL message if the example does not contain `sh:message`. | Each library has its own default messages. | `tests/book/jena/` |
| R6 | 2026-12-23 | CI runs on each push to each branch. The agent merges a branch into `main` without a pull request after CI passes. | The GitHub token cannot make pull requests. | `.github/workflows/` |
| R7 | 2026-12-23 | An agent wrote and approved the items for the server in `versions.md`, `model-exchange.md`, `sparql-access.md`, `validation.md` and `local-operation.md`. | The user permitted this until 2026-12-24, 08:30. | `docs/requirements/` |
| R8 | 2026-12-23 | The server keeps its states in memory and one RDF Patch file for each commit. | It is simple and quick for models with some millions of triples. | [ADR 6](adr/0006-store-versions-as-immutable-states-and-patches.md) |
| R9 | 2026-12-23 | The interface follows your version control drafts, with six differences. | The ADR contains the list and the reasons. | [ADR 7](adr/0007-use-the-sparql-protocols-with-version-control.md) |
| R10 | 2026-12-23 | A model part is one graph with the content and the header. The server calculates its name from the authority and the profiles. | Each version of a part gets the same graph name, and one query can use the two. | R27 replaces this decision. |
| R11 | 2026-12-23 | If a client changes only the content of a model, the server writes a new header. | One model identifier must identify one content. | `dsn~model-header-update~4` |
| R12 | 2026-12-23 | A query without graphs uses all graphs. An update without graphs changes only the default graph. | Queries become short, and an update cannot change a graph by accident. | R27 replaces this decision. |
| R13 | 2026-12-23 | The server has no login. It listens only on the local computer and rejects unknown web pages. | Roles are in milestone M2. | `docs/design/local-operation.md` |
| R14 | 2026-12-23 | The glossary has 14 new terms, for example commit, model part and state. | The new items need them. | [Glossary](glossary.md) |
| R15 | 2026-12-23 | The roadmap divides the NMM requirements into eight milestones and a list of topics for other tools. | The full list has 345 entries. | [Roadmap](roadmap.md) |
| R16 | 2026-12-23 | The book has 12 new pages. All grids in it are invented. | The rules do not permit project data in the book. | `src/book/` |
| R17 | 2026-12-23 | The SHACL table in the book has a new column with the severity. The item `req~book-run-shacl~2` is approved. | A reader must see the difference between a violation and a warning. | `docs/requirements/book-examples.md` |
| R18 | 2026-12-23 | The book uses newer versions of `vite` and `domutils` than VitePress and Comunica request. | The older versions have known security errors. | `package.json` |
| R19 | 2026-12-23 | A workflow can publish the book, but only a person can start it. | The user decides when the book becomes public. | `.github/workflows/pages.yml` |
| R20 | 2026-12-23 | A separate agent examined the server code. The author agent corrected all 13 numbered errors and most of the small ones. The changed items are approved with a new revision number. | Some errors lost data in a merge or an export without a message. | `docs/design/versions.md`, `docs/design/model-exchange.md` |
| R21 | 2026-12-23 | A merge can report a conflict after merges in two directions, also if only one side changed the value last. | The server cannot know which value is correct, and it must not lose a change. | `dsn~three-way-merge~3` |
| R22 | 2026-12-23 | A SHACL validation has the same time limit as a query. | One rule can otherwise use the computer without an end. | `req~validation-time-limit~1` |
| R23 | 2026-12-23 | An import can validate the new data. Only violations stop the import. The client must request the validation. | The NMM list lets the client select this. | `req~validate-import~1`, `req~disable-shape~1` |
| R24 | 2026-12-23 | A separate file records each import and export. An import stays successful if the server cannot write this file. | The commit is permanent before the server writes the entry. | `req~exchange-log~1` |
| R25 | 2026-12-23 | The separate agent examined the corrections also. The author agent corrected the new problems, for example incorrect conflicts in model headers. A random test with 2,991 merges found no incorrect result. | A merge must not lose a change. | `docs/design/versions.md`, `docs/design/model-exchange.md` |
| R26 | 2026-12-23 | The book has a new chapter about parallel plans and merges. Its grid is invented. | It explains why cimnemom keeps versions. | `src/book/parallel-plans.md` |
| R27 | 2026-12-24 | You requested named graphs. The default graph is now empty, and it is not the union of all graphs. A query must name its graphs. The names are `cgmes:model:EQ`, `cgmes:header:EQ` and `cgmes:schema:EQ`. | Each query shows from which profile its data comes. | [ADR 10](adr/0010-use-logical-names-for-graphs.md) |
| R28 | 2026-12-24 | A second grid in one dataset gets a name at the end, for example `cgmes:model:EQ:Belgovia`. The client gives it with the parameter `grid`. Without it, the import of a different authority is an error. | Your names do not contain the grid. An import must not replace the model of a different grid. | `dsn~logical-graph-names~5` |
| R29 | 2026-12-24 | The events are in PostgreSQL, with our own small list of events. Doltgres and event sourcing libraries are not used. | Doltgres merges rows and not graphs, and it is very new. The libraries have more functions than we need. | [ADR 8](adr/0008-keep-the-events-in-postgresql.md) |
| R30 | 2026-12-24 | There is no storage in files after this change, and no conversion of old data directories. | Nobody uses the old version for real data. One storage is easier to test than two. | [ADR 8](adr/0008-keep-the-events-in-postgresql.md) |
| R31 | 2026-12-24 | The store and the NMM service are two processes that communicate through HTTP. The NMM service is the only address for clients. | The store then has no code for CIM, and other projects can use it. | [ADR 9](adr/0009-separate-the-store-from-the-nmm-service.md) |
| R32 | 2026-12-24 | The two services exchange changes in our own binary format. All public interfaces keep the standard formats. | The binary form of RDF Patch in Jena rejected a value of 3 megabytes in a test. | `dsn~changes-transfer~1` |
| R33 | 2026-12-24 | An agent wrote and approved the items in `operation.md`, and the items `req~named-graphs~1`, `req~graph-names~1` and `req~standalone-store~1`. | They contain your request from 2026-12-24. | `docs/requirements/` |
| R34 | 2026-12-24 | The program contains the vocabularies of CGMES 3.0 from ENTSO-E. This answers Q8. | Their license is Apache 2.0. | R51 replaces this decision. |
| R35 | 2026-12-24 | Rule 9 in `AGENTS.md` now permits copies of ReliCapGrid models and ENTSO-E vocabularies. | You requested ReliCapGrid for the book. The licenses permit this with a reference to the source. | `AGENTS.md` |
| R36 | 2026-12-24 | The glossary has the new terms event, NMM service, snapshot, store and vocabulary. | The new items need them. | [Glossary](glossary.md) |
| R37 | 2026-12-24 | A separate agent examined the new services and found 13 errors. The author agent corrected all of them. Two corrections have no test of their own: a merge during a commit to the other branch, and the next try for a damaged dataset. | Some errors made a commit but told the client that it failed. | `docs/design/versions.md`, `docs/design/model-exchange.md` |
| R38 | 2026-12-24 | The book starts with five pages about CIM and CGMES. SHACL comes after SPARQL. The examples use the ReliCapGrid models Svedala, Belgovia and Jotunheim. | You requested this. Invented errors and plans are marked in the files and on the page about the data. | `src/book/`, `tools/book_data.py` |
| R39 | 2026-12-24 | The time limits of an example start after the sample data is loaded. The load has its own limit of 60 seconds. | Svedala has 5.5 megabytes. A slow network must not stop an example. | `req~book-time-limit~3`, `req~book-shacl-time-limit~2` |
| R40 | 2026-12-24 | The walk through the network uses only the substation Storfors. | The query for the full grid did not end in 60 seconds in the browser. | `src/book/` |
| R41 | 2026-12-24 | The book adds the class tree of the selected graphs to the shapes, and it merges the graphs of `FROM` itself. | The two browser libraries do not obey the standards in these points. | `src/book/lib/` |
| R42 | 2026-12-24 | The workflow "pages" runs after each push to `main`. The book is at <https://arne-bdt.github.io/cimnemom/>. | You permitted the publication and activated Pages. | `.github/workflows/pages.yml` |
| R43 | 2026-12-24 | Boundaries have the names `cgmes:boundary:EQ` and `cgmes:boundary-header:EQ`. This is your idea. The agent added the name for the header. | The ENTSO-E specification for boundaries says that the profile Equipment Boundary is deprecated since CGMES 3.0. New boundaries use Core Equipment. | `dsn~logical-graph-names~5`, [ADR 10](adr/0010-use-logical-names-for-graphs.md) |
| R44 | 2026-12-24 | The client tells with `boundary=true` that a file with the profile Core Equipment is a boundary. An agent wrote and approved `req~boundary-graph-names`. The glossary has the new term boundary. | The old header has no field for this. A grid can also contain boundary points, thus the content is not a proof. | `docs/requirements/model-exchange.md` |
| R45 | 2026-12-24 | The book has a new page about boundaries. | You requested this. | `src/book/boundaries.md` |
| R46 | 2026-12-24 | Common data has the names `cgmes:common:EQ` and `cgmes:common-header:EQ`. The parameter `kind` replaces the parameter `boundary` from R44. You answered Q19 with this. The glossary has the new term common data. | The file of the common data has the same profile as a grid, also in CGMES 3.0. | `dsn~logical-graph-names~5` |
| R47 | 2026-12-24 | cimnemom uses its own build of OpenCGMES. The library is in the directory `lib`, and its source is on your fork. | You requested this. A file in the repository operates in CI and in the container build without a login. GitHub Packages needs a login, and a build from the source makes each build slower. | `lib/README.md` |
| R48 | 2026-12-24 | An agent wrote and approved `req~header-forms`. The server keeps each header in its original form. | You requested the header `dcat:Dataset`. A conversion can lose data. | `dsn~header-forms~1` |
| R49 | 2026-12-24 | The times of a `dcat:Dataset` have the datatype `xsd:dateTimeStamp`. | The official SHACL rules need it. The disadvantage is that Jena does not compare it with `xsd:dateTime`. The book continues to use `xsd:dateTime`. | `dsn~header-forms~1` |
| R50 | 2026-12-24 | The keywords BD and CD select the names of the graphs. The parameter `kind` is more important than the keyword. The profiles for the network codes have short names. | The boundaries of ReliCapGrid have no profile in the header, but they have the keyword. | `dsn~logical-graph-names~5` |
| R51 | 2026-12-24 | The program contains no schema. The user supplies the RDFS files, and each dataset contains them with their versions. This replaces R34 and answers Q5. | You requested this. The dataset is the best location, because each commit then contains the schemas that describe its models. | [ADR 12](adr/0012-keep-the-schemas-in-the-datasets.md) |
| R52 | 2026-12-24 | An agent wrote and approved the items in `schemas.md` and `req~one-boundary-graph~1`. The glossary has the new terms data contract, migration, module, schema and union graph. | They contain your request. | `docs/requirements/schemas.md` |
| R53 | 2026-12-24 | The service rejects a model without a schema for its profile. Before, it accepted the model and kept its numbers as text. | A wrong datatype is an error that nobody sees. A different version of a profile is also an error. | `req~unknown-profile~1` |
| R54 | 2026-12-24 | The short name comes from the keyword in the RDFS file. Three rules for CGMES stay in the program. They are the keywords BD and CD, the ending BD of a short name, and EQ for boundaries without a profile. | The files do not tell these facts in a different way. | `dsn~logical-graph-names~5` |
| R55 | 2026-12-24 | `cgmes:boundary:EQ` is the union of all boundaries. A list of the graphs contains the union and not its parts. A new statement in the union is an error. | This is your idea. If the list contained the parts also, a query would find each statement two times. | `dsn~union-graphs~1` |
| R56 | 2026-12-24 | A boundary no longer needs the parameter `grid`. Its name comes from its header. | A client can import an archive with all boundaries, and queries do not contain the name. | `dsn~logical-graph-names~5` |
| R57 | 2026-12-24 | The tests contain the RDFS files of CGMES 3.0 and of the network codes, release 2.5.0. | You requested this. Release 2.5.0 is the newest release with the network codes. | `tests/nmm/resources/schemas/` |

## Questions

| Number | Date | Question | What the agent did until there is an answer |
|---|---|---|---|
| Q2 | 2026-12-23 | Can the GitHub token get write permission for pull requests and Actions? | The agent merges branches after CI passes. |
| Q3 | 2026-12-23 | Power flow and graphical editing are mandatory in the NMM list. Can cimnemom leave them to other tools? | The roadmap contains them as tasks for other tools. |
| Q4 | 2026-12-23 | Is an author name from the client sufficient until there is a login? | The server records the name and does not examine it. |
| Q6 | 2026-12-23 | Which statuses must a change set have? The NMM list gives examples, and the guide uses different ones. | Commits have no status. |
| Q7 | 2026-12-23 | Must the server store an effective time in addition to the commit time? | It stores only the commit time and the header. |
| Q9 | 2026-12-23 | Can you examine the four prepared branches for OpenCGMES and make the pull requests? They contain Jena 6.4, the header `dcat:Dataset` and two corrections. | The branches are on your fork. The texts are in your local folder `resources/external_repositories/`. cimnemom uses its own build until there is a release. |
| Q10 | 2026-12-23 | The ENTSO-E documents disagree about the sign of `ControlArea.netInterchange`. Which sign must the book explain? | The book does not contain this property. |
| Q11 | 2026-12-23 | Can the agent report two errors to Comunica and one to shacl-engine? Comunica repeats rows with `FROM` and `CONSTRUCT`. shacl-engine ignores subclasses that are only in the data. | The examples avoid these cases. |
| Q13 | 2026-12-24 | Is a separate dataset sufficient to keep test data apart from official data, or must the server know the type of a dataset? | Each dataset is separate, and the server does not know its type. |
| Q14 | 2026-12-24 | Must GitHub publish the container images, and under which names? The store can become an artefact with its own name. | The images are `cimnemom-store` and `cimnemom-nmm`. Each user builds them. |
| Q15 | 2026-12-24 | Is the scheme `cgmes:` in the graph names correct for you? It is short, but it is not a registered scheme. | The services and the book use it. |
| Q16 | 2026-12-24 | Do you need files for Kubernetes, for example a Helm chart? | The project contains only a Compose file. |
| Q17 | 2026-12-24 | Do you want to report the unusual values in ReliCapGrid to ENTSO-E? One boundary point has a different mRID. One border has the same country code on both sides. 90 lines have a length of 0.01 km. Some short-time limits are lower than the permanent limits. | The book names them and explains how to find them. |
| Q18 | 2026-12-24 | Is the reference to ENTSO-E as the source of the data sufficient? | It is on the start page, on the page about the data, in the data files and below each example. |
| Q20 | 2026-12-24 | If a dataset contains more than one grid, must `cgmes:model:EQ` also be the union of all grids? Queries for one grid would then need the name of the grid. | Only boundaries have a union. `cgmes:model:EQ` is the grid without a name. |
| Q21 | 2026-12-24 | Must a schema with a new version enter a dataset before a migration exists, if models use the old version? | The service rejects it. A new dataset can use the new version. |

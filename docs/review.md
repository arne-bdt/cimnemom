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
| R10 | 2026-12-23 | A model part is one graph with the content and the header. The server calculates its name from the authority and the profiles. | Each version of a part gets the same graph name, and one query can use the two. | `dsn~model-part-names~1` |
| R11 | 2026-12-23 | If a client changes only the content of a model, the server writes a new header. | One model identifier must identify one content. | `dsn~model-header-update~2` |
| R12 | 2026-12-23 | A query without graphs uses all graphs. An update without graphs changes only the default graph. | Queries become short, and an update cannot change a graph by accident. | `dsn~union-default-graph~1` |
| R13 | 2026-12-23 | The server has no login. It listens only on the local computer and rejects unknown web pages. | Roles are in milestone M2. | `docs/design/local-operation.md` |
| R14 | 2026-12-23 | The glossary has 14 new terms, for example commit, model part and state. | The new items need them. | [Glossary](glossary.md) |
| R15 | 2026-12-23 | The roadmap divides the NMM requirements into eight milestones and a list of topics for other tools. | The full list has 345 entries. | [Roadmap](roadmap.md) |
| R16 | 2026-12-23 | The book has 12 new pages. All grids in it are invented. | The rules do not permit project data in the book. | `src/book/` |
| R17 | 2026-12-23 | The SHACL table in the book has a new column with the severity. The item `req~book-run-shacl~2` is approved. | A reader must see the difference between a violation and a warning. | `docs/requirements/book-examples.md` |
| R18 | 2026-12-23 | The book uses newer versions of `vite` and `domutils` than VitePress and Comunica request. | The older versions have known security errors. | `package.json` |
| R19 | 2026-12-23 | A workflow can publish the book, but only a person can start it. | The user decides when the book becomes public. | `.github/workflows/pages.yml` |
| R20 | 2026-12-23 | A separate agent examined the server code. The author agent corrected all 13 numbered errors and most of the small ones. The changed items are approved with a new revision number. | Some errors lost data in a merge or an export without a message. | `docs/design/versions.md`, `docs/design/model-exchange.md` |
| R21 | 2026-12-23 | A merge can report a conflict after merges in two directions, also if only one side changed the value last. | The server cannot know which value is correct, and it must not lose a change. | `dsn~three-way-merge~2` |
| R22 | 2026-12-23 | A SHACL validation has the same time limit as a query. | One rule can otherwise use the computer without an end. | `req~validation-time-limit~1` |
| R23 | 2026-12-23 | An import can validate the new data. Only violations stop the import. The client must request the validation. | The NMM list lets the client select this. | `req~validate-import~1`, `req~disable-shape~1` |
| R24 | 2026-12-23 | A separate file records each import and export. An import stays successful if the server cannot write this file. | The commit is permanent before the server writes the entry. | `req~exchange-log~1` |
| R25 | 2026-12-23 | The separate agent examined the corrections also. The author agent corrected the new problems, for example incorrect conflicts in model headers. A random test with 2,991 merges found no incorrect result. | A merge must not lose a change. | `docs/design/versions.md`, `docs/design/model-exchange.md` |
| R26 | 2026-12-23 | The book has a new chapter about parallel plans and merges. Its grid is invented. | It explains why cimnemom keeps versions. | `src/book/parallel-plans.md` |

## Questions

| Number | Date | Question | What the agent did until there is an answer |
|---|---|---|---|
| Q1 | 2026-12-23 | Do you want to publish the book with GitHub Pages? You must select "GitHub Actions" as the source in the repository settings and start the workflow "pages". | The book is not public. |
| Q2 | 2026-12-23 | Can the GitHub token get write permission for pull requests and Actions? | The agent merges branches after CI passes. |
| Q3 | 2026-12-23 | Power flow and graphical editing are mandatory in the NMM list. Can cimnemom leave them to other tools? | The roadmap contains them as tasks for other tools. |
| Q4 | 2026-12-23 | Is an author name from the client sufficient until there is a login? | The server records the name and does not examine it. |
| Q5 | 2026-12-23 | Must the server also support CGMES 2.4.15 and the network code profiles? | The reader accepts CGMES 2.4.15, but the agent tested only CGMES 3.0. |
| Q6 | 2026-12-23 | Which statuses must a change set have? The NMM list gives examples, and the guide uses different ones. | Commits have no status. |
| Q7 | 2026-12-23 | Must the server store an effective time in addition to the commit time? | It stores only the commit time and the header. |
| Q8 | 2026-12-23 | Can the server contain the public RDFS profiles of ENTSO-E? | The operator must supply them. |
| Q9 | 2026-12-23 | Can the agent report two errors to OpenCGMES? `differenceModelToFullModel` rejects a correct predecessor. The writer writes references to models as `#_ID`. | The server contains its own code for the two functions. |
| Q10 | 2026-12-23 | The ENTSO-E documents disagree about the sign of `ControlArea.netInterchange`. Which sign must the book explain? | The book does not contain this property. |
| Q11 | 2026-12-23 | Can the agent report two errors to Comunica and one to shacl-engine? Comunica repeats rows with `FROM` and `CONSTRUCT`. shacl-engine ignores subclasses that are only in the data. | The examples avoid these cases. |
| Q12 | 2026-12-24 | Do you need the header `dcat:Dataset` soon, and can you supply sample files? OpenCGMES does not read this header, and the change has an effect on versions, merges and difference models. | The server rejects files with this header. |
| Q13 | 2026-12-24 | Is a separate dataset sufficient to keep test data apart from official data, or must the server know the type of a dataset? | Each dataset is separate, and the server does not know its type. |

# 11. Risks and Open Questions

## Open questions

The open questions for the project owner are in the [review list](../review.md#questions).

## Risks of the project

| Risk | Effect | Action |
|---|---|---|
| No engineer of a grid operator used the system. All roles in the [analysis of the use cases](../studies/tso-dso-use-cases.md#method) are assumptions. | We possibly build functions that nobody needs, and miss the necessary ones. | Show the demo to one engineer of a TSO and of a DSO, see Q26 in the [review list](../review.md#questions). |
| Agents write the code, the tests, the requirements and most decisions. One person sets the direction. | An error in the thinking can be in the code and also in its test. A person finds it late. | Make an independent review after each milestone. Before productive use, a person must examine the login, the permissions and the calculations. |
| The [workflow engine](../adr/0032-operate-workflows-with-an-own-engine.md) is our own code. Nobody else tests it, and its prototype had 14 errors. | A rare error can stop runs. | Keep the tests with random stops, and operate the long one after each change of the engine. Before productive use, test several days of operation and a backup during a run. |
| One person owns the project. | Without this person, nobody decides, and nobody makes the necessary updates. | Keep all knowledge in the repository. Find a second person before productive use. |
| All tests use public sample grids. | A real national grid can show errors, or can be too slow. | Import a complete grid, see Q35 in the review list. |
| The project has many parts for its size: two modules, a login server, a map and a book. | Each part needs updates. Old parts become a risk for the security. | Keep the modules, the login and the map optional. Do not add a part without a user who needs it. |
| The PowSyBl module changes how PowSyBl operates, for example for [equipment out of service](../design/power-flow.md#equipment-out-of-service-in-powsybl). | A new version of PowSyBl can stop the module, or give different results. | Change the version alone, and then run the tests that compare the results. |
| The graph names use the scheme `cgmes:`, and nobody registered it. | A later change has an effect on the services, on the book and on the queries of the users. | Decide before there are many users, see Q15 in the review list. |

## Risks and technical debt

| Risk | Effect | Action |
|---|---|---|
| The data of all datasets in use must fit in the memory of the server. | Too much data stops the server. | 20 grids with 19 million triples needed 3 GB, thus 35 grids need approximately 5.5 GB. SV graphs are now in files, see [ADR 26](../adr/0026-read-large-graphs-from-files.md). Use files also for the bases of other large graphs. |
| The start of the store reads all events, but not all changes. | The start becomes slower after very many commits. | Measure a dataset with 100,000 commits. |
| An import transfers each new full model between the store and the NMM service. | An import of a very large model is slow. | A grid with 0.95 million triples needed 8 s to 9 s, also as number 20. The analysis of the size contains the [time for 24 hours](../studies/size-and-scenario-servers.md#results-of-the-quick-import) and the next steps. |
| A query that reads all statements of all grids must find repeated statements. | The count of 19 million triples needed 17 s. A search by name needed 0.04 s. The average of 860,000 power flows in 35 SV graphs needs 4 s. | Do not search for repeated statements if the graphs have different authorities. |
| PowSyBl reads a large node-breaker grid slowly. | A power flow starts some minutes after the request. See the [measurement](../studies/size-and-scenario-servers.md#test-grids). | Find the slow part before the first user has such a grid. |
| The database contains only binary graphs. | A person cannot repair or read them with SQL. | The library Jelly has command line tools. |
| The SPARQL parser of Jena is slow for a value of more than one megabyte. | An update with a value of 3 megabytes needs 6 seconds. A value of 50 megabytes did not end in 45 seconds. Only a user with the right "Edit" can send it. | Send large values through the Graph Store Protocol. |
| The store ends work that needs too much time or memory only at the places that it examines. | A new version of Apache Jena can move these places. Then some work ends later, but the other requests still get answers. | Examine this after each update of Jena, and report the missing places to the project. |
| Imports, updates in memory and property paths can need memory that the examination of queries does not know. | With very little free memory, the store can stop before it ends the query with the most memory. | Give the store sufficient memory, and [watch it](../operator-guide.md#watch-the-system). Tell the users to save their work. |
| Unsaved commits, sessions and calculations are only in the memory. | A restart of `store` deletes all unsaved work, and a restart of `nmm` ends all calculations. | Tell the users before an update. Permanent temporary branches need a decision. |
| An import in the background is readable before the database contains it. | A crash of `store` deletes it, also if users read it already. If the database does not answer, this time can be long. | The exchange log names each lost import, and the user sends the files again. |
| Without the login, the NMM service accepts each request from a calculation module. | An error in a module can change or delete all data. | Use the login for important data. The [key of a calculation](../design/power-flow.md#keys-for-calculations) then limits the module. |
| The connections between the containers are not encrypted. | If an operator divides the containers between computers, a person in the network can read data. | Keep the containers on one computer, or add encryption to the network of the containers. |
| The images of PostgreSQL, Keycloak and Caddy contain parts with known vulnerabilities. | An attacker can possibly use one of them. | The workflow `security` shows them each week. Get new images regularly, and see the [README](../first-system.md). |
| The image of the Sparlectra module contains libraries of C from Julia with known vulnerabilities. | An attacker can possibly use one of them. | The module opens no encrypted connection and does not use them for its data. The exceptions end on 2027-03-31. Use the next version of Julia. |
| A power flow can end although some generators do not reach their voltage. Two libraries then stop in different states. | The loadings can differ by some percentage points, see [ADR 30](../adr/0030-calculate-with-sparlectra-in-a-second-module.md#differences-with-two-grids). | Both modules show the number of these generators. Compare the results of both modules, and examine the reactive limits in the data. |
| Commit messages, comments of a review, texts of a project and links to other data are visible to users who cannot read this data. | They can disclose that secret data exists. | Do not write secret facts into messages and comments. |
| A source can give new identifiers to the same objects in each model. | The service cannot transfer the changes of a [project](../design/projects.md#transfer-of-changes) to the newer model. | Ask the source for permanent identifiers. |
| We use our own build of OpenCGMES from the directory `lib`. | We do not get corrections automatically, and an official release can operate differently. | Make the pull requests for OpenCGMES. After a release, use it and run the tests of the exchange. |
| The header `md:FullModel` does not tell that a file is common data. | The service rejects its own export if the archive contains a grid and such common data. | Import the common data first, with `kind=common`. Then import the other files. |

# 11. Risks and Open Questions

## Open questions

The open questions for the project owner are in the [review list](../review.md#questions).

## Risks and technical debt

| Risk | Effect | Action |
|---|---|---|
| The data of all datasets in use must fit in the memory of the server. | Too much data stops the server. | 20 grids with 19 million triples needed 3 GB, thus 35 grids need approximately 5.5 GB. SV graphs are now in files, see [ADR 26](../adr/0026-read-large-graphs-from-files.md). Use files also for the bases of other large graphs. |
| The start of the store reads all events, but not all changes. | The start becomes slower after very many commits. | Measure a dataset with 100,000 commits. |
| An import transfers full graphs between the store and the NMM service. | An import of a very large model is slow. | A grid with 0.95 million triples needed 8 s to 9 s, also as number 20. Measure one model of 10 million triples. |
| A query that reads all statements of all grids must find repeated statements. | The count of 19 million triples needed 17 s. A search by name needed 0.04 s. The average of 860,000 power flows in 35 SV graphs needs 4 s. | Do not search for repeated statements if the graphs have different authorities. |
| The database contains only binary graphs. | A person cannot repair or read them with SQL. | The library Jelly has command line tools. |
| The SPARQL parser of Jena is slow for a value of more than one megabyte. | An update with a value of 3 megabytes needs 6 seconds. | Send large values through the Graph Store Protocol. |
| The time limit of a SHACL validation operates only when Jena reads data. | A calculation without data access, for example a difficult regular expression, can continue after the limit. | Execute the validation in a different process with a limit. |
| The connections between the containers are not encrypted. | If an operator divides the containers between computers, a person in the network can read data. | Keep the containers on one computer, or add encryption to the network of the containers. |
| The images of PostgreSQL, Keycloak and Caddy contain parts with known vulnerabilities. | An attacker can possibly use one of them. | The workflow `security` shows them each week. Get new images regularly, and see the [README](../../README.md). |
| The image of the Sparlectra module contains libraries of C from Julia with known vulnerabilities. | An attacker can possibly use one of them. | The module opens no encrypted connection and does not use them for its data. The exceptions end on 2027-03-31. Use the next version of Julia. |
| A power flow can end although some generators do not reach their voltage. Two libraries then stop in different states. | The loadings can differ by some percentage points, see [ADR 30](../adr/0030-calculate-with-sparlectra-in-a-second-module.md#differences-with-two-grids). | Both modules show the number of these generators. Compare the results of both modules, and examine the reactive limits in the data. |
| Commit messages, comments of a review, texts of a project and links to other data are visible to users who cannot read this data. | They can disclose that secret data exists. | Do not write secret facts into messages and comments. |
| A source can give new identifiers to the same objects in each model. | The service cannot transfer the changes of a [project](../design/projects.md#transfer-of-changes) to the newer model. | Ask the source for permanent identifiers. |
| We use our own build of OpenCGMES from the directory `lib`. | We do not get corrections automatically, and an official release can operate differently. | Make the pull requests for OpenCGMES. After a release, use it and run the tests of the exchange. |
| The header `md:FullModel` does not tell that a file is common data. | The service rejects its own export if the archive contains a grid and such common data. | Import the common data first, with `kind=common`. Then import the other files. |

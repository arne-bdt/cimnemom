# 11. Risks and Open Questions

## Open questions

The open questions for the project owner are in the [review list](../review.md#questions).

## Risks and technical debt

| Risk | Effect | Action |
|---|---|---|
| The data of all datasets in use must fit in the memory of the server. | Too much data stops the server. | Measure models of 10 million triples. If necessary, write an ADR for a store on disk. |
| The start of the store reads all events, but not all changes. | The start becomes slower after very many commits. | Measure a dataset with 100,000 commits. |
| An import transfers full graphs between the store and the NMM service. | An import of a very large model is slow. | Measure models of 10 million triples. |
| The database contains only binary graphs. | A person cannot repair or read them with SQL. | The library Jelly has command line tools. |
| The SPARQL parser of Jena is slow for a value of more than one megabyte. | An update with a value of 3 megabytes needs 6 seconds. | Send large values through the Graph Store Protocol. |
| The time limit of a SHACL validation operates only when Jena reads data. | A calculation without data access, for example a difficult regular expression, can continue after the limit. | Execute the validation in a different process with a limit. |
| The services do not encrypt their connections. | Without a proxy with TLS, a person in the network can read data and sessions. | The operator adds a proxy. The [README](../../README.md) tells how. |
| Commit messages and links to other data are visible to users who cannot read this data. | They can disclose that secret data exists. | Do not write secret facts into commit messages. |
| We use our own build of OpenCGMES from the directory `lib`. | We do not get corrections automatically, and an official release can operate differently. | Make the pull requests for OpenCGMES. After a release, use it and run the tests of the exchange. |
| The header `md:FullModel` does not tell that a file is common data. | The service rejects its own export if the archive contains a grid and such common data. | Import the common data first, with `kind=common`. Then import the other files. |

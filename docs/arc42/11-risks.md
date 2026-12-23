# 11. Risks and Open Questions

## Open questions

The open questions for the project owner are in the [review list](../review.md#questions).

## Risks and technical debt

| Risk | Effect | Action |
|---|---|---|
| All current data must fit in the memory of the server. | A very large dataset stops the server. | Measure models of 10 million triples. If necessary, write an ADR for a store on disk. |
| The start of the server reads the full log. | The start becomes slower with each commit. | Write a snapshot of the newest state at regular intervals. |
| The time limit of a SHACL validation operates only when Jena reads data. | A calculation without data access, for example a difficult regular expression, can continue after the limit. | Execute the validation in a different process with a limit. |
| There is no login. | The server is safe only on one computer. | Milestone M2 in the [roadmap](../roadmap.md). |
| OpenCGMES 1.4.0 uses Apache Jena 6.2, and we use 6.4. | A new version can break the reader or the writer. | The tests of the exchange find this. |

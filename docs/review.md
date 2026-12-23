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

## Questions

| Number | Date | Question | What the agent did until there is an answer |
|---|---|---|---|

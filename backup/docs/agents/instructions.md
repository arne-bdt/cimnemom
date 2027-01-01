# Project instructions

## Commands

- `python tools/stage.py quick`: test the changed files in less than 2 minutes. Use it during the work. `complete` runs all tests and checks before a merge, and `heavy` the long tests. [Stages of the tests](../arc42/08-concepts.md#stages-of-the-tests) contains the rules.
- `python tools/stage.py names [FOLDER..]`: compare the names of classes and properties in all files with the profiles, or with a [new version](../arc42/08-concepts.md#names-of-the-profiles) of them.
- `python tools/docs.py check`: run all documentation checks. Run this command before each commit.
- `python tools/docs.py show ID`: print one item and each place that refers to it.
- `python tools/docs.py c4`: update the diagrams after you change the C4 model.
- `python -m unittest discover tests`: run the tests of the Python programs.
- `npm ci`: install the libraries of the book. This needs Node.js 22 or later.
- `npm test`: run the unit tests of the book and of the web interface.
- `npm run book:dev`: show the book in a browser while you write.
- `npm run book:languages`: list the outdated and incorrect translations of the book. After a change of an English page, read [Translate the book](../../../docs/book-translation.md).
- `npm run ui:build`: build the web interface. Do this before `mvn package`. `npm run ui:dev` shows it while you write, with the data of a service on port 8080.
- `npm run test:ui`: run the browser tests of the web interface. They need the complete system. With `CIMNEMOM_LOGIN=http://localhost:8180`, they also test the login of `compose.login.yaml`.
- `mvn package -pl src/converter`: build only the [converter](../design/conversion.md#command) between CGMES 2.4.15 and 3.0.
- `mvn test`, then `npm run test:jena`: run the Java tests and compare the book examples with Apache Jena. This needs Java 25, Maven and Docker.
- `npm run lint`: examine the JavaScript code with ESLint. `mvn compile spotbugs:check`: examine the Java code with SpotBugs. [Static analysis](../arc42/08-concepts.md#static-analysis) tells what to do with a finding.
- `julia --project=src/sparlectra --threads=3,1 tests/sparlectra/runtests.jl`: run the tests of the Sparlectra module. This needs Julia 1.12.
- `docker compose up --build --wait`: start the complete system. The [README](../first-system.md) contains the preparation.
- `python tools/coverage_report.py run`: run the tests with their coverage and compare it with the [limits](../arc42/08-concepts.md#test-coverage). `check` shows the last run. `missing TEXT` prints the lines without a test. `raise` increases the limits. `test MODULE` and `join` make the same Java report in parts.
- `npm run book:build`, then `npm run test:browser`: run the browser tests of the book.

## Where to find information

Read only the file that you need for the task.

| Question | File |
|---|---|
| What must the system do? | `docs/requirements/` |
| How does one capability work? | `docs/design/`, with the same file name as the requirements |
| What are the parts of the system? | `docs/architecture/workspace.dsl` |
| Why did we make a decision? | `docs/arc42/09-decisions.md`, then one ADR |
| Which rules and assumptions does the CGMES converter use? | `docs/conversion-rules.md` |
| How does a user make an own module for a workflow? | `docs/module-tutorial.md` |
| What does a term mean? | `docs/glossary.md` |
| What is not decided? | The questions in `docs/review.md`. The risks are in `docs/arc42/11-risks.md`. |
| What did an agent decide? | `docs/review.md`, and `docs/review-archive.md` for older decisions |
| What do grid engineers need, and what is missing? | `docs/studies/tso-dso-use-cases.md` |
| How can values from time series enter a study? | `docs/studies/time-series.md`. The project owner agreed to this concept. Its table of steps tells what is complete. |
| Which data belongs to master data, and which to a study? | `docs/studies/master-data-and-scenarios.md`. The rules come from the project owner. The other content is a proposal. |
| How can a user see and change the values of all times? | `docs/studies/time-axis.md`. This is a proposal without an approval. |
| How can objects or a substation move to a different authority, a boundary or the common data? | `docs/design/moves.md`. The concept with the next steps is in `docs/studies/move-between-models.md`. |
| How can anyone try cimnemom on the internet? | `docs/studies/public-demo.md`. The protection is complete, the demo is a proposal. |
| What comes next, and in which sequence? | `docs/studies/next-steps.md`. It links to the concepts for workflows, migration, size, archive, conversion and network equivalents. |
| Which errors of Apache Jena does the code work around, and how can a person remove a workaround? | `docs/jena-workarounds.md` |
| Which errors do the files of ENTSO-E contain? | `docs/entsoe-findings.md` |
| All other architecture topics | `docs/arc42/` |

Background information is listed in `resources/index.md`. It is not part of the project.
The index is there to efficiently find information. It is not a specification. You may update the index and the structure inside `resources` to your needs. You may even download additional documents or checkout related repositories. Checkout repositories only into `resources\external_repositories`.

Do not read `docs/generated/`. It contains only output from the C4 model.

## Rules

1. Each fact has one location. Link to the fact. Do not copy it.
2. Do not implement an item that does not have `Status: approved`.
3. An agent can accept an ADR. An agent can approve an item only when the user permits it. Record each decision in `docs/review.md`.
4. Do not invent a requirement. Add an open question to `docs/review.md` and ask.
5. If you change the meaning of an item, increase its revision number and set `Status: proposed`.
6. Change the requirement, design, code and tests in the same pull request.
7. Write all documents in Simplified Technical English. Use the `asd-ste100` skill for difficult text.
8. Use the terms from `docs/glossary.md`. Ask before you add a term.
9. The folder `resources/` is private. Do not commit or publish its files, and do not copy their text into files that Git tracks. Exceptions are the ReliCapGrid models and the ENTSO-E vocabularies. Their licenses permit this. Keep the license and the source with each copy.
10. In the book, explain ideas in new words and cite the official ENTSO-E publications. Do not include the project notes from `resources/`, or the names of companies and partners from them.
11. Each limit (threads, sizes, times, numbers) has a setting in a configuration file, with a default in `docs/server-settings.md`. Do not write a fixed limit into the code.

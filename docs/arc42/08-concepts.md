# 8. Concepts

- **Errors:** see `dsn~error-responses~1`.
- **Security:** see [local-operation.md](../design/local-operation.md) and [login.md](../design/login.md).
- **Work in a sequence:** see [workflows.md](../design/workflows.md) and ADR 32. Only the engine for workflows has a permanent state for work in progress. The validations have their own queue.
- **Operation:** see [operation.md](../design/operation.md).
- **Tests of the services:** `ServerTest` sends real HTTP requests to the NMM service, which uses a real store. `PostgresVersionStoreTest` starts a PostgreSQL container and thus needs Docker. The tests contain only small invented models.
- **Tests of the graphs:** `GraphTest` runs the tests of Apache Jena for each graph of the store. See `dsn~graph-streams~1`.

## Test coverage

CI measures which lines and branches the tests execute. The command in [AGENTS.md](../../AGENTS.md#commands) does the same on your computer.

| Part | Tool | CI workflow |
|---|---|---|
| Java modules | JaCoCo, in the Maven profile `coverage`. One report contains the tests of all modules. | `book` |
| JavaScript of the book, of the web interface and of the module `solution` | Vitest with V8 | `book` |
| Programs in Python | coverage.py from `tools/requirements.txt` | `docs` |
| Sparlectra module | Julia. It measures lines only. | `containers`, job `sparlectra` |

The summary of each workflow run shows a table. The files `coverage` and `coverage-python` of the runs contain the reports as HTML.
A file without a test counts as 0 %.

The file `tools/coverage-limits.json` contains one limit for the lines and one for the branches of each module. CI fails below a limit. After you add tests, increase the limits with the command `raise`. Do not decrease a limit without a row in the [review list](../review.md).

The values do not include these parts:

- The browser tests and the container tests. They operate with the finished images, which contain no measurement.
- The components in `.svelte` and `.vue` files, and `src/ui/main.js`. Only the browser tests execute them.
- The configuration files of the book, of the web interface and of Vitest, and `src/ui/styles-while-writing.js`.
- The shell scripts, and the Python programs in `tests/` and `.claude/skills/`.

A high value does not prove that a test examines the result.

## Static analysis

Four tools examine the code, and each finding stops CI. The Java compiler shows its warnings as errors (`-Xlint` and `-Werror` in `pom.xml`), in each build. The workflow `static-analysis` has one job for each of the other tools: ESLint for `.js` and `.svelte` files, SpotBugs for Java, and CodeQL. CodeQL follows the data of a request through the Java code. Its job reads the result file and fails if the file contains a result. The results are in the log of the job and not in the tab "Security". Thus the job has only the right to read, and it also examines a pull request from a fork. Correct a finding, and add a test if it is an error. If it is not an error, add an exception with a reason for the smallest possible part. The exceptions are in `eslint.config.js`, in `tools/java/spotbugs-exclude.xml`, and for CodeQL in `tools/java/codeql-results.jq`. For a warning of the compiler, use `@SuppressWarnings` with a comment. No tool examines the format of the code.

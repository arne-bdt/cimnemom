# 8. Concepts

- **Errors:** see `dsn~error-responses~1`.
- **Security:** see [local-operation.md](../design/local-operation.md) and [login.md](../design/login.md).
- **Operation:** see [operation.md](../design/operation.md).
- **Tests of the services:** `ServerTest` sends real HTTP requests to the NMM service, which uses a real store. `PostgresVersionStoreTest` starts a PostgreSQL container and thus needs Docker. The tests contain only small invented models.
- **Tests of the graphs:** `GraphTest` runs the tests of Apache Jena for each graph of the store. See `dsn~graph-streams~1`.

## Test coverage

CI measures which lines and branches the tests execute. The command in [AGENTS.md](../../AGENTS.md#commands) does the same on your computer.

| Part | Tool | CI workflow |
|---|---|---|
| Java modules | JaCoCo, in the Maven profile `coverage`. One report contains the tests of all modules. | `book` |
| JavaScript of the book and of the web interface | Vitest with V8 | `book` |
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

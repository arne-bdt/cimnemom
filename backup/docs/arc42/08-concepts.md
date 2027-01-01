# 8. Concepts

- **Errors:** see `dsn~error-responses~1`.
- **Security:** see [local-operation.md](../design/local-operation.md) and [login.md](../design/login.md).
- **Work in a sequence:** see [workflows.md](../design/workflows.md) and ADR 32. Only the engine for workflows has a permanent state for work in progress. The validations have their own queue.
- **Operation:** see [operation.md](../design/operation.md).
- **Tests of the services:** `ServerTest` sends real HTTP requests to the NMM service, which uses a real store. `PostgresVersionStoreTest` starts a PostgreSQL container and thus needs Docker. The tests contain only small invented models.
- **Tests of the graphs:** `GraphTest` runs the tests of Apache Jena for each graph of the store. See `dsn~graph-streams~1`.

## Stages of the tests

The tests have three stages. Each stage has one command.

| Stage | When | Command | Content |
|---|---|---|---|
| Quick | During the work, after each change | `python tools/stage.py quick` | The tests of the changed files, in less than 2 minutes |
| Complete | Before each merge | `python tools/stage.py complete` | All tests that need no complete system, the limits of the [coverage](#test-coverage) and all checks |
| Heavy | Each night, and before a merge if a changed file is in `tools/heavy-paths.txt` | `python tools/stage.py heavy` | Load, long random tests and very large grids |

The complete stage is necessary for each merge. It includes all tests of errors, permissions, restarts and lost connections. GitHub executes it for each push, together with the tests of the [complete system](#workflows-on-github).

### Quick stage

The command compares the files with the last commit. The option `--since COMMIT` selects a different one. If nothing changed, it uses the files of the last commit. It starts only the parts that the files need. The Java tests operate without a measurement of the coverage. The program selects their classes in this sequence:

1. The changed test classes, and the classes that use a changed part of the tests. The test class of a changed class also belongs here, for example `OutagesTest` for `Outages`.
2. The classes that use a changed class or data file directly.
3. The classes with a tag of the same design item (`dsn~...`).
4. All classes of the module, if the first three rules find nothing for a file.

If the selected classes need too much time, the command does not start the longest ones of the last groups. The classes of rule 1 always start. The file `tools/test-times.json` contains the times, and `python tools/stage.py times` writes it again after a complete run. The variable `QUICK_SECONDS` changes the permitted time for the Java tests. At the end, the command prints what it did not execute. A name selects more classes, for example `python tools/stage.py quick Workflow`. The option `--list` shows the selection only.

### Complete stage

The Java test classes of a module operate in more than one process at the same time. One process executes one class after the other. The number of processes comes from the processors and the free memory of the computer. The variable `TEST_PROCESSES` replaces it. For Maven alone, use `-Dtest.processes=2` and `-Dtest.memory=1500m`. The tests of the PowSyBl module share one process with 5 threads and 5 GB, because each process would compile the same large libraries again.

Thus a test must have its own files, its own database and its own ports:

- Write files only into a temporary folder.
- Let the operating system select the port of a server (port 0). If a program must know the port before the start, use a port below 32768. The system does not give these ports to others.
- In the PowSyBl module, do not change a system property or a static variable. The tests of other classes operate in the same process.
- Wait for an event and not for a time. The computer can be slow.
- Use PostgreSQL only if the test needs it. Each class that needs it starts its own container. Some classes stop or freeze their database.

The arguments `docs`, `python`, `lint`, `javascript`, `java`, `jena`, `book` and `spotbugs` select parts, for example `python tools/stage.py complete java jena`. The files in `dist/stage` contain the output. GitHub also executes the tests with containers and with the web interface.

### Heavy stage

A test belongs only to this stage if load, the size of its data or the number of repetitions makes it slow. A smaller test of the same statement must stay in the complete stage. A test that protects data or permissions, or that shows a corrected error, always stays in the complete stage. A JUnit test of this stage has the tag `heavy`. A random test with a short and a long form has the tag `long`.

No test exists only in this stage at this time. The heavy stage executes the long form of these tests:

| Test | Complete stage | Heavy stage | Reason for the long form |
|---|---|---|---|
| `RandomStopsTest` | 10 seconds | 10 minutes | Rare sequences of stops |
| `RandomImportsTest` | 14 situations | 600 situations | Rare sequences of deliveries |
| `ProgressTest` | 20 000 workflows | 1 000 000 workflows | Rare structures of a workflow |
| `CorrectOptimizerTest` | 5000 queries | 150 000 queries | Rare structures of a query |
| `MasterDataExchangeTest` | 2500 objects | 100 000 objects | Time of a merge with many changed objects |

Two more parts start only with their name:

- `python tools/stage.py heavy containers`: the [test with many users](../operator-guide.md#test-with-many-users) and the measurement of the calculation module. The complete system must operate.
- `python tools/stage.py heavy local`: tests with private grids. Each line of the file `resources/heavy-tests.txt` is one command. Git does not contain this file.

The command `python tools/stage.py needs-heavy COMMIT` prints the parts that the changes since a commit need: `java`, `containers`, both, or `no`. The file `tools/heavy-paths.txt` contains the paths, their parts and the reasons. A change of a service or of its libraries needs `containers`. A change of the code that the random tests examine needs `java`. If you add a heavy test, add its paths. If a random test fails, its output contains the start value. Repeat the test with this value, correct the error, and add a small test for it to the complete stage.

The workflow `heavy` executes the parts `java` and `containers` on GitHub:

- Each night on `main`, if there is a new commit since the last successful run. After a failure, it starts again each night.
- After a push to a different branch, the parts that `needs-heavy` prints. If no part is necessary, the workflow ends after some seconds without an error.
- At each time by hand: `gh workflow run heavy --ref BRANCH`, or the button "Run workflow" on the page of the workflow.

A failure must not stay without an answer:

- **On a branch:** the agent or person who wants to merge the branch corrects it. A merge needs the success of all workflows, also of `heavy`.
- **In the night:** the agent or person who does the next merge looks at the last run before the merge: `gh run list --workflow heavy --branch main --limit 1`. Correct a failure before you merge other work, or write it into the [review list](../review.md) as a question. GitHub also sends a message to the person who last changed the time in `heavy.yml`.

The summary of the run contains the tables of the test with many users and of the measurement. The [operator guide](../operator-guide.md#test-with-many-users) tells when the test with many users fails. Its limit for the time finds only large defects, because the computers of GitHub have different speeds. For smaller changes, compare the tables of some nights.

### Workflows on GitHub

Each push starts the workflows of the complete stage. Their jobs operate at the same time, and one failed job makes its workflow fail.

| Workflow | Jobs |
|---|---|
| `book` | The Java tests in three parts, one report about their [coverage](#test-coverage), and the tests of the JavaScript code and of the book |
| `containers` | The complete system in different forms: with and without a login, with TLS, as a demo, with two stores, and with Sparlectra. More jobs test the web interface with each browser, and random stops. |
| `docs` | The documentation checks and the tests of the Python programs |
| `static-analysis` | [Static analysis](#static-analysis) |
| `security` | The [parts lists and the known vulnerabilities](../design/operation.md) |

- **New test:** `tests/test_workflows.py` fails if no workflow starts a Java module, a program in `tests/containers` or a browser of the web interface. The same applies to the limits of the coverage and to the parts of the heavy stage. It also fails if a condition or a setting can hide an error, or if a job gets more rights. The test contains lists of the necessary commands, the permitted conditions and the rights. Thus add a new command or right there too.
- **Number of jobs:** GitHub executes a maximum of [20 jobs at the same time](https://docs.github.com/en/actions/reference/limits) for a free account. One push starts approximately 20. Thus a new job must save more time than it adds.
- **Caches:** the libraries of Maven and npm, the tools of the documentation, and the compiled Julia libraries. The key of each cache contains a checksum of the files with the versions. No workflow writes a cache for `main` from a pull request.

## Names of the profiles

Our files contain many names of classes, properties and values from the profiles. If a name is incorrect, most programs give an empty result and no error. Thus the test `ProfileNamesTest` in the complete stage compares the names in all files with the profiles in `tests/nmm/resources/schemas`. It needs no network and approximately 10 seconds. A failure shows the file, the line and the name.

The test examines each text file that Git knows, and each new file that Git does not ignore. Thus nobody must register a new file or a new type of file. It uses two methods:

- **OpenCGMES** examines the SPARQL files, the SHACL files, and the blocks `sparql` and `turtle` in the documents. It also finds a property in the position of a class. For a block that is only a part of a query, the second method is sufficient.
- **A search in the text** finds names in all files, also in queries that a program contains:

| Form | Example | When it is a name |
|---|---|---|
| IRI | `http://iec.ch/TC57/CIM100#Switch` | Always, in the namespaces of CIM, of ENTSO-E, of the network codes and of our own profiles |
| Prefix | `cim:Switch.open` | Always. The definition of the prefix in the file applies. Without one, the prefixes in the profiles apply |
| Class and property | `Switch.open`, `LimitKind#patl` | In quotation marks. In a file with settings, also without them. In a text, also without them if the class exists |
| One word, or only the part after the point | `"Switch"`, `".normalValue"` | If a known profile contains it. An unknown word counts if most words of its line are classes. It also counts in a function that usually gets names, for example `cim("Switch")`, and after the sign `#`, for example `"#Switch"` |

The search has these limits. It does not find a typing error in a word that stands alone, for example `if (type === 'Swich')`. It does not find a name that a program puts together from parts. It also does not find a name that is only an identifier of the code. It does not examine the content of ZIP files and of other files that are not text.

The file `tests/nmm/resources/names/rules.txt` contains the exceptions. Each one needs a path, a name and a reason. The test also fails if nothing uses an exception. There are four kinds:

- `skip`: files that the test does not examine. These include the folder `tests`, because many tests need incorrect names.
- `old`: places where the names of CGMES 2.4.15 are also correct. Use single names in code. Then a name of CGMES 2.4.15 that a file for CGMES 3.0 did not contain before is an error. If a file already has a rule for a name, the test cannot see if the code reads or writes it.
- `permit`: single names that no profile contains. This kind does not apply to queries.
- `query`: the same for queries, thus for the files and blocks with SPARQL or Turtle. A page can tell that a name does not exist, but a query on this page cannot use it.

### Test a new version of a profile

Put the RDFS files of all profiles into one or more folders. Use the new version of the changed profiles, and the present version of the others. The profile for the header of CGMES also belongs to them. Then use this command:

```sh
python tools/stage.py names FOLDER [FOLDER..]
```

It prints each file and line with a name that the new version does not contain. This includes removed names that only a single word in our code uses. It also includes the names that CGMES 2.4.15 contains, although a rule of the kind `old` applies. These lines end with "a name of CGMES 2.4.15". Code that reads or writes only CGMES 2.4.15 needs no change there. If the namespace changed, the command prints one line for each file with the old namespace. It also prints each name that is absent in the new namespace. If OpenCGMES cannot read a file, the list starts with the cause. The names in queries are then only compared with the text search. The list is also in `dist/profile-names.txt`. Without a folder, the command uses the present profiles.

A removed name can also be a normal word, for example "Status" in a title. A symbol of Julia, for example `:Terminal`, can be a class or the ending of a property. If only the class is removed, the list contains each of these symbols. Thus a person must examine the list. A property with a new meaning and the same name is not in the list. After the change of our files, replace the files in `tests/nmm/resources/schemas`.

## Test coverage

CI measures which lines and branches the tests execute. The command in [AGENTS.md](../agents/instructions.md#commands) does the same on your computer.

| Part | Tool | CI workflow |
|---|---|---|
| Java modules | JaCoCo, in the Maven profile `coverage`. One report contains the tests of all modules. | `book`, job `java-coverage` |
| JavaScript of the book, of the web interface and of the module `solution` | Vitest with V8 | `book`, job `javascript` |
| Programs in Python | coverage.py from `tools/requirements.txt` | `docs` |
| Sparlectra module | Julia. It measures lines only. | `containers`, job `sparlectra` |

The summary of each workflow run shows a table. The files `coverage-java`, `coverage-javascript` and `coverage-python` of the runs contain the reports as HTML.

The tests of one Java module also execute the code of other modules. Thus a limit applies only to the report about all modules. On GitHub, each part of the Java tests saves its measured values with `python tools/coverage_report.py test MODULE..`. Then `python tools/coverage_report.py join` makes the report. It fails if the values of a module are absent, or if a part tested classes from a different compiler.

A file without a test counts as 0 %.

The file `tools/coverage-limits.json` contains one limit for the lines and one for the branches of each module. CI fails below a limit. After you add tests, increase the limits with the command `raise`. Do not decrease a limit without a row in the [review list](../review.md).

The values do not include these parts:

- The browser tests and the container tests. They operate with the finished images, which contain no measurement.
- The components in `.svelte` and `.vue` files, and `src/ui/main.js`. The browser tests execute them. The tests in `tests/ui/components` also show some pages without a browser and without a server. There, a test controls each answer, for example its delay. Simple HTML fields replace the components of Carbon.
- The configuration files of the book, of the web interface and of Vitest, and `src/ui/styles-while-writing.js`.
- The shell scripts, and the Python programs in `tests/` and `.claude/skills/`.

A high value does not prove that a test examines the result.

## Static analysis

Four tools examine the code, and each finding stops CI. The Java compiler shows its warnings as errors (`-Xlint` and `-Werror` in `pom.xml`), in each build. The workflow `static-analysis` has one job for each of the other tools: ESLint for `.js` and `.svelte` files, SpotBugs for Java, and CodeQL. CodeQL follows the data of a request through the Java code. Its job reads the result file and fails if the file contains a result. The results are in the log of the job and not in the tab "Security". Thus the job has only the right to read, and it also examines a pull request from a fork. Correct a finding, and add a test if it is an error. If it is not an error, add an exception with a reason for the smallest possible part. The exceptions are in `eslint.config.js`, in `tools/java/spotbugs-exclude.xml`, and for CodeQL in `tools/java/codeql-results.jq`. For a warning of the compiler, use `@SuppressWarnings` with a comment. No tool examines the format of the code.

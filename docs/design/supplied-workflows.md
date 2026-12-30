# Design: Supplied Workflows

The requirements are in [supplied-workflows.md](../requirements/supplied-workflows.md). The engine is in [workflows.md](workflows.md).

### Workflows from Files
`dsn~supplied-workflows~1`

Status: approved

The setting `nmm.engine.supplied-workflows` names a folder with definitions. Each file `NAME.json` contains the workflow `NAME`. The default is the folder in the program, `src/nmm/resources/workflows`. An operator can copy the files into the folder `config/workflows`, change them, and set the value `file:./config/workflows/`. An empty value switches the function off.

The service reads the files at its start. Then each dataset of the correct type shows them next to its own definitions. This applies to new and present datasets, and to studies. The service writes nothing into a dataset. These rules apply:

- An own definition with the same name has priority. Thus an update of the program never replaces the work of a user.
- The [limit](../server-settings.md#engine-of-the-workflows) for the number of workflows counts only the own ones.
- The service examines each file with the same rules as a definition that a person saves. If there is a problem, for example a module that is not in the configuration, the service still starts. The list of the workflows shows the problems, and a start has the status 409. This also applies to a service without a database, because the engine needs one.
- If the folder does not exist, the service does not start. Otherwise nobody sees an error in its name.
- With a login, a supplied workflow has no permission and no [approval](workflows.md#approval-of-definitions). An administrator gives them for each dataset of master data, and its studies use them also.
- A run keeps a copy of its definition. Thus a new file has no effect on it.

We compared three ways to supply the definitions:

| Way | Advantage | Disadvantage |
|---|---|---|
| Copy into each new dataset | No change of the list | Present datasets need a migration. Later corrections do not arrive, or they replace the work of a user. |
| A button in each dataset, as for the shapes | An administrator decides | Nobody sees the workflow before this action |
| **Show the files next to the own definitions** | It applies to all datasets immediately. It is one setting, and nothing needs a migration. | The history of a dataset does not show a change of the file. The run contains the complete text. |

Covers:
- `req~supplied-workflows~1`

Needs: impl, utest

### Basic Study
`dsn~basic-study~1`

Status: approved

The file [`basic-study.json`](../../src/nmm/resources/workflows/basic-study.json) contains the workflow. All decisions are in this file and in the two modules, and not in the engine.

```mermaid
flowchart LR
  copy[Copy] --> rules[Validation]
  rules -->|success or failure| cgmes{Version of CGMES?}
  cgmes -->|3.0 or 2.4.15| solution{Result for each time?}
  cgmes -->|other| done[End with a remark]
  solution -->|missing| powerflow[Power flow]
  solution -->|complete| end1[End]
  powerflow --> end1
```

- **Validation:** the rule set `profiles` contains all shapes for the profiles of the data. A dataset without shapes gives a failure, because nobody examined the data. The next steps then operate, and the run ends with a [remark](workflows.md#success-with-remarks). To stop at an error, remove `failed` from the step `cgmes`.
- **CGMES 2.4.15:** the PowSyBl module also calculates these grids. Thus both versions continue. We tested this with a grid in 2.4.15 and its schemas.
- **Two versions in one dataset:** usually, the schemas of a dataset do not permit this. If it occurs, the answer is `other`, because PowSyBl needs one version.
- **Some times without a result:** the workflow calculates all times again. Thus one program with one set of parameters calculates the complete study. The old results stay in the history.
- **Old results:** a context [leaves out](contexts.md#resolution-of-a-context) a result that does not agree with its inputs. Thus it counts as a result that is missing.
- **Study without operating data:** if there is no load and no generation, the power flow fails with a clear text.
- **Several authorities:** one power flow calculates all grids of a scenario time together. The input `authority` tells who owns the result. The page fills it in if there is only one.

To use a different program, replace `powsybl/POWER_FLOW` by `sparlectra/POWER_FLOW`.

Covers:
- `req~basic-study~1`

Needs: utest

### Modules with One Query
`dsn~example-modules~1`

Status: approved

The two modules are in `src/checks`. Only the names and the addresses of the profiles in these files decide what CGMES is.

| Module | File | Answers | Port |
|---|---|---|---|
| `cgmes` | `cgmes.py`, only with the library of Python | `cgmes-3.0`, `cgmes-2.4.15`, `other` | 8084 |
| `solution` | `solution.mjs`, only with the library of Node.js | `complete`, `missing` | 8085 |

Two languages show that a module can use any language. The two have HTTP and JSON in their own library. Java has no JSON there.

**The query of `cgmes`** reads the profiles in all model headers of the commit. The start of an address tells the version. Other profiles, for example those of the network codes, do not change the answer. The module does not use the authorities and the scenario times.

```sparql
PREFIX md: <http://iec.ch/TC57/61970-552/ModelDescription/1#>
PREFIX dcterms: <http://purl.org/dc/terms/>
SELECT DISTINCT ?profile WHERE {
  GRAPH ?graph { ?model md:Model.profile|dcterms:conformsTo ?profile }
}
```

**The query of `solution`** operates one time for each scenario time. It finds each SSH that no selected SV used, directly or through a TP. The graph [`cgmes:context`](contexts.md) supplies this information. A search for `cim:SvVoltage` is not sufficient. If only one of two grids has a result, it also finds voltages.

```sparql
PREFIX nmm: <https://arne-bdt.github.io/cimnemom/vocabulary#>
SELECT ?ssh WHERE {
  GRAPH <cgmes:context> {
    ?ssh a nmm:Selected ; nmm:profile "SSH" .
    FILTER NOT EXISTS { ?sv a nmm:Selected ; nmm:profile "SV" ; nmm:uses+ ?ssh }
  }
}
```

The answer is `complete` only if there is at least one scenario time, and if the query finds nothing for each of them.

Each file has two parts: the question at the start, and the HTTP functions that are the same for each module. The modules use the [SPARQL 1.1 Protocol](https://www.w3.org/TR/sparql11-protocol/) and its [results in JSON](https://www.w3.org/TR/sparql11-results-json/). They send an error of the service on with its status and its text. The environment variables `NMM_URL`, `HOST`, `PORT` and `TIMEOUT` configure them, and `cgmes` also has `LARGEST_REQUEST`.

Without a login, a person can try a module with `curl` and without a key. The [tutorial for own modules](../module-tutorial.md) explains this, and a test does all of its commands.

**Containers:** `compose.yaml` starts the two modules. The images contain only Alpine Linux, the language and the file. They have the same limits as the other services. Their user is not the administrator, they cannot change a file, and they have no special rights. They are only in the network `modules`, which has no connection to other networks. The [lists of the parts](operation.md) and the check for vulnerabilities contain them.

Covers:
- `req~example-modules~1`

Needs: impl, utest

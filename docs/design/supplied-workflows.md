# Design: Supplied Workflows

The requirements are in [supplied-workflows.md](../requirements/supplied-workflows.md). The engine is in [workflows.md](workflows.md).

### Workflows from Files
`dsn~supplied-workflows~1`

Status: approved

The setting `nmm.engine.supplied-workflows` names a folder with definitions. Each file `NAME.json` contains the workflow `NAME`. The default is the folder in the program, `src/nmm/resources/workflows`. An operator can copy the files into the folder `config/workflows`, change them, and set the value `file:./config/workflows/`. An empty value switches the function off.

The service reads the files at its start. Then each dataset of the correct type shows them next to its own definitions. This applies to new and present datasets, and to studies. The service writes nothing into a dataset. These rules apply:

- An own definition with the same name has priority. Thus an update of the program never replaces the work of a user.
- The [limit](../server-settings.md#engine-of-the-workflows) for the number of workflows counts only the own ones.
- The service examines each file with the same rules as a definition that a person saves. An error in one file does not hide the other workflows. If there is a problem, for example a module that is not in the configuration, the service still starts. The list of the workflows shows the problems, and a start has the status 409. This also applies to a service without a database, because the engine needs one.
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
  solution -->|unknown| done
  powerflow --> end1
```

- **Validation:** the rule set `profiles` contains all shapes for the profiles of the data. A dataset without shapes gives a failure, because nobody examined the data. A time limit or an error of the store also gives a failure. Thus the name of the failure is true for all of these reasons. The next steps then operate, and the run ends with a [remark](workflows.md#success-with-remarks). To stop at an error, delete `failed` in the step `cgmes`.
- **CGMES 2.4.15:** the PowSyBl module also calculates these grids. Thus both versions continue. We tested this with four grids in 2.4.15 and their schemas. In these grids, the header of the delivered SV names only the topology and the equipment. Thus the rule about results that do not name their SSH applies to them.
- **Two versions in one dataset:** usually, the schemas of a dataset do not permit this. If it occurs, the answer is `other`, because PowSyBl needs one version.
- **Some times without a result:** the workflow calculates all times again. Thus one program with one set of parameters calculates the complete study. The old results stay in the history.
- **Time without load and generation (SSH):** it has no result, also if there is an SV. The power flow then examines this time and tells why a calculation is not possible.
- **Results that do not name their SSH:** nobody can tell if such a result agrees with the present data. The workflow keeps it, and the run ends with a remark. A new calculation would replace a delivered result, and the request was a calculation only if there is no SV. To calculate also in this case, add `unknown` to the list `on` of the step `powerflow`.
- **Results without voltages:** an SV without `SvVoltage` is no result.
- **Old results:** a context [leaves out](contexts.md#resolution-of-a-context) a result that does not agree with its inputs. Thus it counts as a result that is missing.
- **Study without data with times:** the workflow finds no time for the power flow, and fails with a clear text. To calculate one time with the [values from the master data](studies.md#values-from-the-master-data), use the page "Calculations".
- **Several authorities:** one power flow calculates all grids of a scenario time together. The input `authority` tells who owns the result. The page fills it in if there is only one.

The [tutorial](../module-tutorial.md#exchange-or-delete-a-step) shows how to exchange the program of the power flow, and how to delete the validation.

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
| `solution` | `solution.mjs`, only with the library of Node.js | `complete`, `missing`, `unknown` | 8085 |

Two languages show that a module can use any language. The two have HTTP and JSON in their own library. Java has no JSON there.

**The query of `cgmes`** reads the profiles in the headers of the grids. The start of an address tells the version. Other profiles, for example those of the network codes, do not change the answer. The headers of the common data and of the boundaries are in graphs with different names. They do not decide the version, because a study with any profiles can contain them. The module does not use the authorities.

```sparql
PREFIX md: <http://iec.ch/TC57/61970-552/ModelDescription/1#>
PREFIX dcterms: <http://purl.org/dc/terms/>
SELECT DISTINCT ?profile WHERE {
  GRAPH ?graph { ?model md:Model.profile|dcterms:conformsTo ?profile }
  FILTER regex(str(?graph), "^cgmes:(model-info|header|file):")
}
```

For a study with several scenario times, the query reads the [stored graphs](contexts.md). For a study with exactly one time, the service answers each query with the context of this time. Data that somebody changed has no exchanged header there. Thus the module selects the view `files`, where each model has a header. A study without a scenario time whose complete grid was changed gives the answer `other`.

**The module `solution`** sends two queries for each scenario time. The first one reads the graph [`cgmes:context`](contexts.md). It gives the reasons why the time is not solved:

- `missing`: there is no selected SSH or no selected SV, or no selected SV used an SSH, directly or through a TP.
- `unnamed`: there is a selected SV, but its header names no SSH. It names the EQ of the SSH, or it names no model.

```sparql
PREFIX nmm: <https://arne-bdt.github.io/cimnemom/vocabulary#>
SELECT DISTINCT ?reason WHERE {
  GRAPH <cgmes:context> {
    { VALUES ?profile { "SSH" "SV" }
      FILTER NOT EXISTS { ?model a nmm:Selected ; nmm:profile ?profile }
      BIND ("missing" AS ?reason) }
    UNION
    { ?ssh a nmm:Selected ; nmm:profile "SSH" .
      FILTER NOT EXISTS { ?sv a nmm:Selected ; nmm:profile "SV" ; nmm:uses+ ?ssh }
      BIND (IF(EXISTS {
        ?sv a nmm:Selected ; nmm:profile "SV" .
        FILTER NOT EXISTS { ?sv nmm:uses+ ?other . ?other nmm:profile "SSH" }
        FILTER (EXISTS { ?ssh nmm:uses ?equipment . ?sv nmm:uses+ ?equipment } || NOT EXISTS { ?sv nmm:uses ?any })
      }, "unnamed", "missing") AS ?reason) }
  }
}
```

The second query uses the view `files`. It finds each SV without a voltage, because such a file is not a result of a power flow. A search only for `cim:SvVoltage` is not sufficient. If only one of two grids has a result, it also finds voltages.

```sparql
SELECT ?graph WHERE {
  GRAPH ?graph { }
  FILTER strstarts(str(?graph), "cgmes:file:SV:")
  FILTER NOT EXISTS {
    VALUES ?class { <http://iec.ch/TC57/CIM100#SvVoltage> <http://iec.ch/TC57/2013/CIM-schema-cim16#SvVoltage> }
    GRAPH ?graph { ?voltage a ?class }
  }
}
```

| Answer | Condition |
|---|---|
| `missing` | There is no scenario time, or the first query gives `missing` for a time, or the second query finds an SV |
| `unknown` | No time is `missing`, but one time or more is `unnamed` |
| `complete` | The two queries find nothing for each time |

Each file has two parts: the question at the start, and the HTTP functions that are the same for each module. The modules use the [SPARQL 1.1 Protocol](https://www.w3.org/TR/sparql11-protocol/) and its [results in JSON](https://www.w3.org/TR/sparql11-results-json/). They send an error of the service on with its status and its text. If the service does not answer, the status is 503. An error in the module itself gives the status 500 with its text, and the log of the container shows the line. The environment variables `NMM_URL`, `HOST`, `PORT` and `TIMEOUT` configure them, and `cgmes` also has `LARGEST_REQUEST`.

Without a login, a person can try a module with `curl` and without a key. The [tutorial for own modules](../module-tutorial.md) explains this, and a test does all of its commands.

**Containers:** `compose.yaml` starts the two modules. The images contain only Alpine Linux, the language and the file. They have the same limits as the other services. Their user is not the administrator, they cannot change a file, and they have no special rights. They are only in the network `modules`, which has no connection to other networks. The [lists of the parts](operation.md) and the check for vulnerabilities contain them.

Covers:
- `req~example-modules~1`

Needs: impl, utest

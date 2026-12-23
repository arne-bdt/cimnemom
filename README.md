# cimnemom and the Semantic Guide for CIM/CGMES

This repository contains two projects about CIM (Common Information Model) and CGMES, the format for network models of European grid operators.

1. **Semantic Guide for CIM/CGMES**: an interactive book that operates fully in the browser. The reader can run and change each SPARQL and SHACL example.
2. **cimnemom** (CIM-based NEtwork MOdel Management): a server that keeps network models with all their versions. Its interfaces are SPARQL, SHACL and CIMXML.

The server has no login at this time. Use it only on your own computer, and only for tests. The [roadmap](docs/roadmap.md) shows the plan.

## Read the book on your computer

You need Node.js 22 or later.

```text
npm ci
npm run book:dev
```

## Start the server

You need Java 25 and Maven.

```text
mvn package
java -jar dist/server/cimnemom-0.1.0-SNAPSHOT.jar --cimnemom.data-directory=data --cimnemom.profiles-directory=profiles
```

Put the RDFS files (`.rdf`) of the CGMES profiles into the directory `profiles`. ENTSO-E publishes them with the application profiles. Without them, all values in the models are text.

| Setting | Meaning | Default |
|---|---|---|
| `cimnemom.data-directory` | The directory for all datasets | `data` |
| `cimnemom.profiles-directory` | The directory with the CIM profiles | none |
| `cimnemom.query-timeout` | The time limit for a query or an update | `60s` |
| `cimnemom.max-import-size` | The size limit for one import | `4GB` |
| `cimnemom.query-origins` | The web sites that can send queries from a browser | the book |
| `server.port` | The port | `8080` |

## Use the server

These examples use the dataset `grid`. In PowerShell, write `curl.exe`.

```text
curl -X PUT http://localhost:8080/datasets/grid
curl -X POST -H "Content-Type: application/zip" -H "SPARQL-VC-Author: Ada" --data-binary @models.zip http://localhost:8080/grid/cimxml
curl -H "Accept: text/csv" --data-urlencode "query=SELECT ?class (COUNT(*) AS ?n) { ?s a ?class } GROUP BY ?class" http://localhost:8080/grid/sparql
curl http://localhost:8080/grid/version/history
```

| Path | Function |
|---|---|
| `/datasets` | List the datasets. Make a dataset with `PUT /datasets/{name}`. |
| `/{dataset}/sparql` | SPARQL queries |
| `/{dataset}/update` | SPARQL updates |
| `/{dataset}/data` | Read and write graphs (Graph Store Protocol) |
| `/{dataset}/cimxml` | Import and export CIMXML files and ZIP archives. The parameter `shapes` validates an import |
| `/{dataset}/cimxml/log` | List the imports and exports |
| `/{dataset}/shacl` | Validate with SHACL |
| `/{dataset}/version/...` | Branches, tags, commits, history, merge and revert |

To read an old version, add `?commit=`, `?tag=`, `?branch=` or `?asOf=` to a request. The [design](docs/design/versions.md) contains the details.

To use the examples of the book with your models, press **Use my endpoint** in the book and enter `http://localhost:8080/grid/sparql`.

## Documentation

The [architecture](docs/arc42/01-introduction-and-goals.md) starts with the goals. The [review list](docs/review.md) contains the decisions of agents and the open questions.

The documentation tools need Python 3.10 or later, and Java 21 or later. The first command downloads approximately 220 MB into `tools/.cache/`.

```text
python tools/docs.py setup
python tools/docs.py check
```

If your system has only the command `python3`, change `python` in `.claude/settings.json` and `AGENTS.md`.

The project also uses a private knowledge base in the folder `resources`. It is not a part of this repository.

## Daily work

| Task | Command in Claude Code |
|---|---|
| Write requirements | `/new-requirement` |
| Record a decision | `/new-adr` |
| Implement an approved requirement | `/implement-item` |
| Compare documents and code | `/review-docs` |
| Rewrite difficult text | `/asd-ste100` |

To see the C4 model, the arc42 files and the ADRs in a browser, run this command. Then open `http://localhost:8080`. The server cimnemom uses the same port. Stop it first.

```text
java -jar tools/.cache/structurizr.war local docs/architecture
```

## Limits of the documentation tools

- The language function does not include the official ASD-STE100 dictionary. It cannot prove full compliance.
- A trace proves that a tag exists. It does not prove that the code is correct. A person must review the tags.

## Third-party software

- `.claude/skills/asd-ste100/` is a copy of [asd-ste100-skill](https://github.com/danyuchn/asd-ste100-skill), version 0.4.1, commit `d0840dc`, MIT license.
- `setup` downloads [OpenFastTrace](https://github.com/itsallcode/openfasttrace), GPL-3.0 license, and [Structurizr](https://structurizr.com/). They are not part of this repository.

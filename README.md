# cimnemom and the Semantic Guide for CIM/CGMES

<img src="src/book/public/logo.svg" alt="The logo: three cinnamon buns, connected in the middle" width="140" align="right">

This repository contains two projects about CIM (Common Information Model) and CGMES, the format for network models of European grid operators.

1. **Semantic Guide for CIM/CGMES**: an interactive book that operates fully in the browser. The reader can run and change each SPARQL and SHACL example.
2. **cimnemom** (CIM-based NEtwork MOdel Management): a server that keeps network models with all their versions. Its web interface shows the grid in tables, diagrams and maps. Users change data, plan projects, review changes and start power flows there. Programs use SPARQL, SHACL and CIMXML.

Without the optional [login](docs/operator-guide.md#add-the-login), use the services only on your own computer. The project is not ready for productive use. The [roadmap](docs/roadmap.md) shows the plan.

Agents write most of the code, the requirements and the decisions. The project owner sets the direction. The [review list](docs/review.md) shows who decided what.

## Read the book

The book is at <https://arne-bdt.github.io/cimnemom/>, in English, German, Dutch and French. To read it on your computer, you need Node.js 22 or later.

```text
npm ci
npm run book:dev
```

## Try the demo

You need Docker with Compose and a copy of this repository. One command starts cimnemom with a login, users and sample data:

```text
docker compose -f compose.demo.yaml up --build --wait
```

Does a different program use the port 8080 or 8180? Then set the environment variables `CIMNEMOM_PORT` and `CIMNEMOM_LOGIN_PORT` before the first start.

The dataset `demo` contains master data: two grids without times, and three projects. The dataset `demo-study` is a study of it, with the loads and the power flow of one hour.

Open `http://localhost:8080`. The password of each user is `cimnemom-demo`:

| User | Role | Examples |
|---|---|---|
| `uma` | model user | Open "Data" and go through the structure of the grid. See the diagram of Svedala. Open "Results" in `demo-study` |
| `mona` | modeler | Validate the data. Change the resistance of a line, save it into a new branch, and ask for a review. Open "Projects", and compare the two projects with a conflict. Make a study of the project with the second transformer, and calculate |
| `max` | model manager | Approve or reject the change of Mona |
| `ada` | model administrator | Change the permissions, and select the default settings for all users |

To use two users at the same time, open a private window. `docker compose -f compose.demo.yaml down` stops the demo. With the option `--volumes`, this command also deletes its data.

Everybody knows these passwords. Thus the demo accepts only connections from your computer. Do not use it for your own data.

## Start cimnemom

You need Docker with Compose. The guide for operators lists the [containers](docs/operator-guide.md#know-the-initial-configuration).

First, write a password for the database into the file `secrets/database-password`. In PowerShell:

```text
mkdir secrets
Set-Content -NoNewline secrets/database-password "a long password"
```

In a Linux shell, use `mkdir secrets` and `printf 'a long password' > secrets/database-password`. Then start the system:

```text
docker compose up --build --detach --wait
```

The address is `http://localhost:8080`. To use a different port, set the environment variable `CIMNEMOM_PORT`.
`docker compose down` stops the system. The data stays in the volume `cimnemom_database`.

To calculate power flows also with [Sparlectra](docs/operator-guide.md#add-the-module-for-sparlectra), use `docker compose -f compose.yaml -f compose.sparlectra.yaml up --build --detach --wait`.

The program contains no CIM schemas. [Load them](docs/client-guide.md#first-steps) before the first import.

The start page is the web interface. The [guide for operators](docs/operator-guide.md) contains the settings. It also tells how to add a login, encrypt the connections, save the data and add a map. The [guide for clients](docs/client-guide.md) shows the HTTP interfaces.

## Documentation

The [architecture](docs/arc42/01-introduction-and-goals.md) starts with the goals. The [review list](docs/review.md) contains the decisions of agents and the open questions.

The documentation tools need Python 3.10 or later, and Java 21 or later. The first command downloads approximately 220 MB into `tools/.cache/`.

```text
python tools/docs.py setup
python tools/docs.py check
```

If your system has only the command `python3`, change `python` in `.claude/settings.json` and `AGENTS.md`.

The project also uses a private knowledge base in the folder `resources`. It is not a part of this repository.

## Build and test

You need Node.js 22 or later, Java 25, Maven and Docker. The page about the [building blocks](docs/arc42/05-building-blocks.md) shows what is in `src/`.

```text
npm ci
npm run ui:build
mvn package
npm test
```

`mvn package` also runs the Java tests. During the work, `python tools/stage.py quick` tests only the changed files. [AGENTS.md](AGENTS.md#commands) lists all commands, for example for the browser tests, and the rules of the project.

## Daily work

| Task | Command in Claude Code |
|---|---|
| Write requirements | `/new-requirement` |
| Record a decision | `/new-adr` |
| Implement an approved requirement | `/implement-item` |
| Compare documents and code | `/review-docs` |
| Rewrite difficult text | `/asd-ste100` |

To see the C4 model, the arc42 files and the ADRs in a browser, run this command. Then open `http://localhost:8090`. The usual port 8080 belongs to cimnemom.

```text
java -Dserver.port=8090 -jar tools/.cache/structurizr.war local docs/architecture
```

## Limits of the documentation tools

- The language function does not include the official ASD-STE100 dictionary. It cannot prove full compliance.
- A trace proves that a tag exists. It does not prove that the code is correct. A person must review the tags.

## Third-party software

- `.claude/skills/asd-ste100/` is a copy of [asd-ste100-skill](https://github.com/danyuchn/asd-ste100-skill), version 0.4.1, commit `d0840dc`, MIT license.
- `tests/nmm/resources/schemas/` contains RDFS files for the tests, from the [application-profiles-library](https://github.com/entsoe/application-profiles-library) of ENTSO-E, Apache License 2.0. These are CGMES 3.0, the network codes of release 2.5.0, and CGMES 2.4.15 of 4 September 2020 (commit `cd8a7d2`). The license and the notice are in the same directories.
- `tests/nmm/resources/profiles/` and `tests/nmm/resources/shapes/` contain descriptions of profiles and SHACL files for the tests, from the [CGMES-AP](https://github.com/entsoe/CGMES-AP) of ENTSO-E, Apache License 2.0. The license and the notice are in the same directories.
- `lib/` contains a changed build of [OpenCGMES](https://github.com/SOPTIM/OpenCGMES), Apache License 2.0. [Its README](lib/README.md) contains the source and the changes.
- `setup` downloads [OpenFastTrace](https://github.com/itsallcode/openfasttrace), GPL-3.0 license, and [Structurizr](https://structurizr.com/). They are not part of this repository.
- Maven downloads [SpotBugs](https://spotbugs.github.io/), LGPL-2.1 license, and GitHub Actions downloads [CodeQL](https://codeql.github.com/). They only examine the code and are not part of this repository.

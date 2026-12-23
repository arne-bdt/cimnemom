# Starter for projects with coding agents

This repository contains the document structure, the rules and the checks. It does not select a language or a build tool.

The project also uses a knowledge base of ENTSO-E CIM/CGMES under `resources\index.md`. The folder `resources` is private. It is not part of this repository.

There are two main goals of this repository:

1. Create and maintain an interactive online book "Semantic Guide for CIM/CGMES"

The goal is a book that is fun to read, is interactive and runs fully in the browser. It is a reference for engineers, developers and system architects who work with CIM/CGMES. If feasible, use GitHub Pages to host the book.
The initial draft could be derived from sysmematically exploring `resources/index.md`. Then extend and update it as the implementation of the ENTSO-E CIM/CGMES based Network Model Management (NMM) progresses.
The plan is to include re-usable and executable SPARQL statements.

2. Create a CIM-based Network Model Management (NMM)

The main requirements are described in `resources\ENTSO-E_docs\CIM-based_NNM\CIM-based_Network_Model_Management_Implementation_Guide_v1.0.pdf` and `resources\ENTSO-E_docs\CIM-based_NNM\NMMSolutionsRequirements.xlsx`.
To improve interoperability and exchangability, the preference is for components that rely on standards like RDF, SPARQL, SHACL and others.
The intention is to make SPARQL a first-class citizen of the NMM.
Maybe SPARQL 1.2 Graph Store Protocol and SPARQL 1.2 Protocol – Version Control Extension are a good starting point for the NMM.
Since SPARQL is spoken sparkle and SHACL like shackle, the NMM could be called cimnemom (CIM-based NEtwork MOdel Management) like cinnamon.
For the programming languages and the build tools, see [ADR 3](docs/adr/0003-use-java-for-existing-libraries-and-rust-for-other-parts.md).

## Start

1. Explore the resources in `resources/index.md` and the foldes under 'resources'. Update the index to your needs, it might contain errors or an inefficient structure. Some repositores are referenced in the index but not yet cloned.

2. Start building the "Semantic Guide for CIM/CGMES"

3. For the docmentation pipeline, you need to install Python 3.10 or later and Java 21 or later.

```text
You need Python 3.10 or later, and Java 21 or later. Java is only for the documentation tools.

```text
python tools/docs.py setup
python tools/docs.py check
```

If your system has only the command `python3`, change `python` in `.claude/settings.json` and `AGENTS.md`.

The first command downloads approximately 220 MB into `tools/.cache/`.

4. Start building cimnemom

## Complete the project description

1. Write your system in `docs/architecture/workspace.dsl`, `docs/requirements/features.md` and `docs/glossary.md`.
2. Write arc42 sections 1 and 2.
3. Accept or change the ADRs. Then close open question Q1.

If you use other folders for code, change `CODE_DIRS` in `tools/docs.py` and the paths in `.claude/rules/code.md`.

## Daily work

| Task | Command in Claude Code |
|---|---|
| Write requirements | `/new-requirement` |
| Record a decision | `/new-adr` |
| Implement an approved requirement | `/implement-item` |
| Compare documents and code | `/review-docs` |
| Rewrite difficult text | `/asd-ste100` |

To see the C4 model, the arc42 files and the ADRs in a browser, run this command. Then open `http://localhost:8080`.

```text
java -jar tools/.cache/structurizr.war local docs/architecture
```

## What the checks do not prove

- The language check does not include the official ASD-STE100 dictionary. It cannot prove full compliance.
- A trace proves that a tag exists. It does not prove that the code is correct. A person must review the tags.

## Third-party software

- `.claude/skills/asd-ste100/` is a copy of [asd-ste100-skill](https://github.com/danyuchn/asd-ste100-skill), version 0.4.1, commit `d0840dc`, MIT license.
- `setup` downloads [OpenFastTrace](https://github.com/itsallcode/openfasttrace), GPL-3.0 license, and [Structurizr](https://structurizr.com/). They are not part of this repository.

# cimnemom and the Semantic Guide for CIM/CGMES

<img src="book/public/logo.svg" alt="The logo: three cinnamon buns, connected in the middle" width="140" align="right">

This repository contains two projects about CIM (Common Information Model) and CGMES, the format for network models of European grid operators.

1. **Semantic Guide for CIM/CGMES**: an interactive book that operates fully in the browser. The reader can run and change each SPARQL and SHACL example.
2. **cimnemom** (CIM-based NEtwork MOdel Management): an open source system for the network models of grid operators.

## State: a fresh start

We build cimnemom again from the start, with a small core and optional components. The [new server](core/server/README.md) has its first part: import, edit, preview, conflicts, undo and restart. It also has the first [pages](core/ui/README.md). The component for the conversion between CGMES 2.4.15 and 3.0 already operates. Read the [vision](docs/vision.md), the [rules](docs/rules.md) and the [plan](docs/plan.md). The [decisions](docs/decisions.md) give the reasons.

The first system is complete and stays in the folder [backup](backup/README.md). You can still start it, but nobody extends it.

Agents write most of the code. The project owner sets the direction.

## What is here

| Folder | Content |
|---|---|
| `book` | [The book](docs/book.md) in English, German, Dutch and French |
| `core` | The new system. [core/server](core/server/README.md) tells how to start it |
| `components` | Optional parts, each with its own `README.md`. Each one operates without the others |
| `docs` | The documents |
| `lib` | [Libraries](lib/README.md) that the public Maven repository does not have |
| `tools` | The checks of the documents, the isolation, the size and the security |
| `backup` | [The first system](backup/README.md) |

## Read the book

The book is at <https://arne-bdt.github.io/cimnemom/>. To read it on your computer, you need Node.js 22 or later.

```text
cd book
npm ci
npm run dev
```

## Build the Java modules

You need Java 25 and Maven.

```text
mvn package
```

[AGENTS.md](AGENTS.md) contains all commands and the rules for changes.

## License

Apache License 2.0. The file [NOTICE](NOTICE) lists the parts with other licenses.

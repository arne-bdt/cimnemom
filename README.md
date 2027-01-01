# cimnemom and the Semantic Guide for CIM/CGMES

<img src="book/public/logo.svg" alt="The logo: three cinnamon buns, connected in the middle" width="140" align="right">

This repository contains two projects about CIM (Common Information Model) and CGMES, the format for network models of European grid operators.

1. **Semantic Guide for CIM/CGMES**: an interactive book that operates fully in the browser. The reader can run and change each SPARQL and SHACL example.
2. **cimnemom** (CIM-based NEtwork MOdel Management): an open source system for the network models of grid operators.

## State: a fresh start

We build cimnemom again from the start, with a small core and optional components. The first part operates: import, edit, preview, conflicts, undo and restart. The component for the conversion between CGMES 2.4.15 and 3.0 already operates, too. Read the [vision](docs/vision.md), the [rules](docs/rules.md) and the [plan](docs/plan.md). The [decisions](docs/decisions.md) give the reasons.

The first system is complete and stays in the folder [backup](backup/README.md). You can still start it, but nobody extends it.

Agents write most of the code. The project owner sets the direction.

## Try it

You need Docker. This command makes and starts everything. It is the same in PowerShell, and the first time it needs some minutes:

```text
docker compose up --build --wait
```

1. Open <http://localhost:8080> and log in as Ada. Open the same address in a private window, and log in as Ben.
2. Ada drops four files on the page: the two `.xml` files of the folder `core/server/src/test/resources/hammarvattnet` and the two `.rdf` files of `core/server/src/test/resources/schemas`. She enters a name, and selects "Import". EQ applies for the complete study, and SSH for one hour. Then she saves.
3. Ada and Ben open the study. Ada selects the small square on the line `L1_ST2-ST3` near HAMMARVATTNET, and sets "Open" to yes. Ben does the same on the line `L2_ST3-ST6`.
4. Ben selects "Look and save". The system finds no problem.
5. Ada also selects "Look and save", and saves. Ben now sees that both changes together disconnect HAMMARVATTNET.

For a conflict, both search `HAMMARVATTNET_G1` and give the synchronous machine a different value for `p`.

`docker compose down` stops the system. With `-v`, it also deletes the data. If a different program uses the port, set a different one first: `$env:PORT = 8081`. If the first system still operates on your computer, `docker compose -p cimnemom stop` stops it and keeps its data.

## What is here

| Folder | Content |
|---|---|
| `book` | [The book](docs/book.md) in English, German, Dutch and French |
| `core` | The new system: the [server](core/server/README.md) and the [pages](core/ui/README.md) |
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

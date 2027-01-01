# The First System

This folder contains the first version of cimnemom with its web interface, its modules for power flows, its demo and its documents. It is the state of the commit `17238f50` of 2027-01-01. The Git tag `first-system` marks this commit.

**This folder is only for reading.** Nobody changes it. New code does not use it. If a part is good, copy it into the new system and clean it there. The [decisions](../docs/decisions.md) give the reasons for the fresh start.

## Start it

You need Docker with Compose. Start all commands in this folder:

```text
cd backup
docker compose -f compose.demo.yaml up --build --wait
```

Then open `http://localhost:8080`. [The README of the first system](docs/first-system.md#try-the-demo) contains the users of the demo and the start without the demo.

To build only the Java modules, use `mvn package`. They need Java 25. To build the web interface, use `npm ci`, then `npm run ui:build`.

## Differences from the commit

- The book, the converter and their tests are not here. They are still in use, in `book` and `components/converter`.
- Some paths are different. The folder `lib` is a copy, thus this folder needs nothing from outside. Only four unit tests of the web interface read files of the book.
- Nothing operates in GitHub Actions. The workflows, the tools for the tests and the tools for the documents are only here to read.

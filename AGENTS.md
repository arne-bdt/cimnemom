# Project instructions

cimnemom is a new start. The first system is in `backup`, and the [decisions](docs/decisions.md) tell why.

## Commands

- `python tools/docs.py check`: examine the language and the links of the documents. Run this command before each commit.
- `npm ci`: install the libraries of the book. This needs Node.js 22 or later.
- `npm test`: run the unit tests of the book.
- `npm run book:dev`: show the book in a browser while you write.
- `npm run book:build`, then `npm run test:browser`: build the book and run its browser tests.
- `npm run book:languages`: list the outdated and incorrect translations. After a change of an English page, read [Translate the book](docs/book-translation.md).
- `npm run lint`: examine the JavaScript code.
- `mvn package`: build all Java modules and run their tests. This needs Java 25. `-pl components/NAME` selects one component.
- `mvn test -pl book/jena`, then `npm run test:jena`: compare the examples of the book with Apache Jena.
- `mvn compile spotbugs:check`: examine the Java code.
- `python -m unittest discover -s tools` and `python -m unittest discover -s book/tests`: run the tests of the Python programs.

## Where to find information

Read only the file that you need for the task.

| Question | File |
|---|---|
| What is the system for, and what is it not? | `docs/vision.md` |
| Which rules always apply? | `docs/rules.md` |
| What must operate, and how do we test it? | `docs/scenarios.md` |
| What are the modules, types, tables and addresses? | `docs/architecture.md` |
| What comes next, and when do we stop? | `docs/plan.md` |
| What does a word mean? | `docs/glossary.md` |
| Why did we decide this? | `docs/decisions.md` |
| How does the book operate, and how do I translate it? | `docs/book.md`, `docs/book-translation.md` |
| How does a component operate? | `README.md` in its folder in `components` |
| Which errors do the files of ENTSO-E contain? | `docs/entsoe-findings.md` |
| How did the first system solve a problem? | `backup/docs` and `backup/src` |
| Which background information is there? | `resources/index.md`, which is private and not a part of the project |

You can update `resources/index.md` and the structure of `resources`, and download more documents. Put other repositories only into `resources/external_repositories`.

## Rules for the system

1. Follow the [ten rules](docs/rules.md) and keep the system simple. A new basic concept needs the agreement of the project owner. Examples are a new state of the data or a new word for users.
2. Do not invent a need. If a need is not clear, ask. An optional component comes back only if the project owner asks for it.
3. A component uses only the small public interface of the core. It has its own tables, tests, configuration and pages, and a README of one page.
4. You can delete each optional component, and the rest builds, passes its tests and runs. The core never contains the name of a component.
5. Users see only these words for the basic concepts: master data, project, study, change, result.
6. Each limit has a setting in a configuration file, with a default. Do not write a fixed limit into the code. Have few limits.
7. Nobody uses the system at this time. Do not write code for the migration or the compatibility with the first system.

## Rules for `backup`

8. The folder `backup` is only for reading. Do not change it.
9. No build and no program uses a file from `backup`. Copy a good part, clean it, and delete what the new system does not need.

## Rules for the work

10. Agents decide, and the project owner approves only basic rules. `docs/decisions.md` contains only basic decisions. Write the reasons for details into the commit.
11. Each fact has one location. Link to the fact. Do not copy it.
12. Change the documents, the code and the tests together.
13. Write all documents in Simplified Technical English, and keep them short. Use the `asd-ste100` skill for difficult text.
14. The folder `resources` is private. Do not commit or publish its files, and do not copy their text into files that Git tracks. Exceptions are the ReliCapGrid models and the ENTSO-E vocabularies. Their licenses permit this. Keep the license and the source with each copy.

## Rules for the book

15. Explain ideas in new words, and cite the official ENTSO-E publications. Do not include the project notes from `resources`, or the names of companies and partners from them.
16. Keep the public addresses of the pages and of their headings.
17. A translation must read as if an author wrote it in this language.

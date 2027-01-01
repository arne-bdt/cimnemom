# Project instructions

cimnemom is a new start. The first system is in `backup`, and the [decisions](docs/decisions.md) tell why.

## Commands

- `python tools/docs.py check`: examine the language and the links of the documents. Run this command before each commit.
- `python tools/budget.py`: compare the size of the core and of the documents with the budget.
- `python tools/isolation.py -o`: build the repository without components and with each one. The options go to Maven. `--share=1/4` does only a part of the builds.
- In the folder `book`, `npm ci`: install the libraries of the book. This needs Node.js 22 or later.
- In the folder `book`, `npm test`: run its unit tests. `npm run lint` examines its JavaScript code.
- In the folder `book`, `npm run dev`: show the book in a browser while you write.
- In the folder `book`, `npm run build`, then `npm run test:browser`: build the book and run its browser tests.
- In the folder `book`, `npm run languages`: list the outdated and incorrect translations. After a change of an English page, read [Translate the book](docs/book-translation.md).
- In the folder `core/ui`, `npm ci`, then `npm run build`: build the pages. Do this before `mvn package`. `npm test` runs their unit tests.
- In the folder `core/ui`, `npm run test:browser`: run the browser tests of the pages and of the components. They need `mvn package` and Docker.
- `mvn package`: build all Java modules and run their tests. This needs Java 25. `-pl components/NAME -am` selects one component and the core.
- `mvn test -pl book/jena`, then `npm run test:jena` in the folder `book`: compare the examples of the book with Apache Jena.
- `docker compose up --build --wait`: start the system on port 8080. The [page of the server](core/server/README.md#start) tells how to start it without an image.
- `mvn test-compile spotbugs:check`: examine the Java code.
- `python tools/measure/measure.py --help`: measure the core with large data. This needs Docker and private files.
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

1. Follow the [ten rules](docs/rules.md), the [words for users](docs/vision.md#the-five-words) and the [rules for components](docs/architecture.md#how-a-component-joins). Keep the system simple. A new basic concept needs the agreement of the project owner. Examples are a new state of the data or a new word for users.
2. Do not invent a need. If a need is not clear, ask. An optional component comes back only if the project owner asks for it.
3. Each limit has a setting in a configuration file, with a default. Do not write a fixed limit into the code. Have few limits.
4. Only the project owner increases a number in `tools/budget.json`, in its own commit with the reason.
5. Nobody uses the system at this time. Do not write code for the migration or the compatibility with the first system.

## Rules for `backup`

6. The folder `backup` is only for reading. Do not change it.
7. No build and no program uses a file from `backup`. Copy a good part, clean it, and delete what the new system does not need.

## Rules for the work

8. Agents decide, and the project owner approves only basic rules. `docs/decisions.md` contains only basic decisions. Write the reasons for details into the commit.
9. Each fact has one location. Link to the fact. Do not copy it.
10. Change the documents, the code and the tests together.
11. Write all documents in Simplified Technical English, and keep them short. Use the `asd-ste100` skill for difficult text.
12. The folder `resources` is private. Do not commit or publish its files, and do not copy their text into files that Git tracks. Exceptions are the ReliCapGrid models and the ENTSO-E vocabularies. Their licenses permit this. Keep the license and the source with each copy.

## Rules for the book

13. Explain ideas in new words, and cite the official ENTSO-E publications. Do not include the project notes from `resources`, or the names of companies and partners from them.
14. Keep the public addresses of the pages and of their headings.
15. A translation must read as if an author wrote it in this language.

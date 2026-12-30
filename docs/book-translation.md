# Translate the Book

These instructions are for the writers of the German, Dutch and French pages of the book. The [design](design/book-examples.md#pages-in-each-language) tells how the languages operate.

## The files

| Content | File |
|---|---|
| English page, the original | `src/book/PAGE.md` |
| Translated page | `src/book/LANGUAGE/PAGE.md`, with `de`, `nl` or `fr` as the language |
| Titles in the sidebar, buttons, messages, texts of the diagrams, note | `src/book/lib/texts/LANGUAGE.js` |
| Terms in four languages | `src/book/terms.json` |
| Queries, shapes and data | `src/book/public`. All languages use the same files. |

The start page is `index.md`. Its title is the same as `site.title` in the file with the texts. A language does not need all pages. Links to a missing page go to the English one.

## Write a page

1. Copy the English page into the folder of the language, with the same name.
2. Translate the text. Use the words of `terms.json`.
3. Give each heading below the title the anchor of the English page, for example `## Kisten in Kisten {#boxes-in-boxes}`. The title of the page needs no anchor. In a browser, the address of the English heading shows its anchor.
4. Keep the links as they are, for example `./identity#the-mrid`. Do not add the language. The address of `./data/svedala.trig.txt` also stays the same.
5. Keep each `<cim-example src="..."></cim-example>` and each diagram, for example `<SvedalaMap />`, in the same sequence. Do not add a `lang` attribute. The build does this.
6. Keep the blocks of code and the names in `code`. You can translate the comments of a block that starts with a language, for example `sparql`. In a drawing, which is a block without a language, translate the words.
7. Translate the titles of the boxes, for example `::: tip Try it`. A box without a title gets an English one.
8. Record the version of the original: `npm run book:languages -- stamp de/PAGE`. This writes the line `original` into the front matter. Do not write it yourself.

## Rules for the text

- Write in the way of a grid operator who explains something to a colleague, and not word for word. [Simplified Technical English](../AGENTS.md#rules) applies only to English documents.
- Use "Sie" in German, "je" in Dutch and "vous" in French. The buttons and messages use the same form.
- Use the numbers of the language in the text, for example `3.536` in German for the English `3,536`. The numbers in a result of an example do not change.
- The results, the names of the variables, the comments and the messages in the example files are in English. If a reader needs such a word to understand the page, explain it in the text.
- If the text names a button of an example, use the word from the file with the texts, for example **Ausführen** for **Run**.
- The web interface of cimnemom is in English. Keep the names of its menus and buttons in English, and explain them where this helps.

## Write for native readers

A page must read as if an author wrote it in this language. A correct translation is not sufficient.

1. Close the English page, and read only the translated page from start to end. Mark each sentence that you must read again, or that nobody says in a control room.
2. Write these sentences again from their meaning. You can divide, join or move sentences.
3. Replace an idiom, a joke or an image by one that this language has. Do the same with a heading.
4. Then compare the page with the English one. All facts, numbers, conditions and warnings must still be there, and no new ones.

These faults were the most frequent ones:

| Fault | Example |
|---|---|
| A sentence with the words and the sequence of the English one | German "Mehr Zeit verdienen danach …", from "… deserve more time". Better: "Nehmen Sie sich danach Zeit für …" |
| A condition that looks like an instruction | German "Importieren Sie die Datei zweimal, …". Better: "Wenn Sie die Datei zweimal importieren, …" |
| An unclear "it" or "this", most of all in a heading | French "Cassez-la". Better: "Mettez la règle à l'épreuve" |
| A verb that this language does not use with the noun | French "choisir" for a button. Better: "cliquer sur" |
| A short part of a sentence that sounds natural only in English | Dutch "Geen warme dag." Better: "Nee, een warme dag was het niet." |

Do not change a sentence only because a different one is also possible. If a word of `terms.json` sounds wrong, change the sentence or report the word.

## Check a language

| Command | What it does |
|---|---|
| `npm run book:languages -- de` | List the missing and the outdated pages of one language, and all problems |
| `npm run book:languages` | Show a summary of all languages |
| `npm test -- tests/book/languages.test.js` | Run the same check as a test, and compare the files with the texts |
| `npm run book:dev` | Show the book. Start it again after you add a page: the sidebar reads the folders only at the start. |
| `npm run book:build` | Build the book and find links to pages that do not exist |

## After a change of an English page

The translations of this page are now outdated. The book tells this to its readers, and the tests still pass. Translate the change, and use the command `stamp` again. If you only corrected a typing error, `stamp` alone is sufficient.

If you change a word in `terms.json`, change it on all pages of that language too.

If you delete an English page, delete its translations too. If you add a page, add its title to all four files with the texts.

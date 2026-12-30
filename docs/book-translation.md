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
3. Give each heading below the title the anchor of the English page, for example `## Boxen in Boxen {#boxes-in-boxes}`. The title of the page needs no anchor. In a browser, the address of the English heading shows its anchor.
4. Keep the links as they are, for example `./identity#the-mrid`. Do not add the language. The address of `./data/svedala.trig.txt` also stays the same.
5. Keep each `<cim-example src="..."></cim-example>` and each diagram, for example `<SvedalaMap />`, in the same sequence. Do not add a `lang` attribute. The build does this.
6. Keep the blocks of code and the names in `code`. You can translate the comments of a block that starts with a language, for example `sparql`.
7. Translate the titles of the boxes, for example `::: tip Try it`. A box without a title gets an English one.
8. Record the version of the original: `npm run book:languages -- stamp de/PAGE`. This writes the line `original` into the front matter. Do not write it yourself.

## Rules for the text

- Write in the way of a grid operator who explains something to a colleague, and not word for word. [Simplified Technical English](../AGENTS.md#rules) applies only to English documents.
- Use "Sie" in German, "je" in Dutch and "vous" in French. The buttons and messages use the same form.
- Use the numbers of the language in the text, for example `3.536` in German for the English `3,536`. The numbers in a result of an example do not change.
- The results, the names of the variables, the comments and the messages in the example files are in English. If a reader needs such a word to understand the page, explain it in the text.
- If the text names a button of an example, use the word from the file with the texts, for example **Ausführen** for **Run**.
- The web interface of cimnemom is in English. Keep the names of its menus and buttons in English, and explain them where this helps.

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

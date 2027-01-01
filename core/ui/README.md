# The pages

The pages use Svelte and Carbon. They get all data from the [addresses of the server](../server/README.md), and their own program contains no data.

## Commands

| Command | Effect |
|---|---|
| `npm ci` | Install the libraries. This needs Node.js 22 or later |
| `npm run dev` | Show the pages while you write. The data comes from a server on port 8080, or from the address in `CIMNEMOM` |
| `npm run build` | Build the pages. The next `mvn package` puts them into the program |
| `npm test` | Run the unit tests |
| `npm run test:browser` | Run the browser tests. They start the program from `mvn package`, and a database in Docker |

## The pages

- **All studies** (`#/`): one tile for each study. Files that a person drops here become a new study.
- **The study** (`#/study:ID/OBJECT`): the drawing of the grid, the objects, and beside them one object or the history. All data contains the unsaved change of the person.
- **Your unsaved change** (`#/change/study:ID`): the findings, the conflicts, the old and new values, and the button to save.

## Rules

- All sentences are in `src/lib/texts.js`. A test finds sentences at other places, and the words that people must not see.
- Names of classes and properties come from the schema. Only `grid.js` and `symbols.js` know names of CIM, for the drawing and the symbols. A class without a symbol gets a circle.
- The drawing appears only if the server sends all substations in one list. Its positions depend only on the lines, so that a switch never moves it.
- All times are in the time zone of the browser.
- When a person saves, the server sends an event, and each page reads its data again. It does not change a field that a person edits at this moment.

## The part of a component

If a component has the file `ui.js` in its resources, the pages load it. The file has no libraries of the core:

```js
export const start = ({ get }) => ({
  // get(path, parameters) asks an address of this component.
  marks: async ({ grid, at }) => [{ object: 'urn:uuid:…', code: 'too-high' }],
})
```

`marks` gives objects that need attention in this grid. `code` is a sentence in the file `texts.json` of the component. An error in this file has no effect on the other pages. Browser tests of a component are in its folder `src/test/ui`.

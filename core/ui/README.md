# The pages

The pages use Svelte and Carbon. They get all data from the [addresses of the server](../server/README.md), and their own program contains no data.

## Commands

| Command | Effect |
|---|---|
| `npm ci` | Install the libraries. This needs Node.js 22 or later |
| `npm run dev` | Show the pages while you write. The data comes from a server on port 8080, or from the address in `CIMNEMOM` |
| `npm run build` | Build the pages. The next `mvn package` puts them into the program |
| `npm test` | Run the unit tests, also those of the components (`src/test/ui/*.test.mjs`) |
| `npm run test:browser` | Run the browser tests. They start the program from `mvn package`, and a database in Docker |

## The pages

- **All studies** (`#/`): one tile for each study. Files that a person drops here become a new study.
- **The study** (`#/study:ID/OBJECT`): the drawing of the grid, the objects, and beside them one object or the history. All data contains the unsaved change of the person.
- **Your unsaved change** (`#/change/study:ID`): the findings, the conflicts, the old and new values, and the button to save.

## Rules

- All sentences are in `src/lib/texts.js`. A test finds sentences at other places, and the words that people must not see.
- Names of classes and properties come from the schema. Only `symbols.js` knows names of CIM. A class without a symbol gets a circle.
- The pages do not draw a grid. A component can do this.
- All times are in the time zone of the browser.
- When a person saves, the server sends an event, and each page reads its data again. It does not change a field that a person edits at this moment.

## The part of a component

If a component has the file `ui.js` in its resources, the pages load it. The file has no libraries of the core:

```js
export const start = ({ get, text }) => ({
  // get(path, parameters) asks an address of this component. text(code, values) makes a sentence from its texts.json.
  picture: (element) => ({
    async show({ grid, at, round, selected, isChanged, isMarked, link }) { /* draw into the element */ },
  }),
})
```

- `picture` is optional. The pages call it for each place with a drawing, and then `show` after each change of these values.
- `grid` and `at` are the address and the time. `round` is different if the data is new.
- `selected` is the identifier of an object or null. `isChanged(id)` and `isMarked(id)` tell if the person changed the object, and if a finding is about it. `link(id)` is its address in the browser.
- The colours are variables of CSS, for a light and a dark screen: `--mine`, `--warning`, `--warning-text`, `--stop`, `--card`, and those of Carbon, for example `--cds-text-primary`.
- An error in this file has no effect on the other pages.
- Tests of a component are in its folder `src/test/ui`: unit tests `*.test.mjs` and browser tests `*.spec.mjs`.

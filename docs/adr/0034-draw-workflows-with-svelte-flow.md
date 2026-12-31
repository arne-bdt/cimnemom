# 34. Draw workflows with Svelte Flow

Date: 2026-12-31

## Status

Accepted

## Context

The page of a run and the page of a workflow need a diagram (`req~ui-workflow-diagram~1`). An editor with the same diagram follows later. The project owner approved drafts for the two. The diagram must use the themes of Carbon, operate with the keyboard, and obey the content rules of the page. The license must permit an open-source project.

## Options

1. Svelte Flow. Svelte components are the boxes, and the editor gets its functions for moving and connecting. The disadvantages are 12 more packages and a visible link to its project.
2. An own SVG drawing. It is sufficient for a run and needs no package. The editor would then need much own code for the pointer.
3. bpmn-js. It draws only BPMN, and our definitions are not BPMN.

The calculation of the positions is a separate question. Dagre and ELK are usual libraries for it. A trial compared them with an own calculation of approximately 100 lines.

## Decision

We use option 1, and we calculate the positions with own code (`src/ui/lib/workflowgraph.js`).

| Part | License |
|---|---|
| `@xyflow/svelte`, `@xyflow/system`, `@svelte-put/shortcut` | MIT |
| The `d3` packages that it uses | ISC, and BSD 3-Clause for `d3-ease` |

## Consequences

- One diagram operates for definitions, runs and the later editor.
- The own calculation puts a free place into each column that a long condition crosses. Thus no arrow crosses a box. Its result does not change with a new version of a library.
- The browser loads the library only on the two pages. The [design](../design/web-interface-workflows.md#diagram-of-the-steps) tells how.
- The build writes the licenses of all packages into the file `licenses.md`. The parts lists (SBOM) read the packages from `package-lock.json`. Thus an update needs no work by hand.
- The link "Svelte Flow" stays visible. Its authors ask for this from users without a subscription.
- The library follows the theme of the operating system. Our styles replace its colors with the variables of Carbon.

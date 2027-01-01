# Supply

This component tells before a save which substations lose their connection to the grid. It adds one check with the name `supply/connection`. An administrator can make it necessary for each save. It also draws the grid in the pages.

## What it examines

The check reads the grid at each time in the change, before and after it. It follows the conducting equipment from node to node. Equipment connects nothing if one of these statements applies:

- the switch is open (`Switch.open`)
- it is not in service (`Equipment.inService`).

A disconnected terminal (`ACDCTerminal.connected`) interrupts only its own end.

If a change divides a connected part of the grid, the piece with the most substations is the rest of the grid. All substations in the other pieces lose their connection to it. If two pieces are equal, the sequence of the names decides.

## What it tells

| Code | Meaning | Values |
|---|---|---|
| `lost` | The change alone is the cause | `substations`, `rest` |
| `lost-together` | A saved change already interrupted a different way to the rest | `substations`, `rest`, `equipment`, `who`, `at` |

For `lost-together`, the check searches the shortest way back to the rest through equipment that a saved change interrupted. It names the newest of these changes. If you cannot see this change, the code is `lost`. A long list of substations contains three names and the number of the others.

The file `texts.json` contains the sentences for the pages.

## The drawing

`GET /api/components/supply/picture?grid=&at=` gives the substations as `places`, and the `lines` between them. Each line has two ends with the nearest switch, or the open one. A place without a name is a point outside of all substations, where lines meet.

The file `ui.js` draws this. The positions depend only on the lines, so a switch never moves the drawing. If the screen has not sufficient space for all substations, only the numbers appear.

## Limits

- It does not know which piece has sufficient generation. A lost piece with a large power plant gives the same finding as one without.
- It calculates no voltages, no flows and no overload.
- It knows connectivity nodes, and no topological nodes. Data without connectivity nodes gives no finding and no drawing.
- A substation with different voltage levels can have more than one piece. The check uses the piece with the most substations.
- A substation that the change adds or deletes gives no finding.
- The drawing shows equipment with more than two ends as one line between the first two places.

## Without this component

Delete this folder and its line in the `pom.xml` of the repository. Nothing else refers to it.

# Supply

This component tells before a save which substations lose their connection to the grid. It adds one check with the name `supply/connection`. An administrator can make it necessary for each save. It also marks the substations without a connection in the drawing of the grid.

## What it examines

The check reads the profiles EQ and SSH of each time in the change, before and after it. It follows the conducting equipment from node to node. Equipment connects nothing if one of these statements applies:

- the switch is open (`Switch.open`)
- one of its terminals is disconnected (`ACDCTerminal.connected`)
- it is not in service (`Equipment.inService`).

If a change divides a connected part of the grid, the piece with the most substations is the grid. All substations in the other pieces lose their connection. This also applies if such a piece contains a generator, because a small generator cannot supply its neighbours safely.

## What it tells

| Code | Meaning | Values |
|---|---|---|
| `lost` | The change alone is the cause | `substations` |
| `lost-together` | A saved change already interrupted a second way to the grid | `substations`, `equipment`, `who`, `at` |

For `lost-together`, the check searches the open equipment at the border of the lost piece. It shows the newest saved change of this equipment. If you cannot see this change, the code is `lost`.

The file `texts.json` contains the sentences for the pages.

`GET /api/components/supply/state?grid=&at=` gives the substations that have no connection in this grid: `{"separated": ["urn:uuid:…"]}`. The file `ui.js` uses it for the drawing.

## Limits

- The drawing marks all substations outside of the largest piece. This is not correct for a grid with two separate areas.
- It calculates no voltages, no flows and no overload.
- It knows connectivity nodes, and no topological nodes. Data without connectivity nodes gives no finding.
- A substation with different voltage levels can have more than one piece. The check uses the piece with the most substations.
- A substation that the change adds or deletes gives no finding.

## Without this component

Delete this folder and its line in the `pom.xml` of the repository. Nothing else refers to it.

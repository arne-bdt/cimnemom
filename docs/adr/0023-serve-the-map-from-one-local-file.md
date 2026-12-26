# 23. Serve the map from one local file

Date: 2026-12-25

## Status

Accepted

## Context

The project owner wants a background for the map (`req~map-background~1`). The server must be local, the update must be easy, and the licenses must agree with an open-source project. The browser must not tell a different server which area the user looks at (`req~ui-map~1`).

## Options

1. One file in the format PMTiles, with vector data of OpenStreetMap from Protomaps. MapLibre draws it in the browser. The NMM service supplies the file, thus no additional server is necessary. The disadvantage is that the browser needs WebGL.
2. A tile server, for example TileServer GL or Martin, in one more container. It can also supply images for browsers without WebGL. The disadvantages are one more service with updates, and more configuration.
3. The usual server for OpenStreetMap images, with a database and an import. It has the newest data. The import for a country needs hours and much memory.
4. The public servers of OpenStreetMap. This tells them the visible area, and their rules do not permit heavy use.

## Decision

We will use option 1.

| Part | License |
|---|---|
| Map data | Open Database License (ODbL) 1.0, © OpenStreetMap contributors. Some data is from Natural Earth, in the public domain. |
| MapLibre GL JS, `pmtiles`, `@protomaps/basemaps` | BSD 3-Clause. The design of the map style is CC0. |

## Consequences

- The licenses permit the use in this project. The map must show the source of the data. The files with the licenses are next to the program.
- The repository and the images contain no map. The operator gets it, because each operator needs a different area.
- A person who gives the map file to other persons must obey the ODbL.
- Protomaps keeps its builds only for some days. If this service stops, `src/map/update.sh` can use a different address, or the operator can make the file with Planetiler.
- The size of the file depends on the area and the zoom level. The [guide for operators](../operator-guide.md#add-a-background-for-the-map) contains examples.

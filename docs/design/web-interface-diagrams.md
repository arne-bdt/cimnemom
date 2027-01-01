# Design: Diagrams and Map

The requirements are in [web-interface-diagrams.md](../requirements/web-interface-diagrams.md). The general design is in [web-interface.md](web-interface.md).

### Drawing of a Diagram
`dsn~ui-diagram~3`

Status: approved

The browser draws the diagram as SVG without a library. A context can contain diagrams from all profiles that create the class `Diagram`. The page draws 60,000 points at most.

If the orientation is positive, the page changes the sign of `y`, because `y` goes down in SVG. A part with one point gets a [symbol](#symbols), and a part with more points is a line or an area.

The data does not contain the size of the symbols. The page calculates it from the usual distance between two symbols.

The user can change the visible area with the pointer, the buttons and the keyboard. The page shows as many names as fit without an overlap: first the titles, then the objects with a value, then the lines. A search finds an object by its name, thus a user does not need the pointer.

Each name has six possible places around its object, and a title has four. The name of a line can also be beside other parts of the line. The page selects the place that hides the fewest symbols and lines. If each place hides a symbol or many lines, the name waits until the user makes the picture larger. The edge of the visible area cuts no name. If only the value fits, the page shows the value. Above 3000 visible parts, the names avoid only other names.

Covers:
- `req~ui-diagram~2`

Needs: impl, utest

### Drawing of an Object
`dsn~ui-find-drawing~1`

Status: approved

The address of a drawing can contain an object and no diagram. The page then finds the drawing in this sequence:

1. The diagram of the data that contains the object. If there are more, the one with the fewest parts applies, because it shows the most details. The page has links to the others.
2. A drawing of the substation of the object, or of the substations at the two ends of a line. The page calculates it in the same way as a [new diagram](#diagram-of-a-substation). It is only on this page, and the page tells this.
3. If the data does not tell the substation, the page has a link to the object.

Without an object, the largest diagram applies. Without a diagram, the page draws the complete grid without its equipment.

The page selects the object and shows the area around it.

Covers:
- `req~ui-find-drawing~1`

Needs: impl, utest

### Drawing of the Map
`dsn~ui-map~1`

Status: approved

The map uses the same drawing as the diagram. For the coordinate system EPSG:4326, `xPosition` is the longitude and `yPosition` is the latitude. The page uses the Mercator projection and draws lines for the degrees.

For a different coordinate system, the page draws the coordinates without a projection and shows a message. If the data contains more than one system, the locations with longitude and latitude have priority. The page shows the number of the other locations.

Without a map file, the map shows only the lines for the degrees. With a map file, it has a [background](#background-of-the-map).

Covers:
- `req~ui-map~1`

Needs: impl, utest

### Background of the Map
`dsn~map-background~1`

Status: approved

The decision is in [ADR 23](../adr/0023-serve-the-map-from-one-local-file.md). MapLibre draws the background below the SVG drawing. The drawing controls the position: for each change of the visible area, the page calculates the center and the zoom level of the background.

- The page asks the service for the file. Without the file, it does not load MapLibre, which has 1.5 MB.
- The colors are only gray, in a light and a dark form. Thus the colors of the grid stay clear.
- The page uses the fonts of the computer and no images. A map style usually gets these files from a different server.
- The page omits the layer with the land cover, because its data has a different license.
- The map shows "© OpenStreetMap contributors" with a link.
- A browser without WebGL shows the map without a background.

Covers:
- `req~map-background~1`

Needs: impl, utest

### Delivery of the Map File
`dsn~map-delivery~1`

Status: approved

The setting `nmm.map-directory` is a directory with the file `map.pmtiles`. The NMM service supplies this file at `/map.pmtiles`. No other file of the directory is available.

The browser reads only the necessary parts of the file, with the HTTP header `Range`. The `ETag` changes with the date and the size of the file. If the operator replaces the file, the browser reads its directory again.

Covers:
- `req~map-background~1`

Needs: impl, utest

### Update of the Map File
`dsn~map-update~1`

Status: approved

The script `src/map/update.sh` finds the newest build of Protomaps. The program `pmtiles` then gets only the parts for the selected area and zoom levels. The script writes a temporary file and examines it. Only then, it replaces the old file in one step. Thus the services do not stop.

The source of the map sees the selected area and the address of the computer. It sees no data of the grid. An operator who wants to hide the area can select a larger one, or copy a file into the volume.

The image `cimnemom-map-update` contains the script. Its container has a network of its own.

Covers:
- `req~map-background~1`

Needs: impl, utest

### Symbols
`dsn~ui-symbols~1`

Status: approved

We drew all symbols for this project as SVG paths in `src/ui/packages/drawing/symbols.js`. They have the usual form of electrical diagrams, but they are not copies from a standard. The database of IEC 60617 has a license that does not permit copies.

A class without its own symbol uses its nearest superclass in the schemas, and at the end a circle. Three symbols need more data than the class:

- A transformer has two or three circles, and an arrow if it has a `PhaseTapChanger`.
- A machine shows the type of its generating unit, for example wind.
- A shunt with a negative susceptance is a reactor.

A switch shows its state from `Switch.open`, or from `Switch.normalOpen` if there is no state. A full square is a closed breaker.

The page does not use `DiagramObjectStyle`. Its value is only a name, and no standard tells how to draw it.

Covers:
- `req~ui-symbols~1`

Needs: impl, utest

### Colors of the Voltages
`dsn~ui-voltage-colors~1`

Status: approved

The color belongs to the number in `BaseVoltage.nominalVoltage`, and not to the object. Each of eight groups of voltages has one color, for example 180 kV to 280 kV. Voltages in the same group have different shades of the color, with four shades at most. All voltages that the grid uses decide, thus all diagrams of a context use the same colors.

A program compared the colors for persons with different types of color blindness. Neighbors in the list of voltages have a large difference. The colors for the dark appearance are separate. The list of the colors is the legend, and a click in it shows only these voltages.

The voltage of an object comes from its base voltage, its voltage level, its bay or its node. The circles of a transformer have the colors of their sides. The page compares the location of the neighbors, because a diagram can contain a transformer upside down.

Covers:
- `req~ui-voltage-colors~1`

Needs: impl, utest

### Loading and Voltage
`dsn~ui-results~4`

Status: approved

The page reads the power flow only if the user selects a mode that needs it. It uses `SvPowerFlow` of the terminals. If a line has no such values, the page calculates its flow:

1. If the flows of all other equipment at a node of the line are known, their sum gives the flow. A line behind an open switch thus has no flow, although its ends can have different voltages.
2. Otherwise, the page uses `SvVoltage` and the usual pi circuit.

The text then contains the word "calculated".

The loading is the flow divided by the lowest permanent limit (PATL) at each end. The larger of the two ends applies. The limit is a `CurrentLimit`, an `ApparentPowerLimit` or an `ActivePowerLimit`. A `CurrentLimit` needs the voltage at this end. If there is no `SvVoltage`, the nominal voltage applies, and the text tells this. Temporary limits do not apply. Without a flow or a limit, the object is grey.

A context can contain more than one SV with the same terminal, for example after a new power flow for two authorities. Then the newest SV of this terminal applies, and its voltage comes from the same SV. The page reads this data in the [view of the files](power-flow.md#one-graph-for-each-model), because only this view tells the SVs apart. If the SVs came with the same commit, the sequence of their names decides.

The page [Results](web-interface-data.md#results-of-a-power-flow) uses the same function.

The colors go from green to red, with steps at 50, 80 and 100 percent. Exactly 100 percent satisfies the limit. The width of a line repeats this information. The value is next to the name of the object, and the names of the highest loadings come first. The voltage is relative to the nominal voltage, from blue to red. The details of an object also contain its voltage in kV. Next to the drawing is a list of the worst values.

If the context marks the results as outdated, the page shows a warning above the drawing. If a context has no results, the page tells the reason.

Covers:
- `req~ui-results~1`

Needs: impl, utest

### Areas with High or Low Voltage
`dsn~ui-voltage-map~1`

Status: approved

In the mode for voltages, colored areas are behind the drawing. The value of a place is the mean of the near values, and a near value has more weight. A place without a near value has no color. The areas are only a help for the eye, because a voltage between two nodes does not exist.

Covers:
- `req~ui-results~1`

Needs: impl, utest

### Direction of the Flow
`dsn~ui-flow~1`

Status: approved

An arrow in the middle of a line shows the direction of the active power. The data does not tell which end of the drawn line belongs to which terminal. Thus the page compares the ends with the locations of the neighbors in the drawing. If the answer is not clear, there is no arrow. If the colors show the voltage levels, the power is next to the name of each line. The arrows do not move. The reason is in the [research](../research/grid-drawings.md).

Covers:
- `req~ui-results~1`

Needs: impl, utest

### Supply
`dsn~ui-supply~1`

Status: approved

The page connects all nodes through closed switches, lines and transformers. A part with a generator, a converter or an injection has supply. The other parts have dashes and a warning color. This mode needs no power flow. It does not examine if the energy of the sources is sufficient.

Covers:
- `req~ui-supply~1`

Needs: impl, utest

### Order in a Generated Diagram
`dsn~diagram-order~1`

Status: approved

The decision is in [ADR 22](../adr/0022-calculate-diagrams-in-the-browser.md). The code is in `src/ui/packages/diagrams/layout.js`.

The [requirement](../requirements/web-interface-diagrams.md) gives the first four groups. Compensation follows, then lines and all other objects. In a group, the name decides, and then the identifier. A number in a name counts as a number, thus "Line 2" is before "Line 10".

The first object of a bay decides the place of the complete bay. A bay with only switches, for example a coupler, is thus between the transformers and the loads.

The comparison does not use the language of the computer. The calculation of the places uses only operations with an exact standard. Thus each browser gives the same result.

Covers:
- `req~generated-diagrams~1`

Needs: impl, utest

### Diagram of a Substation
`dsn~substation-diagram~1`

Status: approved

Each voltage level has horizontal busbars. The page finds the shortest way from the busbars to all nodes through the switches. Each bay is a tree below the busbars. A bay with the lower side of a transformer is above the busbars, because the transformer is in the higher level.

- A second way to the busbars is next to its bay, for example for a double busbar or for two breakers.
- A node without a busbar becomes a line if it has six or more connections, or if its part has no busbar.
- If the data contains no nodes, the equipment has no connections. The page does not guess them.
- Lines that leave the substation end at the bottom of the drawing.

The diagram contains one part for each object, one part for each terminal, and a point for a node with three or more connections. A dot shows a connection. Two lines that cross without a dot have no connection.

The equipment of a converter station on the DC side is only in the diagram of the grid.

Covers:
- `req~generated-diagrams~1`

Needs: impl, utest

### Diagram of a Grid
`dsn~grid-diagram~1`

Status: approved

If more than half of the substations have a position in the profile GL, the diagram uses these positions. Otherwise, the page calculates the places: connected substations pull each other, and all substations push each other. The start of this calculation does not depend on chance.

Then each substation gets its own cell in a table. Without equipment, a substation is one symbol, and the lines are straight. Parallel lines are next to each other. With equipment, the lines go between the rows and the columns, and each line has its own track.

A node outside of all substations is a point, for example at a border. The equivalent injections at such points are not in the diagram.

Covers:
- `req~generated-diagrams~1`

Needs: impl, utest

### Identifiers of a Generated Diagram
`dsn~diagram-identifiers~1`

Status: approved

The identifiers are UUIDs with version 5. The name of a diagram contains the graph, the selected substations and the type of the content. The name of a part contains the diagram and the drawn object. The title of the diagram is not a part of its identifier.

Thus a second calculation replaces the first diagram. The browser sends only the differences.

`crypto.subtle` does not operate on a page without HTTPS. Thus `src/ui/packages/diagrams/uuid.js` contains the hash function SHA-1.

Covers:
- `req~generated-diagrams~1`

Needs: impl, utest

### Data of a Generated Diagram
`dsn~diagram-data~2`

Status: approved

The browser sends the statements to a temporary branch, as for all [changes](web-interface-editing.md#page-with-the-changes). The user then sees the diagram, and saves or discards it.

If all substations come from one authority, the diagram belongs to it. Otherwise, it is a [shared diagram](#shared-diagrams). If the context contains DL data of this authority, the diagram goes into this data. Otherwise, the browser makes new DL data with the time of the grid. It copies the [information](contexts.md#working-data) of the grid and changes the profile. The new data uses the grid data.

Diagrams with more than 60,000 points are not possible, because the page cannot draw them.

Covers:
- `req~generated-diagrams~1`

Needs: impl, utest

### Shared Diagrams
`dsn~shared-diagrams~1`

Status: approved

The decision is in [ADR 25](../adr/0025-separate-the-views-and-share-diagrams.md). The query for the owner of each substation uses only grids, not boundaries.

A shared diagram goes into the graph `cgmes:common:DL:AUTHORITY:TIME`. The time is that of the grid with the last start. The new information contains the type, the time, the authority, the profile and one link `uses` for each grid. A `dcat:Dataset` also gets the keyword `CD`. The browser copies no other text, because it applies only to one grid.

The proposal for the authority is that of the common data in the context. The profile for diagrams has priority. Without common data, the field is empty, and the user must enter an address. The authority of one of the grids is not permitted.

All shared diagrams of one authority and one time are in the same graph. Thus their links apply together. If a new diagram adds a grid, a context needs this grid for the other diagrams also. The page tells the user before this occurs, and a different authority prevents it. The browser adds links, but it deletes none.

The [context](contexts.md#common-data-for-some-grids) decides when a shared diagram is visible. It contains the names of objects of all its grids. The [permissions](login.md) for its own authority and profile decide who can read it, not the permissions for the grids. Thus an administrator gives this permission only to users who can know these names.

Covers:
- `req~shared-diagrams~1`

Needs: impl, utest

### Packages for the Views
`dsn~view-packages~2`

Status: approved

The folder `src/ui/packages` contains five npm packages:

| Package | Content | Uses |
|---|---|---|
| `@cimnemom/cim` | Read schemas, write queries, compare a contract with the data | - |
| `@cimnemom/drawing` | Symbols, voltages, results of a power flow and the picture | `cim` |
| `@cimnemom/diagrams` | Read and calculate diagrams | `cim`, `drawing` |
| `@cimnemom/hierarchy` | Read the regions, substations and other containers | `cim` |
| `@cimnemom/map` | Read locations, draw the background | `cim`, `drawing` |

`@cimnemom/drawing` is separate, because the diagrams and the map use the same picture. Each package has an entry point `index.js` without components, thus a program with Node.js can use it. The components and the styles are separate entry points.

The packages do not know the pages, the addresses or the requests of the web interface. They return the text of a query and read its rows. The place of a new diagram in the store is a part of the web interface.

A test reads all imports. It fails if a package uses a file or a library that its `package.json` does not name. It also fails if the web interface uses a file that is not an entry point.

Covers:
- `req~view-contracts~1`

Needs: impl, utest

### Contracts of the Packages
`dsn~package-contracts~1`

Status: approved

Each package for a view has a file `contract.json`. For each function, it contains these lists:

| List | Meaning |
|---|---|
| `needs` | The data must contain one of the names in each entry |
| `uses` | Without these names, a detail is absent |
| `writes` | The schemas must contain these names, because the function makes such data |

The names have no namespace, because each version of CIM has its own. Each entry also names the usual profiles of CGMES. They are only information: the loaded schemas decide.

For example, the arrows for the flow need `SvPowerFlow.p` or `SvVoltage.v`. The loading also needs a limit. The map needs `Location.PowerSystemResources` and `PositionPoint.xPosition`.

A function compares the contract with the schemas and with the data of the context. It finds two types of gaps: no schema contains the name, or the context contains no data with it. The page disables the function and names the profile. If the context left out this profile, the page also shows the reason.

A test makes each query and finds names that are not in the contract. A different test compares the usual profiles with the schemas of CGMES 3.0.

Covers:
- `req~view-contracts~1`

Needs: impl, utest

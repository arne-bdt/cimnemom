# Design: Web Interface

The code is in `src/ui`. The web interface uses the same HTTP interfaces as other clients. For objects, it uses SPARQL. Thus each user can do the same queries in a different program. The pages contain no list of classes or profiles: all of this information comes from the schemas of the dataset. Only the [packages for the views](#packages-for-the-views) know some classes, and their contracts name them.

### Delivery of the Web Interface
`dsn~ui-delivery~2`

Status: approved

The NMM service supplies static files at the address `/`. The command `npm run ui:build` makes them from Svelte components. The page permits only scripts, styles and requests of its own service. The styles of Carbon contain links to fonts on a server of IBM, and the build deletes these links.

A name of one part, for example `/index-1a2b.js`, is a file. All functions of a dataset have a minimum of two parts. The browser always gets the newest files, because the page and its scripts must have the same version.

A user can follow a link from a different web page to the start page, because this page contains no data. The [filter](local-operation.md) rejects all other requests from different web pages.

Covers:
- `req~ui-browser~1`

Needs: impl, utest

### Overview Page
`dsn~ui-overview~1`

Status: approved

The page reads `/{dataset}/models`. A row is an authority and a profile, and a column is a scenario time. A cell shows the exchanged version. Data that is valid for a period is in a second table, because it applies to many scenario times.

If there are more than 48 scenario times, the page shows only one day in the time zone of the user. The user selects the day.

The page marks data as `edited`, `outdated` or `missing`. The [service](contexts.md) calculates these properties. Each mark has a symbol and a word, because some users cannot see the colors.

Covers:
- `req~ui-overview~1`

Needs: impl, utest

### Context Page
`dsn~ui-context~1`

Status: approved

The page reads `/{dataset}/context`. The user selects the authorities, the scenario time, the start and the exchanged version. The page shows these parts:

- The missing models, and the data that needs them.
- The data that was left out, the reason, and a link that starts from this data.
- The selected data as a tree. The first level contains the data that no other data uses. The dependencies of data are only at its first location in the tree.
- The addresses for SPARQL and CIMXML with the same parameters.

If the service cannot make the context, the page shows the message of the service and keeps the form.

Covers:
- `req~ui-context~1`

Needs: impl, utest

### History Page
`dsn~ui-history~1`

Status: approved

The page combines the exchanged models from `/{dataset}/models` with the commits from `/{dataset}/version/history`. An import is directly after its commit in the list, which starts with the newest entry. The page tells the user if the commit of an exchanged model is not in the history of the selected branch.

The page shows a maximum of 100 commits.

Covers:
- `req~ui-history~1`

Needs: impl, utest

### Selection in the Address
`dsn~ui-address~1`

Status: approved

The address of the page contains the complete selection as parameters. The parameters of a context have the same names as in the [HTTP interface](contexts.md). The buttons of the browser for the previous and the next page operate as usual.

Covers:
- `req~ui-address~1`

Needs: impl, utest

### Profile That Creates an Object
`dsn~ui-home-profile~1`

Status: approved

Many profiles contain the same object, for example a breaker in EQ and in SSH. Only one of them creates it. The RDFS files contain this information: a class has the mark `uml:concrete`, and the text `Description` as `cims:stereotype` if the profile only describes its objects.

A profile creates the objects of a class if these three conditions apply:

- The class is concrete.
- The class does not have the mark `Description`.
- No subclass has this mark in the same profile.

The third condition is necessary for one class only: `cim:Equipment` in SSH of CGMES 3.0. SSH uses it for equipment without a class of its own in SSH, but the RDFS file does not mark it.

The page shows an object with the type and the name from the profile that creates it. If a graph contains a class that its schema does not know, the page uses this graph only if no other graph creates the object.

Covers:
- `req~ui-types~1`
- `req~ui-object~1`

Needs: impl, utest

### List of the Types
`dsn~ui-types~1`

Status: approved

The page reads the [report](contexts.md#report) of the context and counts the objects for each graph and type. It shows each type with the number from the [profile that creates its objects](#profile-that-creates-an-object). Types that no profile creates here are in a second table.

If the user selected no scenario time, the page uses the newest one. A table of objects shows 50 lines and is sorted by name.

If the context left data out, or if a model is missing, each page about objects shows a warning with a link to the reasons. The queries then use the available data. For this, they select the graphs with a text and not with an IRI, because the service [rejects](contexts.md#errors-instead-of-gaps) the names of graphs with gaps.

Covers:
- `req~ui-types~1`
- `req~ui-incorrect-objects~1`

Needs: impl, utest

### Search
`dsn~ui-search~1`

Status: approved

A text without wildcards can be at each position in the name. With `*` or `?`, the pattern must agree with the complete name. Upper case and lower case are equal. If the text is a UUID or an IRI, the page looks for the object with this identifier. A search on the page of a type finds only objects of this type.

The page shows 200 objects at most, and it tells the user if there are more.

Covers:
- `req~ui-search~1`

Needs: impl, utest

### Object Page
`dsn~ui-object~1`

Status: approved

The page shows one table for each profile. The first table is from the profile that creates the object. A property that occurs in more than one profile is only in the first table that contains it. If a different profile has a different value, the page shows it as a contradiction.

The unit comes from the datatype of the property in the schema. A link shows the name and the type of the other object. If the context does not contain this object, the link has the mark `missing`. For the objects that use this object, the page shows the number for each property and 300 links at most.

Covers:
- `req~ui-object~1`
- `req~ui-incorrect-objects~1`

Needs: impl, utest

### Commit Page
`dsn~ui-commit~1`

Status: approved

The page reads the changes as RDF Patch and puts them together for each object. The names come from the commit, or from its parent if the commit deleted the object. The page does not show changes in the information about working data.

If a commit has more than 20,000 changed statements, for example a first import, the page shows only their number. It shows 200 objects at most.

Covers:
- `req~ui-commit~1`

Needs: impl, utest

### Files Page
`dsn~ui-files~1`

Status: approved

The page sends one file after the other, and each file or archive becomes one commit. After an error, it does not send the files after it, because they can need the file with the error. The page shows the result for each file.

Without a login, the user enters a name on this page. The browser keeps it and sends it as the author.

An export uses the parameters of the context.

Covers:
- `req~ui-files~1`

Needs: impl, utest

### Loaded Branches on the Files Page
`dsn~ui-load-branches~1`

Status: approved

The files page shows each branch with its state and with one button to load or unload it. If the selected branch is not loaded, the pages with data show a link to this list. The history is always available.

Covers:
- `req~ui-load-branches~1`

Needs: impl, utest

### Times
`dsn~ui-local-time~1`

Status: approved

The browser supplies the time zone. Each time has its difference from UTC, for example `2026-10-25 02:30 +01:00`, because this hour occurs two times when the summer time ends. The requests to the service always contain UTC.

Covers:
- `req~ui-local-time~1`

Needs: impl, utest

### Temporary Branch for Changes
`dsn~ui-edit~1`

Status: approved

The first use of "Edit" makes a [temporary branch](versions.md#temporary-branches). The address of the page contains this branch as `at`, and the branch of the user as `into`. Thus the changes stay after a reload.

The browser keeps the names of the temporary branches that the user did not save. The pages show a link to continue. If the server does not know the branch now, the page tells the user, because the server keeps these branches only in memory.

A user cannot edit a tag or an old commit. Each request contains the commit that the form shows. Thus a change in a different window causes an error and not a loss of data.

Covers:
- `req~ui-edit~1`
- `req~ui-save~1`

Needs: impl, utest

### Form
`dsn~ui-form~1`

Status: approved

A query reads all properties of the class and of its parents from the schemas of the dataset. The sections of the form are the same as on the object page. The first section is the graph that [creates the object](#profile-that-creates-an-object). A profile that only describes objects of this class has a section with the properties that are not in the first one. It can also be empty.

| Property in the schema | Input |
|---|---|
| Datatype | Text with a test of the format, or a list with `true` and `false` |
| Enumeration | List of the values |
| Association that the profile uses | Search for objects of the permitted classes |
| Compound, `IdentifiedObject.mRID`, a property that the schema does not know, or more than one value | Text without an input |

A new object gets a random UUID as its identifier and as its mRID. If the context contains the data of more than one grid for this profile, the user selects one. The page never proposes a boundary or common data before the data of a grid.

Some profiles have no class for an object, but only a more general class. If the user enters a value for such a profile, the object gets this general class there.

Necessary values that are absent do not stop the user. The [validation](validation.md) finds them later.

Covers:
- `req~ui-edit~1`

Needs: impl, utest

### Changes of a Form
`dsn~ui-form-changes~1`

Status: approved

The page calculates the statements to delete and to add, and sends them as one SPARQL update with exact values. A value that the user did not change keeps its form, for example `1.50`.

A changed value goes to the graph that shows the property in the form. If a different graph of the context repeats the old value, this graph also gets the new value. If it contains a different value, it stays, because the page shows this contradiction to the user.

If the user deletes an object, the page deletes its values in all graphs of the context. Graphs for other scenario times stay.

Covers:
- `req~ui-edit~1`

Needs: impl, utest

### Page with the Changes
`dsn~ui-changes~1`

Status: approved

The page tells if schemas or shapes changed, and it links to the [validation](#report-on-the-validation-page).

The page reads the [changes since the common commit](versions.md#changes-since-a-common-commit), and shows them in the same form as the commit page. "Undo" sends the opposite changes for one object. "Discard" deletes the temporary branch.

The page finds links to objects that the user deleted, and new links whose target does not exist. It searches only in the selected context. These links do not stop the user, because an object of a different model can come later.

"Save" merges the temporary branch and deletes it. The page then shows the new commit. If the changes are more than 8 MB, for example after an import, the page does not show them, but the user can save them.

Covers:
- `req~ui-save~1`
- `req~ui-broken-links~1`

Needs: impl, utest

### Solution of Conflicts
`dsn~ui-conflicts~1`

Status: approved

The page asks for one side for each property with a conflict. If one side deleted an object, it asks for the complete object. After that, the page does these steps in the temporary branch:

1. It gives the objects with conflicts the content of the other side. Thus the merge has no conflict.
2. It merges the branch of the user into the temporary branch.
3. It brings back the changes of the user, but not for the properties with the other side as the answer.

If step 2 fails because the branch changed again, the page cancels step 1. The user then examines the result and saves again.

This page cannot solve conflicts in the information of a model. It shows the names of these graphs.

Covers:
- `req~ui-conflicts~1`

Needs: impl, utest

### Sets of Shapes on the Rules Page
`dsn~ui-shapes~2`

Status: approved

Each file is a graph `cgmes:shapes:NAME` in the branch. The name comes from the name of the file, without the word `SHACL` at its end. A file with the same name replaces the set. The page shows the title and the version from the `owl:Ontology` in the file. It also shows the profiles of the set, the profiles that it needs, and the names that no schema contains.

Covers:
- `req~ui-shapes~1`

Needs: impl, utest

### Rules Page
`dsn~ui-rules~1`

Status: approved

A table shows the [rule sets](validation.md#rule-sets) with the time of each validation. A form changes one of them and sends all rule sets together. The page reports incorrect input before the user can save it.

A second table shows the profiles, their [descriptions](validation.md#descriptions-of-profiles) and the findings. For a profile without a description, the user can put the generated one into the dataset or save it as a file. A user can change the rules only in a branch, and not in an edit.

Covers:
- `req~ui-rules~1`

Needs: impl, utest

### Report on the Validation Page
`dsn~ui-validation~2`

Status: approved

The user selects a rule set and a context. The service [validates](validation.md#queue-of-validations) in the background, and the page asks for the status. The address of the page contains the identifier of the report. The pages of a commit and of the unsaved changes list all reports about this version.

If the user edits, the page also starts a validation of the branch without the changes. A result is new if this second report does not contain it. The page shows only the new results first.

The page puts the results with the same shape and the same message together. Violations are first. It shows 50 objects for each shape. The user can save all results as a CSV table with the names of the objects, or as a SHACL report in the format N-Triples. The page does not show a report of more than 16 MB. The user can save it as a file.

If the rules stop "Save", the message contains links to the reports.

Covers:
- `req~ui-validation~2`

Needs: impl, utest

### Scenarios Page
`dsn~ui-scenarios~1`

Status: approved

The page reads the origin of each dataset. A dataset without an origin is not a scenario. For a branch that is not loaded, the page cannot show the origin.

The form uses the selected version as the source. The proposal for the period starts at the first scenario time and stops one hour after the last one. The user enters local times, and the page shows them with their difference from UTC. If the clock shows an hour two times, the input means the first one.

Covers:
- `req~ui-scenarios~1`

Needs: impl, utest

### Comparison Page
`dsn~ui-compare~1`

Status: approved

The first commit of a scenario is the oldest commit that changed the graph `cgmes:scenario`. The page reads the [changes since this commit](versions.md#changes-since-a-common-commit). For two scenarios, it reads the changes of the two sides and compares the values of each property. The same objects have the same names in all scenarios, thus the server compares nothing.

If the two scenarios come from different versions of the source, the page shows a warning. It then does not show the differences between these versions.

Covers:
- `req~ui-compare~1`

Needs: impl, utest

### Time Resolutions on the Files Page
`dsn~ui-time-resolutions~1`

Status: approved

The files page shows the [settings](scenarios.md#interface-for-time-resolutions) below the schemas, with one line for each schema. A profile without a time resolution is valid for exactly its scenario time.

Covers:
- `req~ui-time-resolutions~1`

Needs: impl, utest

### Table with Many Objects
`dsn~ui-table~1`

Status: approved

Each row uses the same sections and the same rules as the [form](#form). Thus a cell changes the same graphs. The page reads 5,000 objects at most and shows 50 on each page. It shows the first eight columns with values, and the user can select different ones.

A link is an identifier in the table, and the page shows the name of the object when the pointer is on it. Text from a spreadsheet goes to the selected cell and to the cells to the right of it and below it. The user must apply or cancel the inputs before the next page.

"Apply" sends all changes of the page as one update to the [temporary branch](#temporary-branch-for-changes).

Covers:
- `req~ui-table~1`

Needs: impl, utest

### CSV Files
`dsn~ui-csv~1`

Status: approved

The first column has the name `Identifier`. The other columns have the names of the properties. The export contains the columns that the user selected, or all columns with values.

The import accepts a comma, a semicolon or a tab as the separator. An empty cell deletes the value. A column or a cell that is absent changes nothing. The import makes no new objects. It rejects a file that does not use UTF-8, because the names could become incorrect. If the context does not contain an object, this is an error.

A spreadsheet can execute a text that starts with characters such as `=`. The export puts an apostrophe before these texts, and the import deletes it again.

Covers:
- `req~ui-csv~1`

Needs: impl, utest

### Drawing of a Diagram
`dsn~ui-diagram~1`

Status: approved

The browser draws the diagram as SVG without a library. A context can contain diagrams from all profiles that create the class `Diagram`. The page draws 60,000 points at most.

If the orientation is positive, the page changes the sign of `y`, because `y` goes down in SVG. A part with one point gets a [symbol](#symbols), and a part with more points is a line or an area.

The data does not contain the size of the symbols. The page calculates it from the usual distance between two symbols.

The user can change the visible area with the pointer, the buttons and the keyboard. The page shows as many names as fit without an overlap: first the titles, then the objects with a value, then the lines. A search finds an object by its name, thus a user does not need the pointer.

Covers:
- `req~ui-diagram~2`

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
`dsn~ui-results~1`

Status: approved

The page reads the power flow only if the user selects a mode that needs it. It uses `SvPowerFlow` of the terminals. If a line has no such values, the page calculates its flow:

1. If the flows of all other equipment at a node of the line are known, their sum gives the flow. A line behind an open switch thus has no flow, although its ends can have different voltages.
2. Otherwise, the page uses `SvVoltage` and the usual pi circuit.

The text then contains the word "calculated".

The loading is the flow divided by the lowest permanent limit (PATL) at each end. The larger of the two ends applies. A `CurrentLimit` needs the voltage at this end. If there is no `SvVoltage`, the nominal voltage applies, and the text tells this. Temporary limits do not apply. Without a flow or a limit, the object is grey.

The colors go from green to red, with steps at 50, 80 and 100 percent. The width of a line repeats this information. The voltage is relative to the nominal voltage, from blue to red. Next to the drawing is a list of the worst values.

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

An arrow in the middle of a line shows the direction of the active power. The data does not tell which end of the drawn line belongs to which terminal. Thus the page compares the ends with the locations of the neighbors in the drawing. If the answer is not clear, there is no arrow. The arrows do not move. The reason is in the [research](../research/grid-drawings.md).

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

### Appearance
`dsn~ui-appearance~2`

Status: approved

The page uses the themes `white` and `g100` of Carbon. The selection is a [setting](#settings-in-the-service) of the user. The browser keeps a copy. The page reads this copy before it draws anything, thus there is usually no flash of the wrong theme. Other tabs of the same browser follow a change immediately.

All colors that are not from Carbon have a separate value for each theme in `src/ui/style.css` or in the styles of a [package](#packages-for-the-views).

Covers:
- `req~ui-appearance~1`

Needs: impl, utest

### Order in a Generated Diagram
`dsn~diagram-order~1`

Status: approved

The decision is in [ADR 22](../adr/0022-calculate-diagrams-in-the-browser.md). The code is in `src/ui/packages/diagrams/layout.js`.

The [requirement](../requirements/web-interface.md) gives the first four groups. Compensation follows, then lines and all other objects. In a group, the name decides, and then the identifier. A number in a name counts as a number, thus "Line 2" is before "Line 10".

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

The browser sends the statements to a temporary branch, as for all [changes](#page-with-the-changes). The user then sees the diagram, and saves or discards it.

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
`dsn~view-packages~1`

Status: approved

The folder `src/ui/packages` contains four npm packages:

| Package | Content | Uses |
|---|---|---|
| `@cimnemom/cim` | Read schemas, write queries, compare a contract with the data | - |
| `@cimnemom/drawing` | Symbols, voltages, results of a power flow and the picture | `cim` |
| `@cimnemom/diagrams` | Read and calculate diagrams | `cim`, `drawing` |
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

### User in the Header
`dsn~ui-session~1`

Status: approved

The application reads [`/session`](login.md) before all other data, and again after a change. The header contains the name of the user and "Log out". A user without a role sees an explanation and can also log out.

If a request gets the status 401, the application loads the page again. The service then opens the login, and the browser returns to the same address.

With a login, the pages have no field for the name of the user.

Covers:
- `req~ui-user~1`

Needs: impl, utest

### Permissions Page
`dsn~ui-permissions~3`

Status: approved

Each user sees the own roles and permissions, with the dataset and the permission to approve own changes. A user with the right "Grant" also sees all permissions and the history.

Each change sends the complete list with the version that the user read. If a different administrator made a change before, the page shows the newest version and keeps the input.

Covers:
- `req~ui-permissions~2`

Needs: impl, utest

### Review Page
`dsn~ui-review~2`

Status: approved

The page compares a branch with its newest common commit with `main`. It uses the same list as the page "Changes", and shows the validation reports of the branch. The server examines if the user can approve the own changes.

Without a branch, the page lists the [change sets](reviews.md) and the branches that have none. With a branch, it shows the status, the comments and the possible steps. The button "Approve and merge" sends the commit that the page shows. If the branch changed after the start of the review, the page tells this. A user with the right "Approve" can also merge a branch without a change set.

The user sometimes cannot change the original branch, or the server rejects the direct change. Then the page "Changes" asks for the name of a new branch. After "Save", the review page of this branch opens. If "Save" has an error, the application deletes the new branch.

Covers:
- `req~ui-review~2`

Needs: impl, utest

### Exports in the Web Interface
`dsn~ui-export~1`

Status: approved

On the files page, the user selects the format of the export. On the page with the scenarios, each scenario has a button that opens a dialog for its archive. The dialog tells which version the archive contains. After the export, the page shows the name and the size of the file, and the number of models that are not in it.

Covers:
- `req~ui-export~1`

Needs: impl, utest

### Reload after a Change
`dsn~ui-refresh~2`

Status: approved

A page subscribes to the [messages about changes](contexts.md#messages-about-changes) of its data:

| Page | Messages |
|---|---|
| Overview, history | All working data of the branch |
| Types, objects, tables, context, diagrams, map | The selected context |

A tag, a commit and a temporary branch have no messages. The pages for files, rules, validation, reviews and changes also have none, because the user enters data there.

The page sends the commit of the data that it shows. Thus it also learns about a change between the reading and the subscription.

After a change, a notice names the profiles. It has the buttons "Reload", "Always reload this view automatically" and "Not now". The last button closes the notice until the next change.

The switch "Reload this view automatically" is always visible on these pages. If it is on, the page reloads without a notice and shows the time of the last reload. There are 5 seconds or more between two automatic reloads, and a reload waits until the page is complete.

The choice is a [setting](#settings-in-the-service) of the user, for each type of page. It applies to all datasets.

During a reload, the old content stays until the new content is ready. A drawing keeps its visible area.

A browser permits only a small number of connections to one service. Thus a hidden page closes its subscription. When it becomes visible, it gets all changes that it missed.

The browser connects again after an interruption. After an answer with an error status, the page tries again after 30 seconds. If an interruption continues for 10 seconds, the page tells the user.

Covers:
- `req~ui-refresh~1`

Needs: impl, utest

### Settings in the Service
`dsn~user-settings~1`

Status: approved

| Request | Function |
|---|---|
| `GET /settings` | All settings of the user: the value, the default, and if the user can change it |
| `PUT /settings/{name}` | Select an own value. The body is the value as JSON. |
| `DELETE /settings/{name}` | Use the default again |
| `PUT /settings/{name}/default` | Select the default. The body is `{"value":…,"canChange":true}`. |

| Setting | Values | Initial default |
|---|---|---|
| `appearance` | `system`, `light`, `dark` | `system` |
| `automatic-reload` | The list of the pages that reload after a change | empty |

The service accepts no other settings and no other values. Each user can change only the own settings. The last request needs the right CONFIGURE, and the [security log](security-log.md) contains it.

If `canChange` is false, the service rejects own values with the status 403. It does not delete the existing ones.

Without a login, the service has only the defaults. It rejects own values.

Covers:
- `req~user-settings~1`
- `req~default-settings~1`

Needs: impl, utest

### Settings Page
`dsn~ui-settings~1`

Status: approved

The page "Settings" shows each setting of the user and tells if it is the default. With one button, the default applies again. A model administrator also sees the defaults for all users.

The controls on the other pages change the same settings: the appearance in the header area and the switch for the automatic reload. If an administrator does not permit a change, the controls are not active, and the page tells the reason.

The application reads the settings one time, before it shows the first page. It shows a change immediately and then sends it. If this fails, it shows the error and the value of the service.

Without a login, the browser puts its own values over the defaults of the service.

Covers:
- `req~user-settings~1`
- `req~default-settings~1`

Needs: impl, utest

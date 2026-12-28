# Requirements: Diagrams and Map

The general requirements are in [web-interface.md](web-interface.md).

### Diagrams in the Browser
`req~ui-diagram~2`

Status: approved

The web interface must draw the diagrams from the data of the context. When the user selects an object in the drawing, it must show its name, its type and a link to its page.

The web interface does not contain a graphical editor.

Rationale: Many users know the grid from its diagrams.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Drawing of an Object
`req~ui-find-drawing~1`

Status: approved

From a result of a calculation, the web interface must open a drawing that contains the object with the problem. The object must be selected. The user does not select the diagram. This must also be possible if the data contains no diagram.

Rationale: A user sees the reason for an overload in the surroundings of the object. Many models contain no diagram of each substation.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Map in the Browser
`req~ui-map~1`

Status: approved

The web interface must draw the locations of objects on a map. It must not send the visible area to a different service.

Rationale: The locations of a grid can be confidential.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Background of the Map
`req~map-background~1`

Status: approved

The web interface must show a map of the area behind the locations, if the operator supplied this map. The browser must get the map only from the service itself. The map must show the source of its data.

One command of the operator must update the map. If an update fails, the old map must stay.

Rationale: A user knows the area from its rivers, roads and towns. The license of OpenStreetMap requires the name of the source.

Covers:
- `feat~web-interface~1`
- `feat~operation~1`

Needs: dsn

### Symbols of the Equipment
`req~ui-symbols~1`

Status: approved

If a diagram contains only one point for an object, the web interface must draw the usual electrical symbol of its class. The symbol of a switch must show if it is open.

Rationale: There is no standard for the styles in the profile DL. Thus the data does not tell how an object looks.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Colors for Voltages
`req~ui-voltage-colors~1`

Status: approved

The web interface must give each nominal voltage its own color. Two base voltages with the same value must have the same color.

Rationale: Models from different authorities frequently contain the same voltage two times.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Results in a Drawing
`req~ui-results~1`

Status: approved

A drawing must show the results of a power flow, if the context contains them. The user must see the loading in percent, the voltage and the direction of the flow.

Each value must also be visible as a number. If a value does not exist, the web interface must tell the reason. If the results are outdated, it must show a warning.

Rationale: A user finds a problem more quickly in a drawing than in a table.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Parts without Supply
`req~ui-supply~1`

Status: approved

A drawing must show which parts of the grid have no connection to a source of energy.

Rationale: One open switch can disconnect many objects.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Diagrams from the Data of the Grid
`req~generated-diagrams~1`

Status: approved

The web interface must make a diagram of the complete grid, of one substation or of a set of substations. It must not need more data than the profile EQ.

The same data must always give the same diagram with the same identifiers. The voltage levels must be in the sequence from the highest to the lowest voltage. In each level, the sequence must be: transformers, switches, loads, generation. Objects of the same group must be in the sequence of their names.

The result must be data of the profile DL. The user must see it before the user saves it.

Rationale: Many models contain no diagrams. With a constant result, a comparison of two versions shows only real changes.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Shared Diagrams
`req~shared-diagrams~1`

Status: approved

If all substations of a diagram come from one authority, the diagram must belong to this authority. If they come from more than one authority, the diagram must be common data with an authority of its own.

A shared diagram must have a link to each grid that it shows. The web interface must show it if the context contains all of these grids. An export with a subsequent import must give the same data. The program must not select a new authority without the user.

Rationale: The header permits only one authority. The authority with the most substations does not own the objects of the other authorities.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Independent Views with a Contract
`req~view-contracts~1`

Status: approved

The code for diagrams and the code for the map must be independent artefacts. Each artefact must have a contract that a program can read. The contract tells which classes and properties each function needs.

The web interface must compare the contracts with the schemas and the data. If a function is not available, it must tell the user which profile is missing.

Rationale: The server is generic, but a drawing needs specific profiles. A user must not see an empty page without an explanation.

Covers:
- `feat~web-interface~1`

Needs: dsn

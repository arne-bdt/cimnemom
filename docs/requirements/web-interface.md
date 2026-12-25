# Requirements: Web Interface

The terms are in the [glossary](../glossary.md). The decision is in [ADR 18](../adr/0018-use-svelte-and-carbon-for-the-web-interface.md).

### Web Interface in the Browser
`req~ui-browser~1`

Status: approved

The server must supply the web interface to a browser without the installation of other software.

Rationale: The user starts one system and opens one address.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Overview of the Working Data
`req~ui-overview~1`

Status: approved

The web interface must show all working data of a dataset by authority, profile and scenario time.

It must mark working data that changed after its last exchange, that uses an older version of other data, or that needs an unknown model.

Rationale: A user must see quickly which data needs work.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Explanation of a Context
`req~ui-context~1`

Status: approved

The web interface must show which working data a context contains, how this data depends on other data, and which data was left out. It must show the reason for each result that was left out.

Rationale: A user can trust an answer only if the selection of the data is visible.

Covers:
- `feat~web-interface~1`
- `feat~contexts~1`

Needs: dsn

### History of Working Data
`req~ui-history~1`

Status: approved

The web interface must show the commits, imports and exports of selected working data in the sequence of their time.

Rationale: The versions of the exchange and the commits of the server are different things. A user must see how they fit together.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Address of a View
`req~ui-address~1`

Status: approved

The web interface must show the same selection again if a user opens the same address again.

Rationale: Users send links to each other.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Types of Objects
`req~ui-types~1`

Status: approved

The web interface must show the types of the objects in a context. For each type, it must show the number of objects and the description from the schema.

It must count each object one time, also if more than one profile contains it.

Rationale: A user sees what a model contains before the user searches for one object.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Search for Objects
`req~ui-search~1`

Status: approved

The web interface must find objects by a part of the name, by a pattern with wildcards and by the identifier.

Rationale: A user usually knows the name of the equipment, and an error message usually contains only the identifier.

Covers:
- `feat~web-interface~1`

Needs: dsn

### One Object
`req~ui-object~1`

Status: approved

The web interface must show all facts of an object with their units and their descriptions. It must show from which profile each fact comes. It must show the objects that this object uses, and the objects that use this object.

It must show each property one time. If the profiles contain different values, it must show all of them.

Rationale: Many profiles repeat facts such as the name. A user must see one object and not the files that contain it.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Incorrect Objects
`req~ui-incorrect-objects~1`

Status: approved

The web interface must also show objects that no profile creates, and links to objects that do not exist.

Rationale: A user must find these objects to correct them.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Changes of a Commit
`req~ui-commit~1`

Status: approved

The web interface must show the objects that a commit changed, with the values before and after the commit.

Rationale: The list of the commits tells who made a change and when. It does not tell the content of the change.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Import and Export in the Browser
`req~ui-files~1`

Status: approved

The web interface must let a user make a dataset, add schemas, import models and export models. For each file, the web interface must show the result or the reason for the error.

Rationale: A user can start without a command line.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Loaded Branches in the Browser
`req~ui-load-branches~1`

Status: approved

The web interface must show which branches are loaded, and it must let a user load and unload each branch.

Rationale: The user decides which data uses the memory of the server.

Covers:
- `feat~web-interface~1`
- `feat~versions~1`

Needs: dsn

### Local Time
`req~ui-local-time~1`

Status: approved

The web interface must show each time in the time zone of the user, together with its difference from UTC.

Rationale: The services use only UTC. Users plan their work in local time.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Edit Objects
`req~ui-edit~1`

Status: approved

The web interface must let a user change, create and delete objects in forms. The schema must supply the properties, the datatypes and the permitted values.

The form must show each property one time. It must reject a value that does not agree with the datatype. It must show which necessary values are absent.

Rationale: A user must not know the format of the files or the names of the properties.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Save All Changes Together
`req~ui-save~1`

Status: approved

The web interface must keep the changes of a user apart from the branch until the user saves them. Before that, it must show all changes, and it must let the user undo the changes of one object or discard all of them.

Rationale: Other users must not see incomplete work.

Covers:
- `feat~web-interface~1`
- `feat~parallel-work~1`

Needs: dsn

### Incorrect Links after a Change
`req~ui-broken-links~1`

Status: approved

Before the user saves, the web interface must show the links that refer to objects that do not exist after the changes.

Rationale: If a user deletes an object, the objects that refer to it are then incorrect.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Solve Conflicts in the Browser
`req~ui-conflicts~1`

Status: approved

If a different client changed the same data, the web interface must show the values of the two sides. It must let the user select one of them for each conflict.

The other changes of the two sides must stay.

Rationale: Only a person can select the correct value.

Covers:
- `feat~web-interface~1`
- `feat~parallel-work~1`

Needs: dsn

### Sets of Shapes in the Browser
`req~ui-shapes~1`

Status: approved

The web interface must let a user add files with shapes to a dataset and delete them. It must let the user select the sets and the shapes for a validation.

Rationale: The published shapes for one standard are in many files, and not all of them apply to each model.

Covers:
- `feat~web-interface~1`
- `feat~validation~1`

Needs: dsn

### Validation in the Browser
`req~ui-validation~2`

Status: approved

The web interface must validate the data of a context, also with changes that the user did not save. For each result, it must show the severity, the message and a link to the object.

It must show which results the changes of the user cause.

It must let the user save the report as a file, and open the reports that the server keeps.

Rationale: A user can correct an error before other users see it.

Covers:
- `feat~web-interface~1`
- `feat~validation~1`

Needs: dsn

### Rules in the Browser
`req~ui-rules~1`

Status: approved

The web interface must let a user make, change and delete rule sets. It must show the profiles of each set of shapes, the source of this information and the errors in it.

Covers:
- `feat~web-interface~1`
- `feat~validation~1`

Needs: dsn

### Scenarios in the Browser
`req~ui-scenarios~1`

Status: approved

The web interface must let a user make a scenario, see the origin of each scenario, and delete a dataset. It must delete a dataset only after the user entered its name.

Rationale: Nobody can bring back a deleted dataset.

Covers:
- `feat~web-interface~1`
- `feat~scenarios~1`

Needs: dsn

### Comparison of Scenarios
`req~ui-compare~1`

Status: approved

The web interface must show the changes in a scenario since its start. It must also show the differences between two scenarios with the same source.

Rationale: A study usually compares different solutions for the same problem.

Covers:
- `feat~web-interface~1`
- `feat~scenarios~1`

Needs: dsn

### Time Resolutions in the Browser
`req~ui-time-resolutions~1`

Status: approved

The web interface must show the time resolution of each profile and the time zone of the dataset. It must let a user change them.

Rationale: These settings control which data belongs to a scenario time.

Covers:
- `feat~web-interface~1`
- `feat~scenarios~1`

Needs: dsn

### Change Many Objects in a Table
`req~ui-table~1`

Status: approved

The web interface must show the objects of one type in a table. It must let the user change the cells and paste cells from a spreadsheet.

The rules for the values must be the same as in the form.

Rationale: A user frequently changes the same property of many objects.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Exchange Tables with CSV Files
`req~ui-csv~1`

Status: approved

The web interface must export the objects of one type as a CSV file, and it must import such a file. An import of a file without changes must change nothing.

Before the import, it must show the number of the changed objects. If a value is incorrect, it must import nothing and show the errors.

Rationale: Many tools for the preparation of data use CSV files.

Covers:
- `feat~web-interface~1`
- `feat~model-exchange~1`

Needs: dsn

### Diagrams in the Browser
`req~ui-diagram~2`

Status: approved

The web interface must draw the diagrams from the data of the context. When the user selects an object in the drawing, it must show its name, its type and a link to its page.

The web interface does not contain a graphical editor.

Rationale: Many users know the grid from its diagrams.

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

### Light and Dark Appearance
`req~ui-appearance~1`

Status: approved

The web interface must let the user select a light or a dark appearance, or the setting of the computer.

Rationale: The best appearance depends on the light in the room.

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

### User in the Browser
`req~ui-user~1`

Status: approved

The web interface must show the name of the user and let the user log out. It must not offer a function that the roles of the user do not permit.

Covers:
- `feat~web-interface~1`
- `feat~login~1`

Needs: dsn

### Permissions in the Browser
`req~ui-permissions~2`

Status: approved

An administrator must see and change the permissions in the web interface, and see their history.

Covers:
- `feat~web-interface~1`
- `feat~permissions~1`

Needs: dsn

### Review of a Branch
`req~ui-review~2`

Status: approved

The web interface must show all changes of a branch before a model manager merges it into the branch `main`.

It must show all change sets with their status. It must let a user do all steps of a review in the browser: propose, comment, approve and reject.

If a user cannot change the original branch, "Save" must put the changes into a new branch.

Covers:
- `feat~web-interface~1`
- `feat~permissions~1`

Needs: dsn

### Exports in the Browser
`req~ui-export~1`

Status: approved

The web interface must let a user export the context as models or as a file for other RDF databases, and export a complete scenario. If a file does not contain all models of the scenario, the web interface must tell the user.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Changes While a Page Is Open
`req~ui-refresh~1`

Status: approved

If the data of an open view changes, the web interface must tell the user which profiles changed. The user must get these options: reload the view, always reload this view automatically, or continue with the old data.

The web interface must remember the automatic reload for each user and each view. A switch in the view must always show this choice and let the user change it.

A reload must keep the position in the view and the text that the user entered. The web interface must not reload a page on which the user edits data.

Rationale: Other users and automatic imports change the data at all times. One user wants to see each change immediately, and a different user wants to read without interruptions.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Settings of a User
`req~user-settings~1`

Status: approved

The server must keep the settings of each user for the web interface. The same settings must apply on each computer of the user.

Without a login, the server does not know the user. Then the browser must keep the settings.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Defaults for All Users
`req~default-settings~1`

Status: approved

A model administrator must select the default of each setting, and if users can change it.

If users cannot change a setting, the default must apply to all users. The server must keep the own values of the users, and use them again when an administrator permits changes.

Covers:
- `feat~web-interface~1`
- `feat~permissions~1`

Needs: dsn

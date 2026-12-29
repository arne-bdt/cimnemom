# Requirements: Pages with Data

The general requirements are in [web-interface.md](web-interface.md).

### Start Page
`req~ui-start~2`

Status: approved

The first page must show the open work of the user, the problems in the data and the available grids. It must also show the [usual types](#usual-types) and the last changes. It must let a user search for an object.

Rationale: A user continues with a task, and does not start with a function of the program.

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

### Types of Objects
`req~ui-types~3`

Status: approved

The web interface must show a sorted list of all concrete classes in the schemas. For each class, it must show the profiles, the number of objects in the context, and the description from the schema.

The web interface must let a user select the classes of one profile. It must first show only the classes with objects, and let the user add the others.

An object of a subclass must also be an object of the more general class, in the number and in the list. The web interface must count each object one time, also if more than one profile contains it.

Rationale: A user sees what a model contains before the user searches for one object. A user who looks for loads does not know that the data contains only the subclasses.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Navigation through the Structure of a Grid
`req~ui-structure~1`

Status: approved

The web interface must let a user go from a region to its sub-regions, substations, voltage levels and bays. It must also show lines and other containers that are not in a substation. For each container, it must show the equipment.

This navigation can need the classes of CGMES 3.0. If it is not available, the web interface must tell the reason.

Rationale: A planner knows where the equipment is. The list of the classes does not answer this question.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Location of an Object
`req~ui-path~1`

Status: approved

The web interface must show the containers of an object, from the region to the object.

Rationale: Two objects frequently have the same name in different substations.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Search for Objects
`req~ui-search~2`

Status: approved

The web interface must find objects by a part of the name, by a pattern with wildcards and by the identifier. It must also find types by their name. While the user writes, it must propose types and objects.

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

### State of an Import in the Browser
`req~ui-import-saving~1`

Status: approved

The web interface must show for each import if the data is only readable, or if it is saved. If a save failed, the web interface must tell the author which files to send again.

Rationale: The user must know when it is safe to delete the files.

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

### Deletion of a Branch in the Browser
`req~ui-delete-branch~1`

Status: approved

The web interface must let a user with the necessary rights delete a branch with its data. It must ask before the deletion.

If the deletion would destroy changes that other users did not save, the web interface must tell this. It must then ask a second time, and the user must enter the name of the branch.

Rationale: Nobody can undo the deletion. Without this function, an administrator needs the command line.

Covers:
- `feat~web-interface~1`
- `feat~versions~1`

Needs: dsn

### Exports in the Browser
`req~ui-export~2`

Status: approved

The web interface must let a user export the context as models or as a file for other RDF databases, and export a complete scenario. If a file does not contain all models of the scenario, the web interface must tell the user.

The web interface must name the [internal profiles](login.md#internal-profiles) that a file does not contain. The user must be able to select them.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Power Flow in the Browser
`req~ui-calculation~2`

Status: approved

The web interface must let a user start a [calculation](power-flow.md), and see its progress and its result. It must show each parameter of the module with an explanation and the usual value.

The user must have these options for a result: open it, adopt it, or discard it.

The values that answer the question of the user must be the first ones. If a calculation cannot start, the web interface must tell the reason.

Covers:
- `feat~web-interface~1`
- `feat~power-flow~1`

Needs: dsn

### Usual Types
`req~ui-usual-types~1`

Status: approved

The web interface must show the usual equipment with the number of its objects. This must operate with each schema that the dataset contains.

Rationale: The complete list of the types is long. Most users look for only some of them.

Covers:
- `feat~web-interface~1`

Needs: dsn

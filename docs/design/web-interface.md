# Design: Web Interface

The code is in `src/ui`. The web interface uses the same HTTP interfaces as other clients. For objects, it uses SPARQL. Thus each user can do the same queries in a different program. The program contains no list of classes or profiles: all of this information comes from the schemas of the dataset.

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

The user enters a name on this page. The browser keeps it and sends it as the author. It is not a login.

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

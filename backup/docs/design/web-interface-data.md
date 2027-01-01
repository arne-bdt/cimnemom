# Design: Pages with Data

The requirements are in [web-interface-data.md](../requirements/web-interface-data.md). The general design is in [web-interface.md](web-interface.md).

### Start Page
`dsn~ui-start~6`

Status: approved

The page has these parts:

- The [usual types](#usual-equipment) at the [scenario time of the page](web-interface.md#scenario-time-of-a-page).
- The changes that the user did not save, and the reviews that wait for this user.
- The [quality gates](web-interface-validation.md#overview-of-the-quality-gates) at this time.
- The models that are outdated or that need unknown models. A [future grid](web-interface.md#date-of-the-grid-in-master-data) does not show outdated or edited models, because nobody can correct them there.
- The the result of each rule set that is not a quality gate. Each result has the name of its rule set. If there is more than one authority, the worst result is visible.
- The open [projects](projects.md) with a conflict, with an older model than their parent, or with a problem of their dates.
- The authorities and the scenario time. The link of an authority without data at this time leads to its nearest time.
- The five newest commits.

Each entry is a link to the page with the next step.

Covers:
- `req~ui-start~2`

Needs: impl, utest

### Page with the Models
`dsn~ui-overview~3`

Status: approved

The page reads `/{dataset}/models`. A row is an authority and a profile, and a column is a scenario time. A cell shows the exchanged version. Data that is valid for a period is in a second table, because it applies to many scenario times.

If there are more than 48 scenario times, the page shows only one day in the time zone of the user. At first, this is the day of the [scenario time of the page](web-interface.md#scenario-time-of-a-page). The user can select a different day.

The page marks data as `edited`, `outdated`, `missing` or `note`. A note tells that a valid boundary takes the place of an unknown model. The [service](contexts.md) calculates these properties. Each mark has a symbol and a word, because some users cannot see the colors.

Covers:
- `req~ui-overview~1`

Needs: impl, utest

### Form for a Copy
`dsn~ui-time-copy~3`

Status: approved

The form [copies the inputs](contexts.md#copy-to-a-different-time) of one scenario time to a new one. It is on the page "Models". The copy goes into the selected branch, if the user can change it.

Before the copy, the form names the [internal profiles](login.md#internal-profiles) that the user cannot copy.

Covers:
- `req~time-copy~1`

Needs: impl, utest

### Context Page
`dsn~ui-context~4`

Status: approved

The page reads `/{dataset}/context`. The user selects the authorities and the scenario time in the [bar](web-interface.md#bar-with-the-selected-data), and the start and the exchanged version on the page. The page shows these parts:

- The missing models, and the data that needs them.
- The [missing objects of a boundary](contexts.md#missing-objects-of-a-boundary), and the data that uses them.
- The data that was left out, the reason, and a link that starts from this data.
- The times and the profiles that use [values from the master data](studies.md#values-from-the-master-data).
- The selected data as a tree. The first level contains the data that no other data uses. The dependencies of data are only at its first location in the tree.
- The [notes](contexts.md#versions-of-boundaries-and-common-data) about headers that name a different version of a boundary or of common data. They are not a problem, and no other page shows them.
- The addresses for SPARQL and CIMXML with the same parameters.

The pages with data of a context show a notice if the context is not complete. It has a link to this page. If a link hides [newer data](contexts.md#report), the notice names the profile and the authority of this data.

If the service cannot make the context, the page shows the message of the service and keeps the form.

Covers:
- `req~ui-context~1`

Needs: impl, utest

### History Page
`dsn~ui-history~1`

Status: approved

The page combines the exchanged models from `/{dataset}/models` with the commits from `/{dataset}/version/history`. An import is directly after its commit in the list, which starts with the newest entry. The page tells the user if the commit of an exchanged model is not in the history of the selected branch.

The page shows a maximum of 100 commits. The text of each commit and the undo are in [History and Undo](web-interface-history.md).

Covers:
- `req~ui-history~1`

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
- `req~ui-types~3`
- `req~ui-object~1`

Needs: impl, utest

### List of the Types
`dsn~ui-types~4`

Status: approved

The page reads the [report](contexts.md#report) of the context and counts the objects for each graph and type. It shows each type with the number from the [profile that creates its objects](#profile-that-creates-an-object). The list also contains the concrete classes of the schemas without objects. The filter for a profile also finds the classes that the profile only describes. Types that no profile creates here are in a second table. The list first contains only the types with objects.

The number of a type includes the objects of its subtypes. The links `rdfs:subClassOf` of all schemas tell which types these are, thus the program needs no list of classes. SSH describes a line as equipment. Such a description does not count, because EQ already creates the line.

The page of a type shows the objects of all its subtypes, with a column for the type. A general type that no profile creates is in the list only if the user filters the names.

A table of objects shows 50 lines and is sorted by name.

If the context left data out, or if a model is missing, each page about objects shows a warning with a link to the reasons. The queries then use the available data. For this, they select the graphs with a text and not with an IRI, because the service [rejects](contexts.md#errors-instead-of-gaps) the names of graphs with gaps.

Covers:
- `req~ui-types~3`
- `req~ui-incorrect-objects~1`

Needs: impl, utest

### Grid Structure
`dsn~ui-structure~1`

Status: approved

The package `@cimnemom/hierarchy` contains the queries and the names of the containers in CGMES 3.0. Its [contract](web-interface-diagrams.md#packages-for-the-views) tells what it needs. If the schemas or the data do not contain these names, the page shows the reason and a link to the list of the types.

The left side shows the regions as a tree. The page reads the containers below a region or substation only when the user opens it. A list with different types has one group for each type, for example substations and lines. A container without a region, or with a region that is not in the context, is in a separate list.

The right side shows the containers directly below the selected one, and its equipment. For a substation, this includes the equipment of its voltage levels and bays. It shows 500 lines at most. The address contains the selected container.

Covers:
- `req~ui-structure~1`

Needs: impl, utest

### Path of an Object
`dsn~ui-path~1`

Status: approved

Above the name of the object, the page shows its containers as links. It follows the first link to a container in each object, and it stops after eight steps. Without this path, the page is still complete.

Objects without a container use the object to which they belong, for example the terminal of a power flow.

Covers:
- `req~ui-path~1`

Needs: impl, utest

### Search
`dsn~ui-search~2`

Status: approved

A text without wildcards can be at each position in the name. With `*` or `?`, the pattern must agree with the complete name. Upper case and lower case are equal. If the text is a UUID or an IRI, the page looks for the object with this identifier. A search on the page of a type finds only objects of this type.

If objects have the same name, the objects that only draw a different object are after the others, for example a `DiagramObject` or a `Location`. The page shows 200 objects at most, and it tells the user if there are more. The setting `nmm.ui.max-found` limits the number of objects that a page [reads for one search](operation.md#limits-of-the-pages).

Covers:
- `req~ui-search~2`

Needs: impl, utest

### Object Page
`dsn~ui-object~2`

Status: approved

The page shows one table for each profile. The heading is the title of the profile in its schema, with the keyword. The names of the graphs are in the part "Origin of the values". The first table is from the profile that creates the object. A property that occurs in more than one profile is only in the first table that contains it. If a different profile has a different value, the page shows it as a contradiction.

The unit comes from the datatype of the property in the schema. A link shows the name and the type of the other object. If the context does not contain this object, the link has the mark `missing`. For the objects that use this object, the page shows the number for each property and 300 links at most.

Covers:
- `req~ui-object~1`
- `req~ui-incorrect-objects~1`

Needs: impl, utest

### Commit Page
`dsn~ui-commit~3`

Status: approved

The page reads the changes as RDF Patch and shows them in the [table of the changes](web-interface-history.md#table-of-the-changes). The names come from the commit, or from its parent if the commit deleted the object. The page does not show changes in the information about working data.

The title is the message of the commit. The author, the time and the branch are in one line below it. The identifier, the parents and the stored message are in closed details.

The page also contains the [undo](web-interface-history.md#undo-of-a-saved-commit) and the link to the commit that belongs to it. If the service does not know the commit, the page tells the usual reason: somebody undid this step before it was saved.

Covers:
- `req~ui-commit~1`

Needs: impl, utest

### Page for Import and Export
`dsn~ui-files~4`

Status: approved

The page "Import and export" keeps the address `view=files`. It also contains the [names in other systems](external-names.md) and the last exchanges. The administration of the dataset is on a [different page](#datasets-and-branches).

Each file or archive becomes one commit. A [different section](#state-of-an-import-on-the-pages) tells how the page sends the files and shows their results.

Without a login, the user enters a name on this page. The browser keeps it and sends it as the author.

An export uses the parameters of the context.

If the dataset has no schemas, the page starts with the three steps of a first import: schemas, common data and boundaries, grids. It names the role that can do each step, and an import is not possible before the first step. The first step is a link to the page with the schemas.

In a study, one sentence tells that an import changes only this study, and not the master data.

If files are [not the newest version](master-data.md#sequence-of-the-versions-in-master-data), the page tells that the branch keeps its newer data. A table shows these files with their times, and the user can use one as the newest version. For many files, it shows the first 10, and a button shows all.

Covers:
- `req~ui-files~1`

Needs: impl, utest

### State of an Import on the Pages
`dsn~ui-import-saving~3`

Status: approved

The page "Import and export" sends each file with [`save=background`](model-exchange.md#save-an-import-in-the-background). It sends [several files at the same time](#several-imports-from-one-page-at-the-same-time), but their data becomes readable in the sequence of the files. A file does not wait for the save of the file before it. If a file has an error or its save fails, the page does not send the files after it, because they can need this file.

Each file has one of these states:

| Text | Meaning |
|---|---|
| Waiting | The page did not send the file now |
| The server reads it | The page sends the file, or the file waits for the file before it. The data is not readable now |
| Readable. The server saves it. | All users can read the data. If the database has a problem, the page also shows it |
| Saved, no change | The database contains the data. A restart loses nothing |
| Not saved | The save failed. The page shows the reason and the content of the import |
| Error | The service rejected the file. If it is an archive, a table shows each incorrect file and its [problem](model-exchange.md#problems-in-the-files) |
| Not known | The service does not tell the state, for example because somebody deleted the dataset |
| Not imported | A file before it has a problem |

A sentence above the table tells the number of the saved files. It also tells what the user must do: keep the window open, keep the files, or send files again. The states stay while the user looks at other pages of the same window. After a failed save, the page loads its data again, because the branch is at an earlier commit.

For the state, the page sends one request at a time for each branch, and starts with the oldest commit. If the service does not answer, the file keeps its state, and the page tries again.

Other places also show the state:

- The list of the last exchanges shows the results "saving" and "failed" to each user who can see the exchange. It loads again after the end of a save.
- The page "Start" shows the imports of the user that the server could not save. It examines the last 300 exchanges and shows the last seven days. An entry disappears after somebody sent the same models again. Without a login, the page shows the imports of all users.
- An edit or a merge waits for the save of the same branch. After one second, the page tells this reason.

Covers:
- `req~ui-import-saving~1`

Needs: impl, utest

### Several Imports from One Page at the Same Time
`dsn~ui-parallel-imports~1`

Status: approved

The page "Import and export" sends several files at the same time, and tells their [sequence](model-exchange.md#sequence-of-several-imports). Thus the result is the same as for one file after the other. If a file fails, the service rejects the files after it that it already has. The page shows them as "Not imported", and shows only the first problem. If the file before it had no problem, the page shows the text of the service, for example after a restart of the service.

The number of the files is the setting `nmm.page-imports`. The page reads it from the member `parallelImports` of `GET /session`. The default is 3, because a browser opens only six connections to a server without HTTP/2. The messages about changes and the states of the saves need two of them. If `nmm.parallel-imports` is smaller, it is the default.

Covers:
- `req~parallel-imports~1`

Needs: impl, utest

### Combine a Difference with Newer Data
`dsn~ui-combine-differences~2`

Status: approved

If a difference and the data come from two sources, or if a difference between them is missing, the import is an error. If the answer contains the member [`start`](model-exchange.md#import-of-a-difference-model), the page offers to combine the changes. For the changes of a user, there is no such offer, because an import [overrides](model-exchange.md#commits-of-an-import) them. It makes a temporary branch at this commit and imports the file there. Then it opens this branch as an [edit](web-interface-editing.md) of the selected branch.

Thus the page with the changes shows what the file contains. "Save" merges the two sides, and the user selects a value for each conflict. The merged data is working data. The next export gives it a new identifier.

If the user has other changes for this branch that nobody saved, the page asks the user to save or discard them first.

Covers:
- `req~combine-differences~2`

Needs: impl, utest

### Datasets and Branches
`dsn~ui-load-branches~2`

Status: approved

The page "Datasets" contains the branches, the schemas, the [table of the profiles](web-interface-editing.md#table-of-the-profiles) and the type of the data. There, a user can also make a branch or a dataset.

The page shows each branch with its state and with one button to load or unload it. Before it unloads a branch, the page explains the effect on all users and asks. If the selected branch is not loaded, the pages with data show a link to this list. A user who cannot load a branch sees whom to ask. The history is always available.

Covers:
- `req~ui-load-branches~1`

Needs: impl, utest

### Deletion of a Branch
`dsn~ui-delete-branch~1`

Status: approved

The list of the branches has the button "Delete" for each branch except `main`. It is visible for a user who can [delete commits](versions.md#delete-data). The page first asks, and names the project and the change set that the deletion ends.

The page then deletes the branch with the parameter `data=true`. If the server answers with the code `in_use`, the page shows a second question. It contains the number of the branches with unsaved changes and the time of their last use. The button is active after the user enters the name of the branch. The page then also sends the parameter `unsaved=true`.

If the user looked at the deleted branch, the page shows the branch `main`.

Covers:
- `req~ui-delete-branch~1`

Needs: impl, utest

### Exports in the Web Interface
`dsn~ui-export~7`

Status: approved

On the page "Import and export", the user selects the format of the export. The user can name the [receiver](model-exchange.md#receivers-of-exports), and the page offers the names from the last exchanges. For differences, the user also selects the state of the receiver: all that it got before, or one of the last imports and exports. Without a name, the first choice is the last exchanged version. The page then sends the [number of this exchange](model-exchange.md#receivers-of-exports). If the receiver has all data, the page tells it, and this is not an error. On the page with the studies, each study has a button that opens a dialog for its archive. The dialog tells which version the archive contains, and the user selects one of the three [forms of the models](studies.md#archive-of-a-study). One sentence for each form tells the size of the file and the effect of a lost hour. The first selection is "Only full models". Before the export, the page warns if data of the context is left out or missing, with a link to the reasons. After the export, the page shows the name and the size of the file, and the number of models that are not in it.

Master data has no scenario times. For a receiver that needs one, a closed part of the form contains a field for the time in the headers of the grids. Its title shows the present choice, and "automatic" is the default. The part is only there for CIMXML.

The page and the dialog name the [internal profiles](login.md#internal-profiles) that the file does not contain. The user can include each of them. After an export, no internal profile is selected. The dialog for a study shows all internal profiles, because it does not know the data of the study. After the export, the page tells which internal profiles the server left out.

Covers:
- `req~ui-export~2`

Needs: impl, utest

### Page for the Comparison
`dsn~ui-differences~3`

Status: approved

The page "Compare" has two parts: one for versions and times, and one for [studies](studies.md). The first part shows the [differences](contexts.md#differences-between-two-contexts) between the selected data and a second state. The user selects the version, the scenario time and the authority of the second state. The versions also contain the results of the user's calculations.

Without a selection, the second state is the scenario time before the selected one. For a different version, it is the same time. For a [later date](web-interface.md#date-of-the-grid-in-master-data), it is the grid of today.

The first table contains one line for each property. It shows a sum only for powers, because a sum of voltages has no meaning. The user selects a line, and the second table shows the objects with the two values.

The names of the states contain only what is different, for example only the two times. The address contains all selections.

The page for calculations opens this page for a result. The second state is then the result of the calculation before it, or the data before the calculation. For a time without a solution, it is the time before.

Covers:
- `req~compare-states~1`

Needs: impl, utest

### Page for Calculations
`dsn~ui-calculation~15`

Status: approved

The page "Calculations" makes its form from the [description](power-flow.md#interface-of-a-module) of the module. Thus a new module needs no change of the page. The parameters are in groups. The parameters for experts are visible only after a search, after a change, or if the user selects them.

If a module has more than one function, the user selects a power flow, outages or the capacity for connections. The form then shows only the parameters of this function.

A study can contain only [values from the master data](studies.md#values-from-the-master-data), and no data with a time. The form then has a field for one time. It starts with the start of the period, and a time outside of the period is not possible. The form and each result tell which times use values from the master data.

The page saves the module and the changed parameters as a [setting of the user](settings.md). An administrator can select them for all users.

The page waits for each new status, and it shows the values of the result before the service stores it. The user then has these options:

- Open the result ("Open"). All other pages show the grid with this result.
- Adopt the result into the selected branch, or into the changes that nobody saved. If the user cannot change the branch, the page offers a new branch.
- Discard the result.

The heading of the result tells the function. The line below it always shows the data, the authorities, the scenario times and the start of the calculation. The bar of the page belongs to the next calculation. If the bar shows a different version, selection of authorities or scenario time, this line tells it. The form for the next calculation is closed above it, with the name "New calculation". It is open if there is no result. A link "Calculate" from a different page always opens it. After the start, it closes and the focus moves to the result. At first, the form shows the function of the result. The user can then select a different function.

If the branch got newer data after the calculation, the page tells this, and a button opens the form. A newer result alone is not a reason. Such a result, or a result with [missing data](web-interface-editing.md#missing-data-on-the-pages-of-a-study), has no green sign. If the branch already contains the result, the page tells this in place of "Only for you".

The key figures are large and come first:

| Function | Key figures |
|---|---|
| Power flow | Violated limits, highest loading |
| Outages | Outages with a problem, without a solution, with violated limits, and with lost load |
| Capacity | Places without capacity, and places with the largest power |

A module can also tell how many generators or tap changers do not reach their voltage. This number is a key figure too. For many times, a key figure shows its largest value and the time of this value. A power flow for many times has [other key figures](#critical-times). All other values are in closed details, together with the commit, the module, the parameters and the duration of each step.

While a calculation operates, the page shows a bar if it knows two numbers. For many times, these are the complete times and all times. For one time, the numbers come from the message of the module, for example "63 of 182 outages". Without such a message, the page shows only the step.

While the calculation operates, the user can stop it. The page then shows the values of the complete times. The user can discard a stopped calculation, but cannot open or adopt it.

For many scenario times, the page offers one time, each day, and all times. It shows how many times are complete, and a table with one row for each time. The first 25 rows are visible. A value that is the same for all times is above the table.

The page shows the violated limits in a table with links to the objects in the result. For many times, each object has one row with its worst time. The number of its times is only there if the page does not show the [periods](#critical-times). The first 20 rows are visible. If a module leaves out some violated limits, a text tells this and names the [setting of the module](power-flow.md#interface-of-a-module). If the module did not examine the limits, there is no table. If all values have the same unit, the unit is in the header.

Each row has a link to a [drawing](web-interface-diagrams.md#drawing-of-an-object) of the object. The button "Diagram" opens the drawing of the largest violation. The colors then show the loading, or the voltage if the problem is a voltage.

For outages, the page shows a table with the element that fails, the problem, the object with the worst violation and the lost load. The links go to the inputs, because there is no stored result. For many times, each element has one row with its worst time.

For the capacity, the page shows a table with the voltage level, the free capacity, and the object with the first violated limit. The table also tells why more power is not possible. The text "Without outages (N-0), one new connection at a time" is always visible above the table. The free capacity can be a promise to a customer, thus its limit must not be in closed details. The user can find a place by its name, and change the sequence. For many times, each place has one row with its smallest capacity.

The list of calculations contains no reports, because they can be large. The page reads a report when the user looks at it.

If outages or places are absent, a text above the table tells their number and the reason. There are two reasons: the module sends a limited number, or the service [keeps a limited number](power-flow.md#calculations-in-the-nmm-service). For the capacity, the places with the most capacity are absent, and a user usually searches for them. With many times, the table shows the worst time of the entries that it has. Thus the text also tells that an absent entry can be worse. The text tells what the user can do: calculate fewer times together, or select the nominal voltages. It also names the setting for the administrator.

The page follows only the calculation that the user sees, because a browser permits only some open requests to one service. A hidden window does not ask for news. Before a comparison with the previous result, the page reads the list again. Thus it also finds a result that ended while the user looked at a different calculation.

A screen reader tells only the start and the end of a calculation. The progress is next to this text, because it can change some times each second.

The result of an earlier calculation is not a target, because the server deletes it after some time. If the connection stops, the page tries again.

If the context contains more than one authority, the result needs one of them. The page proposes the authority of the last calculation, and then the only authority with a result. Without a proposal, the user must select one. If models are missing, the user must permit this. While the calculation cannot start, the reason is next to the button.

Covers:
- `req~ui-calculation~2`
- `req~calculation-limits~1`
- `req~calculation-outages~1`
- `req~calculation-capacity~1`
- `req~calculation-times~1`

Needs: impl, utest

### Critical Times
`dsn~ui-critical-times~3`

Status: approved

After a power flow for more than one time, the page "Calculations" shows when the limits are violated. It uses only the result that it already has. For outages and the capacity, this part is absent, because their reports examine something else.

**Key figures:** the highest loading with its time, the number of objects with a violated limit, and the duration of violated limits in hours. The duration also shows the number of hours with a result.

**Duration of a time:** the page has only the scenario times. These rules apply:

1. A time counts until the next time, and for one hour at most.
2. A distance is a gap if it is longer than one hour, or longer than the distances next to it. The time before a gap counts as long as the time before it. The same applies to the last time.
3. If all times are more than one hour apart, no duration is known. The page then tells the number of times.

The calculation uses UTC. Thus a day with a change of the clocks has 23 or 25 hours. The page tells the number of the gaps, and the details name each of them. Without other information, one hour between quarter hours looks like three missing times. Then the duration is too short, and not too long.

**Line:** each time of the result contains the highest loading of all equipment, also without a violated limit. The line has steps, because a value applies until the next time. It has no part for a time without a value. The diagram also shows the limit of 100 %. A click or the arrow keys select a time. The text below the diagram tells its values, and two buttons open the result at this time. At first, the worst time is selected. The selection applies only to one calculation.

**Bars:** each violated limit has one row with its worst value, its worst time, its duration and one bar for each period. The start, the end and the worst value of each period are also there as text. A period ends at a gap and at a time without a result. The first 20 rows are visible. On a narrow screen, the columns for the worst value and its time are absent, because the table of the violated limits also contains them.

**What the result does not tell:**

| Case | What the page shows |
|---|---|
| No result | An area with the sign "–", the period and the reason |
| Calculated, but the service did not store the result | The values count. A text tells the period and the reason, and the buttons are absent |
| Not yet calculated, or stopped | An area with the sign "…" |
| The module did not examine the limits | An area with the sign "?" |
| The time has more violated limits than its [list](power-flow.md#interface-of-a-module) | An area with the sign "?" for each object that is not in the list. The numbers have the sign "≥", and a text tells that the bars are not complete |
| No loading in the result | A text in place of the line |

A text next to the bars tells that no bar means no violated limit. The help tells that this does not mean a low loading. The heading of the diagram tells that it does not contain voltages. One line tells how many times have no result, and its details contain the periods and the reasons.

**Table of the times:** after the end of the calculation, it starts with the worst time. Overloads come first, then the number of violated limits, then the loading. Times without a result are at the end. The user can select the sequence by time.

The line and the bars have the same axis. A gap is a narrow space there, because the times of a study can be years apart.

Covers:
- `req~critical-times~1`

Needs: impl, utest

### Results of a Power Flow
`dsn~ui-state~3`

Status: approved

The page "Results" reads the present data with usual queries when it opens. There is no report function and no stored report. The page does not use the memory of the service for calculations.

**Times:** the page shows the times of the data with times that a calculation reads. Only without such data, the times of the results apply. The same times are in the form for a calculation. The [table over time](#table-of-the-results-over-time) tells with which times the page starts. The page shows the values while it reads the other times.

**Master data:** it has no results. The page shows the [way to a study](web-interface.md#pages-that-need-a-study).

**Steps for each time:**

1. The page reads the [report of the context](contexts.md#report). If there are no results, or if they are outdated, the page tells the reason and asks no more. An empty answer is not a reason, because it has more than one cause.
2. The page reads [small tables](#data-of-the-results-over-time) as CSV: the flows, the voltages, the nodes of the terminals, and the container of each node. It also reads the limits whose operating value is different. It reads the limits and the terminals again only if the version of the equipment changes. The same rule applies to the topology, because each profile has its own times.
3. The browser joins the tables. This was 2 times quicker than a join in the store.

**Values:**

- **Loading:** the function is the same as for the [drawing](web-interface-diagrams.md#loading-and-voltage). An end without a flow gives no loading. A limit for the current also needs the voltage in the results. The page does not calculate flows from voltages. In a test, a simple model of a transformer was incorrect by more than 10 percentage points.
- **Voltage:** the lowest and the highest value of each voltage level, with the strictest limits. These come from the level itself and from single limits of its equipment. A node in a bay belongs to the voltage level of the bay. Nodes of a boundary and nodes without a voltage do not count. An old topology with its results can stay next to a newer one. If a newer SV contains a different node for the same terminal, the old node does not count.
- **Losses:** the sum of the active power at all ends of the lines, transformers and series compensators. If an end has no flow, the object does not count, and the page tells the number of these objects. If no object has a flow at each end, the losses are not known.
- **Not compared:** the number of objects with a limit that has no value in the results at one or more times of the period. A limit for the current needs a flow and a voltage at its end, but the flow zero is sufficient. A limit for the voltage needs a voltage at each terminal of the level. A limit whose type is not known also counts. A module does not always supply the voltage at the border. The page tells how many lines miss only this voltage. If the data of an authority is not in the context of a time, its objects also count at this time. Only the other times tell that they have a limit. The page cannot know if an object did not exist at a time. Thus such an object also counts.

**No violated limit:** the page tells this only if the results contain a value for each limit at each time with a result. The user must also be able to read all data of the context. In all other cases, the page tells that it did not compare all limits. Such a time has a number of violated limits only if the page found one. Its number then has the sign "≥".

**Source:** the page names the authorities of the SV. If the user selects only one authority, the service can select its own older SV instead of a newer common one. The two agree with the inputs, but their values can be different.

**What the user sees:** the [layout](#layout-of-the-results) contains all parts of the page. The page of a calculation shows the same parts for its stored result.

| Case | What the page shows |
|---|---|
| Some times have no usable results | Their number, their periods with the reason, and a link to a calculation |
| The results of one authority are outdated | A text with the times |
| The results contain no flows of lines and transformers, or only those of loads and generators | The voltages, a text that the loadings and the losses are not known, and a link to a calculation. The limits of the equipment count as not compared |
| The equipment is not in the context of a time | A text with the times and the missing model, and a link to the page "Context". A calculation does not correct this, thus the page does not recommend it |
| The authorities have results at different times | The name of each authority and the number of times without its results. "Details" contains the periods. If a common SV contains the values at these times, nothing is absent |
| Some times have no limits, but the others have | Their number, and no statement that all limits are satisfied |
| Some limits have no value in the results | The number of these objects, and no statement that all limits are satisfied. "Details" contains each time with more of these objects than usual |
| The user cannot read all data of the context | A text that the page is not complete |
| The data contains no limits | "No limits to compare", and the voltages |

A line to a different grid has its second end at the border. The page uses the two ends if the results contain a voltage at the border. The PowSyBl module uses only one of them for its own list of violated limits. Thus the page can show a higher loading for such a line. The differences for all other objects were smaller than the rounding.

Outages (N-1) and the capacity are not in the data. They stay results of a calculation.

Covers:
- `req~grid-state~1`

Needs: impl, utest

### Layout of the Results
`dsn~ui-results-layout~1`

Status: approved

This item and the next three describe the parts of the page "Results". The rules for the values, the sources and the missing results are in [Results of a power flow](#results-of-a-power-flow). The stored result of a calculation uses the same parts below its report, without a second line of figures.

The page goes from the overview to the details. At 1440 × 900 pixels, the first screen shows all parts:

| Part | Content | Size |
|---|---|---|
| Title line | The state with a sign and words, for example "✖ Limits violated for 18.5 of 24 h". Then the period and the button "Calculate …" | One line |
| Figures | The highest loading with its object and its time. The number of objects above their limit and of voltage levels outside their limits. The highest losses with their time. A click goes to the value | Two lines |
| Warning | One line in words. It names the times without a result, and the authorities without a result at some times. It names the objects without a comparison, and those that are not in the losses. It also names data that the user cannot read. "Details" opens the periods and the reasons. Without a warning, the line tells the source of the results in a quiet color | One line. It is always there, thus the parts below it do not move |
| Selected time | On the left, the [drawing](#drawing-of-the-results). On the right, the time with two buttons for the times next to it. Below it, the five worst objects. The last line has the number of loadings in each range and the losses. It also has the number of objects without a comparison at this time. A click on this number shows them in the table | 16.5 rem high, the drawing is 24 rem wide |
| Selection | On the left, which objects the table shows. On the right, "Hours" or "Quarter hours" | One line |
| Periods | The object and its periods in words, for example "highest 112.0 % at 19:00, limit violated 16:45 to 20:00". Without a selected object, the first row applies. The tooltip contains the complete text | One line, also without a text. Four lines below 42 rem |
| Curve and table | The [values over time](#table-of-the-results-over-time) | The curve is 5 rem high, each row 2 rem |
| Legend | The signs of the cells | One line |

**What stays small:** the definition of the loading and the rules for the duration rarely change. They are in the help. The time zone is only in the bar. A warning is never in a closed part.

**Numbers that are not complete** have the sign "≥". This applies if a time has no result, if the page did not compare an object, and until the page read all times. The losses have this sign only if an element or the results of an authority are absent.

**Without a violated limit**, the title line tells "No violated limit" only with the [conditions of the data](#results-of-a-power-flow). Otherwise, it tells "No violated limit found", and the warning names the cause.

**Small windows:** below 66 rem, the drawing is 20 rem wide, and the list does not show the type and the substation. Below 42 rem, all parts are in one column, the list has no bar, and the names in the table are 7 rem wide. Only the table and the curve scroll to the side, and the selected time is visible at the start.

**One time:** there is no curve, no table over time and no buttons for the time. The list next to the drawing then has the selection of the objects and contains all of them.

**The time of the bar:** a selected time on the page also becomes the time of the bar. A different time in the bar selects this time on the page. If the page opens without a selected time, the worst time becomes the time of the bar when all times are complete. This makes no new entry in the history of the browser. On the page of a calculation, only the page changes, because the bar there belongs to the next calculation.

**While the page reads:** each part has its final size from the start. The buttons of the selection show "…" in place of a number, because the numbers of some times are not correct for the period. The figures and the list show the first time as soon as it is there. Until all times are complete, the title line tells their number in place of the state. The sequence of the rows changes only when all times are complete.

**New data:** if only the data changed, the page shows the values before the change until it read all new ones. The state line shows the progress. Thus the open hour, the focus and the position stay. Then the page also reads the names and the drawing again.

**Errors:** if the page cannot read the names, it tries one more time, and then shows "name not read". The values stay.

**Long names** use two lines in the table and in the list, and the tooltip contains the complete name. In a narrow window, a name in the figures has one line, and its space is there from the start.

Covers:
- `req~results-over-time~1`
- `req~grid-state~1`

Needs: impl, utest

### Table of the Results over Time
`dsn~ui-results-table~1`

Status: approved

**Rows:** one row is one object with a limit, or a voltage level. The first group contains the loadings in percent of the permanent limit. The second group contains the voltages of the voltage levels in kV. Objects without any value in the results are in a third group at the end.

| Selection | Rows |
|---|---|
| With a violated limit | Each object with a violated limit at one or more times of the period. This is the start |
| Near the limit | Each object whose worst value is from 80 to 100 percent of its limit. This is the start if no limit is violated. A voltage has no such range |
| Not compared | Each object with a limit that the page did not compare at one or more times that have a result. If a time has no result for all objects, this does not count. The warning shows the same number |
| All | All objects with a limit, and the voltage levels without one. These have no state, and the sequence uses the difference from the nominal voltage |

If the first two are empty, the table starts with the five highest loadings. It shows 20 rows at first, and more after a click. Each button contains its number of objects, also if it is zero. Thus no button changes its place. The selected object is always in the table.

A voltage level without a limit has no loading and no limit in the list next to the drawing. The list tells "no limit".

**Sequence:** the worst value of the period. The sequence thus stays when the user selects a different time. The user can also sort by name and by duration. The last column contains the duration with a violated limit in hours, with the [rules for the duration](#critical-times). Its tooltip contains the periods in words.

**Cell with a number:**

| State | Sign |
|---|---|
| Violated | Bold number, a thick line at the bottom and a strong background. A voltage also has "▲" or "▼" above the number. It has the two signs if it is too low at one node and too high at a different one |
| Near the limit | Number, a thin line at the bottom and a light background |
| Good | Only the number |
| Not compared, or one time of the hour has no result | Hatched background and the sign "?". A known number stays next to it |
| No result | Hatched background and the sign "–" |
| Not read yet | Empty, without a sign and without a background |

A sign is above its number. Thus the two have space in a narrow column.

If a cell contains more than one time, the first applicable state of this sequence applies: violated, not known, near the limit, good. The state uses the exact value, and not the rounded number. Thus a loading of 100.4 percent has the number 100 and the signs of a violated limit.

**Hours and quarter hours:** the cell of an hour shows the worst of its values. A click or the Enter key opens a line below the row. For each time of the hour, it contains the value with one decimal place and the state in words. The selected time is the worst one of them, and a click selects a different one. The Escape key closes the line. Only one hour is open.

With more than 31 columns, a cell has no number. A bar then shows the loading, a dashed line shows the limit, and the part above the limit has a strong color. A violated limit also has the thick line at the bottom, because 101 percent is only a little higher than the dashed line. An empty cell with a hatched background has no result. The tooltip and the text for the keyboard tell the value.

**Columns:** an hour is an hour of the clock in the time zone of the bar.

- There are only columns for the times of the data. A gap is a narrow space between two columns.
- If an hour occurs two times, its heading also shows the difference from UTC. A day thus has 23, 24 or 25 columns.
- If the times do not start at the full hour and there are fewer than 15 columns, the heading shows the hour and the minute.
- The page starts with the hours only if there are more than 31 times. Fewer times have space for a number each.
- If no hour contains more than one time, there is no button for hours. If the distance is not 15 minutes, the second button is "Each time".
- A column is not narrower than 28 pixels with a number, 42 pixels with minutes in its heading, and 7 pixels with a bar. It is not wider than 4.5 rem. Otherwise, the table scrolls, and the names stay visible.

**Curve:** it is directly above the table and has the same columns. It shows the highest loading at each time, also in the view of the hours. It has the limit of 100 percent as a dashed line. A time without a result is a grey area with the sign "–" and not a line. A time with more objects without a comparison than usual has a hatched area with the sign "?", because its highest loading is possibly higher.

**Period:** with 100 times or fewer, the page starts with all times. With more, it starts with the day of the selected time, and two buttons go to the days next to it. If a day has more than 100 times, or if most days have only one, a part has 100 times and not one day. The user can also select all times. The figures, the drawing and the duration then apply to all of them, and the table shows the day of the selected time. A text tells this day.

A second curve above the table then shows the complete period. The day of the table has a blue area in it. A click on the curve selects a time. Below the curve, each day has a button. It has the sign "✖" if a limit is violated on this day, and a click selects the time with its highest loading. With more than 31 parts, there are no such buttons.

**Selection:** the address contains the selected time (`time`), the selected object (`chosen`), the day, the columns (`mode`), the objects (`state`) and the sequence (`sort`). Without them, the worst time applies, and no object. The time has a blue frame in the curve and in the table. The object has a blue line at its name and a blue area in the drawing, and it is the first one in the list.

**Keyboard and screen reader:** the table is a grid with one stop for the Tab key. The arrow keys go to the next cell, Home and End to the first and last time. The name of the cell with the focus contains the object, the time, the value and the state in words. All other cells have the value and the state as their name, and each column has its time. A screen reader needs this, because a narrow cell contains no text.

New values do not move the table to the side. Only a different selected time, a different width or different columns do this.

The name of an object opens its page at the selected time.

Covers:
- `req~results-over-time~1`

Needs: impl, utest

### Drawing of the Results
`dsn~ui-results-drawing~1`

Status: approved

The small drawing shows the selected time. The complete grid is one thin grey line without symbols. Only these objects have a color, and the thickness also shows the state:

- A line from 80 percent of its limit is thick, and thicker above the limit.
- A transformer or a voltage level has a ring at its substation.
- The three worst objects have their name and their value. A name does not cover a ring or a different name. Without a free place, the name is only in the list and in the tooltip.

A selected object without a complete value has a dashed line or ring without a color, and its tooltip tells this. At a time without a result, the drawing has the text "No result at this time".

A click on a colored object selects it. The link above the drawing opens the large diagram or the map with the same time, the same object and the colors of the loading. If the selected time does not contain the data of the drawing, the link opens a calculated diagram, because the large page would be empty.

**Source:** the page uses the first of these that exists. The time does not change it, thus the picture stays the same when the user goes through the day. A diagram can apply only to some of the times. If the first time has none, the page shows the map or the calculated drawing, and changes to the diagram after it read all times. Without a diagram, the page then uses the time whose context contains the most data, because an authority can be absent at the other times.

1. The diagram of the data that contains the largest number of objects with a limit.
2. The map, if the data contains locations.
3. A calculated drawing of the substations and their lines, if there are not more than `nmm.ui.max-substations`.
4. For a larger grid, a calculated drawing of the substations with a problem in the period and of those next to them. The title tells this.

Without a substation in the data, there is no drawing, and the list uses the complete width. After an error, the area shows the reason and a button to try again.

If the user selects some authorities, the drawing contains only their data. A violated limit without a place in the drawing is in a line below it: "Not in this drawing", with the links to the objects. If there is more than one diagram, the user can select a different one.

**Data:** the page reads only the ends of the lines, the containers, the transformers and the points of the one drawing. It does not use the query for the complete structure of the page "Diagrams". In a grid with 5,000 lines and transformers, this query needed 13 s and 306 MB. The four small ones needed less than 0.2 s and 1.2 MB.

The drawing starts after the values of the first time. A calculated drawing of 1,000 substations needs 0.6 s, and one of 5,000 needs 4 s. This is the reason for the limit.

Covers:
- `req~results-drawing~1`

Needs: impl, utest

### Data of the Results over Time
`dsn~ui-results-data~1`

Status: approved

The browser reads each time with usual queries, as [before](#results-of-a-power-flow). There is no new function of the service. These changes make it quicker:

1. The page does not read the node of each terminal. It reads only the terminals with a limit, the terminals of an object with a limit, and those at the border. One more query supplies the nodes that have a terminal. If one terminal has two nodes, the page reads all of them, because only this shows which topology is old.
2. It reads the flows only at the terminals with a limit, and at the ends of lines, transformers and series compensators.
3. It reads more than one time in parallel.
4. For each object and each time, it keeps only the value in percent and the limit, as two numbers of 4 bytes, and the state. The state comes from the exact value. It discards the tables of the time.

The result for each time must be the same as with the complete tables. This also applies to more than one SV or TP for one terminal. The calculation also supplies the objects that it did not compare, and not only their number.

| Measurement | Complete tables | Small tables |
|---|---|---|
| One more time of a grid with 150 objects with a limit | 0.03 s, 0.6 MB | – |
| First time of a grid with 5,000 lines and transformers, 117,000 terminals | 1.4 s to 1.9 s, 38.2 MB | 0.7 s to 1.0 s, 14.3 MB |
| One more time of this grid | 0.8 s, 16.8 MB | 0.3 s to 0.4 s, 2.9 MB |
| 4 times of this grid in the browser | – | 1.6 s, with the drawing 2.1 s, 26 MB |
| 96 times of this grid (calculated from one more time, without parallel queries) | 77 s, 1.6 GB | 30 s, 0.3 GB |
| 672 times of the grid with 150 objects, in the browser | – | 24 s, 112 MB. The first values need 1.1 s |
| Values of 5,000 objects in memory (calculated) | – | 4 MB for 96 times, 27 MB for 672 times |

These are single measurements on one computer, without a network between the browser and the service.

**Limits:** these settings of the [pages](operation.md#limits-of-the-pages) apply. Their ranges are in the [settings of the services](../server-settings.md).

| Setting | Default | Effect |
|---|---|---|
| `nmm.ui.parallel-times` | 6 | The number of times that the page reads at the same time |
| `nmm.ui.max-columns` | 100 | The number of times with which the page starts without the selection of a day, and the number of columns of the table. 100 quarter hours are a day with 25 hours |
| `nmm.ui.max-values` | 5,000,000 | The number of values (objects multiplied by times) in the memory. Above it, the user cannot select all times, and the page tells the reason and the setting |
| `nmm.ui.max-substations` | 1,000 | The number of substations in a calculated drawing |

Covers:
- `req~results-over-time~1`
- `req~limit-settings~1`

Needs: impl, utest

### Overview of the Calculations
`dsn~ui-calculation-overview~1`

Status: approved

The page "Your calculations" shows the [overview](power-flow.md#http-interface-for-calculations) of all datasets, with the newest calculation first. It also operates if no branch is loaded.

A row shows the function, the status, the action, the start, the duration, the dataset and the data. For many times, the data contains the number of the times, and the first and the last day. The name of the function opens the calculation on the page "Calculations". That page needs the branch main of the dataset. If the branch is not loaded, the page tells this, and where the calculation stays.

| Word | Status of the service | Text after the word |
|---|---|---|
| waiting | `WAITING` | - |
| running | `LOADING`, `CALCULATING`, `STORING` | The step or the message of the module. For many times: how many of them are complete. |
| successful | `DONE` | How many times failed |
| failed | `FAILED` | The reason |
| stopped | `STOPPED` | How many times were complete |

A filter selects one status and shows the number of its calculations. The action is "Stop" for an open calculation, and "Discard" for all others. The second part of a double click has no effect. The first 50 rows are visible, and a button shows all.

While a calculation is open and the window is visible, the page asks for news each 5 seconds. Other pages do not ask, and they show no message. Otherwise a long calculation keeps the [session](login.md) open without an activity of the user.

After a stop, the focus stays at the same place. If the row disappears, the focus goes to the heading. A screen reader tells which calculation ended.

Covers:
- `req~calculation-overview~1`

Needs: impl, utest

### Usual Equipment
`dsn~ui-usual-types~1`

Status: approved

Tiles show the usual types with their numbers. A tile is a link to the objects of the type, and the tile also has links to its two largest subtypes.

The package `@cimnemom/hierarchy` knows the links from equipment to its container. All classes below the classes with these links are equipment. The page shows the substations and the equipment types with the most objects, nine tiles at most. A subtype has no tile of its own if its general type has one.

If the schemas do not contain these links, the types with the most objects apply.

Covers:
- `req~ui-usual-types~1`

Needs: impl, utest

### Proposals of the Search
`dsn~ui-proposals~1`

Status: approved

The search shows proposals below its field: four types and eight objects at most. The search in the header, on the start page and on the page "Data" operate in the same way.

- The query starts when the user stops to write for 250 ms, and only with two characters or more. A new character stops the old query.
- The service stops the query after 50 names. The objects whose name starts with the text are first.
- A type is a proposal if its name contains words that start with the words of the user. Complete words are first. The numbers of the types come from one query for each version and context.

The arrow keys move through the proposals. "Enter" opens the selected one, or starts the usual search if none is selected. "Escape" closes the list. The page with the results also shows the types.

Covers:
- `req~ui-search~2`

Needs: impl, utest

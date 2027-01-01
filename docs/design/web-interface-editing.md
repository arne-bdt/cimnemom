# Design: Pages for Changes

The requirements are in [web-interface-editing.md](../requirements/web-interface-editing.md). The general design is in [web-interface.md](web-interface.md).

### Temporary Branch for Changes
`dsn~ui-edit~1`

Status: approved

The first use of "Edit" makes a [temporary branch](versions.md#temporary-branches). The address of the page contains this branch as `at`, and the branch of the user as `into`. Thus the changes stay after a reload.

The pages show a [link to the unsaved changes](#link-to-the-unsaved-changes). If the server does not know the branch now, the page tells the user, because the server keeps these branches only in memory.

A user cannot edit a tag or an old commit. Each request contains the commit that the form shows. Thus a change in a different window causes an error and not a loss of data.

Covers:
- `req~ui-edit~1`
- `req~ui-save~1`

Needs: impl, utest

### Form
`dsn~ui-form~2`

Status: approved

A query reads all properties of the class and of its parents from the schemas of the dataset. The form has one group for each profile, and the user can close a group. The heading tells how many values of the group the user changed. The groups are the same as on the object page. The first group is the graph that [creates the object](web-interface-data.md#profile-that-creates-an-object). A profile that only describes objects of this class has a group with the properties that are not in the first one. It can also be empty.

| Property in the schema | Input |
|---|---|
| Datatype | Text with a test of the format, or a list with `true` and `false` |
| Enumeration | List of the values |
| Association that the profile uses | Search for objects of the permitted classes |
| Property whose value is a property of a schema | [List of the properties](#input-for-a-property) |
| Compound, `IdentifiedObject.mRID`, a property that the schema does not know, or more than one value | Text without an input |

A new object gets a random UUID as its identifier and as its mRID. If the context contains the data of more than one grid for this profile, the user selects one. The page never proposes a boundary or common data before the data of a grid.

Some profiles have no class for an object, but only a more general class. If the user enters a value for such a profile, the object gets this general class there.

A change of an [internal profile](login.md#internal-profiles) needs a permission that names it. Without it, the group of this profile shows only the values and the reason. The page then also does not propose this data for a new object, and it does not delete the object.

Necessary values that are absent do not stop the user. The [validation](validation.md) finds them later.

Covers:
- `req~ui-edit~1`

Needs: impl, utest

### Changes of a Form
`dsn~ui-form-changes~3`

Status: approved

The page calculates the statements to delete and to add, and sends them as one SPARQL update with exact values. A value that the user did not change keeps its form, for example `1.50`.

A changed value goes to the graph that shows the property in the form. If a different graph of the context repeats the old value, this graph also gets the new value. If it contains a different value, it stays, because the page shows this contradiction to the user.

If the user deletes an object, the page deletes its values in all graphs of the context. In a study, the [results of calculations](#deletion-at-all-times-of-a-study) stay, and the page also deletes the values at the other times. In all other datasets, the values at the other times stay, and the results in the context change. The [series in the form](web-interface-series.md#series-in-the-form-of-an-object) contain the rule for targets of time series.

Covers:
- `req~ui-edit~1`

Needs: impl, utest

### Deletion at All Times of a Study
`dsn~ui-study-deletion~2`

Status: approved

The [content of the dataset](studies.md#mark-for-official-data) tells if it is a study. The service calls it `STUDY`. The form of an object and the import of a [CSV file](#csv-files) use the same functions.

| Data | Effect of the deletion |
|---|---|
| Inputs in the selected context | All values of the object disappear |
| Inputs at other times, for example the SSH of each hour, and an [input topology](contexts.md#role-of-a-topology) | The statements disappear whose subject is the deleted object |
| Inputs without a time of their own, for example a second EQ | The same |
| Results at all times, for example SV. Also those in the selected context | They stay |
| Data of an authority that the user did not select in the context | It stays, as at the selected time |

**Results:** a changed result would get [new links](contexts.md#update-of-the-revision) to the newest inputs. The service would then use it as a correct result. Without a change, the service marks it as outdated, and the contexts leave it out. The next calculation replaces it. The page tells the user that these results stay. A result that did not use the deleted values stays current, for example after a deletion of only GL data. The number of the deleted values does not contain them. A new result in the target branch gives no conflict in a merge. After the merge, it is also out of date.

**Results after an undo:** the [undo of a commit](web-interface-history.md#undo-of-a-saved-commit) brings back the revisions of the inputs. Thus the results are current again, if no other input changed. "Undo" next to an object on the page with the changes makes a new revision. The results then stay out of date until the next calculation.

If only results contain an object, for example a calculated topological node, the user cannot delete it. The next calculation would make it again. The form gives the reason, and the import of a CSV file gives an error for this line.

**Links:** links of other objects to the deleted object stay. The page tells their number at the selected time only. In a study, this number does not contain links in results.

1. After "Delete …", the page reads the number of the values in each graph. The queries use the commit of the context. One query contains 100 graphs and 1,000 objects at most.
2. The question contains the number of the values and of the other times. An example is "It also deletes 334 values of SSH at 167 other times of the study." The class of the object is not a value. If there are none, the page tells this also. If the data belongs to more than one authority, the text names the authority of each profile. Two authorities can use the same identifier.
3. "Delete" sends one SPARQL update. The first part contains the exact statements of the inputs in the context. The second part is a rule for the objects and the graphs of step 1. For thousands of objects and a week, the exact statements would be too many. The header `If-Match` contains the commit of step 1. Thus the rule deletes exactly the counted values, and the service makes one commit.

The [table of the changes](web-interface-history.md#table-of-the-changes) starts with a line about deleted objects, if they were in more than one graph. An example is "1 object is deleted, with 336 values at 168 times and 2 values for all times." The table contains one row for each graph. "Undo" next to the object takes back all of them. If there are [too many changes](web-interface-history.md#limits-of-the-table), the page shows the message of each commit in place of the table. Thus the message of a deletion also contains the number of the values and of the other times.

The preview of a CSV file shows the same sentence as the form. Its table contains only the changes at the selected time. The preview does not examine links in results, because they are out of date after the deletion.

**Last object of a graph:** if a deletion empties a graph, the service also [deletes the information](contexts.md#update-of-the-revision) about this data, for example its time. "Undo" on the page with the changes brings back this information together with the object. Otherwise, the service rejects the undo.

**Values after a merge:** the target branch can get new values of a deleted object after the start of the edit. An example is an import of one more time. If the deletion did not change this object in this graph, the merge has [no conflict](versions.md#three-way-merge). Then the study would contain values without their object. Thus the page searches for them before "Save", and the page "Review" shows them also:

- It compares the numbers of the objects in each graph at the two versions and at their common commit. It also examines the opposite case: somebody deleted the object in the target branch, and the user added values.
- An object that an import moved to a different graph is not deleted. The page examines only the authorities whose data the deletion changed.
- "Delete these values too" merges the target branch into the branch of the user, and then sends the rule for these graphs. If the first step has a conflict, the user solves it first.
- The user can also save and keep the values.
- If there are too many changes for the browser, the page reads only the deleted objects of the data for all times. If no such data exists, it finds nothing.

**Speed:** the measurement used 168 times with 5,000 loads each, thus 3.4 million statements. All services were on one computer.

| Step | 1 object | 5,000 objects |
|---|---|---|
| Read the numbers | 0.5 s | 2.7 s |
| Delete | 1.8 s | 19 s |
| Save, with the search for new values in a changed target branch | Not measured | 16 s |
| Undo of the saved commit, after the preview | Not measured | 5 s |

**Permissions:** the service examines [each object in each graph](login.md#permissions-for-graphs), and rejects the complete update if one permission is absent. The page then names the authority, the profile and the time of this data. The [list of the models](contexts.md#interface-for-contexts) contains no data that the user cannot read. Thus such values stay, and no text tells about them. For an [internal profile](login.md#internal-profiles) that the user cannot change, the page gives the reason before the deletion.

Covers:
- `req~ui-study-deletion~2`

Needs: impl, utest

### Page with the Changes
`dsn~ui-changes~4`

Status: approved

The page tells if schemas or shapes changed, and it links to the [validation](web-interface-validation.md#report-on-the-validation-page).

The page reads the [changes since the common commit](versions.md#changes-since-a-common-commit), and shows them in the [table of the changes](web-interface-history.md#table-of-the-changes). "Undo" sends the opposite changes for one object. "Discard" deletes the temporary branch. A link shows the number of the steps and opens the history, where the user can [undo a step](web-interface-history.md#undo-of-an-unsaved-step).

The page finds links to objects that the user deleted, and new links whose target does not exist. It searches only in the selected context. These links do not stop the user, because an object of a different model can come later.

"Save into" with the name of the branch merges the temporary branch and deletes it. The page then shows the new commit. If there are [too many changes](web-interface-history.md#limits-of-the-table) for the table, for example after an import, the user can still save them.

An action applies to the edit that was open at its start. If the user opens a different edit during a save, the page neither saves nor deletes the other one, and stays there.

Covers:
- `req~ui-save~1`
- `req~ui-broken-links~1`

Needs: impl, utest

### Solution of Conflicts
`dsn~ui-conflicts~3`

Status: approved

The page asks for one side for each property with a conflict. If one side deleted an object, it asks one time for the complete object. The answer applies to all graphs in which this side deleted the object, also to graphs without a conflict. Otherwise, "Keep the object" could keep the values of one time without the object. After that, the page makes a second temporary branch from the edit, and does these steps there:

1. It gives the objects with conflicts, in these graphs, the content of the other side. Thus the merge has no conflict.
2. It merges the branch of the user.
3. It brings back the changes of the user, but not for the properties with the other side as the answer.
4. It gives the result to the edit with one request, and deletes the second branch.

If one step fails, the edit does not change, and the answers of the user stay on the page. If the branch changed again, the user saves again to see the new conflicts. After a complete solution, the user examines the result and saves.

This page cannot solve conflicts in the information of a model. It shows the names of these graphs.

Covers:
- `req~ui-conflicts~1`

Needs: impl, utest

### Studies Page
`dsn~ui-studies~4`

Status: approved

The page shows a table with the studies. The studies of the selected master data come first. The page reads the origin of each dataset. The table shows the [grid](studies.md#grid-of-a-study), the projects that are not in it, and the number of the times with data. For a branch that is not loaded, the page cannot show the origin. The master data is in a closed part below the table, because a model administrator can also delete it here.

The button "New study" opens a dialogue. A study has no such button, but a link to this page of its master data. The defaults of the dialogue make a correct study, thus the user can confirm it immediately:

| Field | Choices | Default |
|---|---|---|
| Grid | Today, a later date, one project, a different branch, or a tag | The version or the date in the bar |
| Data with times | None, a [different study](studies.md#data-with-times-from-a-different-study), files, or deliveries | None |
| Period | Two times, one below the other | The day of tomorrow in the time zone of the user. With a different study, its period. |
| Name | Text | A name that is free, from the branch, the start and the date of a future grid |
| After the copy | A [workflow](web-interface-workflows.md#workflow-on-the-page-for-studies) | See there |
| Only a part of the data | Authorities, and profiles that the study does not contain | The complete data |

- **Later date:** the dialogue shows the projects in the grid, and the ones that are not in it. The request names the projects that the user saw.
- **Different study:** the list contains only studies of the same master data, because the service rejects all others.
- **Files:** the user selects them in the dialogue. After the copy, the page "Import and export" of the study opens and imports them. Its messages are the usual ones.
- **Deliveries:** after the copy, the page "Deliveries" opens at the first day of the period. The user downloads the files there and imports them.

The dialogue uses buttons for its closed parts, because the dialogue of Carbon does not give the focus to `summary`. After it closes, the button "New study" has the focus. If the service cannot make the study, the page keeps the files for the next attempt.

The user enters local times. If the clock shows an hour two times, the input means the first one. The button stays inactive while the lists load, and a text tells why.

A [link from a different page](web-interface.md#pages-that-need-a-study) opens the dialogue with the version or the date of that page. If it comes with [files](master-data.md#files-that-are-not-for-the-master-data), the dialogue contains them already. The proposed period is then the complete days that contain the times of these files.

After the service made the study, the page has a button that opens it, and a link to its calculations.

Covers:
- `req~ui-studies~2`

Needs: impl, utest

### Missing Data on the Pages of a Study
`dsn~ui-missing-inputs~3`

Status: approved

The start page of a study, the form for a calculation and each result show one line with the answer of the [service](studies.md#missing-data-for-a-calculation). It applies to the scenario time of the page. It tells "Ready for a calculation", or what is missing. This can be a profile, a model, or the values of some objects. Data for an older grid is only a warning. Below this, a line with the sign ▲ tells which times use [values from the master data](studies.md#values-from-the-master-data). The line also tells if the user cannot read all data.

After a click, the line shows the profiles with their authorities, and a link to the import. It shows the models with a link to the page "Context", and the objects with their names. The link of an object opens its page at this time. The page reads the names only after the click. Loads and machines come first, and limits last. Each class first shows ten objects. If the service sent only the first ones, the page tells the complete number.

**Results:** a module can calculate without some values, for example as if a load had no power. Thus the pages "Calculations" and "Results" examine the inputs of each time again, in the version of the calculation. They show "Calculated without" with the missing data and the number of the times. Such a result has no green sign, and the text is "No violated limit found" in place of "No violated limit". If the page cannot examine the inputs, it tells this, and the same rule applies.

Covers:
- `req~ui-missing-inputs~1`
- `req~substitute~1`

Needs: impl, utest

### Copy of an Object with Its Parts
`dsn~ui-copy~3`

Status: approved

A part is an object that must have a link to a different object. The schemas tell this: the association has the multiplicity 1. Thus the program contains no list of classes, and it operates with each schema. For a transformer in CGMES, this finds the terminals, the ends, the tap changers, the limit sets and the limits.

1. The page finds the parts, and the parts of the parts. It reads only the inputs of the authority, and not the results. In a grid without connectivity nodes, the topology (TP) is [an input](contexts.md#role-of-a-topology). Thus the copy also gets the connections in it. The form of a new terminal also contains its topological node. If a terminal has no node, the page shows a warning.
2. It shows the parts with their types and new names. If a name contains the name of the object, the new name contains the new one.
3. The copy gets new identifiers. Links between the copied objects go to the copies. All other links stay, thus the copy has the same connections.

- **Shared parts:** if a different object of the grid also uses a part, for example a control, this part is initially not selected. The copy then uses the same part.
- **Parts that need a part:** without a part, the copy also does not contain the objects that need it.
- **Name:** if the original has no name, the copy gets the entered one.
- **Other times:** the copy also gets the values from the other scenario times, for example the SSH of each hour. The user can prevent this.
- **Internal data:** the copy contains no data of an [internal profile](login.md#internal-profiles), unless this profile creates the object. If internal data refers to the object or to its parts, the page names the profiles.
- **Limit:** the page shows an error for more than 500 parts. For example, all voltage levels need their base voltage.

If the object is a part itself, the page names the objects to which it belongs.

While a user edits, the page of an object contains the list "Add a part". It shows the types that need a link to this object. The form then already contains the link.

Covers:
- `req~ui-copy~2`

Needs: impl, utest

### Comparison Page
`dsn~ui-compare~2`

Status: approved

The second part of the page "Compare" shows what is different between a study and its start, or between two studies. If the selected dataset is not a study, the page tells this and links to the studies.

The first commit of a study is the oldest commit that changed the graph `cgmes:study`. The page reads the [changes since this commit](versions.md#changes-since-a-common-commit). For two studies, it reads the changes of the two sides and compares the values of each property. The same objects have the same names in all studies, thus the server compares nothing.

If the two studies come from different versions of the source, the page shows a warning. It then does not show the differences between these versions.

Covers:
- `req~ui-compare~1`

Needs: impl, utest

### Types in the Web Interface
`dsn~ui-dataset-types~2`

Status: approved

The page "Datasets" shows the [type of the dataset](studies.md#selection-of-a-type). The bar above each page also shows "Master data". For a study, it shows "Study". For a new dataset, the user selects one of the two. There is no default. For a study, the page has a link to the page "Studies", which copies data.

In a study, the page "Projects" has no button for a new project. The page "Studies" also shows a study that is not a copy of master data, and a copy that is not complete. The button for the deletion of such a study is there only for its creator and for an administrator.

Covers:
- `req~ui-dataset-types~2`
- `req~no-study-projects~2`

Needs: impl, utest

### Table of the Profiles
`dsn~ui-profile-choices~1`

Status: approved

The section "Profiles" on the page "Datasets" has one table with one line for each profile. A line contains the short name, the title, and the two [choices](studies.md#choices-for-the-profiles) as lists. In a study, the first choice is absent. Below the table is the time zone for the start of a day.

- **Sequence:** the profiles without a decision come first. They have the sign ▲, and a sentence above the table tells their number and what happens to their files.
- **Save:** the user changes many lines and saves them together. The request contains only the changed lines. The button stays inactive while a line has only one of its two decisions, and a text names this profile.
- **No list:** an independent profile shows a text in place of the second list, because its schema gives the answer. For a profile that is only for boundaries, the list has only the possible values.
- **Rights:** without the right "Configure", the table contains only texts.

The [question during an import](master-data.md#files-that-are-not-for-the-master-data) uses the same lines for the profiles without a decision.

Tests: the sequence, an incomplete line, a request with only the changed lines, a study, and a user without the right.

Covers:
- `req~ui-profile-choices~1`

Needs: impl, utest

### Table with Many Objects
`dsn~ui-table~6`

Status: approved

Each row uses the same sections and the same rules as the [form](#form). Thus a cell changes the same graphs. The page reads 50,000 objects at most and shows 50 on each page. After a search, the limit is also the setting [`nmm.ui.max-found`](operation.md#limits-of-the-pages). If objects are absent, a text above the table tells this and what the user can do. It shows eight of the [usual columns](web-interface-names.md#usual-columns), and the user can select different ones.

The columns stay the same when the user starts to edit. The user changes the name in the first column. A table of a type also contains the objects of its [subtypes](web-interface-data.md#list-of-the-types).

A cell with a link shows the name of the object. The user writes a part of a name and selects an object from the proposals, or enters an identifier. The proposals contain only the types that the schema permits.

The reason for an incorrect value is below its cell. A button above the table goes to the first one. Text from a spreadsheet goes to the selected cell and to the cells to the right of it and below it. The user must add or cancel the inputs before the next page.

"Add to your changes" sends all changes of the page as one update to the [temporary branch](#temporary-branch-for-changes). The user can continue to enter values during this time. Afterwards, the page forgets only the inputs that it sent.

Covers:
- `req~ui-table~2`

Needs: impl, utest

### CSV Files
`dsn~ui-csv~6`

Status: approved

The buttons and the options for CSV files are together in one group above the table. The import uses the same rules for values as the [table](#table-with-many-objects). A file has one line for each object of a type and its subtypes.

| Column | Content |
|---|---|
| `Identifier` | The first column. An empty cell means a new object, and the page makes its identifier. An identifier that the context does not contain is an error |
| `Action` | The word `delete` deletes the object. An empty cell has no effect |
| `Type` | The exact type. The export contains it if the objects have different types. A new object with an empty cell gets the type of the table |
| Name of a property | The value. An empty cell deletes the value |
| `Name of …` | The name of the linked object. It only helps the reader, and the import ignores it |

**Type:** a new object needs a value in `Type` only if no profile creates objects of the type of the table. The type of an object that exists cannot change.

**Export:** the file contains the columns that the user selected, or all columns with values. It contains the mRID only if one is different from its identifier. With an option, the second line contains the units, and the import ignores it. The empty file has the columns of all types that the table can contain. The necessary properties are first. If the table does not contain all objects, the page also tells after the export that the file is not complete.

**Internal data:** the user selects the type and sees the columns, thus the file can contain data of an [internal profile](login.md#internal-profiles). The page names these profiles beside the button.

**Not in the file:** a missing line, a missing column and a missing cell change nothing. An empty line has no effect.

**Links:** a link is an identifier. The name is also permitted if exactly one object of the types that the link permits has it.

**Numbers:** with the option "Decimal comma", a file has a decimal comma, and its separator is a semicolon. A decimal number with a point is then an error, because `1.500` has two meanings. Without the option, a comma is an error. The browser keeps this option. If only the form of a number changed, for example from `1.0` to `1`, the import changes nothing. It also accepts `WAHR` and `FALSCH`, because a German spreadsheet writes them.

**Separator and encoding:** the import accepts a comma, a semicolon or a tab as the separator. It rejects a file that does not use UTF-8, because the names could become incorrect.

**Formulas:** a spreadsheet can execute a text that starts with characters such as `=`. The export puts an apostrophe before these texts, and the import deletes it again.

The import has these steps:

1. It examines all lines. Each error names its line and its column. With one error, nothing is imported.
2. If more than one model can contain the new objects, the page asks for the model. This is the same rule as in the [form](#form).
3. The preview replaces the table. It shows the number of new, changed, deleted and equal objects, and the number of values that empty cells delete. It names the necessary values that new objects do not have.
4. The preview shows the changes in the [table of the changes](web-interface-history.md#table-of-the-changes), and the [incorrect links](#page-with-the-changes). With too many changes for this table, it shows only the numbers.
5. "Add to your changes" sends all changes as one update. Thus they are one commit in the temporary branch. If the update is larger than the [limit](operation.md#limits-for-requests), nothing changes, and the page proposes smaller files.

**Deletion:** this has the same effect as the deletion in the [form](#changes-of-a-form). In a study, it includes the [other times](#deletion-at-all-times-of-a-study).

**The same file again:** its new lines would make the same objects again. The page shows a warning in two cases, and the user decides:

- An object with the same type, the same name and the same links exists.
- The user already imported this file for this branch in the same browser tab. This also finds objects without a name.

Measurements with loads that have eight values, on one computer with all services:

| Objects | Preview of new objects | Add new objects | Size of this update | Export | Add one changed column |
|---|---|---|---|---|---|
| 5,000 | 2 s | 4 s | 3 MB | 1 s | 1 s |
| 20,000 | 3 s | 9 s | 12 MB | 3 s | 3 s |
| 50,000 | 6 s | 22 s | 31 MB | 6 s | 8 s |

The limit is 50,000 objects. For more objects, use CIMXML.

Covers:
- `req~ui-csv~2`

Needs: impl, utest

### Review Page
`dsn~ui-review~3`

Status: approved

The page compares a branch with its newest common commit with `main`. It uses the same list as the page "Changes", and shows the validation reports of the branch. The server examines if the user can approve the own changes.

The title is the title of the change set. The changed objects, the quality gates and the reports come first. The comments and the buttons for the decision are at the end.

Without a branch, the page lists the [change sets](reviews.md) and the branches that have none. With a branch, it shows the status, the comments and the possible steps. The button "Approve and merge" sends the commit that the page shows. If the branch changed after the start of the review, the page tells this. Below the comment, the page tells that a rejection needs a reason. A user with the right "Approve" can also merge a branch without a change set.

The user sometimes cannot change the original branch, or the server rejects the direct change. Then the page "Changes" asks for the name of a new branch. After "Save", the review page of this branch opens. If "Save" has an error, the application deletes the new branch.

Covers:
- `req~ui-review~2`

Needs: impl, utest

### Marks in the Form
`dsn~ui-changed-fields~1`

Status: approved

A changed field has a colored line at its left side and the text "Before:" with the old value. The button "Restore" puts the old value back into the field.

Covers:
- `req~ui-changed-fields~1`

Needs: impl, utest

### Link to the Unsaved Changes
`dsn~ui-own-edits~2`

Status: approved

The header of each page has the link "Your changes" while the user has unsaved changes in the dataset. It shows the number of the changed objects. If there are [too many changes](web-interface-history.md#limits-of-the-table), or if only other data changed, it shows no number. If the user has changes for more than one branch, the link opens a list of them.

While a page shows the changes of the user, the bar has the mark "Editing". After the first change, or with input in a form, the mark is "Not saved". It is also "Not saved" if the page does not know the number of the changes. The two texts use the same space.

With a login, the page reads the [edits of the user](versions.md#edits-of-a-user) each time when it loads a version. This list replaces the list of the browser. Thus the user finds the changes in a different browser, and does not see the changes of the user before in the same browser. If the request fails, the list of the browser applies.

Without a login, the service does not know the user, and only the browser keeps the list.

Covers:
- `req~ui-own-edits~1`

Needs: impl, utest

### Form to Save
`dsn~ui-save-form~1`

Status: approved

If the user cannot change the branch, the form contains a name for a new branch. The proposal is the name of the user and the date, for example `mona-2026-12-27`. If this name exists, it gets a number. The user can enter a different name.

The form is not visible while conflicts are open. After the save, the page for the review proposes the message of the newest commit as the title. It does not use the messages of merges.

A form and a table have the button "Add to your changes". Only the page "Your changes" has the button "Save".

Covers:
- `req~ui-save-form~1`

Needs: impl, utest

### Large Changes
`dsn~ui-large-change~1`

Status: approved

A number gets a mark if it changed by more than 50 % of the old value. The mark contains the size of the change. It is in the form, in the table for many objects and in the [table of the changes](web-interface-history.md#table-of-the-changes).

If the old value is zero, there is no mark. Whole numbers, for example the position of a tap changer, also have none.

Covers:
- `req~ui-large-change~1`

Needs: impl, utest

### First Data of an Independent Profile
`dsn~ui-first-data~1`

Status: approved

An [independent profile](schemas.md#independent-profiles) needs no import before a user can make an object. The page adds a place for each authority of a grid that has no such data. The authorities of a grid are those whose data creates substations. The page uses this place in the [form](#form), the [table](#table-with-many-objects) and the [CSV files](#csv-files).

The page sends the information about the new data together with the first object. It copies the class and the authority from the grid, and it writes the profile. It copies no time and makes no link. The header has the same form as the header of the grid, because PowSyBl needs one form in all files.

If the dataset contains the data, but the context does not, there is no second place.

Covers:
- `req~ui-first-data~1`

Needs: impl, utest

### Input for a Property
`dsn~ui-property-input~1`

Status: approved

Three marks in a schema tell the page what a value means. They are in the vocabulary of cimnemom:

| Mark | At | Meaning |
|---|---|---|
| `isPropertyOf` | A property whose value is a property | The link with the object that must have this property |
| `isProfileOf` | A property whose value is the short name of a profile | The property whose value this profile contains |
| `refersTo` | A class | Only `numbers` or only `booleans` are permitted |

The form shows a list after the user selected the object. The list contains the numbers or the booleans of its class and of the parents of this class. Each line has the readable name, the class, the unit and the profile. The list does not contain results of a power flow and properties of independent profiles.

If only one profile contains the property, the form also enters this profile. If the user selects an object that does not have the property, the form asks for a different one.

A cell of a [table](#table-with-many-objects) and of a [CSV file](#csv-files) accepts the short name, for example `EnergyConsumer.p`. If two schemas have the same short name with different addresses, only the complete address is permitted. These two inputs do not compare the property with the class of the object.

Without these marks, a schema has the usual input for a link.

Covers:
- `req~ui-property-input~1`

Needs: impl, utest

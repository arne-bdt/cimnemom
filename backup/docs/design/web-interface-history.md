# Design: History and Undo

The requirements are in [web-interface-history.md](../requirements/web-interface-history.md). The general design is in [web-interface.md](web-interface.md). The functions of the services are in [versions.md](versions.md#choices-for-a-revert).

The pages use the word "Undo" for all of these functions. Only the HTTP interface has the name `revert`.

### Table of the Changes
`dsn~ui-change-table~1`

Status: approved

One component shows all changes. The pages "Commit", "Changes" and "Review" use it, and also the preview of an undo. Its input is a list of statements with two versions for the names. Thus it needs no more functions of the service.

```text
7 objects changed.
SSH of North: 7 energy consumers changed. The data applies from 2026-01-01 11:00 to 12:00 +01:00.
p: 48.4 to 53.24 MW in total. Largest change: Cedar Works, 12.6 to 13.86 MW.

Data [All]  Type [All]  Property [p]  Change [All]  Name [        ]
Object      | Type            | Property | Before in MW | After in MW | Difference in MW
Cedar Works | Energy consumer | p   SSH  |         12.6 |       13.86 |             1.26
Alder Mill  | Energy consumer | p   SSH  |          4.2 |        4.62 |             0.42
1 to 7 of 7 rows
```

**Rows:** each changed property of an object in one graph is a row. A new or deleted object is one row with the text "New object" or "Deleted object" and the number of its values. A button in the row shows these values below it. If the user selects a property, the row shows its value directly. An object is new or deleted by the same rule as in the [summary](versions.md#summary-of-the-changed-objects). If a different profile creates the object, the text is "New values". For example, SSH adds the power to a load of EQ.

| Column | Content |
|---|---|
| Object | The name with a link. The link opens a version that contains the object. |
| Type | The readable name of the class |
| Property | The readable name with the keyword of its profile |
| Data | The authority and the times. This column is only there if the rows have more than one of them. |
| Unit | Only if the rows have different units. Otherwise, the unit is in the headers of the three columns with values. |
| Before, After | The values. A link to an object shows its name. |
| Difference | Only for numbers: the value after minus the value before |
| Action | Only on the page "Changes": undo all changes of this object in all profiles. The button contains their number, because the filter can hide some of them. |

The [rules for units](web-interface-names.md#units-and-numbers) also apply here. The page finds the unit and the name of a property in the schemas, thus it contains no list of properties.

**Times:** the text comes from the member `applies` of the [models](contexts.md#interface-for-contexts). It is "for all times", "from … to …" or "only at …". The page reads the models of the changed version only if the selected version does not contain the data.

**Filter:** the user selects the data, the type, the property, and new, changed or deleted objects. A field searches for a part of the name. A user can sort by the object, type and property. If all rows have the same unit, the user can also sort by the values and by the size of the difference. Rows with different units have no useful sequence.

The address contains the filter, the sequence and the page. The table shows 50 rows on each page. A change of the filter opens the first page, and a screen reader tells the new number of rows.

**Totals:** the text above the table follows the filter. For each property with a [useful sum](web-interface-data.md#page-for-the-comparison), it shows the total before and after. It also shows the largest change with its object. There is only a total for more than one object. It contains only the changed objects of one graph, because a sum of different hours has no meaning. A new object counts only after the change, and a deleted one only before it. If there are more than 10 totals, the page asks the user to select the data.

**Narrow screen:** the table hides the column with the type, thus the names, the units and the values have sufficient space. The user can move the table to see the difference.

If a user cannot see all changes of a commit, the page tells that totals and numbers contain only the visible data.

Covers:
- `req~ui-change-table~1`
- `req~ui-change-search~1`

Needs: impl, utest

### Limits of the Table
`dsn~ui-change-limits~1`

Status: approved

The browser sorts and filters. For this, it needs all changes and the names of all changed objects. It reads the names with one query for each 1,000 objects. It reads the names of linked objects only for the visible rows.

The limit is 50,000 statements or 16 MB of RDF Patch. This is sufficient for two values of 10,000 loads. A commit with 40,000 statements and 20,000 rows needed 1.0 to 1.8 seconds in Chromium. The computer also did other work during this measurement.

Above the limit, there is no table, because a part of it could hide a change. The page tells this. For a commit, it shows the number of the objects for each data and type from the [summary](versions.md#summary-of-the-changed-objects). A link saves the complete changes as a file in the format RDF Patch. The preview of an undo shows the same for the undone commit. For unsaved work and for a branch, the page shows the summary of each commit, at most 20. The user can still save or undo such changes.

Covers:
- `req~ui-change-search~1`

Needs: impl, utest

### Summary Text in the History
`dsn~ui-history-summary~1`

Status: approved

The browser makes the text from the [summary](versions.md#summary-of-the-changed-objects) that comes with each commit. Thus the history needs only its present request. An example is "7 energy consumers changed, SSH of North".

- The text has one part for each authority and profile. It shows the two parts with the most objects, and then for example "and 3 more".
- A part names two classes at most. With more classes, it says "15 objects of 4 types changed".
- If the same profile changed at more than one time, the text contains the number of the times. An example is "7 energy consumers changed, SSH of North at 24 times". If the numbers are different, it shows the smallest and the largest one. It does not add them, because they are usually the same objects.
- For other graphs, the text tells what they are, for example "Schema of EQ" or "Rules".
- Without a summary, the text contains the number of the statements and the names of the data, as before.
- If the user cannot see all changes, the text says "The commit also contains changes that you cannot see."

The message is a link to the page of the commit with the table of its changes.

The class has the same readable name as on all other pages. Thus the text says "energy consumers" and not "loads".

The history also shows the undo. An undo has the text "Undoes the commit …" with a link. The undone commit has the mark "undone" with a link to the undo. The marks come from the [service](versions.md#reverted-commit). Thus the page also knows an undo that came with "Save" or with a merge.

Covers:
- `req~ui-history-summary~1`
- `req~ui-undo~1`

Needs: impl, utest

### Titles in the History
`dsn~ui-history-titles~1`

Status: approved

If a user imports a file without a message, the web interface sends the name of the file as the message. If a program sends no message, the service makes one that contains only an identifier or a number. The web interface then shows a title from the changed data:

| Message in the store | Title |
|---|---|
| `Import urn:uuid:…` or `Import 11 models` | Import DL of North |
| `Replace the graph cgmes:shapes:demo` | Replace: Rules |
| `Load the schemas` | Load the schema of EQ |

The title comes only from the graphs that the user can read. For this reason, the service does not write these words into the message: each user of the dataset can read a message. The page of the commit also shows the message in the store.

**Commits without grid data:** a commit that changes only schemas, rules, external names or settings is hidden at first. The page tells the number of these commits, and a link shows them with a mark. The address contains this choice. The filter applies to the newest 100 commits. The history of selected working data has no filter. An unsaved step and a commit with hidden data are always visible.

Covers:
- `req~ui-history-titles~1`

Needs: impl, utest

### Undo of a Saved Commit
`dsn~ui-undo~2`

Status: approved

Each commit in the history and the page of a commit have the button "Undo". It opens the preview on the page of the commit, and the address contains this. Nothing changes until the user saves.

1. The page requests the [revert as a trial](versions.md#revert-in-the-nmm-service) and shows the changes in the [table](#table-of-the-changes). The names come from the present version and from the version before the commit.
2. If the undo deletes objects, the page shows the [incorrect links](web-interface-editing.md#page-with-the-changes) to them. It examines the first 200 objects and tells if there are more. It also shows the deleted objects that a different profile still describes, for example values of a load in SSH. An undo does not delete these values.
3. The user can change the message. The proposal is "Undo: " and the old message.
4. "Save the undo" makes one commit with the commit of the preview as `If-Match`. The page then shows the new commit.

**A different user was faster:** the service rejects the undo with the status 412. The page makes a new preview, tells this, and moves the focus to the message. The text of the user stays. The user then saves again, because the effect can be different now.

**Protected branch:** if the user cannot change the branch directly, the page asks for the name of a new branch, as on the page ["Changes"](web-interface-editing.md#review-page). The new branch starts at the commit of the preview and gets the undo. Then its review page opens. A direct undo needs the right "Approve" and the permission to [approve own changes](login.md#approval-of-own-changes). If the server rejects it for this reason, the page also offers the new branch. After an error, the page deletes the new branch.

**No undo is possible** in these cases. The page of the commit tells the reason:

- The selected version is a tag or a commit, or its history does not contain the commit.
- The page shows a [later date](web-interface.md#date-of-the-grid-in-master-data) or a result. Nobody can change a calculated grid, and all users of a date share it.
- The commit has no parent.
- The commit contains data that the user cannot read. For data that the user cannot change, the trial returns the reason.
- An undo of this commit applies already. The page links to it, and there the user can undo the undo.
- Later commits already brought back all values. The preview is then empty.

**Special commits:** "Save" and a merge make one commit, thus one undo cancels all that they brought into the branch. For a merge, the page also tells the consequence: a later merge of the same branch does not bring these changes back. For this, the user undoes the undo. An undo of an import brings back the data and the version of the model before it.

**In a study,** all of this is the same. The branches of a study are not protected. The start of a study has no undo.

**During an edit,** the undo of a saved commit becomes a new step in the unsaved changes. The user saves it later with the other changes. The connection of the two commits stays, because "Save" also stores the steps.

The page of a commit gets the mark from the [same function](versions.md#reverted-commit) as the history. If a user undoes a "Save" that contained an undo, the first commit applies again and has its button again. The button needs the right "Edit".

Covers:
- `req~ui-undo~1`

Needs: impl, utest

### Decisions for an Undo
`dsn~ui-undo-conflicts~2`

Status: approved

If the trial returns conflicts, the page shows them before the preview. For the visible rows, it reads the values from the present version and from the version before the undone commit. Each row has the object, the property and two values:

| Choice | Value |
|---|---|
| Keep the present value | From the present version |
| Use the value before the commit | From the parent of the undone commit. The later change disappears. |

If one side made or deleted the object, the question is about the complete object. The conflict then contains no property. If one side made or deleted the complete data, the question is about this data. The row then shows the number of its objects.

No choice is selected at the start. Two buttons apply one choice to all rows, because an import can cause many conflicts. The table shows 50 rows on each page and tells how many decisions are missing. On a narrow screen, each row becomes a block, thus both choices are visible. After the last decision, "Show the preview" sends them as [`choices`](versions.md#choices-for-a-revert) with the next trial.

If the branch changes before the save, the page asks only the new questions. The page examines this at each load of the preview, also if the user or the page loads the data again. Thus a decision never replaces a value that the user did not see. A decision stays if the new commits did not change its data. For this, the page reads the names of the graphs that the new commits changed. For the decisions about these graphs, it compares the values in the two versions with small queries. Thus the size of the new commits is not important. A decision about a complete graph stays only if no new commit changed this graph. A decision about data with blank nodes also stays only then, because their names are different in each answer.

The page tells how many decisions do not apply any more. If it cannot compare the versions, it asks for all decisions again and tells the reason.

If the header of a model also changed later, its present values stay. The page tells for how many models this applies.

Covers:
- `req~ui-undo-conflicts~1`

Needs: impl, utest

### Undo of an Unsaved Step
`dsn~ui-undo-step~1`

Status: approved

During an edit, the history marks the unsaved steps with "not saved". These are the commits of the temporary branch that the usual branch [does not contain](versions.md#commits-since-a-version). They have their own actions:

| Step | Action | Effect |
|---|---|---|
| Newest | "Undo" | The step [disappears](versions.md#deletion-of-steps) |
| Earlier | "Undo this and all later steps" | All of these steps disappear |
| Earlier | "Undo only this step" | The page shows the [preview](#undo-of-a-saved-commit). The undo is a new step. |

If steps disappear, the page first asks in the same row. The question contains the number of the steps and their messages, and tells that nobody can bring them back. The request contains the newest commit that the page shows. If a different window changed the branch, the page shows the new history and deletes nothing.

If the user keeps the steps, the focus goes back to the button. After the undo, it goes to the heading of the history, and a screen reader tells the result. If no step stays, the user continues with the data of the start.

Covers:
- `req~ui-undo-step~1`

Needs: impl, utest

## Not in the First Version

These functions are not there:

- An undo of one part of a saved commit. The user can change these values in a form.
- An undo of more than one saved commit in one operation.
- A function to bring back a deleted step.
- The summary for commits from before this function. They keep the number of the statements.
- An export of the table as a CSV file.
- The same table on the pages "Compare" and "Compare studies". They compare two states and not the steps of the work.

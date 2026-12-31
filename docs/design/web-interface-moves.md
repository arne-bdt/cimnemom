# Design: Pages for Moves

The requirements are in [web-interface-moves.md](../requirements/web-interface-moves.md). The general design is in [web-interface.md](web-interface.md). The service calculates each move, see [moves.md](moves.md). The pages only show its answers.

All texts are in the file `movetexts.js`. A different language needs only a second version of this file.

### Selection of Objects for a Move
`dsn~ui-move-select~1`

Status: approved

Each row of these lists has a check box:

- The objects of a type
- The results of a search
- The content of a container in the grid structure

| Key | Effect |
|---|---|
| Space | Selects a row, or removes it from the selection |
| Arrow up, arrow down | Goes to the check box of the next row |
| Shift with an arrow key | Goes to the next row and selects the two rows |
| Ctrl+X, on a Mac Cmd+X | Cuts the selected objects |

The line above the list shows the number of the objects, their first names and the buttons. It has the same height without a selection, thus the list does not move. The selection stays while the user goes to a different page of the list or to a different container. It ends with a different version or dataset.

In the grid structure, the button cuts the complete open container if no row is selected. The page of an object has only the button.

These functions are visible only to a user who can change data, and only in a branch. A [study](studies.md) does not have them, because a move is a change of master data.

Covers:
- `req~ui-move-select~1`

Needs: impl, utest

### Cut and Target
`dsn~ui-move-cut~2`

Status: approved

The page finds the place of the objects with one query for each 200 objects. It uses only the inputs of the selected context. If a boundary also contains an object of a grid, for example its substation, the grid is the place. All objects of one cut must have the same place.

The browser keeps the identifiers and the names in the memory of this window. The clipboard of the computer gets nothing. A bar at the top of each page shows the cut objects and a list of the targets. A cut row has a mark.

- **Target:** if the user sees the data of only one authority, and it is not the source, this authority is the target. Otherwise, the user selects it. A place that the user can only read has a note in the list. The user can select it also, because the preview then names the absent permissions.
- **Ctrl+V** and the button "Move here" open the preview. Without a target, the cursor goes to the list.
- **Escape** and the button "Cancel" end the cut. If a menu, a list or a card is open, Escape closes only this part.
- **Text stays text:** in an input and with selected text, the keys have their usual effect. The [table with many objects](web-interface-editing.md#table-with-many-objects) thus still pastes values.

In a different dataset, the bar tells that the move is not possible there. It also tells the reason for a study, for a fixed version, and for a user who can only read the data.

Covers:
- `req~ui-move-select~1`

Needs: impl, utest

### Page with the Preview of a Move
`dsn~ui-move-preview~3`

Status: approved

The address contains the source, the target and the selected objects. Thus a user can send it to a colleague. The answers of the user are only in this window, and they stay after a reload.

Each user who can read the data sees the preview, also for a fixed version. If the user cannot make the move, only the button "Add to your changes" is not available. The text next to it tells the reason. A study has no preview, only the reason.

The page has these parts:

1. The source, the target, the numbers and the scenario times. The user can select a different target, or also move the data of earlier times.
2. The reasons why a move is not possible, each one time. If the service names more than one scenario time for the same reason, the page shows one line.
3. The [questions](#questions-of-a-move)
4. The [new boundary points](#new-boundary-points-on-the-page) and the copies
5. The objects in groups by type. The user can keep an object at its place, or move a selected object without its parts.
6. The number of values and links for each profile
7. The links that stay open, and the links that were already incorrect. For a part, for example a terminal, the table names its equipment.
8. The effects on projects, results and other data. The page also tells if a third place contains the objects, and if the source has no data after the move.

The line with the button "Add to your changes" stays visible at the bottom. It tells how many decisions are missing. Each answer needs a new preview. The page then stops the old request, shows the answer immediately, and stays readable. If the service refuses an answer, the user can remove all answers.

Covers:
- `req~ui-move-preview~1`

Needs: impl, utest

### Questions of a Move
`dsn~ui-move-questions~4`

Status: approved

Each question of the [service](moves.md#links-across-the-new-border) is one block. Its title is the type of the objects. One sentence tells what the move cuts. The user selects one answer for all objects, or a different answer for a single object in the table.

- The answer "Use the same objects of ..." is only available if a [sure replacement](moves.md#objects-that-replace-an-object) exists. The other objects stay without a decision, and the title tells their number.
- In the table, each proposal tells its class if it is different, and if its name and its values are equal.
- **Find a different object:** the user searches with a name or an identifier. The search finds only objects that the target can use, with a class that the property permits.
- If the same object replaces two objects, the table tells that they become one object.
- Different values that are objects are links with their names.
- If the table shows only some of the objects, one answer for all objects is necessary.
- For the container of a node that goes into a boundary, a hint explains how to make a line for it. Other questions do not have this hint.
- A line to a boundary shows the other equipment that moves with it. The text tells if the target uses this boundary point.
- A line inside the source shows the substations at its two ends.
- For an old boundary point, the table shows the objects that the answer "Remove" removes, and the notes of the service. No answer is selected at first. The answer "Keep" tells that a power flow can count the power of an injection two times.
- If all connections of the equipment move, the table tells this.

A question keeps its position after an answer. New questions come below the old ones. An answer that this version of the page does not know shows its name. Thus the service can get more answers later.

If the user moves an object with an answer, the decision to keep this object ends.

Covers:
- `req~ui-move-preview~1`

Needs: impl, utest

### New Boundary Points on the Page
`dsn~ui-move-border~2`

Status: approved

The answer "Make a boundary point" is one of the answers of a [question](#questions-of-a-move). The service offers it only if it has a [suitable template](moves.md).

- **For all lines:** a line that already goes to a boundary, or whose two ends move, gets the answer "Move it also". A boundary point is not useful for it.
- **For one line:** the table tells the substation where the point would be. The user can also select the other end. The page then sends two answers: the line moves, and the node at the other end becomes the point. A different decision about the line removes the two answers.
- **Busbar:** if the end of the line is a busbar, a hint proposes the other end.
- **Shared node:** if more than one line has the same node, a hint names the other lines. The point applies to all of them.

Below the questions, the section "New boundary points" has these parts:

1. The boundary for all new points of the move. The usual one is already selected. If there is no usual one, the question tells that the user must select it. The user can also write the name of a new boundary. The page examines the name before it asks the service. Without a permitted name, the questions stay without a decision. The page then does not list the new points, and the user cannot do the move. If the user replaces a permitted name with an incorrect one, the first name does not apply any more.
2. The container of the points, if the template has more than one option
3. One row for each point with its node, its boundary and the number of its new objects. The remarks of the service are below the table, each one time. An absent result of a power flow is one of these remarks.
4. All new objects in groups by type, with their place and their values. The columns have the names, units and profiles from the schemas. Different numbers come first, and equal values come last. Thus the page contains no list of classes.

Covers:
- `req~ui-move-border~1`

Needs: impl, utest

### Move as a Step of the Changes
`dsn~ui-move-commit~2`

Status: approved

The button "Add to your changes" uses the [temporary branch](web-interface-editing.md#temporary-branch-for-changes) of the user, or makes one. The service then makes one commit there. Its message contains the selected objects and the two places, for example "Move NORTH 1 with 139 more objects from north to south".

The request contains the commit of the preview. If the data is newer, the service refuses the move. The page then shows the new preview and tells the reason. This also occurs if the temporary branch already contains other changes.

After the move, the page shows the objects at their new place, the [open links](#open-links-on-the-pages), and a button for the [undo](web-interface-history.md). It selects all authorities, because the links between the two places are visible only with the data of both.

Covers:
- `req~ui-move-result~1`

Needs: impl, utest

### Open Links on the Pages
`dsn~ui-move-open-links~1`

Status: approved

These pages show the open links of the moved objects: the page after a move, "Your changes", a review and a commit. The page takes the moved objects from the [table of the changes](#moved-objects-in-the-changes), and the [service](moves.md#open-links-of-objects) finds their links in the data. Thus each user sees them, also later. After a change that closes a link, the link is not in the list any more.

The table names the object, the property, the target, and the data with the link. For a part, the equipment comes first. If there are too many changes for a table, the page tells that the list is absent. The page after a move then offers the changes as a file.

Covers:
- `req~ui-move-result~1`

Needs: impl, utest

### Moved Objects in the Changes
`dsn~ui-move-changes~2`

Status: approved

The [table of the changes](web-interface-history.md#table-of-the-changes) shows one row "Moved object" with the old place. This applies if one graph lost an object and a different graph of the same profile got it at the same scenario time. If only one graph lost it, the time can be different, because a boundary has its own times. Values that changed during the move have their own rows. The filter "Change" has the entry "Moved".

This is only a view of the changes. It also applies to an import that moves objects.

The page "Your changes" lists each move that nobody undid, with a link to its undo. A moved object has no undo of its own, because its parts would stay at the new place. Its row has a link to the undo of the move. After more than one move, the row leads to the list of the moves.

Covers:
- `req~ui-move-result~1`

Needs: impl, utest

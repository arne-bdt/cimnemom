# Concept: Move Objects between Models

Date: 2026-12-30

This concept describes how a user moves objects or a complete substation between models. The target is a different authority, a boundary or the common data. An agent wrote it. It is not a specification, and no part of it is in the code. All content is a **proposal**, except the [statements of the project owner](#statements-of-the-project-owner). It gives the details of step F1 in the document about [frames](frames-and-conversion.md#steps-for-frames).

## Statements of the project owner

- Areas inside an authority with their own permissions are **not necessary**. The permissions for an [authority and a profile](../design/login.md#permissions) are sufficient.
- The first step is to move objects from one authority to a boundary, to the common data or to a different authority.
- This must also operate for complete substations. The use case is a border that changes.
- For the user, it must be as easy as Ctrl+X in one authority and Ctrl+V in the other one.
- A user changes only the data of the own organization.

## Summary

1. **A move changes the place of the statements, and not the objects.** The name of a graph contains the authority, but the identifier of an object does not. A test moved a substation with one update: 0.3 s, one commit, no broken link inside the substation.
2. **The statements are the easy part. The links across the new border are the work.** The test substation had 11 of them, and a larger one had 20. The user decides about each group of links before the move.
3. **A generic rule finds the content of a substation.** It uses the descriptions of the profiles and one setting. In a test with three grids, it was correct for 163 of 165 substations. The other two have an [explanation](#test-of-the-rule).
4. **Both models change in one commit, or nothing changes.** All profiles and the necessary times are in this commit.
5. **A later import can undo a move without a message.** The import must thus find objects that a different authority already has.

## What the user does

| Step | With the keyboard | With buttons | Effect |
|---|---|---|---|
| 1. Select | Space selects a row, and Shift with an arrow key selects more | A check box in each row of a list, or "Move" on the page of an object | The page shows the number of selected objects |
| 2. Cut | Ctrl+X | "Cut for a move" | The objects get a mark. **No data changes** |
| 3. Select the target | Go to the data of the other authority, a boundary or the common data, then Ctrl+V | "Move here", or select the target in a list | The preview opens |
| 4. Read the preview, and answer its questions | Tab and the arrow keys | The same | Still no data changes |
| 5. Move | Enter on "Add to your changes" | The same | One commit in the [temporary branch](../design/web-interface-editing.md#temporary-branch-for-changes) |
| 6. Save | – | "Save", or a [review](../design/reviews.md) | One commit in the branch of the user |

These rules apply:

- **Text stays text.** In an input, or with selected text, Ctrl+X and Ctrl+V have their usual effect. In the [table with many objects](../design/web-interface-editing.md#table-with-many-objects), Ctrl+V still pastes values.
- A bar at the top shows "1 substation is cut" with the buttons "Move here" and "Cancel". The Escape key also cancels. The mark stays when the user changes the page.
- The browser keeps only the selected objects and the commit. The clipboard of the computer gets nothing. If the data changed after the cut, the preview reads it again.
- The address of the preview contains the selected objects and the target. Thus a user can send it to a colleague.
- Many objects are one move with one preview. A selected substation counts as one object. The user can take single objects out of the list.

### The preview

The numbers in this table are examples.

| Part | Example |
|---|---|
| From and to | From authority A to authority B, from this scenario time |
| Objects | 140 in EQ, in groups by type |
| Statements for each profile and time | EQ 852, SSH 24 × 280 |
| [Links across the new border](#links-that-cross-the-new-border) | 4 groups need a decision |
| Objects of other profiles that stay | 8, with their names |
| Effects | 2 open projects change these objects. The results are out of date |
| Rights | You cannot make objects in EQ of authority B |

## What belongs to a substation

The product must operate with each RDFS profile of CIM. Thus the rule must not contain a list of classes. The [copy of an object](../design/web-interface-editing.md#copy-of-an-object-with-its-parts) already finds parts through the multiplicity 1. This is not sufficient: it finds 31 of 140 objects in the test substation, because the link to a container is optional in CIM.

### The rule

Each object has one or more **owners**. The first line that gives a result applies:

| Sequence | Owner of an object | Source | Example |
|---|---|---|---|
| 1 | The target of a link that the setting names | Setting | A switch belongs to its voltage level |
| 2 | The target of a link whose opposite direction has the mark `ofAggregate` | RDFS | A limit belongs to its limit set, and not to the type of the limit |
| 3 | The targets of all necessary links (multiplicity 1) | RDFS | A terminal belongs to its equipment, and not to the node |
| 4 | The targets of all optional links to one object | RDFS | A limit set belongs to its terminal |

Then the service collects the objects:

1. It starts with the selected objects.
2. It adds each object that has one of the collected objects as owner. It repeats this until it finds no more objects.
3. It adds an object that only collected objects use, for example the table of one tap changer. If this object needs an object that stays, it also stays.
4. It looks only at the inputs of the source authority. Common data, boundaries and results never move with a substation.

**The setting** contains one property for the present profiles: `Equipment.EquipmentContainer`. It is necessary because a load has a necessary link to its load group, but only an optional link to its voltage level. The RDFS does not tell which one is the owner. The setting is a part of the configuration, as [rule 11](../../AGENTS.md#rules) demands. An operator can add properties for own profiles. The name `Equipment` thus never occurs in the code.

The rule applies to each selected object, not only to a substation. A bay, a line or a transformer operates in the same way. For a single object, the user can also select "without parts", but only if no part needs it.

### Test of the rule

A small program applied the rule to the public node-breaker grids of ReliCapGrid. It compared the EQ objects with a list of links that we selected by hand for CGMES. The program is not a part of the product.

| Grid | Substations | Same result | Objects in the list | Objects found |
|---|---:|---:|---:|---:|
| Svedala | 56 | 56 | 7,241 | 7,241 |
| Espheim | 107 | 105 | 6,694 | 6,602 |
| Belgovia | 2 | 2 | 225 | 225 |

- **First difference:** one substation is also in a boundary, with its containers. The test program ignored all objects of a boundary. The product must show such an object and ask the user.
- **Second difference:** the rule also moved a type of limit that only this substation uses. This is a good result.
- **Without the setting**, all loads and their terminals stay behind. In Svedala, these are 146 objects.
- **Without the mark `ofAggregate`**, the rule also takes 26 contingencies of Svedala. With the mark, they stay.

The test did not include bus-branch grids, DC grids or geographical data. The list and the rule can also have a common error.

### All profiles together

| Data | Proposal |
|---|---|
| Statements about a moved object in other inputs, for example SSH and SC | They always move. The user cannot leave out a single profile, because the object then has two authorities |
| Objects that only a different profile creates, for example a diagram object | They move if the rule finds them, and if they have no link to an object that stays. Otherwise, the preview lists them, and the user decides |
| Contingencies, remedial actions and schedules | They stay, because they can contain equipment of many substations. They can refer to a different authority. The preview lists them |
| Results, for example SV | They stay and are out of date. The next calculation replaces them |
| Mapping of [time series](time-series.md) and [external names](../design/external-names.md) | Step F1f moves them. Until then, the preview names them |
| [Internal profiles](../design/login.md#internal-profiles) | A move needs the permission for them. If it is absent, the move stops and gives the reason |

**Times.** The default is the selected scenario time and all later ones. Older times stay, because they describe the past. The user can also select all times. If the target has no data for a profile and a time, the service makes its information, as the [copy to a different time](../design/contexts.md#copy-to-a-different-time) does.

## Links that cross the new border

Data of one authority must not refer to structural data of a different one. The service thus compares the links before and after the move, and lists each new link of this type. It makes groups by type, property and direction. Ten equal links need only one decision.

**Nothing occurs in silence.** Each group needs an answer. "Leave open" is also an answer, and the page then shows a finding with the mRID and the name.

| Direction | Examples | Possible answers |
|---|---|---|
| Moved object to the old authority | Type of a limit, load group, region, control area | **Use an object of the target**, proposed by its type, name and values. Or make a copy with a new identifier. Or leave it open |
| Old authority to a moved object | The end of a line in a substation that moves | **Make a boundary point**. Or move the line also. Or leave it open |
| Moved object to common data or a boundary | Base voltage, node of a border | No question. This is permitted |
| Boundary or common data to an authority | A node in a boundary with its container in a grid | Not permitted. The service proposes a copy of the container in the boundary |

If the target already has an object with the same identifier, the preview compares the two. Equal statements become one. For different values, the user selects one side. An object never gets two values for one property.

### Lines and boundary points

A line that connects a moved substation with one that stays becomes a line across the border. We propose this solution:

1. The **node at the end of the line** goes into the boundary. Its identifier stays, thus the links of the line and of the switches also stay.
2. The **line stays complete** in the old authority. The service never divides a line, because this makes new parameters.
3. The boundary gets a copy of the containers of the node. The [specification of ENTSO-E](https://www.entsoe.eu/Documents/CIM_documents/Grid_Model_CIM/Boundary_and_Common_Data_Exchange_Specification_v1-0-0.pdf) permits the same container in a boundary and in a grid, but not in two grids. It also permits a boundary point in a substation.
4. The node gets a boundary point. Each side gets an equivalent injection, with its power from the last power flow. Without a result, the power is 0, and the page shows a finding.
5. The user selects or makes the boundary. One boundary for each pair of authorities is the usual case.

Points 3 and 4 need names of CGMES classes. They are thus not in the code. They are in a **template**: a SPARQL update with parameters, in a file next to the [supplied profiles](../design/schemas.md#supplied-profiles). An operator can change it, and a dataset without a template offers only the generic answers. The preview shows each new object.

**The old border.** If the substation goes to its neighbor, their common border can become internal. The page then lists the boundary objects that only one authority uses, and the objects next to them. In the test, these were one boundary point, two injections and two tie flows. The user decides if they go away. Two halves of a line stay two halves.

**Without a template (first step)**, the user can do the same work by hand. The user moves the node to the boundary with the same function. Then the user makes the boundary point with the usual form.

## The three targets

| Target | Use | Additional test |
|---|---|---|
| Different authority | Substation, line, single equipment | Each profile of the source has a schema in the dataset, and the target uses the same version of it |
| Boundary | Node, and a line that the two sides share | No link from the boundary to a grid stays. A complete substation gets a warning, because a boundary must be as small as possible |
| Common data | Base voltage, region, type of a limit | The same. No other authority loses its links, because the identifiers stay |

The way back is the same function, for example from the common data to one authority. If the target does not permit the type or a property, the move stops. It never loses a value in silence.

## One commit, identifiers and history

- The service writes one update for all graphs. If a permission is absent or a rule set stops the commit, nothing changes. This is the present behavior of a commit.
- The identifiers stay the same. A new identifier is for a new object, and a move does not make one. ENTSO-E demands stable identifiers, but we found no rule of ENTSO-E about a move. This is thus our conclusion.
- The table of the changes shows "moved from A to B" as one line for each object. Today it shows each object two times, as deleted and as new.
- The number of objects in one move has a limit in a [setting](../server-settings.md). The largest substation in the test has 5,457 statements for one time. The present table of the changes stops at 50,000 statements.

**Undo**

| Moment | Function | State |
|---|---|---|
| Before the save | "Undo" on the page with the changes, for the complete move | The function exists for single objects. The complete move is new |
| After the save | [Revert](../design/versions.md) of the commit | Exists. It needs the permissions for both sides, and it shows conflicts with later changes |
| Much later | Move the objects back | The same function. The boundary points also need a decision |

## Rights

The [permissions for graphs](../design/login.md#permissions-for-graphs) already have the correct effect. A move needs the operation to delete in the source and the operation to create in the target, for each profile. If a different object or an existing one changes, it needs the operation to change. A boundary and common data have their own authority names, and thus their own permissions. The right "Approve" for a protected branch also stays.

| User has the rights for | First step | With step F1d |
|---|---|---|
| Both sides | Moves alone. A review stays possible | The same |
| Only the source | Sees the preview and the missing permissions, and sends its address to a person with both rights | **Offers** the objects |
| Only the target | The same, if this user can read the source | **Asks** for the objects |
| Neither side | The preview is only for reading | The same |

A user with only one side cannot prepare the change today, because the permissions also apply in a temporary branch. We do not want to weaken this rule. Step F1d thus uses the present [change sets](../design/reviews.md) in a new way:

1. The change set contains the **request** and no changed data: the selected objects, the target, the times and the answers.
2. A user with the rights for the other side opens it. The service calculates the preview again with the newest data.
3. If the list of the objects or the answers changed since the request, the first user must agree again.
4. The second user approves or rejects the request, with a comment. The present statuses are sufficient.
5. After the approval, the service makes the commit. It examines the rights of the first user for the source and those of the second user for the target **at this time**. If one of them lost a right, nothing changes.
6. The commit names the two persons. For a protected branch, one of them must also have the right "Approve".

A move to a boundary has three interested sides: the source and the two authorities of the border. The permissions of the boundary decide. In the first version, a comment from the other side is sufficient.

## Effects on other functions

| Function | Effect | Proposal |
|---|---|---|
| Studies | A study has its own copy, thus it does not change. A new study has the new border | The function is available only in master data. |
| Open projects | A project still changes the object at the old place. The update of the project then shows a conflict | The preview names these projects. In step F1e, the update moves the change to the new place |
| Planned change of a border | – | A project with a target date can contain the move |
| Work of a colleague at the same time | A changed moved object gives a conflict. A **new** part at the old place gives none, and it stays there | After the merge, the page searches for objects of the source that refer to moved objects, and offers to move them |
| Export | Each authority gets its own new version and its own difference model. The test showed this for EQ, SSH and TP | If the user exports only one side, the page tells which other models belong to the move, and offers them |
| Register | The versions supersede only models of the same authority. No header names the move | The commit connects the two sides. The page of the commit shows the two models |
| Import | See below | Step F1b |

### Why the import must compare

The test sent the models to a second dataset that had the old state. In all cases, the server accepted the files without an error:

| The receiver gets | Result |
|---|---|
| Both grids and the boundary | Correct |
| Only the old authority | The substation is absent, and two line ends refer to nothing |
| Only the new authority | 145 objects are in both grids |
| Later, a complete EQ from the old system of the source | The 145 objects are in both grids again. **The move is lost** |

The last case is the usual one: a source system does not know the move, and it sends its data again. The import must thus compare the new objects with the EQ of the other authorities. The second and the third case need the warning at the export.

## Validation before and after

1. **Before:** the preview examines the rights, the schemas, objects that exist two times, and links that are already broken. Old errors do not stop a move, but the page shows them separately.
2. **After, always:** the service counts. The number of statements in all models together must be the same as before. Only the changes from the preview are an exception. No moved object is in two authorities. Each new link across the border has an answer.
3. **After, with the rules:** the present [rule sets](../design/validation.md#rule-sets) and [quality gates](../design/validation.md#quality-gates) operate on the temporary branch. The comparison with `onlyNew` shows only the new findings. The administrator decides which finding stops the save.
4. **With a power flow:** the joined grid is electrically the same before and after. A calculation of both states must give the same voltages. This is a strong test for the user, but we did not test it.

## Steps

The sizes are rough estimates: S is small, M is medium, L is large.

| Step | Content | After it, the user can | Size | Needs |
|---|---|---|:-:|---|
| **F1a** | Select, cut, preview and move, with the rule for parts. All three targets. All profiles and times in one commit. List of the links, with the answers "use an object of the target", "move also" and "leave open". One person with the rights for both sides | Move a substation or a base voltage. New boundary points are work by hand | M | – |
| F1b | The import finds objects of a different authority. The export offers the other side | Keep the move after the next delivery | S | – |
| F1c | Template for boundary points, copy of containers and of types of limits. List of objects at the old border | Get a correct border without work by hand | M | F1a |
| F1d | Request and approval by two persons | Move objects with the rights for only one side | M | F1a |
| F1e | Projects follow a moved object. Parts that a colleague added at the old place | Plan a change of the border for a date | M | F1a |
| F1f | Start in the diagram and on the map. Move contingencies, time series and external names | Move the remaining data | M | F1a |

**Smallest useful step:** F1a. F1b is independent of it, and it is useful alone. We propose to build the two together, because F1a without F1b can lose its result at the next import.

**Not planned:** areas with own permissions inside an authority, a division of a line, and an automatic change of a boundary.

## What we reuse

| Need | Present function |
|---|---|
| Change of many graphs in one commit | SPARQL update, and the copy to a different time |
| Rule for parts | The copy of an object, with the new sequence of owners |
| Delete at many times with one short rule | [Deletion at all times](../design/web-interface-editing.md#deletion-at-all-times-of-a-study) |
| Preview, undo, save, conflicts | Temporary branch and page with the changes |
| Open projects that change an object | List of the projects for an object |
| Request, status, comments | Change sets |
| Findings | Rule sets with `onlyNew` |

New parts are the calculation of the move in the NMM service, the preview, the selection in lists, and the template. The calculation is in the service and not in the browser. Then step F1d, a program and a workflow can use it also.

## Open questions

| Number | Question | Recommendation |
|---|---|---|
| 1 | Is it sufficient at first that one person with the rights for both sides moves the objects? | Yes. In step F1d, one side offers and the other side approves |
| 2 | Can the node at the end of a line become the boundary point, so that the line stays complete in the old authority? | Yes. A division of the line needs new parameters, and nobody has measured them |
| 3 | Must an import stop if it contains objects that a different authority already has? | Yes in master data, with a list of the objects. The user can then permit the import. An automatic import stops only for this file |

The recommendations apply until there is an answer. Nothing starts before the project owner agrees to F1a.

## Not tested

- The rule in bus-branch grids, in DC grids and in the profiles GL and SC
- A move with many scenario times, and a move of the largest substation
- The boundary point in a substation in a power flow of one single grid
- Receivers of CGMES 2.4.15. Older rules permitted a boundary only on a line, thus they possibly reject a boundary point in a substation
- The effort for each step

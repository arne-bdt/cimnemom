# Concept: Move Objects between Models

Date: 2026-12-30

This concept describes how a user moves objects or a complete substation between models. The target is a different authority, a boundary or the common data. An agent wrote it. It is not a specification. The steps F1a and F1c are built, and their [design](../design/moves.md) applies. All other content is a **proposal**, except the [statements of the project owner](#statements-of-the-project-owner). It gives the details of step F1 in the document about [frames](frames-and-conversion.md#steps-for-frames).

## Statements of the project owner

- Areas inside an authority with their own permissions are **not necessary**. The permissions for an [authority and a profile](../design/login.md#permissions) are sufficient.
- The first step is to move objects from one authority to a boundary, to the common data or to a different authority.
- This must also operate for complete substations. The use case is a border that changes.
- For the user, it must be as easy as Ctrl+X in one authority and Ctrl+V in the other one.
- A user changes only the data of the own organization.
- At first, one person with the rights for both sides moves the objects.
- The node at the end of a line can become the boundary point. The line then stays complete.
- A later import that contains the moved objects gets **no special treatment**. This would be complicated, and it is the responsibility of the user.

## Summary

1. **A move changes the place of the statements, and not the objects.** The name of a graph contains the authority, but the identifier of an object does not. A test moved a substation with one update: 0.3 s, one commit, no broken link inside the substation.
2. **The statements are the easy part. The links across the new border are the work.** The test substation had 12 of them in EQ, and a larger one had 19. The [rules of ENTSO-E](#validation-before-and-after) find none of them if they are open. The user decides about each group of links before the move.
3. **A generic rule finds the content of a substation.** It uses the descriptions of the profiles and one setting. In a test with three grids, it gave the same result as a list made by hand for 163 of 165 substations. The two methods use the containers. In 6 substations, the containers do not agree with the [electrical connections](#second-test).
4. **Both models change in one commit, or nothing changes.** All profiles and the necessary times are in this commit.
5. **A later import can undo a move.** The user makes sure that the source system also knows the new border. The import does not examine this.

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
| Statements for each profile | EQ 818 |
| Equipment that stays at a moved node | 3 lines |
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
| 2 | The target of a link whose opposite direction has the mark `ofAggregate` | RDFS | A limit belongs to its limit set, and not to the type of the limit. For limits, this mark is only in the network code profile ER, and not in EQ |
| 3 | The targets of all necessary links (multiplicity 1) | RDFS | A terminal belongs to its equipment, and not to the node |
| 4 | The targets of all optional links to one object | RDFS | A limit set belongs to its terminal |

Then the service collects the objects:

1. It starts with the selected objects.
2. It adds each object that has one of the collected objects as owner. It repeats this until it finds no more objects.
3. It adds an object that only collected objects use, for example the table of one tap changer. If this object needs an object that stays, it also stays.
4. It looks only at the inputs of the source authority. Common data, boundaries and results never move with a substation.

**The setting** contains one property for the present profiles: `Equipment.EquipmentContainer`. It is necessary because a load has a necessary link to its load group, but only an optional link to its voltage level. The RDFS does not tell which one is the owner. The setting is a part of the configuration, as [rule 11](../../AGENTS.md#rules) demands. An operator can add properties for own profiles. The name `Equipment` thus never occurs in the code.

The rule applies to each selected object. For a bay, a line, a transformer or a voltage level, it gives a useful result. A second test showed three cases where it is not sufficient:

| Selected object | Result of the rule | Proposal |
|---|---|---|
| Region, base voltage or load area | It takes all objects that need it. One region of Svedala takes 3,246 of 8,473 objects, and the region of Espheim takes 8,603 of 8,711. A base voltage of 400 kV takes 3,574. Without the profile ER, the most used type of a limit takes 300 limits | For a move to the common data or a boundary, **only the selected object moves**. The objects that stay can refer to it there. For a different authority, the user selects "with all users" or "only this object" |
| Switch or busbar whose terminal a control measures | It takes the control, but the machine or the shunt of this control stays. In Svedala, this applies to 27 objects with 47 controls | A control stays if its equipment stays. The preview shows it |
| Generator | The machine moves, but its generating unit stays. The unit also has a part that needs the control area | The preview offers objects that only the selected objects use |

"Only this object" is always possible. Each necessary link that then crosses the border is in the list of the [links](#links-that-cross-the-new-border).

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

The test did not include bus-branch grids, DC grids or geographical data.

### Second test

The list and the rule use the same containers. Thus they can have a common error. A second program, written separately, compared the result with the electrical connections. It looked for equipment that has a terminal at a moved node.

| Grid | Substations | Lines that stay at a moved node | Other equipment that stays at a moved node |
|---|---:|---:|---:|
| Svedala | 56 | 187 line ends | 0 |
| Espheim | 106 | 375 line ends | 33 |
| Belgovia | 2 | 12 line ends | 0 |

No object belonged to two substations. In Espheim, 31 switches and loads are in one substation, but their nodes are in a different one. Two transformers are in a substation of their own, and each has one end at a node in a different substation. This concerns 6 of the 106 substations. The rule is correct for the containers, but the move then cuts the grid inside a station. **The preview must thus list equipment that stays at a moved node, if it is not a line.** The user can then select the other substation also.

The program then moved two substations of Svedala to a different authority:

| Result | Small substation | Large substation |
|---|---:|---:|
| Objects in EQ | 140 | 469 |
| Statements in EQ | 818 | 2,789 |
| Links from the old authority, all to nodes at the ends of lines | 3 | 11 |
| Links to the old authority | 9 | 8 |
| Statements that are absent or that exist two times | 0 | 0 |
| New results of the ENTSO-E rules for EQ, for each authority and for the two together | 0 | 0 |

The links to the old authority are the load groups, the types of the limits and the region. The small substation also has links to the control area.

### All profiles together

| Data | Proposal |
|---|---|
| Statements about a moved object in other inputs, for example SSH and SC | They move to a different authority. The user cannot leave out a single profile, because the object then has two authorities |
| The same, if the target is a boundary or the common data | They **stay**. A boundary contains only EQ. In the test grids, the TP of each authority contains the topological node for each boundary node. If TP is an input, the second authority thus also needs this statement |
| Objects that only a different profile creates, for example a diagram object | They move if the rule finds them, and if they have no link to an object that stays. Otherwise, the preview lists them, and the user decides |
| Contingencies, remedial actions and schedules | They stay, because they can contain equipment of many substations. They can refer to a different authority. The preview lists them |
| Results, for example SV | They stay and are out of date. The next calculation replaces them |
| Mapping of [time series](time-series.md) and [external names](../design/external-names.md) | Step F1f moves them. Until then, the preview names them |
| [Internal profiles](../design/login.md#internal-profiles) | A move needs the permission for them. If it is absent, the move stops and gives the reason |

**Times.** The master data has [no times](master-data-and-scenarios.md#rules-of-the-project-owner) and no operating data such as SSH. After this change, a move there needs no selection of times. The next rules apply only to a dataset that still contains times. The default is the selected scenario time and all later ones. Older times stay, because they describe the past. The user can also select all times. If the target has no data for a profile and a time, the service makes its information, as the [copy to a different time](../design/contexts.md#copy-to-a-different-time) does.

## Links that cross the new border

Data of one authority must not refer to structural data of a different one. The service thus compares the links before and after the move, and lists each new link of this type. It makes groups by type, property and direction. Ten equal links need only one decision.

**Nothing occurs in silence.** Each group needs an answer. "Leave open" is also an answer, and the page then shows a finding with the mRID and the name. The service must calculate this finding itself, because the rules of ENTSO-E do not find a link to an absent object.

| Direction | Examples | Possible answers |
|---|---|---|
| Moved object to the old authority | Type of a limit, load group, region, control area | **Use an object of the target**, proposed by its type, name and values. Or make a copy with a new identifier. Or leave it open |
| Old authority to a moved object | The end of a line in a substation that moves | **Make a boundary point**. Or move the line also. Or leave it open |
| Moved object to common data or a boundary | Base voltage, node of a border | No question. This is permitted |
| Boundary or common data to an authority | A node in a boundary with its container in a grid | Not permitted. The service proposes a copy of the container in the boundary |

If the target already has an object with the same identifier, the preview compares the two. Equal statements become one. For different values, the user selects one side. An object never gets two values for one property.

### Lines and boundary points

**A line to the old border.** If the substation goes to its neighbor, its half of a border line would stay alone in the old authority. The two test substations each had one such line. The preview thus proposes to move this line, its parts and its equivalent injection also. The number of links then becomes 14 instead of 12, and 21 instead of 19. The reason is that the limits and the tie flow of the line also have links.

**A line inside the old authority.** A line that connects a moved substation with one that stays becomes a line across the border. We propose this solution:

1. The **node at the end of the line** goes into the boundary. Its identifier stays, thus the links of the line and of the switches also stay.
2. The **line stays complete** in the old authority. The service never divides a line, because this makes new parameters.
3. The boundary gets a copy of the containers of the node. The [specification of ENTSO-E](https://www.entsoe.eu/Documents/CIM_documents/Grid_Model_CIM/Boundary_and_Common_Data_Exchange_Specification_v1-0-0.pdf) permits the same container in a boundary and in a grid, but not in two grids. It also permits a boundary point in a substation.
4. The node gets a boundary point. Each side gets an equivalent injection, with its power from the last power flow. Without a result, the power is 0, and the page shows a finding.
5. The user selects or makes the boundary. One boundary for each pair of authorities is the usual case.

**Limits of this solution.** Some lines end directly at the node of a busbar. This applies to 7 of 187 nodes in Svedala, 4 of 368 in Espheim and 4 of 12 in Belgovia. Each test substation has one of them. The busbar itself then becomes the border. In Espheim, 4 nodes also have more than one line, with 11 line ends together. Such lines would share one boundary point. The preview must show these cases. The user can then select the node at the other end of the line, and move the line also.

Points 3 and 4 need names of CGMES classes. They are thus not in the code. They are in a **template**: a SPARQL update with parameters, in a file next to the [supplied profiles](../design/schemas.md#supplied-profiles). An operator can change it, and a dataset without a template offers only the generic answers. The preview shows each new object.

**The old border.** If the substation goes to its neighbor, their common border can become internal. The page then lists the boundary objects that only one authority uses, and the objects next to them. In the test, these were one boundary point, two injections and two tie flows. The user decides if they go away. Two halves of a line stay two halves.

**Without a template (first step)**, the user can do the same work by hand. The user first makes a line container in the boundary with the usual form. Then the user moves the node with the same function. The preview asks for the container of the node, because a boundary must not refer to a voltage level of a grid. There, the user selects the new line as the replacement. The present boundaries of the test grids use line containers. At the end, the user makes the boundary point and the injections. The large test substation needs this for 10 lines, thus step F1c is important for real substations.

## The three targets

| Target | Use | Additional test |
|---|---|---|
| Different authority | Substation, line, single equipment | Each profile of the source has a schema in the dataset, and the target uses the same version of it |
| Boundary | Node, and a line that the two sides share | No link from the boundary to a grid stays. The profile for boundaries must contain each type. It does not contain 12 of the 16 EQ types in the small test substation, for example switches, transformers and loads. Thus a complete substation **cannot** go into a boundary. The service must use this profile for the test, because a boundary can have the name EQ in the product |
| Common data | Base voltage, region, type of a limit | No link from the common data to a grid stays. Only the selected objects move, without the objects that use them. No other authority loses its links, because the identifiers stay |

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
5. After the approval, the service makes the commit. It examines the rights of the second user for the target at this time. The first user is absent, and the service knows roles and groups [only from a login](../design/login.md). Thus the request keeps the roles and the groups of the first user, and the service applies the newest permissions to them. If the login server takes a role away later, the service does not see this. A request thus ends after a time from a [setting](../server-settings.md).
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
| Import | An import does not know the move. See below | No special function. The help tells what the user must do |

### What an import does after a move

The test sent the models to a second dataset that had the old state. In all cases, the server accepted the files without an error:

| The receiver gets | Result |
|---|---|
| Both grids and the boundary | Correct |
| Only the old authority | The substation is absent, and two line ends refer to nothing |
| Only the new authority | 145 objects are in both grids |
| Later, a complete EQ from the old system of the source | The 145 objects are in both grids again. **The move is lost** |

The last case is the usual one: a source system does not know the move, and it sends its data again. The project owner decided that the import does nothing special in this case. An import always overrides. Thus the user does these steps:

1. Tell the source system about the new border before its next delivery.
2. If an old delivery arrives, revert the import on the page "History", or move the objects again.

The page of the move and the help tell this. The second and the third case get a message at the export.

## Validation before and after

1. **Before:** the preview examines the rights, the schemas, objects that exist two times, and links that are already broken. Old errors do not stop a move, but the page shows them separately.
2. **After, always:** the service counts. The number of statements in all models together must be the same as before. Only the changes from the preview are an exception. No moved object is in two authorities. Each new link across the border has an answer.
3. **After, with the rules:** these rules do not replace point 2. After the two moves of the test, one authority with the boundary and the common data had 3 or 11 links to absent nodes. The ENTSO-E rules for EQ gave no new result. The same occurred after the program deleted the load group of all loads. They found only an absent link, and not a link to an absent object. The present [rule sets](../design/validation.md#rule-sets) and [quality gates](../design/validation.md#quality-gates) operate on the temporary branch. The comparison with `onlyNew` shows only the new findings. But it compares each authority separately. An old finding of a moved object thus looks new in the target. In the test, these were 5 and 6 results for TP. The preview must compare the two authorities together. The administrator decides which finding stops the save.
4. **With a power flow:** the joined grid is electrically the same before and after. A calculation of both states must give the same voltages. This is a strong test for the user, but we did not test it.

## Steps

The sizes are rough estimates: S is small, M is medium, L is large.

F1a and F1c are built: the [service](../design/moves.md) and the [pages](../design/web-interface-moves.md).

| Step | Content | After it, the user can | Size | Needs |
|---|---|---|:-:|---|
| **F1a** | Select, cut, preview and move, with the rule for parts. All three targets. All profiles and times in one commit. List of the links, with the answers "use an object of the target", "move also" and "leave open", and own findings for open links. List of the equipment that stays at a moved node. Proposal for lines to the old border. One person with the rights for both sides | Move a substation or a base voltage. New boundary points are work by hand | M | – |
| F1b | The export of one side tells which other models belong to the move, and offers them | Send a complete move to a receiver | S | F1a |
| F1c | Template for boundary points, copy of containers and of types of limits. List of objects at the old border | Get a correct border without work by hand | M | F1a |
| F1d | Request and approval by two persons. Only if users ask for it | Move objects with the rights for only one side | M | F1a |
| F1e | Projects follow a moved object. Parts that a colleague added at the old place | Plan a change of the border for a date | M | F1a |
| F1f | Start in the diagram and on the map. Move contingencies, time series and external names | Move the remaining data | M | F1a |

**Smallest useful step:** F1a. Then F1c is the most important one, because it makes the new border.

**Not planned:** areas with own permissions inside an authority, a division of a line, and an automatic change of a boundary. An import also does not compare its objects with those of other authorities.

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

## Answers to the questions

The project owner answered the three questions of this concept on 2026-12-30. The [statements](#statements-of-the-project-owner) contain the answers.

## Not tested

- The rule in bus-branch grids, in DC grids and in the profile SC
- A power flow before and after the move
- A dataset whose own EQ contains base voltages. The number above comes from a trial with a copy of the common data
- The boundary point in a substation in a power flow of one single grid
- Receivers of CGMES 2.4.15. Older rules permitted a boundary only on a line, thus they possibly reject a boundary point in a substation
- The effort for each step

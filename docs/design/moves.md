# Design: Moves of Objects

The requirements are in [moves.md](../requirements/moves.md). The [concept](../studies/move-between-models.md) contains the reasons, the tests and the later steps. The package `nmm.move` contains the calculation. The [pages](web-interface-moves.md) only show the result.

### Interface for Moves
`dsn~move-interface~5`

Status: approved

| Request | Effect |
|---|---|
| `GET /{dataset}/moves/targets` | The places that the user can read. For each place, `creating` contains the profiles for which the user can make objects. |
| `POST /{dataset}/moves/preview` | The preview. It changes nothing, thus the right "Read" is sufficient. |
| `POST /{dataset}/moves` | The move. The answer has the status 201 and contains the new commit. |
| `POST /{dataset}/moves/links` | The [open links](#open-links-of-objects) of some objects. The right "Read" is sufficient. |

The parameter `branch` selects the branch, and `scenarioTime` the time. Without a time, the newest time of the two places applies. The other parameters of a context are not possible. A temporary branch is also a branch, thus a user can examine a move before the save.

The preview and the move get the same body:

| Member | Meaning |
|---|---|
| `from`, `to` | The two places. Each one has a `kind` (`grid`, `boundary` or `common`) and a `mas`. |
| `objects` | The selected objects. Each one has the member `object`, and `parts` for the [content](#content-of-a-move). |
| `without` | Objects that stay |
| `times` | `LATER` or `ALL`, see [times](#times-of-a-move) |
| `answers` | The answers to the [questions](#links-across-the-new-border). Each one has the members `question` and `answer`. With `object`, it applies to only one object of the question. With `use`, it names the object that replaces this object. With `boundary` and `option`, it selects the place of a [new boundary point](#new-boundary-points). |

The preview contains these members:

| Member | Content |
|---|---|
| `commit` | The version of the data. The header `ETag` also contains it. |
| `isPossible` | `true` if there is no problem and each question has an answer |
| `isLimited` | `true` if the user cannot read all data about the effects |
| `times`, `earlierTimes` | The times of the move, and the times that stay |
| `objects`, `statements` | The objects with their class and name. The number of statements for each pair of graphs |
| `problems` | The reasons why the move is not possible. `names` contains the classes, properties, profiles, objects or data of a reason. |
| `questions` | All questions, also the ones with an answer. `count` is the number of the objects of a question. `notes` tells what the user must know before the answer `REMOVE`. |
| `openLinks`, `brokenLinks` | The links that the user leaves open, and the links that were already broken. `equipment` is the complete equipment of a part, for example of a terminal. |
| `openLinkCount` | The number of the open links. It is larger than the list if an object has [very many users](#limits-for-moves). |
| `boundaries` | The boundaries that can get a new point. `isUsual` marks the only one between the two authorities. `options` contains the possible containers of the point. |
| `borderPoints` | The [new boundary points](#new-boundary-points) with all new objects and their values |
| `copies` | The objects that the target gets as a [copy](#copies-of-objects), and their new identifiers |
| `alsoIn`, `emptied` | More [effects](#effects-on-other-data) on the data of this move |
| `notMoved`, `results`, `projects` | The [effects](#effects-on-other-data) |

A question stays the same in the next preview, and its `id` also. This also applies to an answer that moved the object, thus the user can change it. An answer can add objects, and these can have new questions. The client thus sends the answers and reads the preview again. The service ignores an answer to a question that does not occur.

A move is only possible in master data. A [study](studies.md) gets an error.

Covers:
- `req~move-preview~1`

Needs: impl, utest

### Content of a Move
`dsn~move-content~2`

Status: approved

Each object has one or more owners. The first line that gives a result applies:

1. The target of a property in the setting `nmm.moves.owners`. A name with the character `^` is a property of the owner. Its target belongs to the object that has the property.
2. The target of a link whose opposite direction has the mark `ofAggregate` in the RDFS
3. The targets of all necessary links. If two profiles give different multiplicities, the link is not necessary.
4. The targets of all optional links to one object

The link from a part of the equipment to its node never tells an owner. The [templates for boundary points](#templates-for-boundary-points) name this property. In CGMES 2.4.15, this link is necessary, but a terminal is a part of its equipment and not of the node.

Only the profile that creates an object tells its owners. Only objects in the inputs of the source can be owners. The service collects the objects in this sequence, until it finds no more:

1. The objects whose owner is in the list
2. An object that only objects in the list use, together with its own parts. If it needs an object that stays, it also stays. An object that describes the complete grid, for example a control area, also stays. The comment `@reads` of a template names its class.
3. The objects of other profiles whose owner is in the list. If they have a link to an object that stays, there is a question.

Without the member `parts`, the parts move to an authority. With `false`, only the object itself moves. Into a boundary or the common data, always only the selected objects move.

The default of the setting has two properties with `^`. With them, the control of a machine or of a tap changer stays if its equipment stays. The code thus contains no name of a class.

Covers:
- `req~move-content~1`

Needs: impl, utest

### Links across the New Border
`dsn~move-links~5`

Status: approved

Data of a grid can refer to its own authority, to boundaries and to common data. A boundary can refer to common data. All other links between two places need a decision. The service compares each link of the moved objects, and each link to them. It makes groups by kind, profile, class and property:

| Kind | Link | Answers |
|---|---|---|
| `TO_STAYING` | A moved object refers to an object that stays | `USE`, `MOVE`, `COPY`, `BORDER`, `OPEN` |
| `FROM_STAYING` | An object that stays refers to a moved object. The question shows the complete equipment, and not its terminal. | `MOVE`, `BORDER`, `OPEN`, or only `OPEN` for [very many users](#limits-for-moves) |
| `OTHER_PROFILE` | An object of a different profile refers to a moved object, for example a contingency | `MOVE`, `STAY` |
| `SHARED` | The data of a third place also contains the object, and the move makes a second grid with it or leaves a boundary with it | `MOVE`, `STAY` |
| `VALUE` | The target contains the object with a different value. If the value is an object, its name is also there. | `SOURCE`, `TARGET` |
| `OLD_BORDER` | After the move, only the target uses a [boundary point](#boundary-points-inside-the-target). | `REMOVE`, `KEEP` |
| `FROM_OTHERS` | An object leaves a boundary or the common data, and a different authority uses it. `links` is the number of its links. | `OPEN` |

- **Leave open:** `openLinks` contains each open link with the names of its two objects. For `FROM_OTHERS`, `graph` names the data with the link. For a boundary and for common data, `OPEN` is not possible, because they cannot refer to a grid.
- **Move also:** the object moves with its parts. An owner of a moved object moves alone, because a region has very many parts.
- **Usual answer:** for `OTHER_PROFILE`, it is `STAY` if the rule for the content did not find the object. All other questions need an answer.
- **Not always possible:** `COPY` applies only to [some objects](#copies-of-objects). `BORDER` needs a [template](#templates-for-boundary-points) for the property of the link.

Links that a move does not change give no question. This also applies to a link that a value of the target replaces, because the user keeps this value. For example, a link to a different authority was already there. A link to an object that no data contains is in `brokenLinks`. If the user cannot read the data with this object, the member `isLimited` tells it.

Covers:
- `req~move-preview~1`

Needs: impl, utest

### Objects that Replace an Object
`dsn~move-proposals~2`

Status: approved

For each object of the kind `TO_STAYING`, the service proposes objects of the target and of data that the target can use. Their class is one that the property permits, for example a line in place of a voltage level as the container of a node. The member `range` names the general class. Objects with the same class come first, then the ones with the same name and the most equal values. The [settings](../server-settings.md#moves-of-objects) limit the compared and the proposed objects. Objects with the same name are always in the comparison.

An object is a sure replacement (`isSure`) if all of these conditions apply:

- It has the same class.
- It has the same name, or all values are equal.
- No other object of the target agrees in this way. If more than one agrees, only one of them has the same name and all values.
- It is not a sure replacement for a second object that stays.

The answer `USE` without the member `use` takes only a sure replacement. An object without one stays without an answer. With the member `use`, the user can select each object with a permitted class, also one that is not a proposal. The service examines this.

A user can select the same replacement for two objects, because the target can have one object for both. They are then one object after the move. The member `joined` names the other objects.

Covers:
- `req~move-preview~1`

Needs: impl, utest

### Lines to the Old Border
`dsn~move-old-border~2`

Status: approved

A line can connect a moved node with a boundary point. After the move, this line would be alone in the old authority. Its question thus has the member `border`. With `isUsed`, the target already uses this point. Otherwise, a third grid is on the other side. The member also names the boundary point and the other equipment of the source there, for example an equivalent injection. Objects of other profiles are no equipment, for example the drawing of the boundary point. The answer `MOVE` moves all of this equipment.

The member `isInside` tells that all connections of the equipment go to moved objects. Such equipment usually moves also. The member is absent if the equipment itself has the link, for example a load with its load group.

Covers:
- `req~move-preview~1`

Needs: impl, utest

### New Boundary Points
`dsn~move-border-points~2`

Status: approved

The answer `BORDER` makes a boundary point from the node at one end of a line. For `FROM_STAYING`, this is the node in the moved substation, and the line stays. For `TO_STAYING`, it is the node that stays, and the line moves. The line itself does not change. The node keeps its identifier and goes into the boundary. A [template](#templates-for-boundary-points) makes all other objects.

| Member of the answer | Meaning |
|---|---|
| `boundary` | The authority of the boundary. Without it, the only boundary between the two authorities applies. An unknown name makes a new boundary. It gets the profiles, the time and the common data of a boundary that is already there. In CGMES 2.4.15, a boundary has two files, thus the service makes both. The name must be an address without spaces. If a grid or the common data has the same name, the status is 400. |
| `option` | The container of the node. The first option of the template is the usual one. |

If the two authorities use more than one boundary, only the ones with equipment of both at the same node count. Without a usual boundary, the question stays without an answer until the user selects one.

The question shows the nodes at the ends of the line in the member `ends`:

| Member | Content |
|---|---|
| `station`, `isMoved`, `isBoundary` | The substation of the node, if it moves, and if the node is already in a boundary |
| `isBusbar` | A busbar is directly at the node. As a boundary point, this busbar would be the border. |
| `others` | The other lines at the node. All lines at a node share its boundary point. One answer is thus sufficient for them, and two boundaries for one node are an error. |
| `question` | The question about the node if the line also moves. The user can thus select the node at the other end: the answers are `MOVE` for the line and `BORDER` for this node. |

**Calculation:** the service reads the objects near each node and applies the move to them. It executes the template in memory, one time for each scenario time. The difference is the change. The preview thus shows exactly what the move writes. The new identifiers come from the commit and the node, thus the preview and the move have the same ones.

**Power:** the service gives the template the flows at the node from the results of the two authorities. The results of the source have priority. If two times with different results use the same graph, the first time applies.

The sum of all flows at the node is zero. Thus the flows of one side are sufficient for the power of the two injections. A result does not always contain each flow, for example the one of a switch. The template uses a side only if all its flows are there. If no side is complete, it writes 0 and a note. The member `notes` contains it.

**Interchange:** each connection at the point gets a tie flow in the control area of its authority. Without them, the interchange of the control area would not contain the power across the new border. If an authority does not have exactly one control area for the interchange, the template makes no tie flow there, and a note tells it. The planned interchange does not change. A second note tells the user to examine it.

**Codes:** the codes and the operators of the point come from the points where the two authorities already have equipment. If these points have different values, or if there are none, a note tells the user to write them. A boundary can also contain the points of other borders. Their codes never apply.

**Boundaries:** a boundary applies to all later times. If it also applies to earlier times of the two places, these times become a part of the move. The profile of the boundary must permit each value of the node and of a copied container. Otherwise, the problem `PROFILE` occurs. All data with a link to a new boundary point gets a link to the boundary.

Covers:
- `req~move-border~1`

Needs: impl, utest

### Templates for Boundary Points
`dsn~move-border-templates~2`

Status: approved

The code contains no name of a class. The names are in templates in the directory `src/nmm/resources/border-templates`. With the setting [`nmm.moves.templates-directory`](../server-settings.md#moves-of-objects), the service uses only the templates of a different directory. A template has two files with SPARQL updates:

| File | Content |
|---|---|
| `NAME.make.ru` | Makes a boundary point |
| `NAME.remove.ru` | Takes a [boundary point inside the target](#boundary-points-inside-the-target) out of the data. Without this file, the preview does not list these points. |

The first file starts with comments that describe the template:

| Comment | Meaning |
|---|---|
| `# @title TEXT` | The name for the user |
| `# @link PROPERTY` | The property from a part of the equipment to its node |
| `# @needs NAME NAME` | The classes and properties that the boundary must contain |
| `# @busbar CLASS` | The equipment that is the center of a substation |
| `# @injection CLASS` | The equipment that only a border needs. Such equipment alone does not keep an old boundary point. |
| `# @reads CLASS` | A class of the two authorities whose objects the template needs, also if they are not near the node. They describe the complete grid, thus a move does not take them along. |
| `# @option NAME "TEXT"` | A possible container of the node. There must be one or more. |

The service replaces these variables:

| Variable | Value |
|---|---|
| `?node`, `?option`, `?from`, `?to` | The node, the name of the option, and the two authorities |
| `?from_EQ`, `?to_EQ`, `?boundary_EQ` | The graph of the source, the target or the boundary for a profile, here EQ |
| `?result_SV` | The result of the source. If it has no value for the lines at the node, the result of the target. |
| `?new_NAME` | A new identifier. The same name always gives the same identifier. |
| `?shared` | A graph with the nodes of the boundary where the two authorities already have equipment |
| `?work`, `?notes` | Two graphs that the service does not save. A value of `rdfs:comment` in `?notes` is a note for the user. |

The text `CIM_NAMESPACE` stands for the namespace of the dataset, as in the [supplied profiles](schemas.md#supplied-profiles). A template can contain only `INSERT` and `DELETE` with `WHERE`. The service examines this at its start, and an error names the file. It also refuses an unknown graph, and a variable in `INSERT` or `DELETE` that has no value.

If data does not exist at a time, the name of its graph starts with `urn:cimnemom:absent:`. A template can use this name to test it. The service ignores statements in such a graph.

After each template, the service examines the result. The problem `TEMPLATE` stops the move in these cases:

- The node is not at its new place.
- An object got a second value for a property that can have only one.

If the boundary already contains a container, a copy does not change its values. A note names a container with different values.

For each boundary, the service uses the first template whose names from `@needs` are in the data of this boundary. If there is none, the profile of the boundary must contain them. If no template is suitable, the preview offers only the other answers. There are templates for the profiles of the network codes, for CGMES 3.0 and for CGMES 2.4.15.

Covers:
- `req~move-border~1`

Needs: impl, utest

### Copies of Objects
`dsn~move-copies~1`

Status: approved

The answer `COPY` to `TO_STAYING` gives the target a copy of the object with all its values. An authority gets a copy with a new identifier, because two grids must not contain the same object. A boundary or the common data gets the same identifier, because ENTSO-E permits this for containers. A literal that contains the identifier, for example `mRID`, also changes.

A copy is possible for these objects:

- A container, for example a voltage level
- An object outside of all containers and equipment, for example a region, a load group or the type of a limit

The service finds this with the [owners](#content-of-a-move), and not with names of classes. A copy can also refer to objects that stay. These links give new questions.

Covers:
- `req~move-copies~1`

Needs: impl, utest

### Boundary Points inside the Target
`dsn~move-internal-border~2`

Status: approved

A boundary point is inside the target if the source and the target used it, and if only the target uses it after the move. Such a point gives the question `OLD_BORDER`. Its member `removes` lists the objects that only a border needs. These are the injections of the two sides with their terminals, the tie flows, and the description of the boundary point.

The user must select an answer, because the two answers have different results:

- `KEEP` changes nothing. In a power flow of the complete grid, a program can then count the power of the injections two times.
- `REMOVE` takes these objects and all their values out of the data, on the two sides. The node goes from the boundary to the target. It gets the voltage level or the bay of the equipment at the node. If this equipment is in more than one voltage level, a note tells it. A line container without other nodes goes to the target if equipment there needs it. Otherwise, it goes away. The two halves of the line stay two halves, and they stay connected.

Thus a second move in the opposite direction, with `REMOVE`, gives the same grid as before the first move.

An injection alone does not keep the point, because an earlier move can leave it at its old place. If a different object of the target refers to one of these objects, this link is in `openLinks`. If the boundary contains nothing after the move, `emptied` names it. The data of the two authorities then has no link to it any more.

If a third authority uses the point, there is no question. If the user cannot read such data, `isLimited` tells it.

Covers:
- `req~move-internal-border~1`

Needs: impl, utest

### Times of a Move
`dsn~move-times~2`

Status: approved

Without the member `times`, the move applies to the selected scenario time and all later times of the two places. `ALL` adds the earlier times. For each time, the service uses the [context](contexts.md#resolution-of-a-context) of this time. If a link selects data of a different time there, the data of this time also moves.

Some data applies to more than one time. If the source or the target uses such data also at an earlier time, this time becomes a part of the move. Otherwise, an object would be in no place or in two places at this time.

If two times of the source go into one graph of the target, their objects and values must be equal. If they are different, or if one of the times does not have an object, the problem `TIMES` names an example. A boundary and common data always apply to all later times. Thus an object can be absent at some times of the source there, but its values must be equal.

The service examines each time one time. It reads the statements of many times with one query. The work thus grows in proportion to the number of times.

If the target authority has no data for a profile and a time, the service makes its information. It takes the profile and the times from the source. A boundary and common data must already have data for the profile.

Covers:
- `req~move-objects~1`

Needs: impl, utest

### Commit of a Move
`dsn~move-commit~3`

Status: approved

The service calculates the changes of all graphs and sends them as one commit. The identifiers stay the same. The information of each changed graph gets a new version and the links to the data that the objects need at the new place.

- **To an authority:** all statements about an object in all inputs of the source move.
- **To a boundary or common data:** only the statements of the profile that creates the object move. All others stay, for example the SSH.
- **An object that the target already contains:** equal statements become one. Different values need an answer, and an object never gets two values for one property. For a property that can have many values, the service keeps all values.

The new links follow the times. Data gets a link only to boundaries and common data that the context of one of its own times uses. Data never gets links to two versions of the same data. If its times use different versions, [the scenario time selects the correct one](contexts.md#versions-of-boundaries-and-common-data), and usually no link is necessary. If the source has a link to such data, the new link names the first of these versions. This link only tells that the data is necessary.

The move needs the header `If-Match` with the commit of the preview. If the branch has a newer commit, the answer has the status 412. Then the user must read the preview again. The service calculates the move again from the request, and it does not trust the numbers of a client. A problem or a question without an answer gives the status 409, and an absent permission gives 403.

The [revert](versions.md) of this commit is the undo of the complete move. The events and the checks of a usual commit also apply.

Covers:
- `req~move-objects~1`

Needs: impl, utest

### Open Links of Objects
`dsn~move-open-links~1`

Status: approved

The service does not save the open links of a move. It finds them in the data of a version. The result is thus always correct, also after a later correction and for a different user.

The body of the request contains the objects, for example the moved objects of a commit:

```json
{ "objects": ["urn:uuid:0b0f6f0e-3c1e-4d53-9a51-0c6a8f0b7a01"] }
```

The parameters `branch`, `commit` and `scenarioTime` select the version and the time, as for a move. The service uses the inputs of all authorities in this context. It finds each link from or to one of the objects if the data with the link [cannot use](#links-across-the-new-border) the place of the other object.

| Member | Content |
|---|---|
| `commit` | The version of the data |
| `links` | The links, with the same members as `openLinks` in the preview. `graph` always names the data with the link. |
| `count` | The number of all links. The setting `nmm.moves.max-users` limits the list. |
| `isLimited` | `true` if the user cannot read all data |

The setting `nmm.moves.max-objects` limits the objects of a request.

Covers:
- `req~move-open-links~1`

Needs: impl, utest

### Rights for Moves
`dsn~move-rights~2`

Status: approved

The [permissions for graphs](login.md#permissions-for-graphs) apply to each profile. In the source, a move needs the operation to delete. In the target, it needs the operation to read, and the one to create or to change objects. A change of a boundary needs the same operations there. The problem `RIGHTS` names the absent operations and the graph.

A graph of the source can have statements about the moved objects that the user cannot read. Then the problem `HIDDEN` stops a move to an authority. For a boundary and for common data, `isLimited` is sufficient, because this data stays. This also applies to [internal profiles](login.md#internal-profiles). The text does not contain these statements or the name of the graph. A user who can read the source thus learns only that such data exists.

Covers:
- `req~move-rights~1`

Needs: impl, utest

### Profiles of the Target
`dsn~move-schemas~3`

Status: approved

An authority must use the same profiles in its header as the source. Otherwise, the problem `SCHEMA` names the absent ones.

In a boundary or in common data, the profile must contain the class of each object and each property. This also applies to an authority that gets an object from there. For a boundary, the profile with the same short name and `BD` at its end applies, for example `EQBD`. Without such a profile, the one of its header applies. The problem `PROFILE` names all classes and properties that are not permitted. The service never leaves out a value.

Covers:
- `req~move-content~1`

Needs: impl, utest

### Effects on Other Data
`dsn~move-effects~2`

Status: approved

| Member | Content |
|---|---|
| `projects` | The open [projects](projects.md) that change a moved object. Their changes stay at the old place, and their next update shows a conflict. |
| `results` | The results of the two authorities for the times of the move. The next calculation replaces them. |
| `alsoIn` | The data of a third place that also contains some of the objects. The move does not change it. |
| `emptied` | The data of the source that contains nothing after the move. The service then also deletes its information. |
| `notMoved` | The lists of [external names](external-names.md) and the mapping of time series with the number of moved objects in them |

After a move that empties data, the source does not have this data any more. A second move cannot bring the objects back, because a place needs data before it can be a target. The [revert](versions.md) of the move brings everything back.

A move does not change the data of projects, results and lists. A later import can also bring the objects back to the old authority. The import does not examine this.

Covers:
- `req~move-effects~1`

Needs: impl, utest

### Limits for Moves
`dsn~move-limits~2`

Status: approved

The [settings](../server-settings.md#moves-of-objects) limit the objects of a move and the statements that the service reads for it. A larger move gets the status 413, and the text names the setting. The service reads only the statements about the objects and their neighbors, and not the complete grid. Objects that stay do not count as objects of the move.

A region or the type of a limit can have some thousand users. If an object has more users than the setting `nmm.moves.max-users`, its question contains only the number of the users and some examples. The only answer is then `OPEN`, and it must apply to all objects of the question. A user who wants to move these users also must select them.

Covers:
- `req~move-content~1`
- `req~limit-settings~1`

Needs: impl, utest

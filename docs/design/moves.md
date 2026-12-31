# Design: Moves of Objects

The requirements are in [moves.md](../requirements/moves.md). The [concept](../studies/move-between-models.md) contains the reasons, the tests and the later steps. The package `nmm.move` contains the calculation. The [pages](web-interface-moves.md) only show the result.

### Interface for Moves
`dsn~move-interface~3`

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
| `answers` | The answers to the [questions](#links-across-the-new-border). Each one has the members `question` and `answer`. With `object`, it applies to only one object of the question. With `use`, it names the object that replaces this object. |

The preview contains these members:

| Member | Content |
|---|---|
| `commit` | The version of the data. The header `ETag` also contains it. |
| `isPossible` | `true` if there is no problem and each question has an answer |
| `isLimited` | `true` if the user cannot read all data about the effects |
| `times`, `earlierTimes` | The times of the move, and the times that stay |
| `objects`, `statements` | The objects with their class and name. The number of statements for each pair of graphs |
| `problems` | The reasons why the move is not possible. `names` contains the classes, properties, profiles, objects or data of a reason. |
| `questions` | All questions, also the ones with an answer. `count` is the number of the objects of a question. |
| `openLinks`, `brokenLinks` | The links that the user leaves open, and the links that were already broken. `equipment` is the complete equipment of a part, for example of a terminal. |
| `openLinkCount` | The number of the open links. It is larger than the list if an object has [very many users](#limits-for-moves). |
| `alsoIn`, `emptied` | More [effects](#effects-on-other-data) on the data of this move |
| `notMoved`, `results`, `projects` | The [effects](#effects-on-other-data) |

A question stays the same in the next preview, and its `id` also. This also applies to an answer that moved the object, thus the user can change it. An answer can add objects, and these can have new questions. The client thus sends the answers and reads the preview again. The service ignores an answer to a question that does not occur.

A move is only possible in master data. A [study](studies.md) gets an error.

Covers:
- `req~move-preview~1`

Needs: impl, utest

### Content of a Move
`dsn~move-content~1`

Status: approved

Each object has one or more owners. The first line that gives a result applies:

1. The target of a property in the setting `nmm.moves.owners`. A name with the character `^` is a property of the owner. Its target belongs to the object that has the property.
2. The target of a link whose opposite direction has the mark `ofAggregate` in the RDFS
3. The targets of all necessary links. If two profiles give different multiplicities, the link is not necessary.
4. The targets of all optional links to one object

Only the profile that creates an object tells its owners. Only objects in the inputs of the source can be owners. The service collects the objects in this sequence, until it finds no more:

1. The objects whose owner is in the list
2. An object that only objects in the list use, together with its own parts. If it needs an object that stays, it also stays.
3. The objects of other profiles whose owner is in the list. If they have a link to an object that stays, there is a question.

Without the member `parts`, the parts move to an authority. With `false`, only the object itself moves. Into a boundary or the common data, always only the selected objects move.

The default of the setting has two properties with `^`. With them, the control of a machine or of a tap changer stays if its equipment stays. The code thus contains no name of a class.

Covers:
- `req~move-content~1`

Needs: impl, utest

### Links across the New Border
`dsn~move-links~3`

Status: approved

Data of a grid can refer to its own authority, to boundaries and to common data. A boundary can refer to common data. All other links between two places need a decision. The service compares each link of the moved objects, and each link to them. It makes groups by kind, profile, class and property:

| Kind | Link | Answers |
|---|---|---|
| `TO_STAYING` | A moved object refers to an object that stays | `USE`, `MOVE`, `OPEN` |
| `FROM_STAYING` | An object that stays refers to a moved object. The question shows the complete equipment, and not its terminal. | `MOVE`, `OPEN`, or only `OPEN` for [very many users](#limits-for-moves) |
| `OTHER_PROFILE` | An object of a different profile refers to a moved object, for example a contingency | `MOVE`, `STAY` |
| `SHARED` | The data of a third place also contains the object, and the move makes a second grid with it or leaves a boundary with it | `MOVE`, `STAY` |
| `VALUE` | The target contains the object with a different value. If the value is an object, its name is also there. | `SOURCE`, `TARGET` |
| `FROM_OTHERS` | An object leaves a boundary or the common data, and a different authority uses it. `links` is the number of its links. | `OPEN` |

- **Leave open:** `openLinks` contains each open link with the names of its two objects. For `FROM_OTHERS`, `graph` names the data with the link. For a boundary and for common data, `OPEN` is not possible, because they cannot refer to a grid.
- **Move also:** the object moves with its parts. An owner of a moved object moves alone, because a region has very many parts.
- **Usual answer:** only `OTHER_PROFILE` can have one. It is `STAY` if the rule for the content did not find the object. All other questions need an answer.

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
`dsn~move-old-border~1`

Status: approved

A line can connect a moved node with a boundary point that the target already uses. After the move, this line would be alone in the old authority. Its question thus has the member `border`. It names the boundary point and the other equipment of the source there, for example an equivalent injection. Objects of other profiles are no equipment, for example the drawing of the boundary point. The answer `MOVE` moves all of this equipment.

The member `isInside` tells that all connections of the equipment go to moved objects. Such equipment usually moves also. The member is absent if the equipment itself has the link, for example a load with its load group.

Covers:
- `req~move-preview~1`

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
`dsn~move-rights~1`

Status: approved

The [permissions for graphs](login.md#permissions-for-graphs) apply to each profile. In the source, a move needs the operation to delete. In the target, it needs the operation to read, and the one to create or to change objects. The problem `RIGHTS` names the absent operations and the graph.

A graph of the source can have statements about the moved objects that the user cannot read. Then the problem `HIDDEN` stops a move to an authority. For a boundary and for common data, `isLimited` is sufficient, because this data stays. This also applies to [internal profiles](login.md#internal-profiles). The text does not contain these statements or the name of the graph. A user who can read the source thus learns only that such data exists.

Covers:
- `req~move-rights~1`

Needs: impl, utest

### Profiles of the Target
`dsn~move-schemas~2`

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

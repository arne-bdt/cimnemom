# Requirements: Moves of Objects

These requirements apply to the service. The [concept](../studies/move-between-models.md) contains the reasons, the tests and the later steps.

### Move Objects to a Different Place
`req~move-objects~1`

Status: approved

A user must be able to move objects from one place to a different one. A place is an authority, a boundary or the common data. The identifiers of the objects must stay the same.

All profiles and all scenario times of a move must change in one commit. If one part is not possible, nothing must change. The user must be able to undo the complete move.

Rationale: A border can change, and then a substation belongs to a different authority. An object with two owners, or a part of an object without its other parts, makes the grid incorrect.

Covers:
- `feat~moves~1`

Needs: dsn

### Content of a Move
`req~move-content~1`

Status: approved

The server must find the objects that belong to a selected object, for example all equipment of a substation. It must operate with each profile of CIM and must not contain a list of classes.

A user must also be able to move only the selected object, and to take objects out of the move. Into a boundary or the common data, only the selected objects must move.

Rationale: A substation can contain some hundred objects. Nobody can select them without errors.

Covers:
- `feat~moves~1`

Needs: dsn

### Preview of a Move
`req~move-preview~1`

Status: approved

Before a move, the server must show what it changes. This includes the objects, the statements for each profile and each time, and all links that cross the new border. The user must decide about each group of these links.

- An object of the target can replace an object that stays. The server must propose similar objects.
- The object at the other end of a link can move also.
- The user can leave a link open. The server must then name each open link as a finding.

The server must list equipment that stays at a moved node. It must propose a line to the old border, together with its other equipment at that border. It must never remove a value or a link without a message.

Rationale: A validation with the rules of ENTSO-E does not find a link to an absent object.

Covers:
- `feat~moves~1`

Needs: dsn

### Open Links after a Move
`req~move-open-links~1`

Status: approved

After a move, each user who can read the data must be able to see the links that the move left open. This must also be possible later and on a different computer.

Rationale: The links stay incorrect until somebody corrects them. The person who reviews the changes is often not the person who made the move.

Covers:
- `feat~moves~1`

Needs: dsn

### Rights for a Move
`req~move-rights~1`

Status: approved

A user must have the permission for the source and for the target, for each profile of the move. One person with the two permissions is sufficient. If a permission is absent, the preview must name it, and the move must not start.

If a move to an authority also concerns data that the user cannot read, it must not start. The answer must not contain this data.

Covers:
- `feat~moves~1`
- `feat~permissions~1`

Needs: dsn

### Effects of a Move on Other Data
`req~move-effects~1`

Status: approved

The preview must name the open projects that change the moved objects, and the results that become out of date. It must also name data about the objects that the move does not change, for example external names.

Rationale: The move does not change this data. A person must do it after the move.

Covers:
- `feat~moves~1`
- `feat~projects~1`

Needs: dsn

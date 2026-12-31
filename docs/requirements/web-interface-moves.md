# Requirements: Pages for Moves

The general requirements are in [web-interface.md](web-interface.md). The requirements for the service are in [moves.md](moves.md). The [concept](../studies/move-between-models.md#what-the-user-does) describes the steps of a user.

### Select and Cut Objects
`req~ui-move-select~1`

Status: approved

A user must be able to select objects in a list or in the grid structure, and to cut them for a move. This must be as easy as cut and paste in a file manager, with the same keys. Each step must also be possible with buttons and only with the keyboard.

A cut must not change data. The page must show which objects are cut until the user moves them or cancels. In a text field, the keys must keep their usual effect.

Rationale: Everybody knows cut and paste. A different procedure needs an explanation.

Covers:
- `feat~moves~1`
- `feat~web-interface~1`

Needs: dsn

### Preview of a Move on a Page
`req~ui-move-preview~1`

Status: approved

Before the move, a page must show its content, its effects and the links that it cuts. The user must be able to decide about each link on this page. The page must tell which decisions are missing, and why a move is not possible.

An engineer without knowledge of RDF must understand the page. It must also operate on a small screen.

Rationale: A user can only decide correctly about something that the user understands.

Covers:
- `feat~moves~1`
- `feat~web-interface~1`

Needs: dsn

### New and Old Borders on a Page
`req~ui-move-border~1`

Status: approved

The page with the preview must offer a [boundary point](moves.md) as an answer for a line that a move cuts. It must show each new object with its values before the move. It must tell if the end of a line is a busbar, or if more than one line has the same node. The user must then be able to select the other end of the line.

If only one authority still uses a boundary point after the move, the page must ask if the point goes away. It must show which objects go away with it.

Rationale: The user is responsible for the new border. A wrong place of it gives the two grids a different model.

Covers:
- `feat~moves~1`
- `feat~web-interface~1`

Needs: dsn

### Result of a Move on a Page
`req~ui-move-result~1`

Status: approved

A move must be a part of the changes that the user did not save. After it, the web interface must show the objects at their new place and the [links that are open](moves.md#open-links-after-a-move). The user must be able to undo the complete move with one function.

A table with changes must show a moved object as one change, and not as a deleted object and a new one.

Rationale: A substation has some hundred objects. With two rows for each of them, nobody finds a real deletion.

Covers:
- `feat~moves~1`
- `feat~web-interface~1`

Needs: dsn

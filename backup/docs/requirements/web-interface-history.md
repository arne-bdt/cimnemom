# Requirements: History and Undo

The general requirements are in [web-interface.md](web-interface.md). The functions of the server are in [versions.md](versions.md).

### One Form for All Changes
`req~ui-change-table~1`

Status: approved

The web interface must show the changes of a commit, of a branch, of unsaved work and of an undo in the same form.

For each changed value, it must show the value before and after, the unit and the profile. For numbers, it must also show the difference.

It must also show the times for which the changed data applies.

Rationale: A user learns one form, and then finds the same information at each location.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Find a Change
`req~ui-change-search~1`

Status: approved

A user must be able to see each changed object. The user must be able to filter and sort the changes. For values with a useful sum, the web interface must show the total before and after.

If there are too many changes for a page, the web interface must tell this. It must then show the summary, and let the user save the changes of a commit as a file.

Rationale: A list that stops after some objects can hide the incorrect one.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Summary in the History
`req~ui-history-summary~1`

Status: approved

For each commit in the history, the web interface must show in one short text which objects changed, and in which data.

Rationale: A user finds the correct commit without opening each one.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Readable History
`req~ui-history-titles~1`

Status: approved

The history must give each import a title that tells which data came in, or from which file. A user must not need the identifier of a model.

The history must first show only the commits that change grid data. It must tell how many other commits it hides, and the user must be able to show them.

Rationale: The start of a dataset needs many commits for schemas and settings. They hide the changes of the grid.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Undo a Saved Commit
`req~ui-undo~1`

Status: approved

The web interface must let a user undo a saved commit from the history. Before the undo, it must show the changes that the undo makes. The undo must be a new commit with a message of the user.

If the user cannot change the branch directly, the web interface must offer a new branch for a review.

The web interface must show on the two commits that they belong together. A user must also be able to undo an undo.

Rationale: The history stays complete, and a mistake needs only a small number of steps to correct.

Covers:
- `feat~web-interface~1`
- `feat~versions~1`

Needs: dsn

### Conflicts of an Undo
`req~ui-undo-conflicts~1`

Status: approved

If later commits changed the same data, the web interface must show the values and let the user decide. It must not select a side itself.

Covers:
- `feat~web-interface~1`
- `feat~parallel-work~1`

Needs: dsn

### Undo a Step That Nobody Saved
`req~ui-undo-step~1`

Status: approved

The web interface must let a user delete the newest unsaved step completely.

For an earlier step, the user must have two options:

- Delete this step together with all later steps.
- Undo only this step with a new step.

Rationale: A user can try something and go back, and the history then contains no mistakes of this work.

Covers:
- `feat~web-interface~1`
- `feat~parallel-work~1`

Needs: dsn

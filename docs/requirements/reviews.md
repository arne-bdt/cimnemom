# Requirements: Reviews

### Change Sets
`req~change-sets~1`

Status: approved

A user who can change data must be able to propose the changes of a branch for a different branch.

This change set must contain a title, comments and a status. It must also contain its author, the time of its creation, and the author and the time of the last change.

Rationale: The reader must know the reason for the changes, and must find all changes that wait for a decision.

Covers:
- `feat~reviews~1`

Needs: dsn

### Status of a Change Set
`req~change-set-status~1`

Status: approved

A change set must have one of these statuses: draft, in review, approved or rejected.

- A user who can change data can set the status "in review", and can set it back to "draft".
- Only a user who can merge into the target branch can approve or reject the change set.
- A rejection must have a comment that tells the reason.
- After a rejection, a user can correct the changes and ask for a new review.
- Nobody can change an approved change set.

Covers:
- `feat~reviews~1`

Needs: dsn

### Approval of a Change Set
`req~change-set-approval~2`

Status: approved

The approval must put exactly the version into the target branch that the approver read. If the branch has a newer version, the server must reject the approval.

A direct merge by the name of the branch must take only the version for which somebody asked for a review.

If the server cannot merge the changes, the status must not change.

While a change set is a draft or rejected, the server must not merge its branch by name into its target.

Rationale: The status and the data of the target branch must always agree.

Covers:
- `feat~reviews~1`
- `feat~permissions~1`

Needs: dsn

### History of a Change Set
`req~change-set-history~1`

Status: approved

The server must keep each change of the status and each comment with its author and its time. This also applies after somebody deletes the branch.

Covers:
- `feat~reviews~1`

Needs: dsn

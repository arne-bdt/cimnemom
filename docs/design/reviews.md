# Design: Reviews

The requirements are in [reviews.md](../requirements/reviews.md). The page is in [web-interface.md](web-interface-editing.md#review-page).

### Records of Change Sets
`dsn~change-sets~1`

Status: approved

The NMM service keeps the change sets in the table `change_set`. The store does not know them. One row contains the complete change set as JSON, together with its history. The service only adds entries to the history.

| Request | Effect |
|---|---|
| `GET /{dataset}/change-sets` | The change sets from new to old. The parameters `branch`, `status` and `limit` select them. |
| `GET /{dataset}/change-sets/{id}` | One change set |
| `POST /{dataset}/change-sets` | A new change set with the members `branch`, `into`, `title`, `comment` and `status`. The default target is `main`, and the default status is `DRAFT`. |
| `POST /{dataset}/change-sets/{id}` | One new entry in the history, with one or more of the members `title`, `status`, `comment` and `commit` |

A branch can have only one change set in the status `DRAFT` or `IN_REVIEW` for the same target. A unique index makes sure of this. A temporary branch cannot have a change set, because other users do not see it.

A title has a maximum of 200 characters, and a comment has a maximum of 10,000. All users of the dataset can read them. Thus they must not contain [secret facts](../arc42/11-risks.md).

If somebody deletes a dataset, the service deletes its change sets. A scenario starts without change sets.

Covers:
- `req~change-sets~1`
- `req~change-set-history~1`

Needs: impl, utest

### Changes of the Status
`dsn~change-set-status~1`

Status: approved

| From | To | Who |
|---|---|---|
| `DRAFT` | `IN_REVIEW` | A user with the right "Edit" |
| `IN_REVIEW` | `DRAFT` | A user with the right "Edit" |
| `IN_REVIEW` | `APPROVED` | A user who can merge into the target |
| `IN_REVIEW` | `REJECTED` | A user who can merge into the target, with a comment |
| `REJECTED` | `DRAFT`, `IN_REVIEW` | A user with the right "Edit" |

All other changes get the status 412, because usually a different user was faster. The database locks the row during the change.

An entry with the status `IN_REVIEW` contains the newest commit of the branch at that time. New commits do not change the status. The page shows the user that the branch changed after this time.

If somebody deletes the branch or the target, the service rejects the open change sets of this branch. The member `closed` is then `true`, and nobody can open them again. A new branch with the same name starts without a change set.

Covers:
- `req~change-set-status~1`
- `req~change-set-history~1`

Needs: impl, utest

### Approval with a Merge
`dsn~change-set-approval~2`

Status: approved

The approval is a [merge](versions.md#three-way-merge) of one commit. The client sends the commit that the user read. If it is not the newest commit of the branch, the answer has the status 412.

The merge examines the [protected branches](login.md#protected-branches), the [own changes](login.md#approval-of-own-changes), the permissions and the rule sets. After the merge, the service sets the status `APPROVED` and keeps the new commit of the target in the member `merged`. If the merge has an error, the status stays the same. If the service stops between the two steps, the user approves again. The second merge then has nothing to do.

A direct merge by the name of the branch has the same effect on the change set. It takes exactly the commit from the newest entry with the status `IN_REVIEW`. If the branch has a newer commit, the answer has the status 412. If the change set is a draft or rejected, the answer has the status 412. A merge without a change set stays possible, for example for a program. A merge of a commit identifier does not examine the change set, because a commit can be in many branches. The right "Approve" is necessary in all cases.

Covers:
- `req~change-set-approval~2`

Needs: impl, utest

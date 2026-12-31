# Requirements: Versions

The terms are in the [glossary](../glossary.md). The technology is in [ADR 8](../adr/0008-keep-the-events-in-postgresql.md).

### Separate Datasets
`req~dataset~1`

Status: approved

The server must keep each dataset apart from all other datasets.

Rationale: Tests must not change the official data.

Covers:
- `feat~versions~1`

Needs: dsn

### Make a Commit for Each Change
`req~commit~1`

Status: approved

When a client changes the data of a branch, the server must make one commit with all changes of the request.

Rationale: A client can always tell which version it used.

Covers:
- `feat~versions~1`

Needs: dsn

### Record the Author
`req~commit-info~1`

Status: approved

The server must record the time, the author and the message of each commit.

Rationale: People must find out who changed a model, when, and why.

Covers:
- `feat~versions~1`

Needs: dsn

### No Commit without a Change
`req~no-empty-commit~1`

Status: approved

If a request does not change the data, the server must not make a commit.

Rationale: Commits without changes make the history difficult to read.

Covers:
- `feat~versions~1`

Needs: dsn

### Complete Changes Only
`req~atomic~1`

Status: approved

If a part of a change fails, the server must not change the data.

Rationale: A partly changed network model is not usable.

Covers:
- `feat~versions~1`

Needs: dsn

### Correct Names in Changes
`req~patch-names~1`

Status: approved

If a client sends changes with short names, the server must save the complete names. If the server does not know a complete name, it must reject the change and tell the cause. Two different names must never become the same name.

Rationale: If two objects get the same name, the network model is incorrect, and nobody sees an error.

Covers:
- `feat~versions~1`

Needs: dsn

### Read Each Version
`req~read-version~1`

Status: approved

The server must return the data of the version that the client selects by a branch, a commit, a tag or a time.

Rationale: A study must be repeatable with the same data.

Covers:
- `feat~versions~1`

Needs: dsn

### Keep All Versions
`req~keep-versions~2`

Status: approved

The server must keep each saved commit after a restart. The requirement [Confirm Only Saved Changes](#confirm-only-saved-changes) tells which commits are saved.

Rationale: The history is the record of all changes.

Covers:
- `feat~versions~1`

Needs: dsn

### Confirm Only Saved Changes
`req~confirm-saved~1`

Status: approved

The server must confirm a change only after the database contains it and all commits before it.

There are two exceptions. A temporary branch and its changes disappear with the server. A client can also select that the server [saves an import in the background](model-exchange.md#save-an-import-in-the-background).

Rationale: A person cannot repeat an edit as easily as an import.

Covers:
- `feat~versions~1`

Needs: dsn

### Protect against a Lost Change
`req~expected-version~1`

Status: approved

If the client gives an expected commit that is not the newest commit of the branch, the server must reject the change.

Rationale: Two clients must not silently overwrite each other.

Covers:
- `feat~versions~1`
- `feat~parallel-work~1`

Needs: dsn

### Show the History
`req~history~1`

Status: approved

The server must list the commits of a branch and the changes of each commit.

Rationale: An engineer must follow each change.

Covers:
- `feat~versions~1`

Needs: dsn

### Undo a Commit
`req~revert~1`

Status: approved

When a client reverts a commit, the server must make a new commit that undoes its changes.

Rationale: The incorrect commit stays in the history.

Covers:
- `feat~versions~1`

Needs: dsn

### Preview of a Revert
`req~revert-preview~1`

Status: approved

The server must return the changes of a revert without making a commit.

Rationale: A person must see the effect before other users get it.

Covers:
- `feat~versions~1`

Needs: dsn

### Decide about the Conflicts of a Revert
`req~revert-choices~1`

Status: approved

If later commits changed the same data, the server must list the conflicts and must not make a commit.

For each conflict, the client must be able to select the present data or the data from before the reverted commit.

Rationale: The opposite changes alone would silently overwrite newer work.

Covers:
- `feat~versions~1`

Needs: dsn

### Connection between a Commit and Its Revert
`req~revert-link~1`

Status: approved

For each revert, the server must keep the identifier of the reverted commit. For each version, the server must return the commits whose changes do not apply any more, and the revert of each one.

Rationale: The history must tell that a change does not apply any more.

Covers:
- `feat~versions~1`

Needs: dsn

### Summary of a Commit
`req~commit-summary~1`

Status: approved

For each new commit, the server must supply the number of new, changed and deleted objects, by graph and by class. It must supply this together with the list of the commits.

The summary must contain only data that the user can read.

Rationale: The number of statements does not tell what a commit changed.

Covers:
- `feat~versions~1`

Needs: dsn

### Branches and Tags
`req~branches~1`

Status: approved

The server must let a client make a branch or a tag for each commit.

Rationale: A branch isolates the work on one change. A tag marks a released version.

Covers:
- `feat~parallel-work~1`

Needs: dsn

### Merge a Branch
`req~merge~1`

Status: approved

When a client merges a version into a branch, the server must keep the changes of the two sides.

Rationale: Different persons can work at the same time.

Covers:
- `feat~parallel-work~1`

Needs: dsn

### Report Merge Conflicts
`req~merge-conflict~2`

Status: approved

If the two sides changed the same data differently, the server must reject the merge and list the conflicts.

Rationale: Only a person can select the correct value.

Covers:
- `feat~parallel-work~1`

Needs: dsn

### Use Less Memory
`req~memory~2`

Status: approved

The server must keep equal data of different hours and datasets only one time in memory.

Rationale: Many studies with many hours must fit in one server.

Covers:
- `feat~versions~1`

Needs: dsn

### Large Results
`req~large-results~1`

Status: approved

The server must answer queries about large results, for example SV, without all their triples in the memory of the process. A setting must limit the disk space for this function.

Rationale: One day of 35 grids has more than 600 million triples. As usual graphs, they need approximately 100 GB of memory.

Covers:
- `feat~versions~1`

Needs: dsn

### Load and Unload Branches
`req~loaded-branches~1`

Status: approved

A user must decide which branches of a dataset are in memory. The server must keep this decision in the database and use it after a restart.

Rationale: Most studies stay in the database for about 10 years, but only few of them are in use. Data in use must be available immediately, because calculations read all hours at the same time.

Covers:
- `feat~versions~1`

Needs: dsn

### Copy Graphs into a Different Dataset
`req~copy-graphs~1`

Status: approved

The server must let a client copy graphs of one dataset into a different dataset. It must store equal content only one time. A later change or deletion in one dataset must have no effect on the other dataset.

Rationale: Some studies start each hour, and each one contains the data of a full day.

Covers:
- `feat~versions~1`

Needs: dsn

### Use Temporary Branches
`req~temporary-branches~1`

Status: approved

The server must let a client change data in a temporary branch. Only a merge into a usual branch must make the changes permanent and visible in that branch. If there is a conflict, the merge must change nothing.

Rationale: A user edits data in many steps, and then saves all steps together. A process with many steps works in the same way. Nobody blocks the data for other users.

Covers:
- `feat~versions~1`

Needs: dsn

### Limit the Space for Unsaved Work
`req~temporary-space~1`

Status: approved

A setting must limit the space that the data of all temporary branches uses in the database. A second setting must limit the space for one temporary branch. If a change needs more space, the server must reject it and tell the user what to do. The change must then have no effect.

Rationale: The results of one power flow for a week need some gigabytes. Without a limit, the calculations of few users can fill the disk, and then nobody can save.

Covers:
- `feat~versions~1`

Needs: dsn

### List the Edits of a User
`req~own-edits~1`

Status: approved

The server must list the temporary branches that a user made to edit data. It must give this list only to the same user.

Rationale: A user continues the work in a different browser.

Covers:
- `feat~versions~1`

Needs: dsn

### Delete Steps of a Temporary Branch
`req~delete-steps~1`

Status: approved

The server must let a client delete an unsaved commit of a temporary branch, together with all commits after it. The branch must then have the same data as before this commit.

The server must reject this for all other branches and for saved commits.

Rationale: Nobody else used an unsaved step. Thus its mistakes are not important for the history.

Covers:
- `feat~versions~1`
- `feat~parallel-work~1`

Needs: dsn

### Delete Data
`req~delete-data~2`

Status: approved

The server must let a client delete a dataset or a branch permanently from the database.

If the deletion of a branch would destroy unsaved work, the server must reject it and tell the reason. A client can then decide to delete this work also.

Rationale: The data increases each day. To unload data is a different operation and deletes nothing.

Covers:
- `feat~versions~1`

Needs: dsn

### Store without CIM
`req~standalone-store~1`

Status: approved

An operator can use the store for versions without the functions for CIM.

Rationale: The store is also useful for other RDF data.

Covers:
- `feat~versions~1`

Needs: dsn

### Save a Change Only One Time
`req~named-operation~1`

Status: approved

A client must be able to give a name and an attempt number to a change. For each name, the server must save a maximum of one commit. It must tell the client if this commit exists.

If a newer attempt with the same name exists, the server must reject the change of the older attempt. This must also apply if the change makes a dataset.

Rationale: A client can stop after the commit and before the answer. A client that did not operate for some time can also continue after a different one replaced it.

Covers:
- `feat~versions~1`

Needs: dsn

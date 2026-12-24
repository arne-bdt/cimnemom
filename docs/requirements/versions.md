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

### Read Each Version
`req~read-version~1`

Status: approved

The server must return the data of the version that the client selects by a branch, a commit, a tag or a time.

Rationale: A study must be repeatable with the same data.

Covers:
- `feat~versions~1`

Needs: dsn

### Keep All Versions
`req~keep-versions~1`

Status: approved

The server must keep each commit after a restart.

Rationale: The history is the record of all changes.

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

### Branches and Tags
`req~branches~1`

Status: approved

The server must let a client make a branch or a tag for each commit.

Rationale: A branch isolates a study. A tag marks a released version.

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

### New Identifier for a Changed Model
`req~model-iri~1`

Status: approved

When a client changes only the content of a model, the server must give the model a new identifier. The new header must refer to the replaced model.

Rationale: A model identifier identifies exactly one content.

Covers:
- `feat~versions~1`
- `feat~model-exchange~1`

Needs: dsn

### Store without CIM
`req~standalone-store~1`

Status: approved

An operator can use the store for versions without the functions for CIM.

Rationale: The store is also useful for other RDF data.

Covers:
- `feat~versions~1`

Needs: dsn

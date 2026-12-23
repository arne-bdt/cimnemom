# Design: Versions

The requirements are in [versions.md](../requirements/versions.md). The decision is in [ADR 6](../adr/0006-store-versions-as-immutable-states-and-patches.md).
The code is in the package `version`.

### Datasets
`dsn~datasets~1`

Status: approved

Each dataset is a directory below the data directory, and one `VersionStore` operates on it. The name of the directory is the name of the dataset. `PUT /datasets/{name}` makes a dataset. The server has no function to delete a dataset.

Covers:
- `req~dataset~1`

Needs: impl, utest

### Commit Log
`dsn~commit-log~1`

Status: approved

The file `log.jsonl` contains one line for each event: a new commit, or a change of a branch or a tag. The file `patches/{commit}.rdfp.gz` contains the changes relative to the first parent as RDF Patch. The store writes the patch first and the line second, and forces the two to the disk. Thus an incomplete last line is a change that did not occur, and the store deletes it. A file lock prevents a second server on the same directory.

Covers:
- `req~keep-versions~1`
- `req~commit-info~1`
- `req~history~1`

Needs: impl, utest

### Immutable States
`dsn~immutable-states~1`

Status: approved

A state contains the data of one commit in memory, and it never changes. States share a base graph and keep only their differences. If the differences are larger than 20% of the base and larger than 10,000 triples, the next state gets a new base. Readers need no lock.

Covers:
- `req~read-version~1`

Needs: impl, utest

### Old States
`dsn~old-states~1`

Status: approved

The newest state of each branch and the 16 last used other states stay in memory. The store calculates other states from the nearest state in memory and the patches.

Covers:
- `req~read-version~1`
- `req~keep-versions~1`

Needs: impl, utest

### Atomic Commits
`dsn~atomic-commits~1`

Status: approved

Only one thread at a time can change a dataset. The store compares the expected commit and calculates the changes from the newest state. It ignores changes without an effect. Then it writes the log and makes the commit visible. If no change stays, it makes no commit. The commit ID is a UUID of version 7. The time of a commit is never before the time of its parents.

Covers:
- `req~commit~1`
- `req~no-empty-commit~1`
- `req~atomic~1`
- `req~expected-version~1`
- `req~commit-info~1`

Needs: impl, utest

### Version Selection
`dsn~version-selection~1`

Status: approved

A selector contains a branch, a commit or a tag. A branch can have a time: the store then selects the newest commit of the branch at this time. It follows the first parents only. Without a selector, the store uses the branch `main`.

Covers:
- `req~read-version~1`

Needs: impl, utest

### Three-Way Merge
`dsn~three-way-merge~1`

Status: approved

The store finds the newest common commit and calculates the changes of the two sides from it. The key of a conflict is the graph, the subject and the predicate. There is a conflict if the two sides changed the same key in different ways. There is also a conflict if one side deleted an object and the other side changed it. If the branch has no changes of its own, it moves to the other commit. The model headers are not a part of the comparison. A revert uses the same algorithm with the inverse changes.

Covers:
- `req~merge~1`
- `req~merge-conflict~1`
- `req~revert~1`

Needs: impl, utest

### Update of the Model Header
`dsn~model-header-update~1`

Status: approved

If a commit changes a graph with a `md:FullModel` and does not change its header, the store replaces the header. The new header has a new `urn:uuid` IRI, the time of the commit and a version that is higher by one. `md:Model.Supersedes` contains the replaced model. All other properties stay.

Covers:
- `req~model-iri~1`

Needs: impl, utest

### Version Parameters
`dsn~version-parameters~1`

Status: approved

All interfaces use the same parameters: `branch`, `commit`, `tag` and `asOf`. The header `SPARQL-VC-Author` contains the author, and `SPARQL-VC-Message` contains the message. A client encodes characters outside ASCII as in a URL. The header `If-Match` contains the expected commit. Each response has the commit as its `ETag`.

Covers:
- `req~read-version~1`
- `req~commit-info~1`
- `req~expected-version~1`

Needs: impl, utest

### Version Interface
`dsn~version-interface~1`

Status: approved

The paths below `/{dataset}/version` are `refs`, `branches`, `tags`, `commits`, `history`, `merge` and `revert`. `commits/{id}/changes` returns the changes as RDF Patch. A client can send RDF Patch to `commits` to make a commit.

Covers:
- `req~branches~1`
- `req~merge~1`
- `req~merge-conflict~1`
- `req~revert~1`
- `req~history~1`

Needs: impl, utest

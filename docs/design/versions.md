# Design: Versions

The requirements are in [versions.md](../requirements/versions.md). The decision is in [ADR 6](../adr/0006-store-versions-as-immutable-states-and-patches.md).
The code is in the package `version`.

### Datasets
`dsn~datasets~2`

Status: approved

Each dataset is a directory below the data directory, and one `VersionStore` operates on it. The name of the directory is the name of the dataset. `PUT /datasets/{name}` makes a dataset. The server has no function to delete a dataset. If the server cannot read one dataset at the start, it writes the error to the log and starts with the other datasets.

Covers:
- `req~dataset~1`

Needs: impl, utest

### Commit Log
`dsn~commit-log~2`

Status: approved

The file `log.jsonl` contains one line for each event: a new commit, or a change of a branch or a tag. The file `patches/{commit}.rdfp.gz` contains the changes relative to the first parent as RDF Patch. The store writes the patch first and the line second, and forces the two to the disk. Thus an incomplete last line is a change that did not occur, and the store deletes it. Before it writes the line, the store reads the patch again and compares it with the changes. If they are different, it rejects the commit. A file lock prevents a second server on the same directory.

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
`dsn~atomic-commits~2`

Status: approved

Only one thread at a time can change a dataset. The store compares the expected commit and calculates the changes from the newest state. It ignores changes without an effect. Then it writes the log and makes the commit visible. If no change stays, it makes no commit. The commit ID is a UUID of version 7. The time of an event is never before the time of an earlier event.

Covers:
- `req~commit~1`
- `req~no-empty-commit~1`
- `req~atomic~1`
- `req~expected-version~1`
- `req~commit-info~1`

Needs: impl, utest

### Version Selection
`dsn~version-selection~2`

Status: approved

A selector contains a branch, a commit or a tag. A branch can have a time: the store then selects the commit that the branch pointed to at this time. The log contains each move of a branch. Thus a later merge does not change the result. For a time before the start of the branch, the store follows the first parents of its first commit. Without a selector, the store uses the branch `main`.

Covers:
- `req~read-version~1`

Needs: impl, utest

### Three-Way Merge
`dsn~three-way-merge~2`

Status: approved

The store finds the newest common commit and calculates the changes of the two sides from it. If the branch has no changes of its own, it moves to the other commit.

If only one side changed a graph, the result contains the graph of this side with its model header. If the two sides changed a graph, the store compares the changes. The key of a conflict is the graph, the subject and the predicate. There is a conflict in these cases:

- The two sides changed the same key in different ways.
- One side deleted an object or a model part, and the other side changed it.

The store compares the headers as if the two models had the same IRI. It ignores the version, the creation time and `md:Model.Supersedes`, because they are different in each version. The merged model gets a new header.

After merges in two directions, there can be more than one newest common commit. The store then calculates the merge for each of them. A difference between the results is a conflict. A different header is not a conflict: the merged model then gets a new header.

A revert uses the same algorithm. The base is the reverted commit, and the other side is its first parent.

Covers:
- `req~merge~1`
- `req~merge-conflict~2`
- `req~revert~1`

Needs: impl, utest

### Update of the Model Header
`dsn~model-header-update~2`

Status: approved

If a commit changes a graph and keeps its `md:FullModel`, the store replaces the header. Properties that the client added to the old header move to the new header. A graph can contain only one `md:FullModel`. The store always sets the creation time and `md:Model.Supersedes`, and ignores the values of the client. The new header has a new `urn:uuid` IRI, the time of the commit and a version that is higher by one. `md:Model.Supersedes` contains the replaced model. All other properties stay.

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
- `req~merge-conflict~2`
- `req~revert~1`
- `req~history~1`

Needs: impl, utest

# Design: Versions

The requirements are in [versions.md](../requirements/versions.md). The decisions are in [ADR 8](../adr/0008-keep-the-events-in-postgresql.md) and [ADR 9](../adr/0009-separate-the-store-from-the-nmm-service.md).
The code is in the module `store`. The module `core` contains the states and the changes.

### Datasets
`dsn~datasets~3`

Status: approved

Each dataset has its own list of events, and one `VersionStore` operates on it. `PUT /datasets/{name}` makes a dataset. Names that are different only in upper case and lower case are the same name. The server has no function to delete a dataset. If the server cannot read one dataset at the start, it writes the error to the log and continues with the other datasets. It tries the dataset again after 30 seconds.

Covers:
- `req~dataset~1`

Needs: impl, utest

### Events
`dsn~event-log~1`

Status: approved

An event is a new commit, or a change of a branch or a tag. The table `event` contains the events of each dataset with the numbers 1, 2, 3. One transaction writes the event and the changes of its commit. The server never changes or deletes an event. Before it writes the event, it reads the encoded changes again and compares them. If they are different, it rejects the commit.

Covers:
- `req~keep-versions~1`
- `req~commit-info~1`
- `req~history~1`
- `req~database~1`

Needs: impl, utest

### Encoded Graphs
`dsn~jelly-blobs~1`

Status: approved

The database contains the changes of each graph as two blobs: the deleted triples and the added triples. A blob contains triples in the format Jelly, compressed with Zstandard. The blank nodes keep their labels, because a later change must find them.

Covers:
- `req~keep-versions~1`

Needs: impl, utest

### Snapshots
`dsn~snapshots~1`

Status: approved

A snapshot contains the full state of one commit. The server writes a snapshot of the newest commit after many changes. The limit is two times the size of the state plus 50,000 triples. It also writes one after 500 commits. Equal graphs in different snapshots use the same blob. A different thread writes the snapshot. If this fails, the commit stays permanent.

Covers:
- `req~keep-versions~1`

Needs: impl, utest

### More Than One Server
`dsn~more-servers~1`

Status: approved

The database accepts each event number only one time. Before a change, the server reads the new events of the other servers. If a different server writes the same number first, the server reads the new events and does the full change again. If a commit, a name or a dataset is unknown, the server also reads the new events first. Each second, it also looks for changes and new datasets of other servers. Thus a query can miss a change of a different server from the last second.

Covers:
- `req~more-servers~1`
- `req~atomic~1`

Needs: impl, utest

### Immutable States
`dsn~immutable-states~3`

Status: approved

A state contains the data of one commit in memory, and it never changes. States share a base graph and keep only their differences. If the differences are larger than one third of the base and larger than 1,000 triples, the next state gets a different base. The graphs are `GraphMem` graphs of Jena. Nobody changes them after their construction, thus readers need no lock.

Covers:
- `req~read-version~1`

Needs: impl, utest

### Similar Graphs
`dsn~similar-graphs~1`

Status: approved

Before a graph with 1,000 or more triples gets its own base, the store searches for a similar base graph. The search includes all graphs and all datasets in the process. The store calculates a hash value for each triple. The 256 smallest values of a graph are its sketch. Two sketches with many equal values show that the graphs have many equal triples. If the estimate is too high for all base graphs, the graph becomes its own base. This is usual for SV, because all its values change. In other cases, the store calculates the differences from the best base. If they are larger than the limit for a base, the graph becomes its own base. The register of the sketches does not keep a graph in memory.

Covers:
- `req~memory~1`

Needs: impl, utest

### Shared Nodes
`dsn~node-pool~1`

Status: approved

The names of properties, classes, enumerations and devices occur in many triples. When the store reads a snapshot or adds the triples of a change, equal nodes become one object. The store does not need the schemas for this. It releases the register of the nodes after the operation.

Covers:
- `req~memory~1`

Needs: impl, utest

### Old States
`dsn~old-states~2`

Status: approved

While a dataset is in use, the newest state of each branch and the 16 last used other states stay in memory. The first request for a state loads it. The store calculates it from the nearest state in memory or the nearest snapshot, and the changes after it. Only one thread at a time does this for each dataset.

Covers:
- `req~read-version~1`
- `req~keep-versions~1`

Needs: impl, utest

### Unused Datasets
`dsn~unload~1`

Status: approved

If no request used the data of a dataset for the time in `store.unload-after`, the store releases all its states. The default is 30 minutes. The list of commits stays in memory. The next request loads the data again. If the database is not available, the store releases nothing.

Covers:
- `req~memory~1`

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
`dsn~three-way-merge~3`

Status: approved

The store finds the newest common commit and calculates the changes of the two sides from it. If the branch has no changes of its own, it moves to the other commit.

If only one side changed a graph, the result contains the graph of this side. If the two sides changed a graph, the store compares the changes. The key of a conflict is the graph, the subject and the predicate. There is a conflict in these cases:

- The two sides changed the same key in different ways.
- One side deleted an object, and the other side changed it.

After merges in two directions, there can be more than one newest common commit. The store then calculates the merge for each of them. A difference between the results is a conflict.

A revert uses the same algorithm. The base is the reverted commit, and the other side is its first parent.

Covers:
- `req~merge~1`
- `req~merge-conflict~2`
- `req~revert~1`

Needs: impl, utest

### Calculation without a Commit
`dsn~trial~1`

Status: approved

With the parameter `trial=true`, the store calculates the changes of a request but makes no commit. The response contains the changes, the newest commit as the `ETag`, and the message. A client can add its own changes and send all of them with `If-Match`. The parameter must be in the address, and not in a form.

For a merge, the member `ours` contains the first characters of graph names. If the two sides changed such a graph, the store keeps the graph of the branch and reports no conflict. The client must merge this graph. The response then contains the common commits, and the parameter `merged` of the commit contains the second parent.

Covers:
- `req~standalone-store~1`
- `req~merge~1`

Needs: impl, utest

### Commits of a Client
`dsn~client-commits~1`

Status: approved

The parameter `id` of a new commit contains its identifier, which must be a UUID of version 7. Thus a client can write this identifier into the data of the commit. An identifier that exists is an error.

With the parameter `beside=true`, the branch does not move. The new commit has the newest commit of the branch as its parent. A client can read it only with its identifier. The store never deletes it.

Covers:
- `req~standalone-store~1`
- `req~late-import~1`

Needs: impl, utest

### Version Parameters
`dsn~version-parameters~2`

Status: approved

All interfaces use the same parameters: `branch`, `commit`, `tag` and `asOf`. The header `SPARQL-VC-Author` contains the author, and `SPARQL-VC-Message` contains the message. A client encodes characters outside ASCII as in a URL. The header `If-Match` contains the expected commit. Each response has the commit as its `ETag`. A change without an effect returns the status 204.

Covers:
- `req~read-version~1`
- `req~commit-info~1`
- `req~expected-version~1`

Needs: impl, utest

### Version Interface
`dsn~version-interface~4`

Status: approved

The paths below `/{dataset}/version` are `refs`, `branches`, `tags`, `commits`, `history`, `contains`, `merge` and `revert`. `history` can select the commits that changed one of the graphs in the parameter `graph`. `contains` tells if the history of the selected version contains the commit in the parameter `id`. `commits/{id}/changes` returns the changes as RDF Patch. `commits/{id}/graphs` returns the names and the sizes of the graphs. A client can send RDF Patch to `commits` to make a commit. With the parameters `shapes`, `graph` and `disable`, the store validates the new state first.

Covers:
- `req~branches~1`
- `req~merge~1`
- `req~merge-conflict~2`
- `req~revert~1`
- `req~history~1`

Needs: impl, utest

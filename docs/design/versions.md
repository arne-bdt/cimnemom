# Design: Versions

The requirements are in [versions.md](../requirements/versions.md). The decisions are in [ADR 8](../adr/0008-keep-the-events-in-postgresql.md) and [ADR 9](../adr/0009-separate-the-store-from-the-nmm-service.md).
The code is in the module `store`. The module `core` contains the states and the changes.

### Datasets
`dsn~datasets~4`

Status: approved

Each dataset has its own list of events, and one `VersionStore` operates on it. `PUT /datasets/{name}` makes a dataset. Names that are different only in upper case and lower case are the same name. The server opens a dataset at the first request, or if the dataset has a [loaded branch](#loaded-branches). A dataset without a loaded branch closes 10 minutes after the last request. Thus the number of the stored datasets has no effect on the memory. If the server cannot read a dataset, it writes the error to the log and tries again after 30 seconds. Other datasets continue.

Covers:
- `req~dataset~1`

Needs: impl, utest

### Loaded Branches
`dsn~loaded-branches~2`

Status: approved

`POST /datasets/{name}/load` loads all branches of a dataset, and `/unload` releases them. The parameter `branch` selects one branch. The answer to `load` comes when the data is in memory. The table `loaded_branch` records each loaded branch with the time and the author. A new branch and a new dataset are loaded.

To unload a [protected branch](login.md), or all branches with a protected one, a user needs the right APPROVE or CONFIGURE. Without the official data in the memory, nobody can work.

Each second, a server compares its memory with this table. Thus all servers follow the decision, also after a start. No server unloads a branch automatically.

If only unloaded branches contain a commit, a request for its data returns the status 409 and the code `not_loaded`. The history, the branches and the tags are always available. The list of the branches contains the member `loaded`.

Covers:
- `req~loaded-branches~1`

Needs: impl, utest

### Temporary Branches
`dsn~temporary-branches~1`

Status: approved

`POST /{dataset}/version/branches` with `{"from": "main", "temporary": true}` makes a temporary branch. The server selects its name, which starts with `temporary-`. All functions for data and versions can use this name. The list of the branches does not contain it.

The branch and its commits exist only in the memory of one server. The branch is not a secret: a client that knows the name can use it. If the server stops, the branch and its commits disappear. The server also discards a branch that nobody used for the time `store.temporary-branch-timeout`. The default is 24 hours. A client can delete the branch at any time.

To save the data, the client merges the temporary branch into a usual branch:

- The merge always makes one new commit, also if the usual branch did not change. Thus one revert cancels all changes of one save.
- One transaction stores the new commit and all commits of the temporary branch. The history of the usual branch shows only the new commit.
- If there is a conflict, the server stores nothing. The temporary branch stays. The client can merge the usual branch into it, solve the conflict there, and save again.
- After the merge, the client can continue to use the temporary branch.

A new branch or a tag at a temporary commit also stores the commits.

Covers:
- `req~temporary-branches~1`

Needs: impl, utest

### Delete Data
`dsn~delete-data~1`

Status: approved

`DELETE /datasets/{name}` deletes a dataset with all its versions from the database. `DELETE /{dataset}/version/branches/{name}` deletes only the name of a branch. With the parameter `data=true`, it also deletes the changes and the snapshots of all commits that no other branch and no tag contains. The answer lists these commits. A content that a graph of a different dataset uses stays in the database. An event records the deletion of a branch. The event and the deletion are one transaction.

If a commit without a name follows a deleted commit, the server deletes it also. A client cannot delete the branch `main` alone.

Covers:
- `req~delete-data~1`

Needs: impl, utest

### Events
`dsn~event-log~2`

Status: approved

An event is a new commit, or a change of a branch or a tag. The table `event` contains the events of each dataset with the numbers 1, 2, 3. One transaction writes the event and the changes of its commit. Before the transaction starts, up to eight threads encode the graphs. One connection then writes them, because PostgreSQL permits only one connection for a transaction. The server never changes an event, and it deletes events only together with their dataset. Before it writes the event, it reads the encoded changes again and compares them. If they are different, it rejects the commit.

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

### Contents with a Base
`dsn~content-base~1`

Status: approved

The decision is in [ADR 17](../adr/0017-store-similar-graphs-as-differences.md). The table `content` contains complete graphs and changes. A complete graph can be the difference from a similar complete graph: its row then contains the base, the added triples and the deleted triples. A base never has a base itself. Thus the server reads two rows at most for a complete graph.

The store uses the base that the graph has [in memory](#similar-graphs). This applies to the first version of a graph and to each snapshot. If the base is not in the database, or if the graph has no base in memory, the store writes all triples. A foreign key keeps the base in the database while a different content uses it.

For each content in memory, the server knows its identifier. All datasets then use the same object. Thus the server reads the content only one time, also for many scenarios. A content never changes, and an identifier never gets a different content.

Covers:
- `req~copy-graphs~1`
- `req~memory~2`

Needs: impl, utest

### Snapshots
`dsn~snapshots~3`

Status: approved

A snapshot is a complete copy of one graph at one commit. After the last snapshot of a graph, the server counts its new versions and its changed triples. It writes the next snapshot after 10 versions, or if the changes are larger than one third of the graph and than 1,000 triples. The first version of a graph needs no snapshot, because its changes contain all triples. A different thread writes the snapshots. If a graph changes again on the same branch before its snapshot, only the newest version gets one. If this fails, the commit stays permanent.

Each hour, the server deletes the snapshots that are older than `store.snapshot-retention`, if the same graph has a newer one. The default is 7 days. The server never deletes the changes in this operation. Thus it can always calculate each version, but an old version needs more time.

Covers:
- `req~keep-versions~1`

Needs: impl, utest

### More Than One Server
`dsn~more-servers~2`

Status: approved

The database accepts each event number only one time. Before a change, the server reads the new events of the other servers. If a different server writes the same number first, the server reads the new events and does the full change again. If a commit, a name or a dataset is unknown, the server also reads the new events first. Each second, it also looks for the changes of other servers in its open datasets. Thus a query can miss a change of a different server from the last second.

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
`dsn~similar-graphs~2`

Status: approved

Two graphs are in the same series if their names are different only in the time at the end. An example of such a time is `:20260101T003000Z`. In the NMM service, a series thus contains the data of one authority and one profile. The store needs no other information about CIM.

Before a graph with 1,000 or more triples gets its own base, the store searches for a base graph of the same series. The search includes all datasets in the process. If a series has more than one base, the store estimates the differences. For this, it calculates a hash value for each triple. The 256 smallest values of a graph are its sketch. Two sketches with many equal values show that the graphs have many equal triples.

The store then calculates the differences from the best base. If the differences are too large, the graph becomes its own base. This is usual for SV, because all its values change. The register of the bases does not keep a graph in memory.

Covers:
- `req~memory~2`

Needs: impl, utest

### Packed Graphs
`dsn~packed-graphs~1`

Status: approved

A packed graph is a read-only graph of Jena in one block of bytes. The decision is in [ADR 26](../adr/0026-read-large-graphs-from-files.md).

- Each term has a number. A `urn:uuid` needs 16 bytes, and other terms are UTF-8 text. A table with hash values finds the number of a term.
- The triples are lists of numbers in the sequence of subject, predicate and object. Two more lists contain the sequences by predicate and by object.
- A search with a subject, an object or a predicate reads only its part of a list. The graph makes nodes only for the results.
- A small filter shows for most unknown terms that the graph does not contain them. Thus a search in the graphs of many authorities is fast.
- The first bytes contain the version of the format, the size and a checksum.

The writer reads the triples one time and sorts by counting. It does not make a different graph first. If a graph contains a term that the format does not support, the store uses a usual graph. An example is a triple that contains a triple. The two graphs always give the same results.

Covers:
- `req~large-results~1`

Needs: impl, utest

### Graph Files
`dsn~graph-files~1`

Status: approved

The store keeps [packed graphs](#packed-graphs) in the directory `store.files.directory`. Without this setting, all graphs are in the memory of the process. The setting `store.files.graphs` contains the starts of the names of the graphs that use files. The default is `cgmes:model:SV:`. Graphs with fewer than 1,000 triples do not use files.

- The database contains the number of the triples of each complete content. Thus the store loads a branch without these graphs.
- The first search in a graph opens its file. If there is no file, the store makes it from the database. If a search uses many graphs, the store opens them at the same time.
- After the store writes a graph to the database, it releases the graph from the memory of the process.
- The name of a file is the SHA-256 value of the data in the database. Thus a file is correct also after a restart or after the recovery of an old database.
- The store writes a temporary file and then changes its name. It makes a damaged file again. If the disk is full, the graph stays in memory until the process needs the space.
- The size of all files is never larger than `store.files.limit`. The store first deletes the files that nobody used for the longest time. It does not delete a file that a query used in the last 10 seconds. If there is no space, a graph stays in memory until the process needs the memory, or until the next cleanup. One quarter of the limit is for deleted files that a query still reads.
- Each hour, the store deletes the files of data that the database does not contain now.
- Each server needs its own directory. A lock prevents that two servers use the same one.

A different server can delete a snapshot before this server reads it. The data in the database can also be damaged, and then its hash value is different. In these cases, the request fails with the status 503. The store then calculates the graph from the changes for the next request.

A graph of a temporary branch stays in memory, because the database does not contain it.

Covers:
- `req~large-results~1`

Needs: impl, utest

### Shared Nodes
`dsn~node-pool~2`

Status: approved

The process has one vocabulary with the nodes of all classes, properties and enumeration values. They come from the graphs whose names start with `store.vocabulary`. The default is `cgmes:schema:`. The store loads these graphs before the other graphs. The nodes never change, and the register permits access from many threads. Thus all graphs in all datasets use the same nodes, also if many threads load them.

The Jelly reader asks the vocabulary for each IRI before it makes a node. For all other nodes, for example the identifiers of the devices, each graph has its own register. The store releases it when the graph is complete.

Covers:
- `req~memory~2`

Needs: impl, utest

### Old States
`dsn~old-states~3`

Status: approved

The newest state of each loaded branch and the 16 last used other states stay in memory. The store calculates other states from the nearest state in memory, or from the database.

For each graph, the store reads the newest applicable snapshot and only the changes after it. Without a snapshot, it starts with the first version of the graph. It applies all changes to one graph and makes the immutable state only one time. Thus a long history needs no chain of graphs. It reads a long history in parts of 50 commits. If a snapshot is missing or damaged, the store uses all changes from the start.

Only one request at a time loads a state of a dataset. The other requests wait and then use the result.

Covers:
- `req~read-version~1`
- `req~keep-versions~1`

Needs: impl, utest

### Work on Many Graphs
`dsn~graph-tasks~1`

Status: approved

When the store loads data, or when a large commit changes many graphs, up to eight threads work on different graphs. All datasets share these threads. The first graph of each series comes before the other graphs, because it can become their base. If one graph causes an error, the operation fails as a unit.

Covers:
- `req~read-version~1`
- `req~memory~2`

Needs: impl, utest

### Graph Copies
`dsn~graph-copies~1`

Status: approved

`POST /{dataset}/version/copies` makes one commit with graphs of a different dataset and with other changes. The request contains the name and the source commit of each graph, but not its triples.

The table `content` contains all blobs, and the changes and the snapshots refer to it. The new commit refers to the same content as the source:

- If a graph has only one version, its change contains all triples. The copy refers to this content.
- If a graph has a snapshot of the correct version, the copy refers to the content of the snapshot.
- Otherwise, the store writes a snapshot of the source first. The next copy of this version uses it also.

A cleanup or a client can delete the source. The content stays in the database until no graph uses it. A foreign key guarantees this also for transactions at the same time. If a content disappears before the commit, the store tries again.

In memory, the two datasets share the same graphs. A change in one dataset makes a new state, thus it has no effect on the other dataset. The new graphs must not exist in the target. A commit of a temporary branch cannot be the source.

Covers:
- `req~copy-graphs~1`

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

### Changes since a Common Commit
`dsn~changes-since~2`

Status: approved

`GET /{dataset}/version/changes?branch=work&since=main` returns the changes of a version since its newest common commit with a different version. The format is RDF Patch. The result contains no change that a later commit cancelled, and no change of the other version. The header `SPARQL-VC-Bases` contains the common commit, and the `ETag` contains the commit of the selected version. If there is more than one newest common commit, the server uses the last one of them.

The parameter `graph` contains the name of a stored graph, and a request can contain it more than one time. The result then contains only the changes of these graphs.

A client uses this function to show changes before a merge.

Covers:
- `req~temporary-branches~1`
- `req~merge~1`

Needs: impl, utest

### Commits since a Version
`dsn~commits-since~1`

Status: approved

`GET /{dataset}/version/commits?branch=work&since=main` returns the commits of a version that a different version does not contain. The result also contains the commits of merged branches. The parameter `author` selects the commits of one user.

The name of a branch or a tag cannot have the form of a commit identifier. Thus a request never confuses them.

Covers:
- `req~change-approval~2`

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

With the parameter `beside=true`, the branch does not move. The new commit has the newest commit of the branch as its parent. A client can read it only with its identifier. The store deletes it only together with a commit before it.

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
`dsn~version-interface~6`

Status: approved

The paths below `/{dataset}/version` are `refs`, `branches`, `tags`, `commits`, `copies`, `history`, `contains`, `merge` and `revert`. With the parameter `since`, `commits` returns the [new commits](#commits-since-a-version). `history` can select the commits that changed one of the graphs in the parameter `graph`. `contains` tells if the history of the selected version contains the commit in the parameter `id`. `commits/{id}/changes` returns the changes as RDF Patch. `commits/{id}/graphs` returns the names and the sizes of the graphs. A client can send RDF Patch to `commits` to make a commit. The NMM service uses `copies` to [copy graphs](#graph-copies). With the parameters `shapes`, `graph` and `disable`, the store validates the new state first.

Covers:
- `req~branches~1`
- `req~merge~1`
- `req~merge-conflict~2`
- `req~revert~1`
- `req~history~1`

Needs: impl, utest

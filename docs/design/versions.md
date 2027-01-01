# Design: Versions

The requirements are in [versions.md](../requirements/versions.md). The decisions are in [ADR 8](../adr/0008-keep-the-events-in-postgresql.md) and [ADR 9](../adr/0009-separate-the-store-from-the-nmm-service.md).
The code is in the module `store`. The module `core` contains the states and the changes.

### Datasets
`dsn~datasets~5`

Status: approved

Each dataset has its own list of events, and one `VersionStore` operates on it. `PUT /datasets/{name}` makes a dataset. Names that are different only in upper case and lower case are the same name. The server opens a dataset at the first request, or if the dataset has a [loaded branch](#loaded-branches). A dataset without a loaded branch closes 10 minutes after the last request. Thus the number of the stored datasets has no effect on the memory. If the server cannot read a dataset, it writes the error to the log and tries again after 30 seconds. Other datasets continue.

To open a dataset, the server reads its complete history. Each dataset has its own lock for this. Thus a slow dataset does not stop the opening of the others.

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
`dsn~temporary-branches~2`

Status: approved

`POST /{dataset}/version/branches` with `{"from": "main", "temporary": true}` makes a temporary branch. The server selects its name, which starts with `temporary-`. All functions for data and versions can use this name. The list of the branches does not contain it.

Only one server knows the branch and its commits. Its large new graphs are already [in the database](#graphs-of-unsaved-work), and all other data is only in the memory of this server. The branch is not a secret: a client that knows the name can use it. If the server stops, the branch and its commits disappear. The server also discards a branch that nobody used for the time `store.temporary-branch-timeout`. The default is 24 hours. A client can delete the branch at any time.

To save the data, the client merges the temporary branch into a usual branch:

- The merge always makes one new commit, also if the usual branch did not change. Thus one revert cancels all changes of one save.
- One transaction stores the new commit and all commits of the temporary branch. The history of the usual branch shows only the new commit.
- If there is a conflict, the server stores nothing. The temporary branch stays. The client can merge the usual branch into it, solve the conflict there, and save again.
- A merge [beside the usual branch](#commits-of-a-client) also stores nothing. It stays in the memory together with the temporary commits. If the client then moves the usual branch to it, the server stores all of them. Thus the steps stay unsaved if a [mandatory rule set](validation.md#validation-before-an-action) rejects the merge.
- After the merge, the client can continue to use the temporary branch.

A new branch or a tag at a temporary commit also stores the commits.

Covers:
- `req~temporary-branches~1`

Needs: impl, utest

### Kept Commits
`dsn~kept-commits~1`

Status: approved

`POST /{dataset}/version/commits/{id}/keep` stores a commit of a temporary branch with all commits before it. The commit gets no name, and the temporary branch does not change. A client uses it if other data refers to the commit, for example a [study of a future grid](studies.md#study-of-a-future-grid). For a permanent commit, the request has no effect. The status is 204.

Covers:
- `req~temporary-branches~1`

Needs: impl, utest

### Graphs of Unsaved Work
`dsn~unsaved-contents~2`

Status: approved

A power flow for a week makes hundreds of large graphs in one [temporary branch](#temporary-branches). The store writes each new graph into the table `content` before the unsaved commit exists. This applies to a graph that the branch did not contain before, with at least `store.temporary-data.min-statements` statements. The memory then contains the graph only if other graphs also stay there after a save. For the graphs of `store.files.graphs`, this is a [file](#graph-files). The same applies to a large graph that gets a [new content](#replaced-graphs). Small changes, small graphs and the commit itself stay in the memory.

- **Owner:** the table `unsaved_content` tells which server uses a content for an unsaved commit. All rows of one write operation have the same identifier. While a row exists, a foreign key and each cleanup keep the content.
- **Save:** the commit refers to the content that is already in the database. The same transaction deletes the rows of the unsaved commit. It first locks the row of its server, and a cleanup does the same. Thus the two do not wait for each other.
- **Discard:** the branch and its data disappear immediately. The store deletes the contents after `store.query-timeout`, thus a query that already operates can complete. This cleanup operates with the same interval, but not more frequently than each second. The same applies to a deleted step, to a branch without a use, and to a rejected merge beside a branch.
- **Stop:** the store deletes its contents, because the unsaved commits also disappear.
- **Crash:** each server with such contents has a row in the table `server`, and increases a number in it 10 times in each `store.temporary-data.owner-timeout`. If a different server sees the same number for the complete time, it deletes the row and the contents. A server compares only times of its own clock. After an interruption of more than half of this time, it starts to observe again. Thus it does not delete the contents of a server that operates. The signs and the cleanup have their own threads. Thus slow work of the server, or a long `store.refresh-interval`, does not delay them.
- **Lost row:** a server without a connection to the database for a longer time can find that its row is absent. It then discards the temporary branches with such contents. Their users get the status 404, as after a restart. Until this is complete, a save and a new result get the status 503. After an error, the server tries again with the next sign.
- **Lost answer:** the connection can break after the database accepted a transaction. If it was a save, the store finds the commits when it reads the new events. They are then permanent, also if the user discards the branch. If it was the write of an unsaved commit, this commit does not exist, and the cleanup deletes its contents.
- **Backup:** a backup contains the unsaved contents, but not their commits. After a restore, the store deletes them as after a crash.

If the database rejects the write, the unsaved commit does not exist. With the address `memory:`, all graphs stay in the memory.

Covers:
- `req~large-results~1`
- `req~temporary-branches~1`

Needs: impl, utest

### Replaced Graphs
`dsn~replaced-graphs~1`

Status: approved

A user often calculates again, for example after a change of a load. The new results then replace the saved ones. For the store, this is a change of an existing graph: many deleted and many added statements.

If the new version of a graph is a [complete content](#contents-with-a-base), the change is a pair of contents: the one before and the one after. The store keeps no statements for it. To get the added statements, a function reads the new content and leaves out the statements of the earlier one. Thus the summary of the objects, the permissions and the merge use the real statements. They read one statement after the other. If both contents are in [files](#graph-files), the change needs almost no memory.

- **Unsaved commit:** the store writes three contents into the database as [graphs of unsaved work](#graphs-of-unsaved-work): the new graph, the added statements and the deleted statements. This applies to a new graph with at least `store.temporary-data.min-statements` statements. All three count for the [limits](#limits-for-unsaved-work).
- **Save:** if only the temporary branch changed the graph, the new commit refers to the same three contents. The new graph becomes a [snapshot](#snapshots) in the same transaction. Thus the save writes no statements. The NMM service gets and sends only a [reference](model-exchange.md#references-to-large-graphs).
- **More than one calculation in the branch:** the store writes the added and the deleted statements from the saved results to the last ones again. This occurs during the save.
- **Both sides changed the graph:** the usual [merge](#three-way-merge) applies.
- **Revert:** the store exchanges the two contents. If it still knows the change, it writes no statements. After a save, it calculates the change again.
- **Comparison:** the same applies to two versions of a graph with at least 1000 statements, if they have no common base. The store writes the statements to the client and does not collect them.

The format of the commits in the database is the same as for each other change. Thus the store reads old commits as before, and an earlier version of the store can read the new ones. The database keeps the two sets of statements permanently. It keeps the complete graph of an old version only until the store deletes the snapshot.

Covers:
- `req~large-results~1`
- `req~temporary-branches~1`

Needs: impl, utest

### Limits for Unsaved Work
`dsn~temporary-limits~1`

Status: approved

Two settings limit the size of the [graphs of unsaved work](#graphs-of-unsaved-work) in the database. Each content counts with its compressed size.

| Setting | Limit | Precision |
|---|---|---|
| `store.temporary-data.limit` | All unsaved commits of all servers with the same database | A server counts its own contents exactly. It reads the size of the others regularly. Thus several servers together can go a small amount above the limit. |
| `store.temporary-data.branch-limit` | The unsaved commits in one temporary branch | Exact |

There is no limit for each user, because the store does not know who uses a branch.

If a commit needs more space, the store rejects it with the status 507 and the code `no_space`. The branch does not change. The message tells the limit, what the user can do, and which setting the operator can change. A calculation shows this message as the reason of its failure. A full disk of the database gives the same status and code, but tells the user to inform the operator. The NMM service knows that a request with the status 507 had no effect.

The space is free again immediately after a save or a discard, also if the store deletes the contents later. The metric `cimnemom_temporary_data_bytes` shows the size of the contents of one server.

Covers:
- `req~temporary-space~1`

Needs: impl, utest

### Edits of a User
`dsn~own-edits~1`

Status: approved

A client can add the member `into` to the request for a [temporary branch](#temporary-branches). It names the usual branch into which the user will save the changes. The server then keeps the author of the request together with the branch. If the usual branch does not exist, the status is 404. With `into`, a branch that is not temporary gets the status 400.

`GET /{dataset}/version/edits` lists these branches of one author, with the newest one first. Each entry has the members `branch`, `into`, `author`, `commit` and `created`. The request does not count as a use of the branches, thus they disappear after the usual time.

The author is the header `SPARQL-VC-Author`. Without this header, the list is empty. With a login, the NMM service [sets this header](login.md) for each request. Thus a user cannot read the list of a different user.

Covers:
- `req~own-edits~1`

Needs: impl, utest

### Deletion of Steps
`dsn~delete-steps~1`

Status: approved

`DELETE /{dataset}/version/branches/{name}/commits/{id}` deletes an unsaved commit of a [temporary branch](#temporary-branches), together with all commits after it. The branch then points to the first parent of this commit. The two services have this function.

- The header `If-Match` with the newest commit is mandatory. Without it, the status is 400. If the branch has a different newest commit, the status is 412. Thus nobody deletes a step that the user did not see.
- The commit must be unsaved. It must also be the newest commit of the branch or one of its first parents. If not, the status is 400, and the text recommends a revert. The same applies to a branch that is not temporary.
- The `ETag` of the answer contains the new newest commit. The member `commits` contains the commits that disappeared from the memory.
- A commit beside a branch disappears together with a deleted parent. An example is a merge that the rules rejected.
- If a different temporary branch contains a deleted commit, this commit stays in the memory for that branch.

If a step merged a different branch, the deletion cancels only this merge. The commits of the other branch stay there.

In the NMM service, the user needs the right "Edit" or "Configure", as for the deletion of a temporary branch. The other effects are:

| Part | Effect |
|---|---|
| Register and validation reports | The service deletes the entries of the disappeared commits, as after the deletion of a temporary branch. A client can then import a model again. |
| Validation that waits | The service cancels it and deletes its report. A validation in progress can still leave a report with the status `FAILED`, but the pages of other commits do not show it. |
| Caches | Their keys contain the commit. The identifier of a disappeared commit never gets a different content. Thus the entries are harmless and go away with time. |
| Messages | None, because a temporary branch has no [messages](contexts.md#messages-about-changes). A second window gets the status 412 at its next change. |
| Calculation with a result branch | It continues, because its own branch contains the inputs. The user can read the result. |
| Calculation without a result branch, for example outages | An open run fails, because its inputs do not exist. A complete report stays. |
| Links to the commit | They get the status 404. A context in a cache can still answer for a short time. |

The merge of a result also brings the inputs of the calculation. Thus it could bring back a deleted step. The page "Calculations" prevents this. If a calculation started from a temporary branch, the page examines its commit before "Adopt". The temporary branch, or the target after a save, must contain it. If not, the page tells the reason and recommends a new calculation.

Covers:
- `req~delete-steps~1`

Needs: impl, utest

### Delete Data
`dsn~delete-data~3`

Status: approved

`DELETE /datasets/{name}` deletes a dataset with all its versions from the database. Before this, the NMM service cancels the open [runs of workflows](workflows.md#interface-for-workflows) of the dataset. `DELETE /{dataset}/version/branches/{name}` deletes only the name of a branch. With the parameter `data=true`, it also deletes the changes and the snapshots of all commits that no other branch and no tag contains. The answer lists these commits. A content that a graph of a different dataset uses stays in the database. An event records the deletion of a branch. The event and the deletion are one transaction.

If a commit without a name follows a deleted commit, the server deletes it also. A client cannot delete the branch `main` alone.

A [temporary branch](#temporary-branches) can start from a commit that must disappear. If it contains unsaved commits, the server rejects the deletion with the status 409 and the code `in_use`. The message tells the number of these branches and the time of the last use. There are three solutions:

- The users save or discard their work.
- The server discards the work after `store.temporary-branch-timeout` without a use. Thus forgotten work does not stop the deletion for ever.
- With the parameter `unsaved=true`, the server also deletes the unsaved work.

A temporary branch without unsaved commits does not stop the deletion. It disappears together with its commits.

Covers:
- `req~delete-data~2`

Needs: impl, utest

### Events
`dsn~event-log~2`

Status: approved

An event is a new commit, or a change of a branch or a tag. The table `event` contains the events of each dataset with the numbers 1, 2, 3. One transaction writes the event and the changes of its commit. Before the transaction starts, up to eight threads encode the graphs. One connection then writes them, because PostgreSQL permits only one connection for a transaction. The server never changes an event, and it deletes events only together with their dataset. Only an update of the tables can change a [name in all events](studies.md#data-with-the-old-name). Before it writes the event, it reads the encoded changes again and compares them. If they are different, it rejects the commit.

Covers:
- `req~keep-versions~2`
- `req~commit-info~1`
- `req~history~1`
- `req~database~1`

Needs: impl, utest

### Encoded Graphs
`dsn~jelly-blobs~1`

Status: approved

The database contains the changes of each graph as two blobs: the deleted triples and the added triples. A blob contains triples in the format Jelly, compressed with Zstandard. The blank nodes keep their labels, because a later change must find them.

Covers:
- `req~keep-versions~2`

Needs: impl, utest

### Contents with a Base
`dsn~content-base~1`

Status: approved

The decision is in [ADR 17](../adr/0017-store-similar-graphs-as-differences.md). The table `content` contains complete graphs and changes. A complete graph can be the difference from a similar complete graph: its row then contains the base, the added triples and the deleted triples. A base never has a base itself. Thus the server reads two rows at most for a complete graph.

The store uses the base that the graph has [in memory](#similar-graphs). This applies to the first version of a graph and to each snapshot. If the base is not in the database, or if the graph has no base in memory, the store writes all triples. A foreign key keeps the base in the database while a different content uses it.

For each content in memory, the server knows its identifier. All datasets then use the same object. Thus the server reads the content only one time, also for many studies. A content never changes, and an identifier never gets a different content.

Covers:
- `req~copy-graphs~1`
- `req~memory~2`

Needs: impl, utest

### Snapshots
`dsn~snapshots~4`

Status: approved

A snapshot is a complete copy of one graph at one commit. After the last snapshot of a graph, the server counts its new versions and its changed triples. It writes the next snapshot after 10 versions, or if the changes are larger than one third of the graph and than 1,000 triples. The first version of a graph needs no snapshot, because its changes contain all triples. A different thread writes the snapshots. Only the snapshot of a [replaced graph](#replaced-graphs) can be a part of the commit, because the database already contains it. If a graph changes again on the same branch before its snapshot, only the newest version gets one. If this fails, the commit stays permanent.

Each hour, the server deletes the snapshots that are older than `store.snapshot-retention`, if the same graph has a newer one. The default is 7 days. The server never deletes the changes in this operation. Thus it can always calculate each version, but an old version needs more time.

Covers:
- `req~keep-versions~2`

Needs: impl, utest

### More Than One Server
`dsn~more-servers~2`

Status: approved

The database accepts each event number only one time. Before a change, the server reads the new events of the other servers. If a different server writes the same number first, the server reads the new events and does the full change again. If a commit, a name or a dataset is unknown, the server also reads the new events first. Each second, it also looks for the changes of other servers in its open datasets. Thus a query can miss a change of a different server from the last second.

This protects the saved data only. Temporary branches exist in the memory of one server. Thus use only [one active server](../arc42/07-deployment.md#one-active-container).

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

### Streams of Graphs
`dsn~graph-streams~1`

Status: approved

Each graph that the services read has its own streams. The usual stream of Jena uses an iterator, and threads cannot share its work well.

- A stream of a [packed graph](#packed-graphs) reads a part of one list. Threads can divide this part into halves.
- The number of the results is known before the search makes nodes. Only a search for a subject and an object, but for no predicate, must read the triples to count them.
- The iterator and the stream of a packed graph are the same object. Thus they always give the same results in the same sequence, also if threads share the work.
- All other graphs use the streams of their parts, also the graphs of a dataset for queries. A union contains each triple one time and opens its files at the same time.
- The graph with the time limit also examines the time in its streams.
- A closed graph gives an error, also for a stream.

All these graphs must pass the tests that Jena has for its own graphs. The library `jena-core` with the classifier `tests` contains them. Most of our graphs are only for reading. Thus the tests make a graph again after each change.

Covers:
- `req~large-results~1`

Needs: impl, utest

### Graph Files
`dsn~graph-files~3`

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

The same applies to the [large graphs](#graphs-of-unsaved-work) of a temporary branch. After such a commit, the store makes the files in the background. All other graphs of a temporary branch stay in memory, because the database does not contain them.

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
- `req~keep-versions~2`

Needs: impl, utest

### Work on Many Graphs
`dsn~graph-tasks~2`

Status: approved

When the store loads data, or when a large commit changes many graphs, many threads work on different graphs. All datasets share these threads. The settings [`work.*`](../server-settings.md#threads-and-memory-for-large-graphs) contain their number. A service reads them before its first use of the threads. The number of threads does not change the result. The first graph of each series comes before the other graphs, because it can become their base. If one graph causes an error, the operation fails as a unit.

Covers:
- `req~read-version~1`
- `req~memory~2`

Needs: impl, utest

### Parts of One Result
`dsn~ordered-tasks~2`

Status: approved

A service can make the parts of a large answer at the same time. It uses the same threads as for the [work on many graphs](#work-on-many-graphs). Thus the parts of all answers and this work have one limit together.

- **Sequence:** only the thread of the request sends the parts, always in their sequence. A slow client thus never stops one of the common threads.
- **Memory:** each part reserves its approximate memory before it starts. After its end, it keeps only the memory of its result. All answers share the memory in `work.result-memory`, and one answer has as many open parts as `work.tuning.open-parts` permits. If there is no free memory, an answer makes only its next part. Thus two answers never wait for each other.
- **Error or lost connection:** the first error in the sequence is the result. The other parts stop when they write their next bytes.
- **Data from the store:** a part first reads the data that it needs from the store. This step does not use one of the common threads. Thus a slow store does not stop other work. The setting `work.requests` limits the open requests of all answers together. When the data is complete, one of the common threads makes the part.
- **Other work:** parts do not use the number of threads in `work.free-threads`. The default is one. Thus a large change does not wait for the exports. But this change possibly has only one thread until they end. It also becomes slower, because the exports use most of the processors. With only one thread, there is no free thread.
- **Traces:** if the operator uses OpenTelemetry, the requests of the parts to the store have their own traces.

Covers:
- `req~quick-export~1`

Needs: impl, utest

### Graph Copies
`dsn~graph-copies~2`

Status: approved

`POST /{dataset}/version/copies` makes one commit with graphs of one or more other datasets and with other changes. Two sources cannot supply the same graph. The request contains the name and the source commit of each graph, but not its triples.

The table `content` contains all blobs, and the changes and the snapshots refer to it. The new commit refers to the same content as the source:

- If a graph has only one version, its change contains all triples. The copy refers to this content.
- If a graph has a snapshot of the correct version, the copy refers to the content of the snapshot.
- Otherwise, the store writes a snapshot of the source first. The next copy of this version uses it also.

A cleanup or a client can delete the source. The content stays in the database until no graph uses it. A foreign key guarantees this also for transactions at the same time. If a content disappears before the commit, the store tries again.

In memory, the datasets share the same graphs. A change in one dataset makes a new state, thus it has no effect on the other datasets. The new graphs must not exist in the target. A commit of a temporary branch cannot be the source.

Covers:
- `req~copy-graphs~1`

Needs: impl, utest

### Atomic Commits
`dsn~atomic-commits~3`

Status: approved

Only one thread at a time can change a dataset. The store compares the expected commit and calculates the changes from the newest state. It ignores changes without an effect. Then it writes the log and makes the commit visible. Only a [save in the background](#save-in-the-background) has a different sequence. If no change stays, it makes no commit. The commit ID is a UUID of version 7. The time of an event is never before the time of an earlier event.

Covers:
- `req~commit~1`
- `req~no-empty-commit~1`
- `req~atomic~1`
- `req~expected-version~1`
- `req~commit-info~1`

Needs: impl, utest

### New Graphs with a Base
`dsn~created-graphs~1`

Status: approved

In the format for the [transfer of changes](model-exchange.md#transfer-of-changes), a new graph can name a different new graph of the same request as its base. It then contains only the deleted and the added statements. A base must be a complete graph.

The store uses this base and does not search for a similar graph. It makes the [content](#contents-with-a-base) directly from the two sets. It tests that the base contains all deleted statements and no added ones, and that the graph does not exist on the branch. If not, it rejects the request. The test of the permissions comes first. Thus the error does not tell if a hidden graph exists.

A new graph that is the base of others becomes a complete content. If the memory already contains an equal graph of the same series, the store uses that one. All other new graphs use the search for [similar graphs](#similar-graphs).

The store makes these contents before it takes the lock of the dataset. Under the lock, it only adds them to the state.

Covers:
- `req~memory~2`

Needs: impl, utest

### Save in the Background
`dsn~background-saving~2`

Status: approved

The decision is in [ADR 33](../adr/0033-save-imports-in-the-background.md). `POST /{dataset}/version/commits` accepts the parameter `save=background` for a new commit on a usual branch. The store makes the commit visible in its memory, puts it at the end of a queue, and answers with the status 202. It does not apply the parameter to a temporary branch or to a commit `beside` a branch.

Before the commit becomes visible, the store examines all new values: the characters of each IRI, the language tags and the datatypes. An incorrect value gives the status 400, as without the parameter. This examination does not hold the lock of the dataset. Without it, the save would find the value later, and would then discard this commit and also the later imports of other users.

Each dataset has one queue. A thread takes the first commit, encodes its graphs, reads them again and compares them. Then it writes the event and all contents in one transaction. Thus the database never contains a part of a commit. The encoding uses the threads in `work.background-threads`. The thread does not hold the lock of the dataset during this work.

**Changes during a save:**

| Request | Effect |
|---|---|
| Read any version, also the unsaved commit | Immediately |
| A new commit with `save=background` | It can start from an unsaved commit, and goes to the end of the queue |
| Commit without the parameter on a usual branch or `beside` it, merge into a usual branch, new branch or tag, deletion of a branch, graph copies | It waits until the queue is empty. Then it operates as usual |
| New temporary branch from an unsaved commit, or any commit in a temporary branch with an unsaved parent, for example a merge | It waits until this commit is saved |
| Other changes in a temporary branch | Immediately |
| Unload a branch | It waits until the queue is empty |
| Delete the dataset | The store deletes the dataset first. Then it discards the queue |

Thus only a commit with `save=background` can have an unsaved parent. While a request waits for the empty queue, later commits with the parameter wait behind it. The store compares the expected commit before the wait and again after it. A request waits for a maximum of one minute, also for space in the queue. Then it gets the status 503 and the code `busy`, and nothing changed.

**Limit.** The unsaved commits of all datasets need a maximum of the memory in `store.unsaved-limit`. The store estimates 160 bytes for each statement. If the queue is full, a new commit waits for space. It does not hold the lock of the dataset during this wait, because the end of a save needs this lock. The setting is `store.unsaved-limit`. A larger commit is possible if the queue is empty.

**The database cannot save data now.** This includes a lost connection, a full disk, a read-only server during a failover, a time limit and a deadlock. The store tries again after 1 second, then after longer times up to 30 seconds. It does not stop to try. If the connection broke during a transaction, the store first reads the events. Thus it finds a commit that the database accepted. Two types of errors have a limit of five attempts:

- The database rejects the values. These are the SQL state classes 22, 23 and 54.
- The error does not come from the database.

Without this limit, one incorrect commit would stop all edits of the dataset until a restart.

**Different servers.** The store compares each event that it reads with its queue. An event on a different branch only changes the number of the next event. If the event changes or deletes the branch of an unsaved commit, the store discards this commit. Without this test, the next save would move the branch away from the commit of the other server.

**The store cannot save a commit.** This occurs in these cases:

- The second reading finds a different content.
- A different server changed the same branch or deleted the dataset.
- Five attempts failed.

The store then discards this commit and all unsaved commits that start from it. The branch points to its last saved commit again, also for the parameter `asOf`.

**Stop.** At a normal stop, the store accepts no new requests and saves the queue. The limit is two minutes, with the setting `store.stop-timeout`. The container needs a longer limit for its own stop. This limit also applies if the database does not answer. All datasets use the time together. If the store stops earlier, the unsaved commits disappear, and the log names them.

Other servers see a commit only after the save.

Covers:
- `req~background-import~1`
- `req~interrupted-import~1`
- `req~confirm-saved~1`

Needs: impl, utest

### State of a Save
`dsn~saving-state~1`

Status: approved

`GET /{dataset}/version/commits/{id}/saving` tells if the database contains a commit:

| Member `state` | Meaning |
|---|---|
| `SAVED` | The database contains the commit and all commits before it |
| `SAVING` | The store has the request, but the database does not have the commit. This starts before the store reads the body. The member `problem` tells why the last attempt failed |
| `FAILED` | The commit does not exist any more. The member `problem` tells the reason |

With the parameter `wait`, the answer comes when the state is not `SAVING`, or after this number of seconds. The maximum is 60. Thus a program that needs saved data can also use the background.

The store keeps the last 1,000 failures in the memory. For an unknown commit, the status is 404. The NMM service has the same address. For an import, it uses the [exchange log](model-exchange.md#exchange-log). Thus it can tell `FAILED` after a restart, and `SAVED` only after the row has the result `DONE`. A commit of a temporary branch gives the status 400.

Each user with the right to read the dataset gets the state. Only the author gets the member `problem`.

Covers:
- `req~background-import~1`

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

### Search for the Common Commit
`dsn~merge-search~1`

Status: approved

Each commit gets a number in the memory of the store. A commit always has a larger number than its parents. The search for the newest common commits starts at the two versions and always continues with the largest number. It stops when all other commits are older than a result. Thus its time depends on the commits after the common commit, and not on the complete history.

The test if a version contains a commit uses the same numbers.

In a dataset with 40,000 commits, the calculation of a small merge needed 126 ms before and 0.1 ms with this search.

Covers:
- `req~merge~1`

Needs: impl, utest

### Choices for a Revert
`dsn~revert-choices~1`

Status: approved

A revert can contain the member `choices`. Each entry has the member `graph` and the member `keep`, and can have `subject` and `predicate`. The names are the same as in the list of the conflicts.

```json
{"branch": "main", "commit": "COMMIT", "choices": [
  {"graph": "GRAPH", "subject": "OBJECT", "predicate": "PROPERTY", "keep": "NOW"},
  {"graph": "GRAPH", "subject": "OTHER", "keep": "BEFORE"}]}
```

- `NOW` keeps the present data. `BEFORE` brings back the data from before the reverted commit, also over later changes.
- With `predicate`, an entry applies to one property. Without it, the entry applies to the complete object in this graph. With only `graph`, it applies to the complete graph.
- If the reverted commit or a later commit made or deleted the object, only an entry for the complete object is permitted. Otherwise, a part of an object could stay.
- The same rule applies to a graph. If there is a conflict in a graph that one side made or deleted, the client decides about the complete graph.
- Two entries for the same data are an error. The same applies to an entry for data that the reverted commit did not change.

The store first applies the entries. Then it calculates the [three-way merge](#three-way-merge) for all other data. If there are still conflicts, the answer has the status 409 and lists only these. Thus nothing happens without a decision. A conflict about a complete object has no `predicate`, and a conflict about a complete graph also has no `subject`. Thus a client can use each conflict as an entry. `choices` also operates with [`trial=true`](#calculation-without-a-commit).

Covers:
- `req~revert-choices~1`

Needs: impl, utest

### Reverted Commit
`dsn~revert-link~1`

Status: approved

A commit that a revert made has the member `reverts` with the identifier of the reverted commit. It is a part of the event, thus it never changes. The message of the commit does not control this connection, because a user can write each text there. The parameter `reverts` of `POST /{dataset}/version/commits` sets this member. The branch must contain this commit. The NMM service uses the parameter for its own [reverts](#revert-in-the-nmm-service) and rejects it from its clients.

`GET /{dataset}/version/reverts?branch=main&since=COMMIT` returns the commits whose changes do not apply any more in this version. Each entry contains the `commit` and the revert in the member `by`. A reverted commit gets no mark itself, because a different branch can still contain its changes.

The store reads the reverts among the [new commits](#commits-since-a-version) from new to old:

- This also finds a revert that came with a merge.
- A revert that is itself reverted has no effect.
- The revert of a merge also cancels all commits that this merge brought into the branch. Thus a revert among them has no effect any more, and the commit that it cancelled applies again.

Covers:
- `req~revert-link~1`

Needs: impl, utest

### Summary of the Changed Objects
`dsn~commit-summary~1`

Status: approved

The store counts the objects when it makes a commit. At this time, the changes and the two states are in memory. The result is the member `objects` of the commit:

```json
[{"graph": "cgmes:model:SSH:north:20260101T003000Z", "type": "http://iec.ch/TC57/CIM100#EnergyConsumer", "added": 0, "changed": 7, "deleted": 0}]
```

- An object is a subject in one graph. It is new if the commit adds its class there, and deleted if the commit deletes its class. All others are changed. After a change of its class, an object is also changed.
- The class of a changed object comes from the new state. If an object has no class or more than one, the member `type` is absent or contains the first name.
- With more than 100 entries, there is one entry for each graph, without `type`. With more than 200 graphs, there is no summary.
- The store does not know the purpose of a graph. Thus the information about working data also has entries, and a client can ignore them.
- The store does not read the content of [copied graphs](#graph-copies), thus these have no entry. A commit of an earlier version of the store also has none.
- The summary contains no values and no names of objects.

The summary is a part of the event in the database and of the commit in memory. Thus the history needs no more queries. The commits of a temporary branch also have a summary.

**Permissions:** the answer contains only the entries of graphs that the user can read. This applies to all interfaces that return a commit.

**Cost:** only the import is measured, on a busy computer. The other values are estimates.

| Operation | Cost |
|---|---|
| Commit of a form | Less than 1 ms |
| Import with one million statements | One more pass over the changes in memory, approximately 1 s with one thread. Several graphs use several threads |
| Memory and database | Approximately 200 bytes for a usual commit. The maximum is 200 entries |
| List of 100 commits | No access to the database. The answer usually becomes 20 KB to 50 KB larger |

Covers:
- `req~commit-summary~1`

Needs: impl, utest

### Revert in the NMM Service
`dsn~managed-revert~1`

Status: approved

`POST /{dataset}/version/revert` of the NMM service has the same body as in the store, but it rejects the member `ours`. The service also [merges the information](contexts.md#merge-of-the-information) about the models:

- **Only the reverted commit changed the data:** the data gets its earlier revision and its earlier exchanged model again. Thus a revert of an import also brings back the version of the model before it.
- **Later commits also changed the data:** the data gets a new revision. If both sides changed the same property of the header, the present value stays. This is not a conflict, because a header describes the present data. The response header `Cimnemom-Kept-Headers` contains the number of these models.
- **The reverted commit changed only the header, and a later commit deleted the data or made it:** there is no data to decide about. The present state stays, and the response header also counts this model.
- **One side made or deleted the complete data, and the other side changed it:** this is a conflict of the graph with the objects. An entry in `choices` with only this graph decides. It also applies to the information about the data. An entry with the name of the information is an error.

With `trial=true`, the answer contains the changes as RDF Patch, the newest commit as the `ETag`, and `Cimnemom-Kept-Headers`. If there is no change, the patch is empty. The changes of the information are not final, because the new commit does not have an identifier.

**Permissions:** the user needs the permission for each changed object, also in a trial. If the reverted commit contains data that the user cannot read or cannot change, the service rejects the complete revert with the status 403. For this, it examines all opposite changes of the commit. Thus the rule also applies if later commits cancelled that part, or if a choice keeps it. A partial revert would look like a complete one.

If a revert changes the header of a model that stays, the user needs the permission for all operations on its data. The same rule applies to each other change of a header.

For a trial, the service does not examine if the branch is [protected](login.md#protected-branches). Thus a modeler sees the preview, and then puts the revert into a different branch.

**Start of a study:** the service rejects a revert that deletes the graph `cgmes:study`, with the status 400. Without this graph, nobody knows the origin of the data. The user can delete the study.

**After a revert of an import,** the history still contains the model. Thus a second import of the same file has no effect. To get the data again, a client reverts the revert.

All other rules are the same as for each [change](model-exchange.md#changes-with-correct-information): mandatory rule sets, projects in operation, author and `If-Match`.

Covers:
- `req~revert~1`
- `req~revert-preview~1`
- `req~revert-choices~1`

Needs: impl, utest

### Calculation without a Commit
`dsn~trial~3`

Status: approved

With the parameter `trial=true`, the store calculates the changes of a request but makes no commit. The response contains the changes, the newest commit as the `ETag`, and the message. A client can add its own changes and send all of them with `If-Match`. The parameter must be in the address, and not in a form. A trial does not wait for other changes of the dataset, because `If-Match` finds a newer commit later. It waits only in these cases:

- The server does not know the branch or the expected commit.
- A different server moved the source of a merge. `If-Match` protects only the branch that gets the merge.

For a merge, the member `ours` contains the first characters of graph names. If the two sides changed such a graph, the store keeps the graph of the branch and reports no conflict. The client must merge this graph. The response header `SPARQL-VC-Kept` names these graphs. It is missing if the list has more than 4000 characters. The response also contains the common commits, and the parameter `merged` of the commit contains the second parent.

Covers:
- `req~standalone-store~1`
- `req~merge~1`

Needs: impl, utest

### Origin of a Commit
`dsn~commit-origin~1`

Status: approved

`GET /{dataset}/version/commits/{id}/origin` tells for which branch somebody made a commit. The member `branch` contains the first branch that had the commit in its own line of commits. This line follows the first parent of each commit. A branch can get the same commit later: it starts from the commit, or a merge only moves it. The member is missing if no branch has the commit in its line.

If somebody deletes a branch, the store does not know its line any more. Then the next branch with the commit applies.

Covers:
- `req~standalone-store~1`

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
`dsn~version-interface~9`

Status: approved

`commits/{id}/keep` [keeps a commit](#kept-commits). The paths below `/{dataset}/version` are `refs`, `branches`, `tags`, `commits`, `reverts`, `copies`, `history`, `contains`, `operations`, `merge` and `revert`. With the parameter `since`, `commits` returns the [new commits](#commits-since-a-version). `reverts` returns the [reverted commits](#reverted-commit). `branches/{name}/commits/{id}` permits only the [deletion of steps](#deletion-of-steps). `revert` accepts [choices](#choices-for-a-revert). `history` can select the commits that changed one of the graphs in the parameter `graph`. `contains` tells if the history of the selected version contains the commit in the parameter `id`. With `anyBranch=true`, it examines the histories of all branches together, but not of the temporary branches. Thus a client needs only one request. `commits/{id}/changes` returns the changes as RDF Patch. `commits/{id}/graphs` returns the names and the sizes of the graphs. A client can send RDF Patch to `commits` to make a commit, also with [short names](#names-in-a-patch). The NMM service uses `copies` to [copy graphs](#graph-copies). It uses `operations` to [save a change only one time](#named-operations). With the parameters `shapes`, `graph` and `disable`, the store validates the new state first.

Covers:
- `req~branches~1`
- `req~merge~1`
- `req~merge-conflict~2`
- `req~revert~1`
- `req~history~1`

Needs: impl, utest

### Names in a Patch
`dsn~patch-names~1`

Status: approved

A client can send RDF Patch with short names. A row `PA` defines a prefix, and the service completes the names in the rows after it. This patch adds a statement about `http://example.org/line1`:

```
PA "e" <http://example.org/> .
A e:line1 e:length 5 e:grid .
```

- A later row `PA` replaces the prefix, and a row `PD` deletes it. The service does not store the prefixes.
- If no row before a name defines its prefix, the status is 400 with the code `invalid`. The message contains the line and the prefix. The dataset does not change.
- A row `PA` with a graph describes a prefix of this graph only. The names of a row come before its graph, thus their meaning is not clear. If the patch then uses this prefix in a name, the status is also 400.
- A blank node keeps its complete label. `_:abc` and `<_:abc>` are the same node.
- A row must contain RDF terms only. A variable, or the word `ANY`, is an error.

The class `PatchTexts` reads all patches: in the store, in the NMM service and in the PowSyBl module. The reader of Jena 6.4 is [not usable](../jena-workarounds.md), because it does not complete the names. It makes the name `<a>` from `a:line1` and from `a:line2`. It also ignores the first character of a label, thus `_:abc` and `_:zbc` become one node.

The services write only complete names, and the web interface sends no patches. The [binary format](model-exchange.md#transfer-of-changes) contains no rows with prefixes. Jelly divides each name into two parts, and its reader puts them together correctly. For the two formats, the [length of the names](operation.md#growth-of-names) has a limit.

Covers:
- `req~patch-names~1`

Needs: impl, utest

### Named Operations
`dsn~named-operations~1`

Status: approved

A client can stop between a commit and its answer. It can also continue after a long pause, although a different client replaced it. A named operation solves the two problems. The store does not know the purpose of an operation.

The table `operation` of the store contains one row for each name of a dataset and each name of an operation. It contains the number of the newest attempt, and the commit or nothing. The dataset does not need to exist. Thus a client can also stop an old attempt that did not make its dataset yet.

| Request | Effect |
|---|---|
| `PUT /{dataset}/version/operations/{name}` with `{"attempt": 3}` | Open the operation for this attempt. The answer contains the member `commit` if an attempt made it. If the table contains a newer attempt, the status is 409 with the code `old_attempt`. |
| `GET /{dataset}/version/operations/{name}` | The member `madeDataset` tells if this operation made the dataset that has this name now. After a deletion, a new dataset with the same name is a different one. |
| `POST` for `commits`, `copies` or `merge` with the header `SPARQL-VC-Operation: NAME;attempt=3` | Make the commit, and write it into the row |
| `PUT /datasets/{name}` with the same header | Make the dataset, and write its internal number into the row. If this operation made the present dataset before, the request changes nothing and is successful. |

A request with the header changes the row as its last action, in the same transaction as the event. It does this only if the row has the same attempt and no commit. If not, the transaction makes no change, and the status is 409 with the code `old_attempt`. The database locks the row. Thus exactly one of these cases applies:

- The commit comes first. The newer attempt then finds it when it opens the operation.
- The newer attempt comes first. The store then rejects the commit of the older one.

To open an operation, the store uses only this table. It does not wait for a different change of the dataset, for example a large import.

**No answer:** a client that gets no answer opens the operation again with the same attempt. If there is no commit, it can send its change again. The first request can still be in progress, but the store accepts only one of the two.

**No change:** a merge without a change makes no commit. The row then stays without a commit.

**Temporary branches:** the header is an error for a change in a temporary branch, and for a commit beside a branch. A [mandatory rule set](validation.md#validation-before-an-action) needs a commit beside the branch before the branch moves. Then only the move has the header.

**Permanent commits:** the store answers a request with an operation only after the database contains the commit and all commits before it. Thus such a request waits for the [saves in the background](#save-in-the-background), and it cannot have the parameter `save=background`.

The row stays if somebody deletes the commit or the dataset. If not, an old attempt could make the dataset again. The store deletes a row one year after its last change. A client must never use a name for a second purpose. The NMM service sends the header to the store, but it rejects the header from other clients.

Covers:
- `req~named-operation~1`

Needs: impl, utest

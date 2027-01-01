# 33. Save imports in the background

Date: 2026-12-28

## Status

Accepted. The project owner asked for this on 2026-12-28: the service must do the save in the background, as in a system with eventual consistency. The agent selected the option and the rules.

## Context

An import answers only after the database contains all data. The store calculates and saves under the lock of the dataset. Thus all edits of this dataset wait, and the next import also waits. The [target](../studies/size-and-scenario-servers.md#targets-of-the-project-owner) for 35 grids with 24 hours is less than 2 minutes.

The database must contain the encoded graphs, and the store reads them again to compare them. For 35 grids, this second reading needs approximately 30 s to 45 s. We want to keep it.

A loss is different for the two types of changes. The sender still has the files of an import. But nobody has a copy of an edit. The project owner thus knows this limit: only data that a user can send again can use the background. See `req~background-import~1` and `req~confirm-saved~1`.

## Options

1. **Save first, as today.** Only the reading and the calculation become parallel. No new state is necessary, and a client knows the result from one answer. The disadvantage is that each user waits for the second reading and for the database.
2. **A job.** The service answers immediately and does everything later. Users see the data only after the save. No reader ever sees data that can disappear. The disadvantages are that nobody sees the data sooner, and that each client must ask for the result.
3. **Readable first, then saved.** The commit is visible in the memory, and a queue saves it. Users can read the data sooner, and the import of the next grid can start. The disadvantage is a new state: a visible commit can disappear after a crash.
4. **Save the files first.** The service writes the received archive into the database, and then does option 3. After a crash, it repeats the import itself. The disadvantages are approximately 1 GB more data for 35 grids before the first answer, and new code to repeat, limit and delete the files. The planned [archive](../studies/delivery-archive.md) keeps the original files for deliveries.

For the edits after an unsaved import, there are two more options:

- **A. The edit waits** until the queue is empty. Then the present code operates without a change. The disadvantage is a wait of some seconds.
- **B. The edit goes into the queue** and its answer waits for the save. Other users then see an edit that can disappear. The store must also discard edits together with an import.

## Decision

We use option 3 for imports, and option A for all other changes.

- The client selects the background with a parameter. The default is option 1, thus existing programs keep their answer. The web interface uses the background.
- Only an import in the background can start from an unsaved commit. All commits, branches and tags of users start from saved commits.
- One transaction saves one commit. The queue has one sequence for each dataset, because a commit needs its parents. The encoding of the graphs is parallel.
- The exchange log and the register contain the import before the store gets the commit. Thus the service can name a lost import after a crash and delete its entries. An entry in the memory only would need a second form of the register, and code to make the entries again after a restart.
- The copy of data into a new dataset does not use the background. It only writes references, and needed 3 s to 6 s for 35 grids.

## Consequences

- The database never contains a part of a commit. The rules for the backup do not change: a backup contains saved commits only.
- A crash of the store deletes each unsaved import, also if many users already read it. The time for this is short if the database operates. If the database does not answer, it can be long, and the page shows this.
- A user can see a result that the restart then deletes. Thus an export and a calculation wait for the save. The result of a query does not wait.
- During a large import, an edit into a usual branch can wait, for a maximum of one minute. Edits in a temporary branch do not wait. Today, both wait for the lock.
- The unsaved commits need memory. The store limits them, and then the next import waits.
- Other servers see the data later than the server with the import. We already recommend only [one active server](../arc42/07-deployment.md#one-active-container).
- The containers need more time for a normal stop.
- We add option 4 only if a user loses imports in practice.

# Design: Archive of Delivered Grid Models

The requirements are in [delivery-archive.md](../requirements/delivery-archive.md). This is the first part of the step D1 of the [concept](../studies/delivery-archive.md#steps). It has no page in the web interface.

The archives are in the package `delivery` of the NMM service, and in tables of its database. No table refers to a dataset, and no graph of a file comes into the memory. Without a PostgreSQL database, each request gets the status 503.

### Imports and their Status
`dsn~archive-runs~1`

Status: approved

An administrator makes an archive. It has the list of the profiles that a complete set needs, and the longest period of a set.

One import is one row in the table `delivery_run`:

| Status | Meaning |
|---|---|
| `OPEN` | The client can send more files, also with some requests at the same time |
| `COMPLETE` | The client told the end. The import has its sets |
| `FAILED` | The import stopped. It has no sets, but the files that arrived completely stay |

Only the end of an import makes its sets. Thus an import that stopped never looks complete. A client can tell the number of its files at the end. If the archive has a different number, the import stays open. Each file and the end can come again after an error of the connection, without a second effect.

If no file came for the time in the setting `nmm.archive.run-timeout`, the next start of an import closes the old one as `FAILED`.

The row of the archive is the lock between servers. A new file only prevents a deletion. The ends of imports wait for each other. Two equal imports thus have two rows, but share their files and their sets.

Covers:
- `req~archive-import~1`

Needs: impl, utest

### Upload
`dsn~archive-upload~1`

Status: approved

The thread of the request decompresses the ZIP archive, calculates the hashes and reads the header. It divides each file into blocks of 4 MB. Other threads compress the blocks and write them into the database, for all uploads together. The next file starts before the previous one is complete.

- **Memory:** each upload has one block that it reads. The [setting](../server-settings.md#delivery-archives) `nmm.archive.memory` limits the blocks and dictionaries that wait or that a thread compresses. If there is no more memory, the upload waits, and the network then slows down the client.
- **Transactions:** each block is a short transaction. The file has no hash until all blocks are there. Then one transaction gives it the hash and puts it into the import. An error deletes the blocks. After a stop of the service, the end of the import deletes them.
- **Known files:** if the archive has a file with the same identifier, the thread compares the hashes of the blocks. A file that is equal needs no compression.

A ZIP archive can contain one level of ZIP archives. The service examines that the table at the end of each archive exists. A lost connection can cut an archive between two files. Without this examination, it would look complete. An incorrect outer archive is an error. An incorrect inner archive only becomes an entry `DAMAGED` of the import. All other files that are not CIMXML get the result `IGNORED`.

The limits for the size, the number and the levels protect the server from a ZIP bomb. They also count bytes that nobody reads. A path in an archive is only a text for a message.

Covers:
- `req~archive-import~1`

Needs: impl, utest

### Storage with a Base
`dsn~archive-contents~1`

Status: approved

The database contains the bytes of each different file one time for each archive. Zstandard compresses each block alone with level 9. Many files are almost equal to an earlier file of the same authority and profile. Thus the dictionary of a block contains three blocks of this earlier file, its base: the same place, and one block before and after it.

- The first file of an authority and a profile is a base. The next files use it.
- A base has no base. Thus a block needs a maximum of two steps, and an error in one file has no effect on a long chain.
- A new base starts after the time in `nmm.archive.base-age`. It also starts if the last file with the old base needed more than half of the space of a complete file.
- If the first files arrive at the same time, the others wait for the base.

Each stored block contains a checksum. The database also has the SHA-256 hash of each file and of each block.

The same identifier with other bytes is a conflict. The archive keeps the two files and marks the later one with `CONFLICT`. If the header is not readable or the end of the document is missing, the file has the status `UNREADABLE`. It does not use the identifier, thus the correct file can arrive later.

Rationale: With a larger block, the compression of level 9 finds much less in the dictionary, and it needs more memory.

Covers:
- `req~archive-original-files~1`

Needs: impl, utest

### Headers
`dsn~archive-headers~1`

Status: approved

An own reader gets the header while the file arrives. It knows the [forms](model-exchange.md) `md:FullModel`, `dm:DifferenceModel`, `dcat:Dataset` and `dcatcim:DifferenceSet`. It needs no schema and makes no graph. For a full model, it stops after the header. In a difference model, the header can continue after the differences, thus the reader skips them.

The table `delivered_model` contains the important values as columns, and all statements of the header as JSON. A time without a zone is in UTC. The setting `nmm.archive.profiles.NAME` gives the short names of the profiles, because an archive has no schemas. An unknown profile gets the last word of its IRI as its name. If a file has more than one profile, the first name in the alphabet is the main one.

The reader rejects a document type, and thus external entities. The setting `nmm.archive.max-header-size` limits the header and each text that the parser collects.

Covers:
- `req~archive-original-files~1`
- `req~archive-sets~1`

Needs: impl, utest

### Sets of an Import
`dsn~archive-sets~1`

Status: approved

At the end of an import, the service makes the sets for each authority. A set starts at each time for which the import has a model.

**Structural profiles** do not start a set, for example EQ and the boundaries. The setting `nmm.archive.structural-profiles` contains them. Their models come into a set only if a header names them.

- **Models of a set:** for each other profile, the model that applies at this time. A model applies until its end in the header. Without an end, it applies for the smallest distance between two times of this profile in the import. If the import has only one time for a profile, the model applies to all later times. Thus a missing hour never gets the data of the hour before.
- **End of a set:** the start of the next one, the end in a header, or the smallest distance between two sets. It is never later than the longest period of the archive.
- **Two versions in one import:** the model with the newest creation time applies.
- **Dependencies:** the service follows `DependentOn`, and the chain of `Supersedes` for a difference model. It never guesses a dependency from a time. A difference model without an authority, a profile or a time gets these values from its base.

| Status | Reason |
|---|---|
| `COMPLETE` | All profiles of the archive and all dependencies are there |
| `INCOMPLETE` | A dependency or a profile is missing. The set names it |
| `CONFLICT` | The headers need two versions of the same data, a chain of differences has no full model, or an identifier has files with different content |

A model can arrive later. Each end of an import thus examines the incomplete sets that wait for its identifiers. A complete set never changes. Only the deletion of its last import deletes it.

If a file belongs to no set, its entry in the import tells this.

Covers:
- `req~archive-sets~1`

Needs: impl, utest

### Newest Set for each Time
`dsn~archive-newest~1`

Status: approved

At one time, the complete set with the newest creation time applies. If two of them have the same creation time, the one that became complete later applies. The creation time of a set is the newest one of the models in its import. A dependency has no effect on it, because it can arrive much later. A creation time in the future counts as the time of arrival.

The service calculates this for each answer, thus it needs no update after a deletion.

Covers:
- `req~archive-newest-set~1`

Needs: impl, utest

### Overview of a Period
`dsn~archive-overview~1`

Status: approved

The overview has one row for each authority, also if the authority has no set in the period. The member `states` has one character for each step:

| Character | Meaning |
|---|---|
| `C` | The newest set is complete and applies |
| `O` | An older set applies, because the newest one is not usable |
| `P` | Some part of the step has no set |
| `I` | There is no complete set. The newest one is incomplete |
| `X` | There is no complete set. The newest one has a conflict |
| `-` | There is no set |

If a step contains more than one start of a set, it shows the worst state. The members `sets` and `versions` contain the set that applies and the number of sets, for the first time in the step. The service reads the sets of one authority after the other.

Covers:
- `req~archive-contents-list~1`
- `req~archive-newest-set~1`

Needs: impl, utest

### Lists of Imports and Sets
`dsn~archive-lists~1`

Status: approved

The list of imports is from new to old. Each entry has the number of files with each result, and the number of sets with each status. It also has the size, the first time and the last time. A single import also contains its files.

The sets of a period contain their models, the imports that delivered them, and all missing data. The member `chosen` has the numbers of the models that apply at this time. All other models are there because a header names them. For example, a TP for a complete hour can name an SSH of an earlier quarter hour. The member `isApplied` tells if the set applies at its first time in the period, and `isOlder` if a newer set is not usable. For a model, `isLate` tells that the file arrived after the start of its time.

If a period has more sets than the setting `nmm.archive.max-sets` permits, the answer is an error. It is never a part of the list without a message.

Covers:
- `req~archive-contents-list~1`

Needs: impl, utest

### Download
`dsn~archive-download~1`

Status: approved

The service decompresses one block after the other and compares its checksum. The answer has the original length, the SHA-256 hash as `ETag`, and the name of the file in its first import. The name contains only safe characters. The first block is ready before the service sends the headers. Thus most errors still get a correct status.

Covers:
- `req~archive-original-files~1`

Needs: impl, utest

### Deletion of an Import
`dsn~archive-deletion~1`

Status: approved

The service deletes the sets of the import, except those that a different import also has. Then it deletes each model that no import, no set and no difference model needs, and at the end the bytes that no model needs. The bytes of a base stay while a different file needs them, but nobody can get this file any more.

A deletion can solve a conflict. Thus a set with the status `CONFLICT` does not protect a model, and the service examines such sets again.

An upload can start to use bytes as a base during their deletion. Then the deletion gets the status 503 and deletes nothing. The client can send it again.

An administrator can delete an archive only if it contains no import.

Covers:
- `req~archive-deletion~1`

Needs: impl, utest

### Permissions of an Archive
`dsn~archive-permissions~1`

Status: approved

A [permission](login.md#permissions-for-datasets) can name an archive in place of a dataset, with the form `archive:NAME`. No dataset can have such a name. A star applies to all datasets and to all archives. The authority and the profile have the same meaning as in a dataset. EQBD and TPBD have the permissions of EQ and TP, and CD those of EQ.

| Request | Right | Operation on the data |
|---|---|---|
| Read a list or a file | Read | Read |
| Upload, end of an import | Edit | Create, for each file |
| Delete an import | Approve | Delete, for all of its files |
| Make, change or delete an archive | Configure | None |

- If a user has no permission for an archive, it does not exist for this user.
- An answer omits files that the user cannot read, and does not count them. If a set contains such a file, the member `isLimited` is true, and the missing identifiers and the reason are absent.
- A file without a readable authority or profile needs a permission for all data. The user who sent it also sees its name and the problem.
- An upload with a file without the permission gets the status 403. The files before it stay in the import.

The [security log](security-log.md) contains the deletions, the changes of an archive, and the refused requests.

Covers:
- `req~archive-permissions~1`

Needs: impl, utest

### HTTP Interface of the Archives
`dsn~archive-interface~1`

Status: approved

| Request | Function |
|---|---|
| `GET /delivery-archives` | List the archives |
| `PUT /delivery-archives/{archive}` | Make or change an archive: `{"profiles":["EQ","SSH","TP"],"longestSet":"PT1H"}` |
| `DELETE /delivery-archives/{archive}` | Delete an empty archive |
| `POST /delivery-archives/{archive}/runs` | Without a body: start an import. With a ZIP archive or a CIMXML file: do the complete import. The parameter `process` is a text of the client. |
| `POST .../runs/{run}/files` | Send files to an open import. `mas` is the authority for files without one, and `name` is the name of a single file. |
| `POST .../runs/{run}/end` | End the import. `files` is the number of CIMXML files that the client sent. |
| `GET .../runs`, `GET .../runs/{run}` | List the imports, with `before` and `limit`. Get one import with its files. |
| `DELETE .../runs/{run}` | Delete an import. The answer tells what the service deleted. |
| `GET .../sets?from=&to=` | The sets of a period. `authority` selects one authority. |
| `GET .../overview?from=&to=` | The overview. `step` is the length of one step, and its default is `PT1H`. |
| `GET .../models/{model}/file` | Get an original file |

The upload answers with one result for each file: `NEW`, `KNOWN`, `CONFLICT`, `UNREADABLE`, `DAMAGED` or `IGNORED`. No dataset can have the name `delivery-archives`.

Covers:
- `req~archive-import~1`
- `req~archive-contents-list~1`

Needs: impl, utest

### Measurements of the Archives
`dsn~archive-metrics~1`

Status: approved

The service counts the files with each result (`cimnemom.archive.files`), their size without compression (`cimnemom.archive.received`), and the size of the new files in the database (`cimnemom.archive.stored`). The other [measurements](operation.md#health-and-measurements) are the same as before.

Covers:
- `req~archive-import~1`

Needs: impl, utest

### Limits of the Archives
`dsn~archive-limits~1`

Status: approved

All [limits](../server-settings.md#delivery-archives) are settings. The number of threads comes from the processors, and the memory comes from the Java memory. The size of a block has no setting, because it is a part of the format of the data. The database contains it for each file.

Covers:
- `req~archive-import~1`

Needs: impl, utest

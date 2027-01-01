# Design: Model Exchange

The requirements are in [model-exchange.md](../requirements/model-exchange.md). OpenCGMES reads and writes the files.
The code is in the module `nmm`. The decisions are in [ADR 10](../adr/0010-use-logical-names-for-graphs.md) and [ADR 13](../adr/0013-separate-working-data-from-exchanged-models.md).
The selection of the data for a request is in [contexts.md](contexts.md).

### Two Forms of the Header
`dsn~header-forms~1`

Status: approved

The service keeps the header in its original form and does not convert it. The type `CimHeaderForm` of OpenCGMES contains the words of the two forms for the same facts:

| Fact | IEC 61970-552 | ENTSO-E metadata |
|---|---|---|
| Full model | `md:FullModel` | `dcat:Dataset` |
| Difference model | `dm:DifferenceModel` | `dcatcim:DifferenceSet` |
| Profile | `md:Model.profile` | `dcterms:conformsTo` |
| Previous version | `md:Model.Supersedes` | `dcat:previousVersion` |
| Creation time | `md:Model.created` | `prov:generatedAtTime` |
| Version | `md:Model.version` | `dcat:version` |
| Authority | `md:Model.modelingAuthoritySet` | `dcat:isVersionOf` |
| Scenario time | `md:Model.scenarioTime` | `dcat:startDate` and `dcat:endDate` |
| Dependency | `md:Model.DependentOn` | `dcterms:requires` |

The times of a `dcat:Dataset` get the datatypes of the official SHACL rules: `xsd:dateTimeStamp`, and `xsd:dateTime` for `dcterms:issued`. Apache Jena does not compare a value of the first datatype with a value of the second. A query can convert it with `xsd:dateTime(str(?time))`.

Covers:
- `req~header-forms~1`
- `req~datatypes~2`

Needs: impl, utest

### CIMXML Reader
`dsn~cimxml-reader~5`

Status: approved

The [schemas of the dataset](schemas.md) give the datatypes. A property that the schemas do not contain stays as text, and the log contains a warning. The service converts the profile and the authority in the header to `xsd:anyURI` literals, because the official SHACL rules need this datatype. A `dcat:Dataset` can refer only to vocabularies, or use a different IRI than the publication of its profile. Then the service finds the datatype of each property in all schemas of the dataset. An identifier can be a different text than a UUID, but it must start with an underscore. The service stores `_x` as `urn:uuid:x`.

Covers:
- `req~datatypes~2`

Needs: impl, utest

### Names of Graphs
`dsn~logical-graph-names~6`

Status: approved

The key of working data contains the short name of the [schema](schemas.md), the authority and the scenario time. The names of the stored graphs contain this key:

| Stored graph | Content |
|---|---|
| `cgmes:model:EQ:belgovia.bo_CGMES:20220616T233000Z` | The objects |
| `cgmes:model-info:EQ:belgovia.bo_CGMES:20220616T233000Z` | The [information](contexts.md#working-data) about the data |
| `cgmes:schema:EQ` | The schema of the profile |
| `cgmes:shapes:NAME` | A [set of shapes](web-interface-validation.md#sets-of-shapes-on-the-rules-page) |
| `cgmes:names:GIS:belgovia.bo_CGMES` | The [names in a different system](external-names.md) |
| `cgmes:profile-choices` | The [choices for the profiles](studies.md#choices-for-the-profiles) |
| `cgmes:study` | The origin of a [study](studies.md) |
| `cgmes:workflows` | The definitions of the [workflows](workflows.md#definitions-of-workflows) |

A boundary has the starts `cgmes:boundary:` and `cgmes:boundary-info:`. Common data has the starts `cgmes:common:` and `cgmes:common-info:`. In a [context](contexts.md), the short names apply:

| Name in a context | Content |
|---|---|
| `cgmes:model:EQ` | The objects of all selected grids |
| `cgmes:header:EQ` | The headers of their exchanged models |
| `cgmes:boundary:EQ`, `cgmes:boundary-header:EQ` | The selected boundaries |
| `cgmes:common:EQ`, `cgmes:common-header:EQ` | The common data of all grids |
| `cgmes:context` | The [report](contexts.md#report) about the selection |

Data that changed after its last exchange has no header in the context.

The names are absolute IRIs with the scheme `cgmes`. The authority is its IRI without the scheme, and `_` replaces special characters. If two authorities get the same name, the import returns an error. The time is in UTC. Data without a scenario time has a name without a time. In [master data](master-data.md#names-and-information-in-master-data), all names are without a time.

If a file contains more than one profile, the first short name in the alphabet applies. For CGMES, this is EQ for a file with EQ, OP and SC. An `md:FullModel` needs a schema for each of its profiles. A `dcat:Dataset` needs a schema for one of them, because it can also refer to other specifications.

The parameter `kind` tells the purpose of a model: `grid`, `boundary` or `common`. It applies to all files of the request. Without it, the header decides. A `dcat:Dataset` is a boundary if it has the keyword `BD`, and common data if it has the keyword `CD`. If it refers only to vocabularies, a boundary and common data use EQ, and other data uses the short name in its keyword. An `md:FullModel` is a boundary if the short name of its profile ends with BD. The names then contain the part before BD, for example EQ for EQBD. All other models are grids. The content does not decide, because a grid can repeat boundary points and common data.

The boundaries of CGMES 3.0 and 2.4.15 can contain common data. The service does not divide them, thus an export contains the same statements as the original file.

Covers:
- `req~graph-names~1`
- `req~boundary-graph-names~2`
- `req~one-boundary-graph~1`
- `req~working-data~1`

Needs: impl, utest

### Import of a Full Model
`dsn~full-model-import~5`

Status: approved

The model replaces the content of its working data. The commit contains only the difference. If the header contains no authority, the parameter `mas` supplies it. The service does not write this value into the received header.

Covers:
- `req~import-full~2`

Needs: impl, utest

### Import of a Difference Model
`dsn~difference-model-import~10`

Status: approved

The service finds the superseded model in the same request or in the register, and reads its content from its commit. All reverse differences and preconditions must be in this content, and no forward difference can be in it. The new version gets the IRI of the difference model, which must be different from the IRI of the old model. If the difference model has no authority, no profile, no scenario time or no dependencies, the value of the old header stays. Without a profile, the property alone gives the datatype of a value. For a `dcatcim:DifferenceSet`, this also applies to the keyword, the publisher and the area.

A difference model can replace the data of a branch only if it starts from this data or from a later version. Thus the service follows the previous versions of the two models. If they only have an earlier version in common, the import is an error, and the text describes the solution. The user makes a branch at the commit of the earlier version, imports the difference model there, and merges. The merge combines the changes and shows the conflicts. The same applies to two difference models in one request. A full model always replaces the data, because it is complete.

**Changes of users.** The start of the calculation is the content of the earlier version as the service imported it. Thus later changes of a user in this data [do not apply any more](#commits-of-an-import). This is not an error.

**After a merge of two sources**, the data contains the changes of both. The next difference model starts from the data of only one source. With its import, the changes of the other source would disappear. Thus it is also an error. The service finds the import of the other source in the history of the branch. Neither the last import nor the start of the difference model contains it. If it is newer than the last import, it is the import of a different source only if it came with a merge. Otherwise, a user cancelled it. A merge that a user cancelled also does not count. The service examines this only if the data changed after the last import. The next full model replaces all data and ends this condition.

In a [series](studies.md#archive-of-a-study), the base of a difference model is other working data, for example the data of an earlier hour. The base and the difference then give the complete content. If the version number is higher than the number of the last imported model, such a model replaces the data as a full model does. With the same number or without a number, the two models can come from two sources. The rules above then apply.

The header names only one earlier version. Thus the service cannot know if the difference also contains the changes of the versions between. In this case, the sender can make a [difference from the version](#receivers-of-exports) that the receiver has.

The answer contains the commit for the branch in the member `start`. There are two conditions for this member:

- The history of the branch contains the commit. If not, a merge also adds the other changes of a different branch.
- At this commit, the working data is the start of each difference model of the request. If not, a part of the request has no effect. The text then recommends to send each file separately.

If the branch already contained the difference model, for example after such a merge, the same file has no effect. A model whose commit disappeared with a temporary branch cannot be the start of a difference model, because nobody knows its content.

Covers:
- `req~import-difference~2`
- `req~difference-fits~2`
- `req~difference-keeps-changes~1`
- `req~combine-differences~2`

Needs: impl, utest

### Commits of an Import
`dsn~model-import~6`

Status: approved

An archive can contain more than one version of the same working data. The newest version goes to the branch. Each older version gets a [commit beside the branch](versions.md#commits-of-a-client), and only the register refers to it. The same applies to a model that is older than the working data on the branch, or older than an export from this branch. The superseded models in the headers give the sequence, also through other models. For two models without such a connection, the version numbers decide, and then the times of the creation. If these are also equal, the later file is the newest. The sequence of the files has no other effect. In master data, there is a [different sequence](master-data.md#sequence-of-the-versions-in-master-data), and exports do not decide.

The service changes the dependencies in the header into links with commits. It writes the commits beside the branch first, then the commit on the branch, and then the register. If it stops before the last step, the received header in the commit contains the necessary data.

**An import overrides.** The new data applies, also if it does not contain the changes that a person made in the data before it. This is the case for full models and for difference models, for the same time and for a later time. After the import, the data is the same as if no person had changed it. The history keeps the changes. Only the changes of a different source [do not disappear](#import-of-a-difference-model). The service does not compare such data with the changes and does not tell the user about them. A user prepares changes in a branch or in a [project](projects.md#transfer-of-changes), and the imports go into the parent. In a branch without a project, a change stays at the time of the data that the user changed. In [master data](master-data.md#names-and-information-in-master-data), there is only one graph without a time, thus this case does not occur.

Covers:
- `req~import-overrides~2`
- `req~late-import~1`
- `req~import-archive~2`
- `req~links~1`

Needs: impl, utest

### Register of the Exchanged Models
`dsn~model-register~4`

Status: approved

The table `model` of the NMM service has one row for each exchanged model. A row contains the identifier, the name of the working data, the commit, the version, the time and the header. A row never changes, with one exception: in a study, an import replaces an entry with the type [`SOURCE`](studies.md#versions-that-only-the-source-has). Two exports cannot have the same version of the same working data.

If a client imports a known identifier, the service compares the header and the content with the register. A rejected import does not add its models, thus a corrected file can keep its identifier. It ignores the datatypes in the header, because a new schema can change them. It also ignores the previous version, because a [difference](#export-of-a-difference-model) can start from any earlier version. If they are different, the import is an error. If the history of the branch contains the model, the import has no effect. Otherwise, the model follows the same rules as a new model, and the branch gets its registered content.

Covers:
- `req~model-register~1`
- `req~same-iri~2`
- `req~database~1`

Needs: impl, utest

### CIMXML Writer
`dsn~cimxml-writer~5`

Status: approved

The service writes the header first and sorts the content. The writer uses `rdf:ID` or `rdf:about` as the schema specifies. If the header contains no profile with a schema, it always uses `rdf:about`. References to other models use `urn:uuid:`. If CIMXML cannot contain a statement, the service returns an error and no file. Examples are an object without a class, and a language tag in a document with an `md:FullModel`. A full model can contain a blank node with a class if exactly one object refers to it, for example for an address. A difference model cannot contain a blank node.

Covers:
- `req~export-full~2`
- `req~round-trip~1`

Needs: impl, utest

### Identifiers of an Export
`dsn~model-export~8`

Status: approved

If the register contains a model with the same commit and the same dependencies, the export uses this model again. A [different version of a boundary or of common data](contexts.md#versions-of-boundaries-and-common-data) makes no new model, also if this export makes a new header for the boundary. Thus a model that did not change keeps its identifier and its header after a new boundary. Otherwise, the service makes a new header:

- The identifier is a new `urn:uuid` IRI. The `dcterms:identifier` of a dataset agrees with it.
- The version is one higher than the highest version in the register. For a version such as 1.0.0, the last number increases. Without an earlier version, it is 1 or 1.0.0. If the version exists, the number increases again.
- The previous version is the model with the highest version. In master data, it is the [last exchanged model of the branch](master-data.md#export-from-master-data).
- A model does not count if its commit was in a temporary branch that disappeared. A difference model of a [series](studies.md#archive-of-a-study) also does not count, because a receiver of usual exports does not know it. But its version number counts. A receiver that got only the series names what it has, with the parameter `base` or `exchange`.
- The dependencies are the models of the used data in this context. For a boundary and common data, these are the versions in the context, and not the version that the received header names. An export of a period can contain more than one version. Then the start of the data selects it, also if the archive contains the version that the received header names. The same rule applies to a valid boundary that takes the place of an unknown model. Thus an export of a period and an export of one time find the same model. A model never names an internal model, unless it is internal itself.
- In a study, data without a time gets [the start of the period](studies.md#archive-of-a-study). In master data, the scenario time is [the time of the content, or the time from the user](master-data.md#export-from-master-data).
- All other properties come from the information about the working data.

If the client selects only one graph and its new model depends on other new models, the export also contains them. The receiver does not know them.

Covers:
- `req~model-identity~1`
- `req~same-export~1`
- `req~export-full~2`

Needs: impl, utest

### Export of a Difference Model
`dsn~difference-model-export~7`

Status: approved

The service compares the content of the exported model with the content of the model that it supersedes. If the register does not contain this model, or if its commit disappeared with a temporary branch, the export contains a full model.

A difference model cannot contain each change. The export then contains the full model. The service decides this before it adds the model to the register. There are two usual causes:

- **A changed blank node:** it has no identifier that the receiver knows. An unchanged blank node has no effect.
- **A new form of the header:** the earlier version has language tags, but a difference model with the new form cannot contain them.

A receiver does not always have the last exchanged version. With the parameter `base`, a client names the models that the receiver has, one for each graph. For each model of the export, there are three cases:

- **The receiver has an earlier version:** the difference starts from this version, and its header names it as superseded.
- **The receiver has the same model:** the export does not contain it.
- **The receiver has no version:** the export contains the full model.

The identifier and the version of the result stay the same as in a full export. Thus the receiver then has the same model as all others, and can continue with the usual differences. An unknown base is an error, also if the user cannot read it.

Covers:
- `req~export-difference~2`
- `req~export-difference-from~1`

Needs: impl, utest

### Receivers of Exports
`dsn~receivers~1`

Status: approved

With the parameter `receiver`, a client names the system or the organization that gets the export. The [exchange log](#exchange-log) contains this name. It is a text with a maximum of 200 characters, and there is no list of permitted names.

With `difference=true` and without `base`, a difference then starts from the last model of each graph that this receiver got. The service finds it in the successful exports with this name. Thus an export with only some of the graphs also counts. Without an earlier export, the receiver gets the full model.

The service cannot know if a file arrived. In this case, the client uses the parameter `exchange` with the number of an entry in the log. The difference then starts from the data that the receiver had after this exchange:

- For an export with a receiver, this is all that the receiver got until then.
- For all other entries, these are the models of this entry. If it contains more than one version of the same data, the newest one counts.

The service ignores a model of the entry that is not in the register, for example the result of a calculation. A user can use only an entry that the log also shows to this user. A failed exchange is an error. The parameters `base` and `exchange` do not operate together.

Covers:
- `req~export-receiver~1`

Needs: impl, utest

### Export of a Period
`dsn~period-export~2`

Status: approved

This export is only for a study. In master data, the parameter `until` is an [error](master-data.md#export-from-master-data).

With the parameter `until`, the export contains the models of all [contexts](contexts.md#resolution-of-a-context) from `scenarioTime` until this time, including both. A model for more than one time is in the archive one time. The parameter `mas` selects the authorities. The parameters `graph`, `start`, `version` and `model` do not operate together with `until`.

The response header `Cimnemom-Left-Out` and the exchange log contain the number of the other models in the period. Usually, they are results that do not agree with their inputs.

Covers:
- `req~export-period~1`

Needs: impl, utest

### Files at the Same Time
`dsn~parallel-export~1`

Status: approved

The service makes the files of an archive as [parts of one result](versions.md#parts-of-one-result). For each part, the service reads the graphs from the store. Then one thread writes the CIMXML document and compresses it in the memory. The thread of the request copies the compressed data into the ZIP archive, in the sequence of the models. Thus each file has the same content as an export of only this model.

Before that, the service examines all models in the same way, because a problem must not change the register. An error then still gives the correct status. After an error during the transfer, the directory at the end of the archive is missing, and the connection breaks.

The [file for other databases](#file-for-other-databases) is one compressed stream, thus one thread writes its statements. While it writes a graph, the service reads the next graphs from the store, and other threads make them ready. These threads also compress the stream in blocks of 256 KB. The result is one usual GZIP file.

Covers:
- `req~quick-export~1`

Needs: impl, utest

### Names of Exported Files
`dsn~export-file-names~2`

Status: approved

A name contains the scenario time in the exported header, the short form of the authority, the profile and the version. The name of a boundary or common data also contains this word. An example is `20260101T003000Z_north.example_SSH_001.xml`. A model without a version has its identifier in the name.

The [study export](studies.md) uses the same names. Some processes need names with more parts, for example the business process. The service does not know them.

Covers:
- `req~export-names~1`

Needs: impl, utest

### CIMXML Interface
`dsn~cimxml-interface~17`

Status: approved

`POST /{dataset}/cimxml` accepts XML, ZIP and [Jelly](power-flow.md#models-in-jelly). In an archive, the service [reads the files at the same time](#read-files-at-the-same-time), and the [links in their headers](#links-between-the-files) give the sequence of the calculation. The parameter `mas` gives the authority for files whose headers contain none. The parameter `kind` has an effect on the [names of the graphs](#names-of-graphs). If a different client changes the dataset during an import, the service calculates the import again. With the parameter `save=background`, the answer can come [before the save](#save-an-import-in-the-background). The parameters `request` and `after` give the [sequence of several imports](#sequence-of-several-imports). If only the import of older models succeeds, the response contains the last commit beside the branch. For master data, there are the parameters [`newest`](master-data.md#sequence-of-the-versions-in-master-data), [`later`](master-data.md#files-for-a-later-time-in-master-data) and [`omit`](master-data.md#files-that-are-not-for-the-master-data), and the answer can contain the lists `notNewest`, `later` and `omitted`.

`GET /{dataset}/cimxml` returns an archive with all models of the [context](contexts.md#parameters-of-a-context). The parameter `graph` selects one name of the context, and a client can repeat it. If the result is one model, the response is XML. With `difference=true`, the export contains difference models. A client can repeat the parameter `base` to select the [versions](#export-of-a-difference-model) from which they start.

The response header `Cimnemom-Left-Out` contains the number of the models that the context leaves out, for example results that do not agree with newer data. An export with the parameter `graph` does not count them. If the receiver has all models, the status is 204 without a file.

An export does not contain the data of an [internal profile](login.md#internal-profiles). These rules apply:

- The parameter `internal` selects an internal profile, for example `internal=TSM`. A client can repeat it. A name that is not internal gets the status 400.
- The parameter `graph` with the name of an internal graph is also a selection.
- The user needs the permission to read the profile. Otherwise, the status is 403.
- The response header `Cimnemom-Left-Out-Internal` names the internal profiles that are not in the file. A comma separates them. It contains only names of data that the user can read.
- An export with the parameter `graph` does not have this header. The header `Cimnemom-Left-Out` does not count internal models.
- If there is only internal data, the status is 404, and the message names the parameter.

An export can add rows to the register. A repeated request gives the same models. The size limit applies to the data after decompression, and to all files of an archive together. The service rejects an archive without the table at its end, or with a different number of files in this table. Otherwise it could lose files without a message.

Covers:
- `req~import-archive~2`
- `req~import-limit~1`
- `req~export-full~2`
- `req~export-difference~2`
- `req~export-internal~1`
- `req~context~1`

Needs: impl, utest

### Read Files at the Same Time
`dsn~import-reading~2`

Status: approved

The thread of the request unzips the archive, one file after the other. It reads the header of each file immediately and gives the file to a group of reader threads. All imports share these threads. The default for `nmm.import-threads` is one for each processor. All schemas are registered before the first file.

These limits protect the memory:

- The unzipped files of all imports together have a maximum size (`nmm.import-memory`). A file counts until the end of its import, because its graph needs more memory than the file. A large graph or patch also [counts](operation.md#limits-for-requests), but it does not wait.
- If this limit is full, only the oldest import continues to unzip. It can also be larger than the limit. Thus two imports cannot stop each other.
- A file that is larger than `nmm.import-largest-file` does not wait in the memory. The thread of the request reads it as a stream.
- The setting `nmm.parallel-imports` limits the imports at the same time, from the start of the reading until their commit. The others wait before the service reads their bodies. After the time in `nmm.import-wait`, they get the status 503 with the code `busy`.

The service does not write the files to a disk, because its container has no space for them. The [limit for the size](#cimxml-interface) and for the levels of an archive does not change. Jelly files use the same threads.

The header can continue after the differences. Thus the early header is only for the test of the [links](#links-between-the-files). The commit uses the header of the complete file. If a link seems incorrect, the service first compares the two headers of this file. If they do not agree, it reads all files and examines the links again.

Covers:
- `req~import-any-sequence~1`

Needs: impl, utest

### Links between the Files
`dsn~import-links~2`

Status: approved

The superseded models in the headers connect the files. The names of the files, their sequence and the scenario times have no effect on these links. The service first searches the superseded model in the request, and then in the [register](#register-of-the-exchanged-models).

| Case | What the service does |
|---|---|
| Chain, differences from one full model, or a mixture | It follows the links from the full models. A chain in the wrong sequence needs no second attempt |
| Several full models in one group | It uses all of them. See the [next section](#differences-stay-differences) |
| Two difference models change the same model, for different times | This is usual. Both are correct |
| Two difference models change the same model, for the same working data | The rules for [difference models](#import-of-a-difference-model) apply. One of them would lose its changes, thus this is an error |
| Only the server has the superseded model | The service reads this content one time from the store |
| Nobody has the superseded model | An error names the file and the missing model. For the files that start from this file, it only tells their number |
| Files that supersede each other in a circle | An error names all files of the circle |

After the last header, the service tests the links. If a link is incorrect, it does not start to read more files. In master data, it reads all files first. A [profile that is not permitted](master-data.md#files-that-are-not-for-the-master-data) is the more important problem. It still reports the problems of the files that it knows.

Covers:
- `req~import-any-sequence~1`

Needs: impl, utest

### Differences Stay Differences
`dsn~import-differences~1`

Status: approved

The service does not make a complete graph from each difference model. It keeps two sets for each model: the statements that it deletes from a full model, and the statements that it adds. All models of a chain refer to the same full model.

**Combine two steps.** The first step deletes D0 and adds A0. The second step deletes D1 and adds A1. Together, they delete (D0 without A1) and (D1 without A0). They add (A0 without D1) and (A1 without D0). The opposite of a step exchanges its two sets. These two operations are sufficient for each chain, and also to move a difference to a different full model.

**Test.** The service tests each step against the state before it, and not against the last state. For this, it searches in the full model and in the two sets. The [rules](#import-of-a-difference-model) and the errors do not change: deleted statements and preconditions must exist, and added statements must not exist.

**Sequence.** A group contains the models with the same authority, profile and purpose. Each group has its own times. A group without times has only one model.

1. The service first makes the complete graph of the last existing time in the group. If the last time is only a difference model, the service copies the full model one time and applies the combined step.
2. Then it calculates the difference of each other time from this graph. All groups and times use the threads at the same time. For a time without a link to the last time, for example a second full model, it compares the two graphs.
3. It goes from the last time back to the first. If a difference is too large for the rule of [immutable states](versions.md#immutable-states), this time gets a complete graph. The times before it then refer to this graph.

This applies to graphs that the branch does not contain. A graph that exists on the branch gets a usual change.

If a user changes the last time later, the other times do not change. They refer to a [content](versions.md#contents-with-a-base), and a content never changes.

This part needs no dataset and no branch. It gets files and a function that finds a superseded model. Thus other functions can use it to prepare models that belong to no dataset.

Covers:
- `req~import-any-sequence~1`

Needs: impl, utest

### Problems in the Files
`dsn~import-problems~3`

Status: approved

An incorrect file does not stop the reading of the other files. After all files, the service rejects the import and changes nothing. The answer has the status and the code of the first problem. In master data, the codes [`wrong_profile`](master-data.md#rule-for-each-change) and [`later_time`](master-data.md#files-for-a-later-time-in-master-data) are also possible. For `wrong_profile`, the member `profiles` contains the [profiles of the files](master-data.md#files-that-are-not-for-the-master-data). The member `problems` contains a maximum of 100 entries, and `problemCount` contains the number of all problems. The files are in the sequence of the archive. For a file in an inner archive, the name contains both names, for example `delivery.zip/north_SSH_05.xml`.

```json
{"code": "model_conflict", "detail": "2 of 49 files have a problem. The first one is …", "problemCount": 2,
 "problems": [{"file": "north_SSH_05.xml", "model": "urn:uuid:…", "message": "…"}]}
```

If the request contains only one model, the answer has no list. A file in the format Jelly can contain many models. Then the text and `problemCount` count models, and not files. A file has only its first problem. A problem of the complete archive, for example its size or a missing end, stops the import immediately. The rules for hidden data apply to each entry. Thus the text for hidden data is the same as for unknown data. The log of the service names the file in each warning of the parser.

Covers:
- `req~import-problems~1`

Needs: impl, utest

### Sequence of Several Imports
`dsn~import-sequence~1`

Status: approved

The service reads several imports at the same time, but only one import of a branch at a time calculates and sends its commit. Without this, all others get the status 412 and calculate again. The first import that waits is the next one. A [change of a user](#changes-with-correct-information) that was too slow two times waits in the same queue. Thus continuous imports cannot stop it. An import without a change leaves the queue before it waits for the save of the branch. An import into a different branch does not wait, for example the result of a calculation in a temporary branch.

With the parameter `request`, a client gives an import a UUID. With the parameter `after`, the next import names the UUID of the import before it. An import without `after` is independent. A UUID belongs to one user and one dataset, and the two imports must use the same branch.

**Steps of an import with `after`:**

1. It waits until the import before it has a [place](#read-files-at-the-same-time). While it waits, it has no place and no memory.
2. It gets a place and reads its files. If the start of a difference model is not known, it waits for the end of the import before it and searches again.
3. It waits for the end of the import before it, and then for the queue of the branch. The calculation starts from a commit that contains the data of the import before it.

**No deadlock.** Each import with a place only waits for older imports with a place. The oldest one has no import before it that is open, and it never waits for memory. Thus it can always continue. An import does not wait for a different import of the sequence while it has the queue of the branch.

**Errors.** Each import gets an answer:

| Case | Answer |
|---|---|
| The import before it failed, also after a wait that was too long | The status 409 with the code `import_before`, because this import can need the missing data |
| The branch does not contain the commit of the import before it, for example because its save failed | The same |
| The request with the UUID in `after` did not arrive during the time in `nmm.import-sequence-wait` | The same. The two requests can arrive in the wrong sequence |
| The UUIDs make a circle, are not correct, or name an import into a different branch. The request also has the header `If-Match` | The status 400 |
| A different import has the UUID in `request` | The status 409 with the code `exists` |

The service keeps the UUIDs in its memory, and also for the time in `nmm.import-sequence-kept` after the end of the import. After a restart, it does not know them.

The files are read with the schemas at the start of the import. If a client changes the schemas while the import waits, the import is an error, as without a sequence.

Covers:
- `req~parallel-imports~1`

Needs: impl, utest

### Save an Import in the Background
`dsn~import-saving~3`

Status: approved

The decision is in [ADR 33](../adr/0033-save-imports-in-the-background.md). With the parameter `save=background`, `POST /{dataset}/cimxml` answers with the status 202 when the data is readable. The header `Location` contains the address of the [state](versions.md#state-of-a-save). Without the parameter, nothing changes: the status 201 comes after the save, and nobody sees the data before.

The service waits for the database and answers with 201 in these cases, also with the parameter:

- The branch has a [mandatory rule set](validation.md#validation-before-an-action).
- The import is into a [temporary branch](versions.md#temporary-branches). Then nothing changes.
- The import contains versions that go [beside the branch](#commits-of-an-import). After a restart, the service finds only the commit on the branch, and not these versions.

If the files change nothing, the service waits for the save of the present data. Then the status is 204, as without the parameter.

The sequence of the steps is:

1. One transaction writes a row with the result `SAVING` into the [exchange log](#exchange-log), and the new entries into the [register](#register-of-the-exchanged-models). They contain the identifier of the future commit. If this fails, there is no import.
2. The service sends the commit to the store. If the store rejects it, step 5 follows. If the service gets no answer, the store can still have the commit. Then the row stays, and the [state](versions.md#state-of-a-save) decides.
3. The client gets the status 202.
4. When the store tells that the commit is saved, the row gets the result `DONE`, and its text about [omitted files](master-data.md#files-that-are-not-for-the-master-data) stays. Then the automatic validations start.
5. If the store lost the commit or could not save it, one transaction deletes the entries and changes the result to `FAILED`. The row gets a text for the author. The text names the authorities, the profiles, the period, the number of the models and the first names of files.

If the database does not accept step 4 or step 5, the service tries again. If the row does not exist any more, somebody deleted the dataset. Then the service does nothing.

**Deletion of the commits.** A user can delete a branch with its data. The store first saves the queue, and then deletes the commits. Thus these imports get the result `DONE`, and the service does not ask the authors to send the files again. While the store deletes commits of a dataset, the service does not use the answer "unknown commit" for step 5.

**Restart of the NMM service.** The service reads all rows with `SAVING` and asks the store for their commits. Then it does step 4 or step 5. A store that does not answer is not a reason for step 5.

**Entries of an unsaved commit.** Their commit can disappear. Thus only an import into a branch that contains this commit can use them immediately. If it fails, the store also discards the later import. In all other cases:

- An import into a different branch waits for the save before it uses the entry. Without this rule, saved data could contain links to a lost commit.
- An export ignores the entry, as it ignores the models of a [temporary branch that disappeared](#identifiers-of-an-export). A receiver must not get a header that supersedes a lost model.
- The clean-up before an import does not delete the entry.

**The same model in two imports.** Two imports can read the register before one of them does step 1. Each one then has a new entry for the same model, but the register keeps only one. Without a rule, the model would be unknown if the import with the entry fails.

- If step 1 finds an entry, nothing changes. The service calculates this import again with the entry of the other one.
- An import without the background writes its entries after its saved commit. They replace the entries of unsaved imports.

**Other functions.** Some functions write the identifier of a commit into the database or into a file. They wait until the commit is saved. These functions are the two types of export, the copy into a new dataset, validations, reviews, projects and calculations. After one minute, they give the status 503 with the code `busy`. For a commit of a temporary branch, nothing changes. A query does not wait. Its result can contain data that later disappears.

Covers:
- `req~background-import~1`
- `req~interrupted-import~1`

Needs: impl, utest

### Exchange Log
`dsn~exchange-log~5`

Status: approved

The table `exchange` of the NMM service contains one row for each import and export, with the receiver if the user named it. `GET /{dataset}/cimxml/log` returns the newest entries. Each entry has a number, and a later entry has a higher number. The result of an entry is one of these:

| Result | Meaning |
|---|---|
| `DONE` | The import or export is complete |
| `NO_CHANGE` | The import changed nothing |
| `FAILED` | The entry contains the reason |
| `SAVING` | The database does not contain the import now. The result changes later |

If the service cannot write the row, it writes an error to its own log, but the import or export stays successful. An import [in the background](#save-an-import-in-the-background) needs its row before the commit. Thus it fails without the row. An entry with the result `SAVING` cannot be the base of an export.

For a successful import, the member `detail` names the files that the import [omitted](master-data.md#files-that-are-not-for-the-master-data).

Covers:
- `req~exchange-log~1`
- `req~database~1`

Needs: impl, utest

### One Address for All Functions
`dsn~one-address~1`

Status: approved

The NMM service supplies all paths of the store. It adds only the [context](contexts.md#requests-in-a-context) to a read. Thus a client needs only one address.

Covers:
- `req~sparql-query~1`
- `req~graph-store~1`

Needs: impl

### Connection to the Store
`dsn~store-client~3`

Status: approved

The NMM service uses only the public HTTP interface of the store. It reads the graphs of one commit, and only the graphs that it needs. The commit does not change, thus all data of one request has the same version.

Only `GET` and `HEAD` use a connection again. Each other request gets a new connection. The HTTP client of Java 25 has an error ([JDK-8357639](https://bugs.openjdk.org/browse/JDK-8357639)): on a connection that it uses again, it can lose the answer. The server did the request, thus the client must not repeat it. The requests between the NMM service and the PowSyBl module obey the same rule.

Java usually keeps a network address for 30 seconds. If an operator updates one service, its new container can have a different address. The other services then cannot connect to it. Thus they ask for the address again after the time in `SERVICE_ADDRESS_TIME`.

Covers:
- `req~standalone-store~1`

Needs: impl, utest

### Changes with Correct Information
`dsn~managed-change~3`

Status: approved

For each change, the NMM service first requests a calculation without a commit from the store. It selects the identifier of the new commit and updates the information about the changed working data. Then it sends all changes with the commit that it expects. If a different client was faster, it does the full change again. After two attempts, the clients of a branch wait for each other, in the [queue of the imports](#sequence-of-several-imports). After 25 attempts, the service returns the status 503. If the client gave the expected commit, the service returns the error of the store.

Covers:
- `req~links~1`
- `req~atomic~1`
- `req~sparql-update~1`

Needs: impl, utest

### Transfer of Changes
`dsn~changes-transfer~3`

Status: approved

The two services exchange changes with the media type `application/vnd.cimnemom.changes`. It contains the same blobs as the database. The blank nodes keep their identity.

If all changes of a graph have an effect, the store writes the received blobs into the database. It does not make them again. It rejects changes that add and delete the same statement. For more than 10,000 changes, the two services make and read the blobs at the same time. The NMM service sends them as a stream. Thus only one graph, and not the complete request, must be smaller than 2 GB.

Covers:
- `req~atomic~1`

Needs: impl, utest

### References to Large Graphs
`dsn~graph-references~2`

Status: approved

A save of calculated results adds many complete new graphs to the usual branch. The store [already has](versions.md#graphs-of-unsaved-work) these graphs. Thus the two services exchange only a reference for each of them: the name of the graph and the number of its statements. If new results [replace saved ones](versions.md#replaced-graphs), the reference contains the numbers of the added and of the deleted statements.

- The NMM service sends the header `SPARQL-VC-References: all` with the [calculation of the merge](#changes-with-correct-information). The store then answers with a reference for each complete new graph and for each replaced graph with at least `store.temporary-data.min-statements` statements. With the value `true`, it uses references only for new graphs. An NMM service of an earlier version sends this value.
- The NMM service gets the statements only if a test needs them, for example for the information about the models.
- The commit contains the same references, the header, and the merged commit in the parameter `merged`. The store takes each graph from this commit. If the commit does not contain a graph with this name and this number of statements, the status is 400. For a replaced graph, the store compares the merged commit with the commit in `If-Match`. If the numbers are different, or if this header is absent, the status is also 400.

A reference contains no identifier and no hash value of a content. Thus nobody can select a content of the database with it. The store tests the permissions on the statements of the graph, as without a reference. It does not accept a reference without the header or without a merged commit. The NMM service does not forward the header of a client.

A client that does not send the header gets and sends all statements. Thus the two services can have different versions during an update.

This is different from [graph copies](versions.md#graph-copies), which copy the data of a different dataset.

Covers:
- `req~large-results~1`
- `req~atomic~1`

Needs: impl, utest

### File for Other Databases
`dsn~view-export~2`

Status: approved

`GET /{dataset}/context/data` returns the graphs of the [context](contexts.md#parameters-of-a-context) in one compressed file:

| Parameter `format` | File | Content |
|---|---|---|
| `jsonld` | `.jsonld.gz` | JSON-LD in the expanded form |
| `jelly` | `.jelly.gz` | Jelly with quads |

The file has the graphs with the objects, the headers and the [report](contexts.md#report). Their names are those of the context, for example `cgmes:model:EQ`. Thus a query for cimnemom also operates in the other database. The file does not contain the schemas.

The service writes one graph after the other. Our own JSON-LD writer writes one object after the other, because the writer of Jena makes the full document in memory first. The compression is a part of the file, thus the response has no `Content-Encoding`. After an error, the end of the compressed data is missing.

This is not an exchange of models. The service makes no identifiers and no row in the register or in the exchange log. Thus it also accepts a temporary branch.

For [internal profiles](login.md#internal-profiles), the parameter `internal` and the header `Cimnemom-Left-Out-Internal` operate as in the [export of models](#cimxml-interface).

Covers:
- `req~export-view~1`
- `req~export-internal~1`

Needs: impl, utest

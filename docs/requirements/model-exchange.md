# Requirements: Model Exchange

The format is CIMXML (IEC 61970-552).

### Support the Two Forms of the Header
`req~header-forms~1`

Status: approved

The server must import and export models with the header of IEC 61970-552 and with the header `dcat:Dataset` of ENTSO-E.

Rationale: The boundaries and the network code files use the newer header already. CGMES 3.0 files use the older header.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Import a Full Model
`req~import-full~2`

Status: approved

When a client imports a full model, the server must replace the content of its working data.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### An Import Overrides
`req~import-overrides~2`

Status: approved

When a client imports newer data into a branch, this data must apply. This is also the case if it does not contain the changes that a user made in the data before it. The rule applies to full models and to difference models. The server must keep the changes in the history. The user documentation must explain how a user keeps such changes: in a branch or a project, with the imports in the parent branch.

Rationale: The project owner decided this. To track the changes of users is complex and not always reliable, and it can make the imports slower.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Import a Difference Model
`req~import-difference~2`

Status: approved

When a client imports a difference model, the server must apply its changes to the model that it supersedes.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Reject an Incorrect Difference
`req~difference-fits~2`

Status: approved

The server must reject a difference model if it does not know the superseded model, or if the difference does not fit this model.

Rationale: A difference is correct only for its exact base.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Keep the Changes of Other Differences
`req~difference-keeps-changes~1`

Status: approved

If two difference models change the same earlier version, the server must not replace the changes of one with the other. The server must reject the second one and explain how a user can combine them.

Rationale: Many source systems send only their own changes, for example one for each part of the grid.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Combine a Difference with Newer Data
`req~combine-differences~2`

Status: approved

The data can contain imported changes of a different source that a difference model does not contain. A user must be able to combine the two. The system must show each property that both sides changed in different ways. It must not change the branch before the user saves.

Rationale: The user must not need knowledge about branches to import the work of two sources.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Reject an Identifier with Different Content
`req~same-iri~2`

Status: approved

If a model has the identifier of a known model but different content, the server must reject it.

Rationale: A model identifier identifies exactly one content.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Use the Datatypes of the Schemas
`req~datatypes~2`

Status: approved

The server must use the datatypes from the schemas of the dataset.

Rationale: CIMXML contains no datatypes, and SPARQL cannot compare text with numbers.

Covers:
- `feat~model-exchange~1`
- `feat~sparql-access~1`

Needs: dsn

### Import an Archive
`req~import-archive~2`

Status: approved

When a client imports a ZIP archive, the server must import all its CIMXML files or none of them. The branch must get a maximum of one commit.

Rationale: The files of one delivery belong together.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Files in Any Sequence
`req~import-any-sequence~1`

Status: approved

The files of one import can be in any sequence, and their difference models can have any structure. Examples are a chain from time to time, differences from one full model, and several full models. The result must be the same as for the same data in full models.

Only the headers must decide which model a difference model changes. The number of the times and their distances must have no effect.

Rationale: Each sender has its own structure. In exchanged data, a difference often starts from the hour before.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Report All Incorrect Files Together
`req~import-problems~1`

Status: approved

If the server cannot import some files of an archive, one answer must name each of these files and its problem.

Rationale: One delivery can have more than 1,000 files. With one error in each answer, the user must send them many times.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Several Imports at the Same Time
`req~parallel-imports~1`

Status: approved

A client must be able to send several imports at the same time. If the client tells their sequence, the result must be the same as for one import after the other.

Rationale: The import of many grids must use all processors.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Save an Import in the Background
`req~background-import~1`

Status: approved

A client must be able to select that the server saves an import in the background. Then all users can read the data before it is in the database. Without this selection, the server must answer only after it saved the data.

The server must tell for each import if it is saved, if the server still saves it, or if the save failed.

Rationale: The database needs a part of the time of a large import. A client can send the files again, thus a loss is acceptable if the user knows it.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Interrupted Import
`req~interrupted-import~1`

Status: approved

If the server stops before it saved an import, no part of this import can be in the data after the restart. The server must tell the author which import to repeat.

Rationale: The user saw the data and thinks that it exists.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Limit the Import Size
`req~import-limit~1`

Status: approved

If the content of an import is larger than the configured limit, the server must reject it.

Rationale: A small archive can contain a very large file.

Covers:
- `feat~model-exchange~1`
- `feat~local-operation~1`

Needs: dsn

### Export a Full Model
`req~export-full~2`

Status: approved

The server must export the working data of a context as full models.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Export a Period
`req~export-period~1`

Status: approved

A client must be able to export the models of all scenario times of a period in one archive. The server must tell how many models of the period are not in the archive.

Rationale: The exchange for one day contains 24 or 96 times.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Quick Exports of Many Files
`req~quick-export~1`

Status: approved

The server must use more than one processor for an export with several files. The result must have the same files in the same sequence as with one processor. A slow client must not increase the memory of the server without a limit.

Rationale: One day of several grids contains hundreds of files.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Names of Exported Files
`req~export-names~1`

Status: approved

The name of an exported file must tell the scenario time, the authority, the profile and the version of its model.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Export a Difference Model
`req~export-difference~2`

Status: approved

The server must export the difference between an exchanged model and its previous exchanged model as a difference model.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Export the Difference from a Selected Version
`req~export-difference-from~1`

Status: approved

A user must be able to export the difference between a model and any earlier exchanged version of the same data.

Rationale: A receiver can miss an exchange, or can need only one file for a longer time.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Record the Receiver of an Export
`req~export-receiver~1`

Status: approved

A user must be able to name the receiver of an export. The server must record which receiver got which model. For a receiver, it must be able to export only the differences from the models that this receiver has.

Rationale: Several systems and organizations get the same data at different times.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### No Data Loss
`req~round-trip~1`

Status: approved

When a client imports an exported model, the server must find no change.

Rationale: The identifiers and the values must stay the same.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Record Each Import and Export
`req~exchange-log~1`

Status: approved

The server must record the time, the author, the models and the result of each import and export.

Rationale: The history of a dataset does not contain exports and failed imports.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Different Names for Boundaries and Common Data
`req~boundary-graph-names~2`

Status: approved

The server must put a boundary, common data and their headers into graphs with different names than the graphs of a grid.

Rationale: New versions of CGMES use the profile Core Equipment for boundaries also. Common data has this profile in CGMES 3.0 already. The profile alone does not tell the purpose of a model.

Covers:
- `feat~model-exchange~1`
- `feat~sparql-access~1`

Needs: dsn

### One Graph for All Boundaries
`req~one-boundary-graph~1`

Status: approved

The server must show all boundaries of a dataset with the same profile as one graph.

Rationale: The same query then operates with each dataset. It does not contain the names of the borders.

Covers:
- `feat~sparql-access~1`

Needs: dsn

### Logical Names for Graphs
`req~graph-names~1`

Status: approved

The server must put each model, its header and the vocabulary of its profile into separate graphs with logical names.

Rationale: A query can use the same names for each dataset and for each version.

Covers:
- `feat~model-exchange~1`
- `feat~sparql-access~1`

Needs: dsn

### Identifiers Only for the Exchange
`req~model-identity~1`

Status: approved

The server must make a new identifier, a new version and a header only when it exports a model.

Rationale: A change in the server is not a new exchanged model.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Register of the Exchanged Models
`req~model-register~1`

Status: approved

The server must keep the identifier, the header and the commit of each imported and exported model.

Rationale: A client can then find the exact data that a partner has.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Same Model for the Same Data
`req~same-export~1`

Status: approved

If the data and its dependencies did not change after the last exchange, the server must export the same identifier and header again.

Rationale: A new identifier tells the partner that something changed.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Older Models
`req~late-import~1`

Status: approved

When a client imports an older version of a model, the server must keep it and must not replace the newer data.

Rationale: Files do not always arrive in the correct sequence.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Internal Data in an Export
`req~export-internal~1`

Status: approved

An export must contain the data of an [internal profile](login.md#internal-profiles) only if the user selects this profile. This applies to models, to the archive of a scenario and to a view for other databases.

The server must tell which internal profiles an export leaves out. A user must not get an internal profile that this user cannot read.

Covers:
- `feat~model-exchange~1`

Needs: dsn

### Export of a View for Other Databases
`req~export-view~1`

Status: approved

The server must export all graphs of a context as one file that other RDF databases can load. The names of the graphs must be the same as in a query. The export must not make a new version of a model.

Rationale: Users can analyze the data in a different tool, for example Apache Jena Fuseki.

Covers:
- `feat~model-exchange~1`
- `feat~contexts~1`

Needs: dsn

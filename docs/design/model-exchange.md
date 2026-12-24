# Design: Model Exchange

The requirements are in [model-exchange.md](../requirements/model-exchange.md). OpenCGMES reads and writes the files.
The code is in the module `nmm`. The decision about the graph names is in [ADR 10](../adr/0010-use-logical-names-for-graphs.md).

### Two Forms of the Header
`dsn~header-forms~1`

Status: approved

The service keeps the header in its original form and does not convert it. The two forms use different words for the same facts:

| Fact | IEC 61970-552 | ENTSO-E metadata |
|---|---|---|
| Full model | `md:FullModel` | `dcat:Dataset` |
| Difference model | `dm:DifferenceModel` | `dcatcim:DifferenceSet` |
| Profile | `md:Model.profile` | `dcterms:conformsTo` |
| Previous version | `md:Model.Supersedes` | `dcat:previousVersion` |
| Creation time | `md:Model.created` | `prov:generatedAtTime` |
| Version | `md:Model.version` | `dcat:version` |
| Same model in all versions | `md:Model.modelingAuthoritySet` | `dcat:isVersionOf` |

The times of a `dcat:Dataset` get the datatypes of the official SHACL rules: `xsd:dateTimeStamp`, and `xsd:dateTime` for `dcterms:issued`. Apache Jena does not compare a value of the first datatype with a value of the second. A query can convert it with `xsd:dateTime(str(?time))`.

Covers:
- `req~header-forms~1`
- `req~datatypes~1`

Needs: impl, utest

### CIMXML Reader
`dsn~cimxml-reader~4`

Status: approved

At the start, the service registers the vocabularies of CGMES 3.0, which are a part of the program. The setting `nmm.profiles-directory` replaces them with the `.rdf` files of a directory. If there is no header profile, the service uses its own small header profile. A property that the profiles do not contain stays as text, and the log contains a warning. The service converts the profile and the authority in the header to `xsd:anyURI` literals, because the official SHACL rules need this datatype. A `dcat:Dataset` can refer only to vocabularies, or use a different IRI than the publication of its profile. Then the service finds the datatype of each property in all registered profiles. An identifier can be a different text than a UUID, but it must start with an underscore. The service stores `_x` as `urn:uuid:x`.

Covers:
- `req~datatypes~1`

Needs: impl, utest

### Names of Graphs
`dsn~logical-graph-names~4`

Status: approved

The short name of the profile gives the names of the graphs of a model part:

| Graph | Content |
|---|---|
| `cgmes:model:EQ` | The objects of the model |
| `cgmes:header:EQ` | The header of the model |
| `cgmes:schema:EQ` | The vocabulary of the profile |
| `cgmes:boundary:EQ` | The objects of a boundary |
| `cgmes:boundary-header:EQ` | The header of a boundary |
| `cgmes:common:EQ` | The common data of all grids |
| `cgmes:common-header:EQ` | The header of the common data |

The names are absolute IRIs with the scheme `cgmes`. The other short names are OP, SC, SSH, TP, SV, DY, DL and GL. The profiles for the network codes have the names from their publications, for example CO, ER and RA. If a file contains more than one profile, the first of EQ, OP, SC, SSH and the others in this sequence applies. For an unknown profile, the last word of its IRI is the short name.

The parameter `kind` tells the purpose of a model: `grid`, `boundary` or `common`. It applies to all files of the request. Without it, the header decides. A `dcat:Dataset` is a boundary if it has the keyword `BD`, and common data if it has the keyword `CD`. If it has no known profile, the names contain EQ. A dataset without a known profile and without a keyword is an error. An `md:FullModel` is a boundary if its first profile is Equipment Boundary or Topology Boundary, and the names contain EQ or TP. All other models are grids. The content does not decide, because a grid can repeat boundary points and common data. The vocabulary of Equipment Boundary stays in `cgmes:schema:EQBD`.

The boundaries of CGMES 3.0 and 2.4.15 can contain common data. The service does not divide them, thus an export contains the same statements as the original file.

The names do not contain the version or the authority. Thus an import returns an error if the graph contains the model of a different authority, or a dataset with a different `dcat:isVersionOf`. The service cannot compare two headers with different forms. The client then uses the parameter `grid`. With `grid=North`, the names are `cgmes:model:EQ:North` and `cgmes:header:EQ:North`.

Covers:
- `req~graph-names~1`
- `req~boundary-graph-names~2`
- `req~import-full~1`

Needs: impl, utest

### Graphs with Vocabularies
`dsn~schema-graphs~1`

Status: approved

A new dataset gets one graph for the vocabulary of each profile. Thus a query can use subclasses and descriptions. `POST /{dataset}/schemas` writes the graphs again after a change of the profiles.

Covers:
- `req~graph-names~1`

Needs: impl, utest

### Import of a Full Model
`dsn~full-model-import~3`

Status: approved

The service compares the file with the stored graphs and commits only the difference. If the two models have the same IRI but different content, the service rejects the file.

Covers:
- `req~import-full~1`
- `req~same-iri~1`

Needs: impl, utest

### Import of a Difference Model
`dsn~difference-model-import~4`

Status: approved

The service finds the model part whose header contains a model that the difference model replaces. All reverse differences and preconditions must be in the graph with the objects, and no forward difference can be in it. The new version gets the IRI of the difference model, which must be different from the IRI of the old model. If the difference model has no authority, no profile or no scenario time, the value of the old header stays. For a `dcatcim:DifferenceSet`, this also applies to the keyword, the publisher and the area.

Covers:
- `req~import-difference~1`
- `req~difference-fits~1`

Needs: impl, utest

### CIMXML Writer
`dsn~cimxml-writer~4`

Status: approved

The service writes the header first and sorts the content. With profiles, the writer uses `rdf:ID` or `rdf:about` as the profile specifies. If the header contains no registered profile, it always uses `rdf:about`. References to other models use `urn:uuid:`. If CIMXML cannot contain a statement, the service returns an error and no file. Examples are an object without a class, and a language tag in a document with an `md:FullModel`. A full model can contain a blank node with a class if exactly one object refers to it, for example for an address. A difference model cannot contain a blank node.

Covers:
- `req~export-full~1`
- `req~round-trip~1`

Needs: impl, utest

### Export of a Difference Model
`dsn~difference-model-export~2`

Status: approved

The server compares two states of a graph. The header is the header of the newer model, and its previous version is the older model.

Covers:
- `req~export-difference~1`

Needs: impl, utest

### CIMXML Interface
`dsn~cimxml-interface~6`

Status: approved

`POST /{dataset}/cimxml` accepts XML and ZIP. In an archive, the service applies the full models first. It then tries the difference models until all are applied or none fits. It rejects an archive with two full models of the same part. The parameters `grid` and `kind` have an effect on the [names of the graphs](#names-of-graphs). `GET /{dataset}/cimxml` returns the part whose model graph is in the parameter `graph`, or an archive with all parts. The parameter `from` selects the older commit for difference models. The archive then contains a full model for each new part. If a part was deleted, the service returns an error, because a difference model cannot express this. The size limit applies to the data after decompression, and to all files of an archive together.

Covers:
- `req~import-archive~1`
- `req~import-limit~1`
- `req~export-full~1`
- `req~export-difference~1`

Needs: impl, utest

### Exchange Log
`dsn~exchange-log~2`

Status: approved

The table `exchange` of the NMM service contains one row for each import and export. `GET /{dataset}/cimxml/log` returns the newest entries. If the service cannot write the row, it writes an error to its own log, but the import or export stays successful.

Covers:
- `req~exchange-log~1`
- `req~database~1`

Needs: impl, utest

### One Address for All Functions
`dsn~one-address~1`

Status: approved

The NMM service supplies all paths of the store. It sends reads to the store without a change. Thus a client needs only one address.

Covers:
- `req~sparql-query~1`
- `req~graph-store~1`

Needs: impl

### Connection to the Store
`dsn~store-client~1`

Status: approved

The NMM service uses only the public HTTP interface of the store. It reads the graphs of one commit, and only the graphs that it needs. The commit does not change, thus all data of one request has the same version.

Covers:
- `req~standalone-store~1`

Needs: impl

### Changes with Correct Headers
`dsn~managed-change~1`

Status: approved

For each change, the NMM service first requests a calculation without a commit from the store. It adds the new headers of the changed models. Then it sends all changes with the commit that it expects. If a different client was faster, it does the full change again. After two attempts, the clients of a dataset wait for each other. After 25 attempts, the service returns the status 503. If the client gave the expected commit, the service returns the error of the store.

Covers:
- `req~model-iri~1`
- `req~atomic~1`
- `req~sparql-update~1`

Needs: impl, utest

### Transfer of Changes
`dsn~changes-transfer~1`

Status: approved

The two services exchange changes with the media type `application/vnd.cimnemom.changes`. It contains the same blobs as the database. The blank nodes keep their identity.

Covers:
- `req~atomic~1`

Needs: impl, utest

### Update of the Model Header
`dsn~model-header-update~4`

Status: approved

If a change has an effect on a model graph or on its header graph and keeps the full model, the service replaces the header. Properties that the client added to the old header move to the new header. A header graph can contain only one full model. The service always sets the creation time and the previous version, and ignores the values of the client. The new header has a new `urn:uuid` IRI and a version that is higher by one. For a version such as 1.0.0, the last number increases. The previous version is the replaced model. A new `dcterms:identifier` agrees with the new IRI. All other properties stay. If a client deletes all objects of a model, the service also deletes the header.

Covers:
- `req~model-iri~1`

Needs: impl, utest

### Merge of Headers
`dsn~header-merge~2`

Status: approved

The store merges the objects, and the NMM service merges the headers. It compares the headers as if the two models had the same IRI. It ignores the version, the creation time, the identifier and the previous version, because they are different in each version. If the headers have different forms, the changed header applies. If the two sides changed the model, there is a conflict. If the two sides changed the same property in different ways, there is a conflict. It merges other statements in the header graph as single triples. There is also a conflict if one side deleted a model and the other side changed it. The merged model gets a new header.

Covers:
- `req~merge~1`
- `req~merge-conflict~2`

Needs: impl, utest

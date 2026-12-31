# Design: Schemas

The requirements are in [schemas.md](../requirements/schemas.md). The code is in the module `nmm`.
The decision about versions, data contracts and migrations is in [ADR 12](../adr/0012-keep-the-schemas-in-the-datasets.md).

### Read a Schema
`dsn~schemas~2`

Status: approved

A schema is an RDFS file in the form of CIM 16, CIM 17 or CIM 18. Its keyword is the short name, and `owl:versionIRI` is its identifier. The program contains no table with profiles. A header profile gets the name `FH`. If a dataset has no header profile, the service uses its own small one.

A profile and its schema can have different addresses, for example `ap.cim4.eu/Contingency/2.3` and `ap-voc.cim4.eu/Contingency/2.3`. If no identifier is equal, the service compares the last two parts of the address: the name and the version. It ignores the ending `-EU` of a name.

The service keeps the prepared schemas in memory. The newest commit that changed a schema identifies them. Requests for the same schemas wait for the first one of them, and all other requests continue. If the first request fails, the next one reads the schemas again.

Covers:
- `req~own-schemas~1`
- `req~unknown-profile~1`

Needs: impl, utest

### Graphs with Schemas
`dsn~schema-graphs~2`

Status: approved

The graph `cgmes:schema:EQ` contains all statements of the RDFS file with the keyword EQ. The other short names have the same form. Thus a query can use subclasses and descriptions, and each commit contains its schemas.

Covers:
- `req~graph-names~1`
- `req~schema-versions~1`

Needs: impl, utest

### New Version of a Schema
`dsn~schema-versions~1`

Status: approved

A dataset contains one version of each schema. A new schema replaces the schema with the same short name in a new commit. If a model in the dataset uses a profile that would then be missing, the service returns the error `model_conflict`. The service does not change the values of stored models.

A client can also change the schema graphs with SPARQL or RDF Patch. The service does not examine these changes. A future migration needs this.

Covers:
- `req~schema-versions~1`

Needs: impl, utest

### Interface for Schemas
`dsn~schema-interface~1`

Status: approved

`GET /{dataset}/schemas` returns the short name, the graph, the identifiers, the release, the title and the CIM namespace of each schema. The usual parameters select the version.

`POST /{dataset}/schemas` accepts one RDFS file or a ZIP archive. In an archive, the service reads the files with the ending `.rdf`. It ignores RDF files that describe no classes, because the publications of ENTSO-E contain such files. Two schemas with the same short name in one archive are an error.

If the operator sets `nmm.schemas-directory`, each new dataset gets the schemas of this directory. Otherwise, a new dataset has no schemas.

Covers:
- `req~own-schemas~1`
- `req~schema-list~1`

Needs: impl, utest

### Supplied Profiles
`dsn~supplied-profiles~1`

Status: approved

Each directory in `src/nmm/resources/supplied-profiles` contains one profile: the RDFS file `profile.rdf` and the shapes `shapes.ttl`. The code knows only the directory, and no name in it. At the moment, there is one profile, for the [mapping of time series](../studies/time-series.md#the-profile).

`GET /{dataset}/supplied-profiles` lists the profiles with their short name, title and release. It also tells if the dataset contains the profile, and if its content is the same. `POST /{dataset}/supplied-profiles/{id}` adds the schema and the graph `cgmes:shapes:{id}` in one commit. The same request replaces an older version. If nothing is different, there is no commit.

Supplied files have the text `CIM_NAMESPACE` at each place of the CIM namespace. The service writes the namespace of the other schemas there. If the dataset has more than one, the administrator selects it with the parameter `cim`. A dataset without other schemas is an error. OpenCGMES needs a different header for CIM 16, thus the service rejects this namespace.

The page "Datasets and branches" shows the same list with a button. If the profile is not [internal](login.md#internal-profiles), the page tells that exports contain its data.

The shapes find these errors in a mapping:

| Subject | Result |
|---|---|
| A necessary value is absent, or it is not in its range | Violation |
| A provider has two objects for one series | Violation |
| The targets of a series have different units, or the targets of a sum have different rules | Violation |
| A target occurs two times, or the number of parts is incorrect | Violation |
| The sum of the shares is more than 100 % | Violation |
| The sum of the shares is less than 100 % | Warning |
| The object of a target has no name in the data | Warning |
| A property gets the sum of more than one series | Information |

Rounded shares can differ from 100 % by 0.05 %.

Covers:
- `req~supplied-profiles~1`

Needs: impl, utest

### Independent Profiles
`dsn~independent-profiles~1`

Status: approved

The ontology of a schema can have the property `isIndependent` with the value `true`. The property is in the vocabulary of cimnemom, `https://arne-bdt.github.io/cimnemom/vocabulary#`. `GET /{dataset}/schemas` tells this for each schema. It also tells which profile contains the [results of a power flow](contexts.md).

The service examines the information about the data before each commit of an import, an update, a merge or a revert. It rejects data of an independent profile in these cases:

- The data has a scenario time, a start or an end.
- The data has a link to a different model, also if the dataset does not contain this model.
- The data is a boundary or common data, or it has no authority.

Thus each authority of a grid has one set of this data. A change of the schemas does not examine data that exists.

A [validation](validation.md) examines data with its links. Independent data has none. Thus the shapes of such a profile get all data of the context.

Covers:
- `req~independent-profiles~1`

Needs: impl, utest

# Design: Schemas

The requirements are in [schemas.md](../requirements/schemas.md). The code is in the module `nmm`.
The decision about versions, data contracts and migrations is in [ADR 12](../adr/0012-keep-the-schemas-in-the-datasets.md).

### Read a Schema
`dsn~schemas~1`

Status: approved

A schema is an RDFS file in the form of CIM 16, CIM 17 or CIM 18. Its keyword is the short name, and `owl:versionIRI` is its identifier. The program contains no table with profiles. A header profile gets the name `FH`. If a dataset has no header profile, the service uses its own small one.

A profile and its schema can have different addresses, for example `ap.cim4.eu/Contingency/2.3` and `ap-voc.cim4.eu/Contingency/2.3`. If no identifier is equal, the service compares the last two parts of the address: the name and the version. It ignores the ending `-EU` of a name.

The service keeps the prepared schemas in memory. The newest commit that changed a schema identifies them.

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

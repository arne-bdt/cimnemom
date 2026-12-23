# Design: Model Exchange

The requirements are in [model-exchange.md](../requirements/model-exchange.md). OpenCGMES reads and writes the files.
The code is in the package `exchange`.

### CIMXML Reader
`dsn~cimxml-reader~2`

Status: approved

At the start, the server registers each `.rdf` file of the profiles directory. If there is no header profile, the server uses its own small header profile. A property that the profiles do not contain stays as text, and the log contains a warning. The server converts the profile and the authority in the header to `xsd:anyURI` literals, because the official SHACL rules need this datatype. An identifier can be a different text than a UUID, but it must start with an underscore. The server stores `_x` as `urn:uuid:x`.

Covers:
- `req~datatypes~1`

Needs: impl, utest

### Names of Model Parts
`dsn~model-part-names~1`

Status: approved

A model part is one named graph with the content and the header of the model. The name is a `urn:uuid` that the server calculates from the authority and the profiles. Thus each version of a part gets the same name. The client can give a different name with the parameter `graph`.

Covers:
- `req~import-full~1`

Needs: impl, utest

### Import of a Full Model
`dsn~full-model-import~1`

Status: approved

The server compares the file with the stored graph and commits only the difference. If the two models have the same IRI but different content, the server rejects the file.

Covers:
- `req~import-full~1`
- `req~same-iri~1`

Needs: impl, utest

### Import of a Difference Model
`dsn~difference-model-import~2`

Status: approved

The server finds the graph whose model is in `md:Model.Supersedes`. All reverse differences and preconditions must be in this graph, and no forward difference can be in it. The new version gets the IRI of the difference model, which must be different from the IRI of the old model. If the difference model has no authority, no profile or no scenario time, the value of the old header stays.

Covers:
- `req~import-difference~1`
- `req~difference-fits~1`

Needs: impl, utest

### CIMXML Writer
`dsn~cimxml-writer~2`

Status: approved

The server writes the header first and sorts the content. With profiles, the writer uses `rdf:ID` or `rdf:about` as the profile specifies. References to other models use `urn:uuid:`. If CIMXML cannot contain a statement, the server returns an error and no file. Examples are an object without a class and a language tag. A full model can contain a blank node with a class if exactly one object refers to it, for example for an address. A difference model cannot contain a blank node.

Covers:
- `req~export-full~1`
- `req~round-trip~1`

Needs: impl, utest

### Export of a Difference Model
`dsn~difference-model-export~1`

Status: approved

The server compares two states of a graph. The header is the header of the newer model, and `md:Model.Supersedes` contains only the older model.

Covers:
- `req~export-difference~1`

Needs: impl, utest

### CIMXML Interface
`dsn~cimxml-interface~2`

Status: approved

`POST /{dataset}/cimxml` accepts XML and ZIP. In an archive, the server applies the full models first. It then tries the difference models until all are applied or none fits. It rejects an archive with two full models of the same part. `GET /{dataset}/cimxml` returns one part, or an archive with all parts. The parameter `from` selects the older commit for difference models. The archive then contains a full model for each new part. If a part was deleted, the server returns an error, because a difference model cannot express this. The size limit applies to the data after decompression, and to all files of an archive together.

Covers:
- `req~import-archive~1`
- `req~import-limit~1`
- `req~export-full~1`
- `req~export-difference~1`

Needs: impl, utest

### Exchange Log
`dsn~exchange-log~1`

Status: approved

The file `exchange.jsonl` in the directory of the dataset contains one line for each import and export. A line that is not complete has no effect on the other lines. `GET /{dataset}/cimxml/log` returns the newest entries. If the server cannot write this file, it writes an error to its own log, but the import or export stays successful.

Covers:
- `req~exchange-log~1`

Needs: impl, utest

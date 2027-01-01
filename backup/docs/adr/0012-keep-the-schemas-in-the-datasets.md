# 12. Keep the schemas in the datasets

Date: 2026-12-24

## Status

Accepted

## Context

The program contained the RDFS files of CGMES 3.0 and a table with the names of all known profiles. Each new version of a profile needed a new version of the program.
The project owner wants an NMM service that operates with each RDFS file that is based on CIM. The operator or a client supplies the files. The schemas need versions, and later migrations.
Some modules, for example a power flow calculation, need special versions of special schemas. See `req~own-schemas~1`, `req~schema-versions~1` and `req~schema-list~1`.

## Options

1. The dataset contains its schemas in the graphs `cgmes:schema:EQ` and so on. Each commit then contains the models and the schemas that describe them. The disadvantage is that each dataset contains its own copy of the schemas.
2. One directory of the operator applies to all datasets. This is simple. The disadvantage is that a change of a file changes the meaning of all old versions.
3. A separate register for schemas, to which the datasets refer. It contains each schema only one time. The disadvantage is a second system for versions.

## Decision

We will use option 1. The program contains no schema and no names of profiles. The keyword in the RDFS file gives the short name, and `owl:versionIRI` identifies the version.
A dataset contains one version of each schema. The dataset for a new version of CGMES can be a different dataset or a branch.

**Data contract.** A module tells which versions it needs, as a list of `owl:versionIRI` values. Before its work, it reads the list of the schemas for the commit that it uses. If a version is missing, the module stops with an error. It does not compare the names of files or the number of a CGMES release. The NMM service itself needs only the header of the models.

**Migration.** A migration will be a script with a number, for example a SPARQL update. It changes the schemas, the headers and the models in one commit. Thus no commit contains models that its schemas do not describe. The old commits stay available with their old schemas. There is no function for migrations at this time.

## Consequences

An operator must load the schemas before the first import. A setting can do this for each new dataset.
The service rejects a model if its dataset has no schema for the profile. Before, it accepted the model and kept its numbers as text.
The service rejects a new schema if it does not contain the profile of a model in the dataset. Without migrations, the client must use a different dataset for the new version.
The official schemas of CGMES 3.0 and of the network codes are only in the tests.
The header profile of IEC 61970-552 stays a part of the program, because it describes the file format.

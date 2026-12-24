# Libraries

This directory is a Maven repository. It contains one library that the public Maven repository does not have.

| Library | Source | License |
|---|---|---|
| `cimxml` 1.5.0-cimnemom.1 | [arne-bdt/OpenCGMES](https://github.com/arne-bdt/OpenCGMES/tree/63568db30325018617506f64ce5751dc3b6d2683), branch `cimnemom-integration`, commit `63568db` | Apache License 2.0 |

This is a changed version of [OpenCGMES](https://github.com/SOPTIM/OpenCGMES) from SOPTIM AG. It is not an official release. The changes are:

- It uses Apache Jena 6.4.
- It reads and writes the headers `dcat:Dataset` and `dcatcim:DifferenceSet`.
- A difference model accepts the model that it supersedes.
- The header of a written file keeps the IRIs of other models.

## Make a new version

1. Increase the number at the end of the version in `cimxml/pom.xml` of OpenCGMES. Maven keeps a copy of each version, thus a version must never change.
2. Run `mvn -f cimxml/pom.xml install`.
3. Copy the `.jar` and the `.pom` from the local Maven repository to this directory. Write the SHA-1 checksum of each file into a file with the additional extension `.sha1`.
4. Change `opencgmes.version` in `pom.xml` and the table in this file.

After an official release with these changes, use the release and delete this directory.

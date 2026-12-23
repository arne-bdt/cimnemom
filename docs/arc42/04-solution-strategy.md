# 4. Solution Strategy

| Quality goal | Solution | ADR |
|---|---|---|
| Correct data | Atomic commits, and tests that import each export again | [ADR 6](../adr/0006-store-versions-as-immutable-states-and-patches.md) |
| Repeatable results | Immutable states and a log that only gets new lines | [ADR 6](../adr/0006-store-versions-as-immutable-states-and-patches.md) |
| Interoperability | SPARQL protocols, RDF Patch and CIMXML | [ADR 7](../adr/0007-use-the-sparql-protocols-with-version-control.md) |
| Easy operation | One Java program without a database | [ADR 6](../adr/0006-store-versions-as-immutable-states-and-patches.md) |

# 4. Solution Strategy

| Quality goal | Solution | ADR |
|---|---|---|
| Correct data | Atomic commits, and tests that import each export again | [ADR 8](../adr/0008-keep-the-events-in-postgresql.md) |
| Repeatable results | Immutable states, and events that never change | [ADR 8](../adr/0008-keep-the-events-in-postgresql.md) |
| Interoperability | SPARQL protocols, RDF Patch, CIMXML and logical graph names | [ADR 7](../adr/0007-use-the-sparql-protocols-with-version-control.md), [ADR 10](../adr/0010-use-logical-names-for-graphs.md) |
| Independence from a CIM version | The user supplies the schemas, and each dataset contains them | [ADR 12](../adr/0012-keep-the-schemas-in-the-datasets.md) |
| Easy operation | PostgreSQL and containers | [ADR 8](../adr/0008-keep-the-events-in-postgresql.md), [ADR 11](../adr/0011-run-in-containers.md) |

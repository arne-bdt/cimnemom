# 2. Constraints

| Constraint | Source |
|---|---|
| The services store and calculate all times in UTC. Only the length of a day uses a time zone. Only a user interface shows local times. | Decision of the project owner |
| cimnemom uses Java, OpenCGMES and Apache Jena. | [ADR 3](../adr/0003-use-java-for-cimnemom.md) |
| The book operates fully in the browser. | Project owner |
| The files in `resources/` are private. | Project owner |
| The model files use CIMXML (IEC 61970-552). | CGMES, IEC 61970-600-1 |

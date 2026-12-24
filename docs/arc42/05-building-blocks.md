# 5. Building Blocks

See the diagrams [L2-Containers](../generated/diagrams.md#l2-containers), [L3-Store](../generated/diagrams.md#l3-store) and [L3-NMM](../generated/diagrams.md#l3-nmm).

The Java code has three modules in `src/`:

- `core`: the states, the changes, the database connection and the protection from web pages. The two services use it.
- `store`: the SPARQL server with versions. It contains no code for CIM.
- `nmm`: the service for network models. It uses the store only through HTTP. It contains no schema of CGMES.

The files in `docs/design/` contain the design of each capability.

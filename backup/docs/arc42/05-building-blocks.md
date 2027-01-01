# 5. Building Blocks

See the diagrams [L2-Containers](../generated/diagrams.md#l2-containers), [L3-Store](../generated/diagrams.md#l3-store) and [L3-NMM](../generated/diagrams.md#l3-nmm).

The Java code has five modules in `src/`:

- `core`: the states, the changes, the database connection and the protection from web pages. The two services use it.
- `store`: the SPARQL server with versions. It contains no code for CIM.
- `nmm`: the service for network models. It uses the store only through HTTP. It contains no schema of CGMES.
- `powsybl`: a service that calculates [power flows, outages and the free capacity](../design/power-flow.md) with PowSyBl. The other services also operate without it.
- `converter`: a library and a command for the [conversion between CGMES 2.4.15 and 3.0](../design/conversion.md). It uses no other module, and no service uses it at this time.

The directory `src/sparlectra` contains a second module for [power flows and outages](../design/sparlectra.md) with Sparlectra. It is the only part in Julia, and it is optional.

The module `nmm` has one package for each task. The file `package-info.java` in each package tells its purpose. The packages have layers: a package uses only the packages below it. The test `PackagesTest` contains the permitted dependencies, and it fails after a different one.

| Layer | Packages |
|---|---|
| HTTP | `web` |
| Files of other systems, and the archive for them | `exchange`, `delivery` |
| Workflows | `workflow` |
| Moves of objects between models | `move` |
| Projects and the future grid | `project` |
| Datasets and copies for studies | `study` |
| Changes and reviews | `change` |
| Validation | `validation` |
| Calculations in external modules | `calculation` |
| Selection of the data | `context` |
| Users, memory | `access`, `cache` |
| Connection to the store, exchanged models, imports in the background | `store`, `register`, `saving` |
| Base | `model`, `config`, `settings` |

To find the code of a function, start in the package `web`. The annotations of its controllers contain the addresses.

The files in `docs/design/` contain the design of each capability.

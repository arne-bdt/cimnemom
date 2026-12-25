# 25. Separate the views and share diagrams

Date: 2026-12-25

## Status

Accepted

## Context

The server is generic, but diagrams and the map need specific classes. Until now, their code was a part of the pages (`req~view-contracts~1`).

A diagram can show the grids of more than one authority (`req~shared-diagrams~1`). The [header specification of ENTSO-E](https://eepublicdownloads.entsoe.eu/clean-documents/CIM_documents/Grid_Model_CIM/MetadataAndHeaderDataExchangeSpecification_v2.3.0.pdf) permits one authority at most. The [quality rules](https://eepublicdownloads.azureedge.net/clean-documents/digital/Quality_Of_CGMES_Datasets_and_Calculations_v4.1.3.pdf) make it mandatory. We found no official rule for a diagram of several authorities.

## Options

For the owner of a diagram:

1. The authority with the most substations. This is simple, but the authority then publishes objects of others.
2. All authorities. The header does not permit this.
3. One diagram for each authority. No diagram then shows the complete area.
4. Common data with an authority of its own, and links to all grids. A user must select this authority.

For the code:

1. Folders in the web interface. No tool then prevents an import from a page.
2. Packages in the same repository, with a contract. The disadvantage is one more file for each package.
3. Separate repositories. Each change of the interface then needs a release of each package.

## Decision

We will make a diagram of more than one authority common data (option 4). We will use packages in the same repository (option 2). The contract names classes and properties, because a profile can have a different name or version.

## Consequences

- A diagram of one authority stays in its own data.
- The permissions for the authority of a shared diagram decide who sees the names in it.
- All shared diagrams of one authority and one time are one model. A context shows them only if it contains all their grids.
- The header `md:FullModel` cannot mark common data. An import into a different server needs the parameter `kind=common`.
- A different program can use the packages without the pages. They are not in a public registry.
- A new query needs an entry in the contract. A test finds a gap.

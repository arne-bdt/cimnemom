# 9. Decisions

This file is the ADR index. Read it before you open an ADR.

| ADR | Status | Summary |
|---|---|---|
| [0001](../adr/0001-record-architecture-decisions.md) | Accepted | We record important decisions as short ADRs. |
| [0002](../adr/0002-use-text-formats-for-documents.md) | Accepted | We use Markdown, OpenFastTrace items and Structurizr DSL. |
| [0003](../adr/0003-use-java-for-cimnemom.md) | Accepted | We use Java for cimnemom, with OpenCGMES and Apache Jena. |
| [0004](../adr/0004-run-book-examples-in-the-browser-and-compare-with-jena.md) | Accepted | The book uses Comunica and shacl-engine in the browser. CI compares the results with Jena. |
| [0005](../adr/0005-use-vitepress-for-the-book.md) | Accepted | The book uses VitePress to make static pages. |
| [0006](../adr/0006-store-versions-as-immutable-states-and-patches.md) | Superseded | ADR 8 replaces this decision. cimnemom keeps immutable states in memory and one RDF Patch file for each commit. |
| [0007](../adr/0007-use-the-sparql-protocols-with-version-control.md) | Accepted | The interface is the SPARQL protocols with our version control extension. |
| [0008](../adr/0008-keep-the-events-in-postgresql.md) | Accepted | The events and snapshots are in PostgreSQL. The states stay in memory. |
| [0009](../adr/0009-separate-the-store-from-the-nmm-service.md) | Accepted | The store for versions and the NMM service are two services. |
| [0010](../adr/0010-use-logical-names-for-graphs.md) | Accepted | Graphs have names such as `cgmes:model:EQ`. Each query names its graphs. |
| [0011](../adr/0011-run-in-containers.md) | Accepted | The services operate in containers that obey the CNCF recommendations. |
| [0012](../adr/0012-keep-the-schemas-in-the-datasets.md) | Accepted | The user supplies the CIM schemas. Each dataset contains them with their versions. |
| [0013](../adr/0013-separate-working-data-from-exchanged-models.md) | Accepted | The server keeps working data for each authority, profile and scenario time. Only the exchange makes identifiers and headers. |
| [0014](../adr/0014-serve-the-web-interface-without-a-build.md) | Replaced | The NMM service supplies the web interface as static files, without a build. |
| [0015](../adr/0015-keep-each-study-in-its-own-dataset.md) | Accepted | Each study is an independent dataset. |
| [0016](../adr/0016-share-similar-graphs-in-memory.md) | Accepted | The store finds similar graphs and keeps only their differences. A user decides which branches are in memory. |
| [0017](../adr/0017-store-similar-graphs-as-differences.md) | Accepted | A graph in the database refers to a similar complete graph and contains only the differences. |
| [0018](../adr/0018-use-svelte-and-carbon-for-the-web-interface.md) | Accepted | The web interface uses Svelte and the components of Carbon. |
| [0019](../adr/0019-log-in-with-keycloak.md) | Accepted | The NMM service uses OpenID Connect. Keycloak connects Google, Microsoft and directories. |
| [0020](../adr/0020-give-permissions-for-authorities-and-profiles.md) | Accepted | Permissions apply to an authority and a profile. The store applies them to each view and commit. |
| [0021](../adr/0021-describe-profiles-with-dx-prof.md) | Accepted | DX-PROF describes which shapes and data belong together. The NMM service validates rule sets in the background or before an action. |
| [0022](../adr/0022-calculate-diagrams-in-the-browser.md) | Accepted | The browser calculates diagrams from the grid. The same data gives the same identifiers. |
| [0023](../adr/0023-serve-the-map-from-one-local-file.md) | Accepted | The NMM service supplies the map from one file. MapLibre draws it. |
| [0024](../adr/0024-move-dx-prof-to-opencgmes.md) | Accepted | OpenCGMES reads, derives and examines descriptions of profiles. The NMM service keeps the rule sets and executes the validations. |
| [0025](../adr/0025-separate-the-views-and-share-diagrams.md) | Accepted | Diagrams and the map are packages with a contract. A diagram of more than one authority is common data. |
| [0026](../adr/0026-read-large-graphs-from-files.md) | Accepted | The store reads large graphs, first SV, from compact temporary files. PostgreSQL stays the only permanent store. |
| [0027](../adr/0027-keep-each-project-in-a-branch.md) | Accepted | A project is a branch with a target date. The service examines open projects against their parent and against each other. |
| [0028](../adr/0028-connect-calculation-modules-through-http.md) | Accepted | Calculation modules are programs of their own. They use SPARQL, Jelly and links to the exact working data. |
| [0029](../adr/0029-find-the-role-of-the-topology-in-the-data.md) | Accepted | The service finds in the data if a topology is an input or a result. A context can contain node-breaker and bus-branch grids. |
| [0030](../adr/0030-calculate-with-sparlectra-in-a-second-module.md) | Accepted | A second module calculates with Sparlectra. Julia is only in this module and its container. |
| [0031](../adr/0031-read-time-series-through-providers.md) | Accepted | A provider reads one time series database through HTTP. The mapping is working data of an own profile. The NMM service writes the values. |
| [0032](../adr/0032-operate-workflows-with-an-own-engine.md) | Accepted | An own engine in the NMM service operates the workflows. It keeps its state in PostgreSQL and has a fixed list of limits. |
| [0033](../adr/0033-save-imports-in-the-background.md) | Accepted | A client can select that an import is readable before the database contains it. The store saves it from a queue. All other changes wait for the save. |
| [0034](../adr/0034-draw-workflows-with-svelte-flow.md) | Accepted | Svelte Flow draws the workflows. Own code calculates the positions of the steps. |
| [0035](../adr/0035-keep-no-times-in-master-data.md) | Accepted | Master data has no times in the names and in the information. The time in a header gives only the sequence of the versions. |
| [0036](../adr/0036-let-administrators-decide-about-profiles.md) | Accepted | Administrators decide for each profile if it is in the master data, and what one file applies to in a study. |

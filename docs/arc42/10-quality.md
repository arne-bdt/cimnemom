# 10. Quality Requirements

The quality requirements are items in `docs/requirements/`. This table is only an index.

| Quality | Item |
|---|---|
| Correct data | `req~atomic~1`, `req~round-trip~1`, `req~same-iri~2` |
| Repeatable results | `req~read-version~1`, `req~keep-versions~1` |
| Speed | `req~query-time~1`, `req~book-time-limit~3`, `req~book-shacl-time-limit~2` |
| Easy operation | `req~container-images~1`, `req~health~1`, `req~backup~1`, `req~restore~1`, `req~newer-tables~1` |
| Easy use | `req~ui-pages~1`, `req~ui-problems~1`, `req~ui-permissions~5` |
| Size | `req~memory~2`, `req~large-results~1` |
| Security | `req~web-pages~1`, `req~no-remote~1`, `req~book-private-data~1` |

The project owner gave [targets](../studies/size-and-scenario-servers.md#targets-of-the-project-owner) for the size and for the users at the same time. The [numbers for the items](../studies/size-and-scenario-servers.md#proposed-numbers-for-the-quality-requirements) are a proposal. No item contains them.

These measurements exist:

| Subject | Measurement |
|---|---|
| Memory for many grids | [Risks](11-risks.md#risks-and-technical-debt) |
| Large results in files | [ADR 26](../adr/0026-read-large-graphs-from-files.md#result) |
| Power flows and outages | [ADR 30](../adr/0030-calculate-with-sparlectra-in-a-second-module.md#comparison-of-the-speed) |
| Many objects in one table | [CSV files](../design/web-interface-editing.md#csv-files) |
| Random stops of the containers during workflows | [Random stops](../design/workflows.md#random-stops) |

# 10. Quality Requirements

The quality requirements are items in `docs/requirements/`. This table is only an index.

| Quality | Item |
|---|---|
| Correct data | `req~atomic~1`, `req~round-trip~1`, `req~same-iri~2` |
| Repeatable results | `req~read-version~1`, `req~keep-versions~1` |
| Speed | `req~query-time~1`, `req~book-time-limit~3`, `req~book-shacl-time-limit~2` |
| Easy operation | `req~container-images~1`, `req~health~1`, `req~backup~1`, `req~restore~1`, `req~newer-tables~1` |
| Easy use | `req~ui-pages~1`, `req~ui-problems~1`, `req~ui-permissions~4` |
| Size | `req~memory~2`, `req~large-results~1` |
| Security | `req~web-pages~1`, `req~no-remote~1`, `req~book-private-data~1` |

These measurements exist. No item contains a number for the size or for the users at the same time. This is an [open question](../review.md#questions) (Q44).

| Subject | Measurement |
|---|---|
| Memory for many grids | [Risks](11-risks.md#risks-and-technical-debt) |
| Large results in files | [ADR 26](../adr/0026-read-large-graphs-from-files.md#result) |
| Power flows and outages | [ADR 30](../adr/0030-calculate-with-sparlectra-in-a-second-module.md#comparison-of-the-speed) |
| Many objects in one table | [CSV files](../design/web-interface-editing.md#csv-files) |

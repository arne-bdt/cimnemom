# Requirements: Web Interface

The terms are in the [glossary](../glossary.md). The decision is in [ADR 14](../adr/0014-serve-the-web-interface-without-a-build.md).

### Web Interface in the Browser
`req~ui-browser~1`

Status: approved

The server must supply the web interface to a browser without the installation of other software.

Rationale: The user starts one system and opens one address.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Overview of the Working Data
`req~ui-overview~1`

Status: approved

The web interface must show all working data of a dataset by authority, profile and scenario time.

It must mark working data that changed after its last exchange, that uses an older version of other data, or that needs an unknown model.

Rationale: A user must see quickly which data needs work.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Explanation of a Context
`req~ui-context~1`

Status: approved

The web interface must show which working data a context contains, how this data depends on other data, and which data was left out. It must show the reason for each result that was left out.

Rationale: A user can trust an answer only if the selection of the data is visible.

Covers:
- `feat~web-interface~1`
- `feat~contexts~1`

Needs: dsn

### History of Working Data
`req~ui-history~1`

Status: approved

The web interface must show the commits, imports and exports of selected working data in the sequence of their time.

Rationale: The versions of the exchange and the commits of the server are different things. A user must see how they fit together.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Address of a View
`req~ui-address~1`

Status: approved

The web interface must show the same selection again if a user opens the same address again.

Rationale: Users send links to each other.

Covers:
- `feat~web-interface~1`

Needs: dsn

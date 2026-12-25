# Requirements: Local Operation

Without a [login](login.md), these requirements make the server safe for one user on one computer. With a login, they protect the browser of each user.

### Local Connections Only
`req~local-only~1`

Status: approved

The server must accept only connections from the same computer until the operator changes this setting.

Rationale: The login is optional.

Covers:
- `feat~local-operation~1`

Needs: dsn

### Reject Unknown Web Pages
`req~web-pages~1`

Status: approved

If a request comes from a web page that the operator did not permit, the server must reject it.

Rationale: A browser lets each web page send requests to the computer of the user.

Covers:
- `feat~local-operation~1`

Needs: dsn

### Queries from the Book
`req~book-queries~1`

Status: approved

The server must let the web pages that the operator permits send queries, but no changes.

Rationale: The reader of the book can use the examples with their own models.

Covers:
- `feat~local-operation~1`
- `feat~sparql-access~1`

Needs: dsn

### No Requests to Other Servers
`req~no-remote~1`

Status: approved

The server must not send a request to a different server because of a query, an update, shapes or an import.

Rationale: A request could disclose data, or read data that the client cannot get.

Covers:
- `feat~local-operation~1`

Needs: dsn

### Protection in the Browser
`req~response-headers~1`

Status: approved

Each answer must tell the browser to reject scripts from other sources and the display in a different web page.

Rationale: This limits the damage if an attacker finds an error in the web interface.

Covers:
- `feat~local-operation~1`

Needs: dsn

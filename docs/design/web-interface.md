# Design: Web Interface

The web interface only reads data. It uses the same HTTP interfaces as other clients.

### Delivery of the Web Interface
`dsn~ui-delivery~1`

Status: approved

The NMM service supplies static files at the address `/`. The files are HTML, CSS and JavaScript modules without a build and without libraries. The page permits only scripts, styles and requests of its own service.

A name of one part, for example `/app.js`, is a file. All functions of a dataset have a minimum of two parts.

A user can follow a link from a different web page to the start page, because this page contains no data. The [filter](local-operation.md) rejects all other requests from different web pages.

Covers:
- `req~ui-browser~1`

Needs: impl, utest

### Overview Page
`dsn~ui-overview~1`

Status: approved

The page reads `/{dataset}/models`. A row is an authority and a profile, and a column is a scenario time. A cell shows the exchanged version. Data that is valid for a period is in a second table, because it applies to many scenario times.

If there are more than 48 scenario times, the page shows one day, and the user selects the day.

The page marks data as `edited`, `outdated` or `missing`. Data is also `outdated` if it uses other data that is `outdated`. Each mark has a symbol and a word, because some users cannot see the colors.

Covers:
- `req~ui-overview~1`

Needs: impl, utest

### Context Page
`dsn~ui-context~1`

Status: approved

The page reads `/{dataset}/context`. The user selects the authorities, the scenario time, the start and the exchanged version. The page shows these parts:

- The missing models, and the data that needs them.
- The data that was left out, the reason, and a link that starts from this data.
- The selected data as a tree. The first level contains the data that no other data uses. The dependencies of data are only at its first location in the tree.
- The addresses for SPARQL and CIMXML with the same parameters.

If the service cannot make the context, the page shows the message of the service and keeps the form.

Covers:
- `req~ui-context~1`

Needs: impl, utest

### History Page
`dsn~ui-history~1`

Status: approved

The page combines the exchanged models from `/{dataset}/models` with the commits from `/{dataset}/version/history`. An import is directly after its commit in the list, which starts with the newest entry. The page tells the user if the commit of an exchanged model is not in the history of the selected branch.

The page shows a maximum of 100 commits.

Covers:
- `req~ui-history~1`

Needs: impl, utest

### Selection in the Address
`dsn~ui-address~1`

Status: approved

The address of the page contains the complete selection as parameters. The parameters of a context have the same names as in the [HTTP interface](contexts.md). The buttons of the browser for the previous and the next page operate as usual.

Covers:
- `req~ui-address~1`

Needs: impl, utest

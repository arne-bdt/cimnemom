# 10. Use logical names for graphs

Date: 2026-12-24

## Status

Accepted

## Context

A query must tell which graphs it uses. Before, the server calculated a UUID for each graph, and a query without a graph used all graphs together.
The project owner wants named graphs in each query, with names such as `cgmes:schema:EQ`, `cgmes:model:EQ` and `cgmes:header:EQ`. See `req~graph-names~1` and `req~named-graphs~1`.

## Options

1. A logical name for each profile. A query is easy to read, and it operates with each dataset and each version. The disadvantage is that two grids in one dataset need different names.
2. The IRI of the model as the name, as in some other tools. The name is unique. The disadvantage is that each version has a different name, thus a query must first find the name.
3. A UUID from the authority and the profile, as before. The name is constant. The disadvantage is that a person cannot read it.

## Decision

We will use option 1. The names are absolute IRIs with the scheme `cgmes`. If a dataset contains more than one grid, the client adds a name for the grid, for example `cgmes:model:EQ:Belgovia`.
The header has its own graph. Thus a query for the objects does not find the header.
A boundary has the names `cgmes:boundary:EQ` and `cgmes:boundary-header:EQ`. After CGMES 3.0, its profile is the same as the profile of a grid. Common data has the names `cgmes:common:EQ` and `cgmes:common-header:EQ` for the same reason. A dataset can contain more than one boundary. Each of them has its own graphs with the name of the border at the end. The store shows them together as `cgmes:boundary:EQ`. Thus a query does not depend on the names of the borders.
Thus the first part of a name tells the purpose, and the second part tells the profile.
The default graph is empty, and it is not the union of the named graphs.
The book uses the same names.

## Consequences

The examples of the book operate with a dataset of cimnemom without a change.
Tools that expect all data in the default graph must give the graphs in the request, with the parameter `default-graph-uri`.
The scheme `cgmes` is not registered. The names are not addresses on the web.

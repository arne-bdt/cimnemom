# 20. Give permissions for authorities and profiles

Date: 2026-12-25

## Status

Accepted

## Context

The operations to create, read, change and delete depend on the authority and the profile (`req~data-permissions~1`). Secret data is in its own profile, and only some users can see it (`req~secret-profiles~1`). Each graph contains the data of one authority and one profile ([ADR 13](0013-separate-working-data-from-exchanged-models.md)).

## Options

1. The NMM service calculates the permitted graphs, and the store applies them to each view, history and commit. The disadvantage is a header between the two services that must be correct in each request.
2. The NMM service examines and changes the SPARQL queries. The disadvantage is that this is difficult to do correctly for paths, variables for graphs and `FROM`.
3. Apache Jena supplies access control for graphs. The disadvantage is that it does not know our versions, histories and merges.
4. Keycloak keeps the permissions. The disadvantage is that it does not know authorities, profiles and versions, and each decision needs a request.

## Decision

We will use option 1. Keycloak supplies the user, the roles and the groups. The permissions for the data are in the NMM service. If the header is not complete, the store permits nothing.

## Consequences

- The store still knows nothing about users or CIM.
- One graph is the smallest unit. A secret property needs its own profile.
- A user with limited permissions can see fewer models in a context. The report tells this.
- The message of a commit and the names of its author and branch are visible to all users.
- A link in a graph with information can name data that is hidden.

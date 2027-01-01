# 7. Use the SPARQL protocols with version control

Date: 2026-12-23

## Status

Accepted

## Context

Clients need an interface for queries, changes, versions and files.
SPARQL must be the primary interface of cimnemom. See `feat~sparql-access~1` and `feat~parallel-work~1`.
The project owner published drafts of a version control extension for the SPARQL protocols in the repository [CHUCC-server](https://github.com/arne-bdt/CHUCC-server/tree/main/protocol).

## Options

1. The SPARQL 1.1 protocols, with the parameters and paths of the drafts for versions. All SPARQL tools can read the newest version without a change. The disadvantage is that the drafts are not a standard.
2. A REST interface with JSON objects for each CIM class: easy for web developers. The disadvantages are a large interface and a second query language.
3. The Git protocol with RDF files: many tools exist. The disadvantage is that Git compares lines and not triples.

## Decision

We will use option 1. For files, there is the additional path `/{dataset}/cimxml`. For SHACL, there is `/{dataset}/shacl`.

The server differs from the drafts in these points:

- A change is complete before the response. Thus the server returns 201 and not 202.
- An update can also select a version by `tag`.
- The `ETag` of a graph is the commit of the version, and not the last commit that changed the graph.
- A conflict contains the graph, the subject and the predicate, but not the object. The two sides have different objects.
- `POST /version/branches` makes a branch. The body contains `name` and `from`, also for tags.
- The operations reset, rebase, squash, cherry-pick and batch do not exist at this time.

## Consequences

Existing SPARQL clients and the book operate with cimnemom without changes.
We must update the server or the drafts when one of them changes.

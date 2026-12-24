# 9. Separate the store from the NMM service

Date: 2026-12-24

## Status

Accepted

## Context

A SPARQL server with versions is useful for each type of RDF data. The headers, files and rules of CIM are a different topic.
The project owner wants separate modules. See `req~standalone-store~1`.

## Options

1. Two services. The store knows only RDF. The NMM service adds the functions for CIM and uses the HTTP interface of the store. The disadvantages are one more process and the transfer of graphs between the processes.
2. Two libraries in one process. This is quick and simple. The disadvantages are that a user of the store needs Java code to add functions, and that the border between the parts can become unclear.
3. One program, as before. The disadvantage is that nobody can use the store alone.

## Decision

We will use option 1. The Maven modules are `core`, `store` and `nmm`. The NMM service uses only the public interface of the store.
The NMM service is the only address for the clients of a network model. It sends all reads to the store.
For a change, it asks the store for the result without a commit. Then it adds the new model headers and sends all changes in one commit. See `dsn~managed-change~1`.

## Consequences

Each part has its own tests, image and version.
A client that changes data directly in the store can make a model header incorrect. Thus only the NMM service must have access to the store.
An import transfers each changed graph from the store to the NMM service. For Svedala, this is quick. We must measure it with larger models.

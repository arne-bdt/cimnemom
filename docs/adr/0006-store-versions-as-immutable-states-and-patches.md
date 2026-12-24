# 6. Store versions as immutable states and patches

Date: 2026-12-23

## Status

Superseded

[ADR 8](0008-keep-the-events-in-postgresql.md) replaces the files with a database. The immutable states stay.

## Context

The server must keep each version of a dataset and read it by commit, tag or time. See `req~keep-versions~1` and `req~read-version~1`.
Queries must not wait for changes, and a change must be complete or have no effect. See `req~atomic~1`.
A model of a large grid has some millions of triples, and most changes are small.
Apache Jena has no store with versions.

## Options

1. Our own small store: immutable graphs in memory, and a log with one RDF Patch file for each commit. Reads need no lock, and the history is in a standard text format. The disadvantages are that all current data must fit in memory, and that the server reads the full log at the start.
2. Apache Jena TDB2 with one graph for each version: data on disk. The disadvantage is a full copy of the data for each version, or a query rewrite for each request.
3. A relational or an event database with a projection to RDF: good tools for operation. The disadvantages are one more system to operate and results that appear later than the change.

## Decision

We will use option 1. The graphs come from Apache Jena, and the differences between graphs from OpenCGMES. The log uses the library jena-rdfpatch.

## Measured values

The test model has 1.4 million triples in four files. The computer has 12 processor cores.

| Operation | Time |
|---|---|
| Import of all files, 118 MB | 12 seconds |
| Start of the server with this dataset | 12 seconds |
| Small SPARQL update | 0.02 seconds |
| Export of all files as an archive | 7 seconds |

## Consequences

A user can operate the server with only Java and one directory. A backup is a copy of this directory.
The memory limits the size of the datasets. Section 11 of the arc42 documents contains this risk.
The package `version` hides the store. We can replace it, for example with a store on disk, and keep the interfaces.

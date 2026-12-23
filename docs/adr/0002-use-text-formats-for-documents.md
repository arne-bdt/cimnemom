# 2. Use text formats for documents

Date: 2026-12-22

## Status

Accepted

## Context

People and coding agents read and change the same documents.
The documents must be small, and automatic checks must find errors.
The team did not select a programming language or a build tool.

## Options

1. Markdown for all documents: simple, but it has no traces and no architecture model.
2. AsciiDoc for all documents: good for books, but it does not add traces or an architecture model.
3. Markdown, OpenFastTrace items and Structurizr DSL: three formats, but tools can check each of them.

## Decision

We will use option 3. We will start the tools from the command line and not from a build tool.

## Consequences

The documents do not depend on a build tool. The tools need Python and Java 21.
OpenFastTrace has the GPL-3.0 license. We use it only as a separate program and do not distribute it.

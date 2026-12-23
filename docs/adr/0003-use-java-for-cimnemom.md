# 3. Use Java for cimnemom

Date: 2026-12-23

## Status

Proposed

## Context

Open question Q1 asks which programming language and which build tool we use.
RDF, SPARQL and SHACL have the highest priority for cimnemom.
OpenCGMES and Apache Jena are Java libraries. They already contain functions for CIM, RDF, SPARQL and SHACL.
No approved requirements have an effect on this decision at this time.

## Options

1. Java only: one language and one build tool, and direct use of the two libraries. The disadvantage is that we do not use Rust, which the project owner initially preferred.
2. Rust only: one language, but we cannot use OpenCGMES and Apache Jena directly. We must find or write replacements.
3. Java for parts that use these libraries, and Rust for other parts: we use the libraries again. The disadvantage is that we must maintain two languages, two build tools and the interface between them.

## Decision

We will use option 1, because the work on RDF, SPARQL and SHACL comes first.

- We will use Java 25, Spring Boot and Maven.
- Before we write a function, we examine OpenCGMES and Apache Jena. If one of them supplies the function, we use it.

This decision does not apply to the book "Semantic Guide for CIM/CGMES". The book must run in the browser. Open question Q2 is about its technology.
The documentation tools stay in Python.

## Consequences

Developers and CI need only one language and one build tool for cimnemom.
We write less code for RDF, SPARQL and SHACL, but we depend on the quality and the releases of the two libraries.
If a part needs Rust later, a new ADR must give the reason.

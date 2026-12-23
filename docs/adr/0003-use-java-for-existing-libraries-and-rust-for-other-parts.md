# 3. Use Java for existing libraries and Rust for other parts

Date: 2026-12-23

## Status

Proposed

## Context

Open question Q1 asks which programming language and which build tool we use.
OpenCGMES and Apache Jena are Java libraries. They already contain functions for CIM, RDF, SPARQL and SHACL.
The project owner wants to use these libraries again and prefers Rust for all other parts.
No approved requirements have an effect on this decision at this time.

## Options

1. Java only: one language and one build tool, but it does not follow the preference for Rust.
2. Rust only: one language, but we cannot use OpenCGMES and Apache Jena directly. We must find or write replacements.
3. Java for parts that use these libraries, and Rust for other parts: we use the libraries again. The disadvantage is that we must maintain two languages and two build tools.

## Decision

We will use option 3.

- Before we write a function, we examine OpenCGMES and Apache Jena. If one of them supplies the function, we use it.
- A part that uses these libraries uses Java 25, Spring Boot and Maven.
- All other parts use Rust and Cargo, unless a new ADR gives a reason for a different language.

## Consequences

We write less code for RDF, SPARQL and SHACL.
CI must build and test two languages. Developers must know the two languages.
Java and Rust parts need a clear interface between them. A different ADR must select this interface.

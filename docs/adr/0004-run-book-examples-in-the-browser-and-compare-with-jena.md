# 4. Run book examples in the browser and compare them with Jena

Date: 2026-12-23

## Status

Proposed

## Context

The book "Semantic Guide for CIM/CGMES" must run fully in the browser and contain executable SPARQL statements.
A reader can also want to use the examples with data on a local Apache Jena Fuseki server, or later with cimnemom.
The examples must give the same results in the browser and in Apache Jena, which cimnemom uses ([ADR 3](0003-use-java-for-cimnemom.md)).
No approved requirements have an effect on this decision at this time.

We compared libraries with Fuseki 6.4.0. The test used 20 SPARQL queries and one set of SHACL shapes on a small synthetic data set.

| Library | Result |
|---|---|
| Comunica 5.6.1 | 18 results had the same text. The other two were a float and a decimal with a different text form. |
| Oxigraph 0.5.14 | 19 results had the same text. The other one was a decimal with a different number of digits. |
| shacl-engine 1.1.6 | It found the same four violations, and one of them came from a SPARQL constraint. |

## Options

1. Comunica and shacl-engine: JavaScript only, and shacl-engine already uses Comunica. The disadvantages are different text forms of some numbers and an unknown speed with large data.
2. Oxigraph and shacl-engine: the nearest results to Jena. The disadvantages are a WebAssembly file of 4.4 MB and a second SPARQL engine, because shacl-engine uses Comunica.
3. rdflib.js: one library for RDF data. Its documentation says that it supports only a part of SPARQL, thus it cannot run the examples.
4. A public SPARQL server: the same engine as cimnemom. The disadvantages are the cost, the maintenance and a book that does not work without the server.

## Decision

We will use option 1.

- By default, the examples use Comunica and shacl-engine with sample data that is part of the book.
- Optionally, a reader can enter the address of a SPARQL endpoint. The book sends only read queries to it and always shows which data source is active.
- CI runs each example with Apache Jena and with the browser libraries. CI fails if the results are different. It compares numbers by value and not by text.

## Consequences

The book does not need a server, and a static host such as GitHub Pages is sufficient.
Authors can use only SPARQL and SHACL functions that give the same results in Jena and in the browser.
The book needs JavaScript tools, and the comparison in CI also needs Java.
An endpoint must permit requests from the address of the book (CORS). Fuseki 6.4.0 did this without configuration in our test. cimnemom must also do this.
Chrome asks the reader for permission before a page connects to a local address. Safari possibly prevents a connection from an HTTPS page to `http://localhost`.
We did not do a test in a browser. We must do this test before we write the endpoint function.

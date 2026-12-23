# 5. Use VitePress for the book

Date: 2026-12-23

## Status

Accepted

## Context

The book needs a tool that makes static pages from Markdown ([ADR 2](0002-use-text-formats-for-documents.md)).
The pages contain interactive examples that use JavaScript libraries and Web Workers ([ADR 4](0004-run-book-examples-in-the-browser-and-compare-with-jena.md)).
The pages must be applicable for GitHub Pages.

## Options

1. VitePress: Markdown, search in the browser and a build tool (Vite) that can make bundles of libraries and workers. The disadvantage is that large page changes need knowledge of Vue.
2. mdBook: one small program and simple Markdown. The disadvantage is that it does not make JavaScript bundles, thus we need a second build tool.
3. Docusaurus: many functions for documentation. The disadvantage is that it needs knowledge of React and has more parts to maintain.

## Decision

We will use option 1.
The example component is a custom HTML element without Vue code. Thus we can change the page tool later and keep the examples.

## Consequences

One tool makes the pages, the search and the bundles.
The project needs Node.js for the book, in addition to Java and Python.
We must update VitePress and its libraries regularly.

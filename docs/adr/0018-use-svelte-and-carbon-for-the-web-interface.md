# 18. Use Svelte and Carbon for the web interface

Date: 2026-12-25

## Status

Accepted. It replaces [ADR 14](0014-serve-the-web-interface-without-a-build.md).

## Context

The first web interface only read data, and it used no libraries. The [plan](../roadmap.md#steps-of-the-web-interface) contains forms, large tables and imports (`req~ui-object~1`, `req~ui-files~1`). ADR 14 tells us to examine a framework before we write such pages. The project owner decided to use Svelte with the components of the Carbon design system.

## Options

1. Svelte with Carbon. The components support the keyboard and screen readers, and there is a dark theme. The result needs no library at run time. The disadvantages are a build with Node.js, and that the library for Carbon is not at version 1.0. A new version can contain incompatible changes.
2. JavaScript modules without libraries, as before. There is no build. The disadvantage is that we must write and test each element of a form.
3. Vue, which the book uses. The project then has one framework. The disadvantage is that we need a different library for the components.

## Decision

We will use option 1. The project owner made this decision. The functions without a document stay in `src/ui/lib`, and they do not import Svelte.

The NMM service still supplies the files, and the pages use only the public HTTP interfaces.

## Consequences

- The container build has one more stage with Node.js. The images contain only the result.
- A Java build without `npm run ui:build` makes a service without a web interface. The Java tests use a small test page.
- `src/ui` has its own list of libraries, because the book needs a different version of the build tool Vite.
- The version of the library for Carbon is fixed. An update is a separate change with its own tests.
- No package can execute a program during the installation. The library for Carbon contains such a program for usage data.
- The tests with browsers use the complete system. They find errors between the pages and the services.

# 14. Serve the web interface without a build

Date: 2026-12-24

## Status

Replaced by [ADR 18](0018-use-svelte-and-carbon-for-the-web-interface.md)

## Context

A user must see the models, their versions and their dependencies in a browser (`req~ui-overview~1`, `req~ui-context~1`, `req~ui-history~1`). The first version only reads data and has three pages. The server has no login and accepts only requests from its own pages (`req~web-pages~1`).

## Options

1. JavaScript modules without libraries, supplied by the NMM service. There is no build and no dependency that needs updates. The disadvantage is that we write the code for the elements of a page.
2. A framework such as Vue, with a build. The book uses Vue, and complex forms become easier. The disadvantage is that the Java build then needs Node.js, and the image contains many more libraries.
3. HTML pages from the server, for example with Thymeleaf. There is little JavaScript. The disadvantage is a second interface next to the HTTP interface, with its own tests.
4. A separate container for the web interface. Its releases are independent. The disadvantage is one more service, and requests between two origins.

## Decision

We will use option 1. The pages use only the public HTTP interfaces. The functions that calculate the content of a page are in one module, `model.js`, that does not use the document of the browser.

## Consequences

- One service, one address and one image are sufficient.
- The public HTTP interfaces must supply all information that a user sees. Other clients get the same information.
- Pages for changes of data need more complex forms. Before we write them, we examine option 2 again. The module `model.js` stays usable.

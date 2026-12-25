# 22. Calculate diagrams in the browser

Date: 2026-12-25

## Status

Accepted

## Context

Many models contain no data of the profile DL, and then a user sees no diagram. The project owner wants diagrams from the data of the grid (`req~generated-diagrams~1`). The same data must always give the same diagram and the same identifiers.

## Options

1. Our own calculation in the browser, as functions without a document. The result goes to the server as a usual change. The disadvantage is that we must write and maintain the calculation.
2. [PowSyBl](https://powsybl.readthedocs.io/projects/powsybl-diagram/stable/single_line_diagrams/index.html) on the server. It has more functions for special bays. The disadvantages are a second model of the grid in memory, and a result in SVG and not in DL. The NMM service must also stay independent of CGMES schemas.
3. A general library for graphs in the browser. It does not know busbars and bays, and it does not guarantee the same result in each version.

## Decision

We will use option 1. The identifiers are UUIDs with version 5. The namespace for them is in `src/ui/packages/diagrams/uuid.js`.

## Consequences

- The server does not change. All clients can use the diagrams, because they are usual data.
- A change of the names or of the namespace gives new identifiers. Then an old diagram stays next to the new diagram.
- A change of the calculation moves the parts of old diagrams at the next calculation. The identifiers stay.
- A client without a browser cannot make diagrams. The functions need no document, thus a program with Node.js can use them.
- The calculation does not find the best drawing for each substation. Some lines cross.

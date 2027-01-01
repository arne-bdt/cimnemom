# 24. Move DX-PROF to OpenCGMES

Date: 2026-12-25

## Status

Accepted

## Context

The NMM service contained all code for DX-PROF ([ADR 21](0021-describe-profiles-with-dx-prof.md)). The largest part of it knows nothing about cimnemom: it reads descriptions, analyzes shapes, and finds the necessary schemas and data (`req~profile-descriptions~1`, `req~profile-shapes~1`). Other tools for CIM need the same functions. The project owner asked if this code is in OpenCGMES.

## Options

1. Move the general part to OpenCGMES. The disadvantage is one more change that our own build contains until there is an official release.
2. Keep all code in the NMM service. The disadvantage is that no other tool can use it, and that two projects could write the same analysis.
3. Make a separate library in this repository. The disadvantage is one more library with a small number of users. The analysis needs the internal functions of `cimvocabcheck-core` in each case.

## Decision

We will use option 1.

| Part | Contains |
|---|---|
| `cimxml` in OpenCGMES | One description: read, make, write |
| `cimvocabcheck-core` in OpenCGMES | The analysis of the shapes, the dependencies, the findings, a new description, and the plan of a validation |
| NMM service | The names of the graphs, the versions, the cache, the rule sets, the interface, and the execution of the validations |

## Consequences

- The library works with names that the caller supplies. It knows no context, no authority and no permission.
- The interface of the service does not change. The records of the service define its form, thus a change in the library cannot change the answers without a decision.
- A person must make one more pull request for OpenCGMES.

# 13. Separate the working data from the exchanged models

Date: 2026-12-24

## Status

Accepted. For datasets with the type master data, [ADR 35](0035-keep-no-times-in-master-data.md) replaces these parts:

- The scenario time in the key of working data.
- The section "Two types of change". In master data, each change is a commit.
- The scenario time as a selection in a context. In master data, data applies to each time.

## Context

A client needs the data of one or more authorities at one scenario time. The models refer to each other with the identifiers in their headers.
Before this decision, each change of a model made a new identifier. The other models then referred to an identifier that the dataset no longer contained.
CGMES is a standard for the exchange. The project owner wants separate rules for the data in the server and for the exchanged models. See `req~working-data~1`, `req~model-identity~1` and `req~context~1`.

## Options

1. The header of the exchange controls the data in the server, as before. This needs only one concept. The disadvantage is that each small change makes a new model, and all models that depend on it are then incorrect.
2. Each model is a graph that never changes, and its identifier is the name. All references stay correct. The disadvantages are many copies of large graphs, and that a client must always make a new model.
3. The server keeps working data for each authority, profile and scenario time, and the commits are its versions. A register connects each exchanged model with a commit. The disadvantage is a second concept that people must learn.

## Decision

We will use option 3.

**Working data.** Its key is the purpose, the profile, the authority and the scenario time. It has links to the other working data that it uses. Each link contains the commit of the other data at this time. A change makes a commit, but no identifier and no header.

**Register.** It connects the identifier of an exchanged model with the working data, the commit and the header. An import adds the received identifier. An export makes a new identifier and a higher version, but only if the data or its dependencies changed.

**Context.** A request selects the authorities and the scenario time. The parameters stay outside the SPARQL text, thus a query stays portable. The service resolves the context in this sequence:

1. Take the newest inputs of the authorities, for example EQ and SSH.
2. Follow their links to all other data. The authority and the time do not limit this data.
3. Add a result, for example SV, only if its links agree with the selected data.

With `start=SV`, the newest SV is the start, and each link selects the exact commit. With `version` or `model`, the context contains the exchanged models.

The project owner later decided an exception for [boundaries and common data](../design/contexts.md#versions-of-boundaries-and-common-data). The scenario time selects their version, and not a link.

**No automatic selection from the query.** The service examines which graphs a query names, but only to report an error. If the query selected the start, an optional part of a query could change the values of all other parts.

**Two types of change.** A correction is a commit, and it applies to each scenario time that uses the data. A change of the real grid is new working data with a later scenario time.

**The store stays independent of CIM.** It supplies views: a view gives a name to graphs from different commits. The NMM service calculates the view.

## Consequences

A query uses the same names for each context, for example `cgmes:model:EQ`.
After a change of an input, the results are missing in the context until a module calculates them again.
A changed EQ is immediately active for each SSH with a link to it. The SSH can then lack values for new equipment. A validation must find this.
Datasets from older versions of cimnemom need a new import.
The settings tell which profiles contain results. For the topology, [ADR 29](0029-find-the-role-of-the-topology-in-the-data.md) replaces this: the service finds its role in the data.

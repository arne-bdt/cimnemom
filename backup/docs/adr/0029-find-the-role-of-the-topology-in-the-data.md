# 29. Find the role of the topology in the data

Date: 2026-12-27

## Status

Accepted. This decision replaces the last sentence of [ADR 13](0013-separate-working-data-from-exchanged-models.md): "The operator must tell which profiles contain results."

## Context

The topology (TP) tells where each terminal has its connection. Its role depends on the type of the grid:

- **Node-breaker:** the equipment (EQ) contains connectivity nodes and switches. A program calculates TP from them, thus TP is a result.
- **Bus-branch:** the equipment contains no connectivity nodes. Nobody can calculate TP, thus it is an input. Without it, no terminal has a connection.

Before this decision, a setting gave one role for the complete service. In a bus-branch grid, TP then left the context after each change of EQ. One dataset and one context can contain the two types, and the project owner needs this. In such a context, PowSyBl used the old topology of all authorities. After a change of the switches, the flows were incorrect, but the power flow told that it had converged.

## Options

1. One setting for the complete service, as before. It is not correct for data with the two types.
2. A setting for each authority. A user must know the type. If the user forgets the setting, a calculation is incorrect without a message.
3. The profiles in the header of EQ. In CGMES 3.0, they do not tell the type.
4. The links of TP. In CGMES 2.4.15, TP names only EQ, also in a node-breaker grid.
5. The service examines the data. The disadvantage is one query for each version of the equipment.

## Decision

We will use option 5. A topology is an input if it connects at least one terminal that has no connection in the equipment. In all other cases, it is a result. The names of the profile and of the properties are settings, thus the program contains no name from CGMES. The [design](../design/contexts.md#role-of-a-topology) contains the details.

The server does not reject a result that replaces an input. One terminal without a node changes the role of the topology of a complete grid. Then the server would reject each correct result. Instead, a [module](../design/power-flow.md#interface-of-a-module) never writes a topology for an authority whose topology is an input.

The PowSyBl module reads a mixed grid as a node-breaker grid. There, a terminal without a connectivity node uses its topological node.

## Consequences

A user does nothing. The role follows the data when an authority changes the type of its grid.
All parts of the service that need the role ask one class: contexts, copies, projects, and the list of models.
For a bus-branch grid with one topology for all times, the administrator makes two decisions. TP is in the master data, and one file applies to the whole study.
If a node-breaker grid has one terminal without a connectivity node, and TP connects it, the old topology stays in the context. The report gives the reason. The PowSyBl module then cannot store a result if the switches or the equipment need a new topology. Its error message names a terminal, and the user must correct EQ.
A CGMES 2.4.15 topology does not name SSH. Thus in a node-breaker grid, it stays in the context after a change of the switches. The PowSyBl module does not use it, but other clients can.
A bus-branch model in CGMES 3.0 usually contains connectivity nodes. Then its topology is a result, and a stored power flow replaces its nodes.

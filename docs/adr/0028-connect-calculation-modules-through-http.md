# 28. Connect calculation modules through HTTP

Date: 2026-12-26

## Status

Accepted. The [design](../design/power-flow.md) contains the parts that exist.

## Context

External modules calculate the power flow. The first one uses PowSyBl. The project owner also plans modules for Sparlectra and Power Grid Model. PowSyBl uses Java, Sparlectra uses Julia, and Power Grid Model uses C++ and Python.

A user can select a different module for each dataset, and compare the results of two modules. The user must also see and change the parameters of each module. In a scenario, the user selects one time, some times or all times, and the calculations operate at the same time.

The exchange must be quick. PowSyBl reads CGMES files with SPARQL in its own memory, and it writes its results only as XML.

## Options

1. A Java interface in the NMM service. This is quick, but it permits only Java, and an error in a module can stop the service.
2. CIMXML files between the service and each module. Each program for CGMES can read them, but the service writes and the module reads XML for each calculation.
3. HTTP with SPARQL queries and the binary format Jelly. Each module is a program of its own.

## Decision

We will use option 3. Option 2 stays possible, because the [export](../design/model-exchange.md) exists.

### Data

- A module reads a [context as files](../design/power-flow.md#one-graph-for-each-model). It selects one commit for all its queries.
- A result is a list of statements in Jelly. It names the exact working data that the module used. Thus the service knows when a result is old.
- A result is working data. Only an export makes an exchanged model from it.

### Modules at the same time

- The configuration contains a list of modules, each with a name and an address. A user selects a module for each calculation, and the service remembers it. A default for each dataset is possible later.
- Each module describes itself: its name, its version, and its parameters with a type, a default, the permitted values and an explanation. The web interface makes the form from this description. Thus a new module needs no change of the web interface.
- Each calculation puts its result into a temporary branch. Thus the results of two modules do not replace each other, and a user can compare them. The user then accepts one result, and this merges the branch.
- The history of the branch contains the module, its version, the changed parameters and the commit of the inputs.
- A calculation has one time or a list of times. The results of all times are in the same temporary branch. A setting of each module limits the number of its runs at the same time. A setting of the service limits the open calculations of a user.

### PowSyBl

We use the conversion of PowSyBl with its own queries. We replace only its internal database. The tests compare the network with the network from the files.

We measured a grid with 95 MB of EQ, SSH, TP and SV in CIMXML. The computer has 12 processor cores.

| Measurement | Time |
|---|---|
| Network from the files, with the internal database of PowSyBl | 7.1 s to 9.8 s |
| Network from the NMM service, first time | 9.1 s |
| Network from the NMM service, later | 5.5 s to 6.6 s |
| – all queries, at the same time | 1.8 s |
| – only the conversion in PowSyBl | approximately 4 s |
| New values of all loads, for a network in memory | 0.3 s |
| – the power flow after this change, with the network cache of OpenLoadFlow | 0.11 s to 0.17 s |
| Results as Jelly | 0.6 s |
| Results from the module into the database in memory | 1.5 s |
| 16 times of this grid, for networks in memory, with four calculations in parallel | 18.6 s |
| – the same, but with one upload for each result | 27.5 s |

The module does not use the network cache of OpenLoadFlow any more, because it gave [wrong results](../design/power-flow.md#powsybl-networks-in-memory). The two rows for 16 times also contain its effect, and nobody measured them again. We measured the repeated power flow again with the model RealGrid of CGMES 3.0. It needed 0.12 s to 0.19 s with the cache, and 0.41 s to 0.60 s without it. The time of the update stays the same.

The two networks are identical. All 432,804 lines of their XML form are the same.

We also examined if queries of our own are quicker. If a query names the graph and does not use the union of all graphs, it needs 86% to 30% of the time. But the conversion operates during the queries, thus the import becomes less than one second quicker. We keep the queries of PowSyBl, because each new version can change them.

We then replaced the union of Jena in the store with our own union, and measured again. The results of all 71 queries are the same in the first three rows:

| Union of the four models | Time of all queries, one after the other |
|---|---|
| Union of Jena | 3.3 s |
| Our union. It examines equal statements only if two models contain a result | 3.0 s |
| Our union, without the models that do not contain the property | 2.9 s |
| A union that does not examine equal statements | 3.2 s, with 21% too many rows |

EQ, SSH and TP contain the same statements about the class of an object. Thus the examination is necessary, and it needs almost no time.

## Consequences

- A module can use any language with HTTP and Jelly, or CIMXML.
- An error in a module has no effect on the NMM service.
- PowSyBl has the license MPL 2.0. Only the module contains it. The services do not.
- Most of the time is now in PowSyBl. Thus the module [keeps the network in memory](../design/power-flow.md#powsybl-reads-only-the-changes) and reads only new SSH values.
- PowSyBl solves its equations with the library KLU. It keeps the sequence of the unknowns between two iterations. We measured CSparseJ 1.1.1 with the same matrix, and it was slower in each step. All matrix calculations need only 16% of the time of a power flow, thus a different library has almost no effect.
- A calculation that starts from the voltages of an SV model can fail, because the model does not always agree with the SSH data. The module then needs a second attempt with a different start.
- The library for Jelly results is new. The usual formats stay available.
- PowSyBl 7.5.1 has two errors that the module avoids. Its class for a row compares only the names of the columns, thus a set can lose rows. It writes injections for the slack nodes that it cannot read again in a node-breaker grid.

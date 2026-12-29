# Network Equivalents for Edge Models

Date: 2026-12-28

A user studies one part of a grid and wants to replace the neighbor by a small model. This document tells which replacements exist, how large their errors are, and what cimnemom can do with them. It gives the details of step F4 in the document about [frames](frames-and-conversion.md#steps-for-frames). "Scenario" is the old name of a [study](../glossary.md) in this document. An agent wrote it. It is not a specification, and nothing of it is in the code.

The project owner expects equivalent injections at the new boundaries, calculated with a method from the literature.

## Answer in short

1. An **injection** at each boundary node is easy to calculate. It is the power that flows across the boundary in a known state.
2. Injections alone are correct only for that state. After a load increase of 10 % in the kept part, one branch was wrong by 33 MW to 424 MW in five test cases.
3. A better equivalent also contains branches between the boundary nodes. They keep most of the reaction of the neighbor. The usual methods are **Ward**, **extended Ward** and **REI**.
4. No method was the best in all grids. Thus cimnemom must measure the quality of each equivalent and show it.
5. No equivalent shows an outage inside the neighbor. This needs the full data of the neighbor.

**Recommendation:** build injections and the quality test first. Then add an external module for the extended Ward and REI. Always keep the full model.

## The methods

Think of two rooms with several water pipes between them. You remove the second room and continue to work in the first one.

| Method | Picture | Calculation |
|---|---|---|
| Injections | A pump on each open pipe gives the flow of today. If you close a pipe in the first room, the pumps do not react | Power flow of the full model. Read the flows at the boundary |
| Ward | New pipes connect the open pipes. They have the resistance of the second room. Water can go around | Remove the inner nodes from the matrix of the grid ([Kron reduction](https://arxiv.org/pdf/1102.2950)). This gives branches, shunts and corrected injections |
| Extended Ward | Each open pipe also gets a small pressure controller, because the second room had some | Ward, and an inner node behind a reactance that holds the voltage. If the calculated reaction is almost zero, the boundary node gets no inner node |
| REI | All pumps of the second room become one or two imaginary pumps | Imaginary nodes for groups of generators and loads, then the Kron reduction |

A **boundary node** is a node where the kept part and the neighbor meet. The **slack** is the node that supplies the missing power in a calculation.

| Question | Injections | Ward | Extended Ward | REI |
|---|---|---|---|---|
| State from which it comes | Exact | Exact | Exact | Exact |
| Outage in the kept part, or a transfer through the neighbor | Lost | Mostly kept | Mostly kept | Depends on the groups |
| Voltage support by the neighbor | Lost | Lost | Approximately | Approximately |
| Outage in the neighbor | Lost | Lost | Lost | Lost |
| Short-circuit power | Lost | Lost | Lost | Not tested |
| New branches for a new hour | – | Only after a change of the switches | Only after a change of the switches | Also after a change of generation or load |

## Tests

The full model is the truth. The test replaced the neighbor, changed the kept part, and compared each branch and each voltage. The program is a small power flow in Python. An independent repetition gave the same numbers for the outages.

| Case | Kept nodes | Removed nodes | Boundary nodes |
|---|---|---|---|
| A: SmallGrid, cut into two halves by a program | 61 | 62 | 12 |
| B: ReliCapGrid, kept part "Espheim" | 128 | 129 | 4 |
| C: ReliCapGrid, kept part "Svedala" | 100 | 154 | 7 |
| D: RealGrid, one region | 925 | 5,126 | 36 |
| E: RealGrid, a different region | 989 | 5,062 | 40 |

### Outages of one branch

The number is the largest error of a branch in MW. "95 %" means: 95 % of the outages have a smaller error. Outages without a result are not in the 95 % value.

| Method | A: 95 %, worst | B: 95 %, worst | C: 95 %, worst | D: 95 %, worst | E: 95 %, worst |
|---|---|---|---|---|---|
| Injections | 48, 167 | 18, 184 | 287, 706 | –, 756 | –, 684 |
| Ward | 1.5, 4.6 | 1.9, 16 | 9.9, 17 | 7.7, 35 | 3.7, 23 |
| Extended Ward | 1.6, 4.7 | 1.0, 7.9 | 7.8, 13 | 4.1, 85 | 3.0, 29 |
| REI, 2 imaginary nodes | 2.1, 6.7 | 6.3, 96 | 52, 166 | 1.6, 26 | 1.0, 22 |

A to C contain all outages. D and E contain all tie lines and a sample of the other branches. Their 95 % values give each group its correct weight. We did not calculate them for the injections. The two groups are very different:

| Worst error in MW | D: outage inside | D: outage of a tie line | E: outage inside | E: outage of a tie line |
|---|---|---|---|---|
| Injections | 66 | 756 | 42 | 684 |
| Ward | 12 | 35 | 14 | 23 |
| Extended Ward | 4.5 | 85 | 3.0 | 29 |
| REI, 2 imaginary nodes | 1.6 | 26 | 4.9 | 22 |

Worst error of a voltage in p.u. (0.01 p.u. is 4 kV in a grid of 400 kV):

| Method | A | B | C | D | E |
|---|---|---|---|---|---|
| Injections | 0.143 | 0.052 | 0.018 | 0.021 | 0.026 |
| Ward | 0.009 | 0.061 | 0.058 | 0.011 | 0.018 |
| Extended Ward | 0.009 | 0.008 | 0.003 | 0.003 | 0.003 |
| REI, 2 imaginary nodes | 0.005 | 0.016 | 0.061 | 0.004 | 0.006 |

- The extended Ward has the smallest voltage error in four of five cases. In case A, REI is better.
- REI is better for active power in the large grid, and much worse in B and C. One method for all grids is thus not safe.
- **Injections gave no result in 20 of 529 outages.** Usually, the outage separates a piece that is connected only through the neighbor. Ward had one such case, and the extended Ward none.

### Other changes

Largest error of a branch in MW:

| Change in the kept part | Method | A | B | C | D | E |
|---|---|---|---|---|---|---|
| Load +10 % | Injections | 33 | 101 | 424 | 250 | 56 |
| | Extended Ward | 0.8 | 0.3 | 1.0 | 48 | 21 |
| | REI, 2 nodes | 2.2 | 0.5 | 29 | 23 | 4.6 |
| Outage of a generator, worst case | Injections | 21 | 344 | 372 | 276 | 237 |
| | Extended Ward | 1.6 | 2.7 | 4.8 | 67 | 35 |

**The slack was always in the kept part.** In a real interconnection, the neighbor supplies most of the power after the outage of a generator. Then the flows on the tie lines are different. Thus the last two rows do not prove that the extended Ward is sufficient for changed generation.

**Outages in the neighbor:** the true change was up to 642 MW, and all methods miss it completely.

**Short circuit:** with a simple model, injections gave 18 % to 73 % too little power near the boundary. A reduction that contains the sources had no error. A short-circuit calculation thus needs its own equivalent. The model is not a calculation by IEC 60909.

### 24 hours

The load followed a daily curve. One line of the neighbor was out of service in some hours. These tests used A to C:

| Procedure with the extended Ward | Error before an outage, worst hour | Worst error after an outage (A, B, C) |
|---|---|---|
| One equivalent for all hours | 109 to 132 MW | Not useful |
| Same branches, new injections each hour | 0 | 2.2, 37, 7.9 MW |
| New equivalent each hour | 0 | 1.7, 1.1, 7.9 MW |

New injections are thus necessary for each hour. New branches are necessary after a change of the switches in the neighbor. In a [real grid](size-and-scenario-servers.md#test-grids), no two of 24 hours had the same topology. **Thus plan a new equivalent for each hour as the usual case.** The calculation is short: 0.02 s to 0.12 s for the size of D and E, after the power flow of the full model. The computer had a load average of 6 to 12.

For REI, a change of generation is sufficient to make the branches old. In case A, two units of the neighbor stopped. The worst error was 15 MW with old branches and 6 MW with new ones.

### The way through CIM files

We wrote case B as EQ, SSH and TP and loaded it into PowSyBl 1.18 with the files of the kept part. PowSyBl needed no change. After 184 outages, the 95 % value was 0.6 MW for Ward and for the extended Ward. The worst errors were 336 MW (injections), 9.0 MW (Ward) and 3.9 MW (extended Ward).

**A trap for such a test:** in a node-breaker grid, "open a line and connect it again" does not restore all switches. In a first version of our test, 13 switches stayed different and caused an error of 4.5 MW. Each outage must start from the unchanged state. The outages of cimnemom use the security analysis of OpenLoadFlow and not such commands.

## When is which method sufficient?

| Task | Sufficient |
|---|---|
| Look at a state, or exchange it | Injections |
| Changes far from the boundary | Injections, if the quality test agrees |
| Outages in the kept part, changed load, voltage | Extended Ward or REI, whichever has the better quality test |
| Changed generation | Not decided. A test with a shared slack is necessary |
| Outages in the neighbor that have an effect here | Full data of the neighbor |
| Short circuit | A reduction with sources, as separate data |
| Stability and other dynamics | None of these |

## Available software

| Software | What it can do | License |
|---|---|---|
| [PowSyBl](https://powsybl.readthedocs.io/projects/powsybl-core/en/stable/grid_features/extraction.html) | Cuts a part of a grid and puts injections at the cut. No Ward, no REI | MPL-2.0 |
| [pandapower](https://pandapower.readthedocs.io/en/stable/gridequivalent/gridequivalent_overview.html) | Ward, extended Ward, REI. **In version 3.5.6, the extended Ward loses the branches between the boundary nodes** (error 34 MW, own program 0.84 MW) | BSD-3 |
| Sparlectra | Reads equivalent branches and injections, but no equivalent shunts. No reduction | Apache-2.0 |

Own code for all methods needs approximately 150 lines and a library for sparse matrices.

## How CIM stores an equivalent

`EquivalentNetwork` is the group. `EquivalentBranch` (r, x) and `EquivalentShunt` (g, b) are in EQ. `EquivalentInjection` is in EQ, and its power is in SSH. The test showed these rules:

1. The impedances are in EQ. A new equivalent thus needs new EQ data.
2. An injection must not control the voltage directly at a boundary point, except for HVDC (rule `EquivalentInjection.regulationCapability:notHvdc`). The controller of the extended Ward is thus at an inner node, and this node needs its own voltage level.
3. **A branch between two voltage levels**, for example 400 kV and 220 kV, is usual after a reduction. An equivalent branch has no ratio, thus its base voltage decides the values in ohm. The test used the higher voltage. A wrong base voltage gave an error of 26 MW. Each target program needs a test for this.
4. PowSyBl needs symmetrical branches. The small difference that phase shifters cause goes into the injections.
5. Each grid model already has an injection at each boundary point. An edge model must replace them, and not add to them.
6. PowSyBl does not join a boundary point with three pieces of equipment. This gave an error of 88 MW in one test. A check must find such points.

## Proposal for cimnemom

**Who does what.** The present power flow module calculates the state of the full model. This is necessary, because the delivered grids have no SV. cimnemom makes the injections, stores the edge models, and marks old ones. An external module calculates the extended Ward and REI. The [second module interface](workflows-and-modules.md) already lets a module name the profiles that it writes.

**How it is stored.**

- The edge model has its own authority. Thus it never overwrites the data of the neighbor.
- Its header refers to all source versions. If a source has a newer version, cimnemom marks the edge model as out of date.
- To go back, the user selects the authority of the neighbor again. A check prevents the use of the two together.
- With injections, 24 hours need one EQ and 24 SSH. With the other methods, each hour gets its own EQ. An hour uses the EQ of a different hour only if the quality test shows no difference.

**What the user must see** at the edge model and at each result that uses it:

1. The method, the source versions and the scenario time.
2. The error in the base state. It must be almost 0.
3. The 95 % value and the worst value in MW and in p.u., with the name of the worst branch. **Tie lines and other branches are separate**, because one common value depends on the selection of the outages.
4. The number of outages without a result, and the boundary nodes without an inner node.
5. The sentence "Outages in the neighbor are not visible."

If the state of the kept part changes much, the test must run again.

**Limits.** We propose 5 % of the permitted load of a branch and 0.01 p.u. This is our own proposal, and grid engineers must agree to it. The [European method for operational security](https://www.acer.europa.eu/sites/default/files/documents/Individual%20Decisions_annex/ACER_Decision_07-2024_Second_CSAM_Amendment-Annex_I.pdf) uses similar numbers for a different purpose. Its 3 % to 5 % are a part of the flow of the element that goes out of service, and not of the permitted load.

## Steps

| Step | Content | After it, the user can | Size | Needs |
|---|---|---|:-:|---|
| F4a | Injections as an edge model: calculate, store, select, go back, "out of date" | Replace a neighbor and look at a state | M | F3 |
| F4b | Quality test with outages, and a page that shows its values | See if injections are sufficient | S to M | F4a |
| F4c | Module for the extended Ward and REI. It proposes the better one. A test with a shared slack | Calculate outages without the full neighbor | M | F4b, WF4 |
| F4d | Edge models for 24 hours | Use them in a scenario with many hours | M | F4a. Other methods than injections also need F4c |
| F4e | Equivalent for short circuits | Calculate short circuits near the boundary | M | A user who needs it |

F4b comes before F4c, because without it a user cannot see that injections are not sufficient. The converter must also accept edge models. The test belongs to step C5 of the [converter](frames-and-conversion.md#steps-for-the-converter): an edge model goes from 3.0 to 2.4.15 and gives the same power flow.

An edge model can also replace neighbors in the memory. This saves more than differences between hours, but only for studies that permit it.

## Not tested

- A shared slack, HVDC, and phase shifters that change their position.
- Errors in percent of the permitted load.
- REI over 24 hours in the large grid. For REI, only A and B were tested.
- Edge models in cimnemom and in Sparlectra, and 35 joined grids.
- The joined ReliCapGrid is not the official solution, because the slack supplies 551 MW. All methods used the same state, thus the comparison stays correct.
- We did not read the original papers about Ward, or the text of IEC 60909.

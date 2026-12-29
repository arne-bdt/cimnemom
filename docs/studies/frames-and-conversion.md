# Frames, and Conversion between CGMES 2.4.15 and 3.0

Date: 2026-12-28

This document has two independent parts. "Scenario" is the old name of a [study](../glossary.md) in this document. Part 1 explains frames and proposes the first functions for them. Part 2 proposes a converter between CGMES 2.4.15 and 3.0. An agent wrote the document. It is not a specification, and nobody approved its proposals.

The words "frame", "model part" and "edge model" are [proposed terms](#proposed-terms). They are not in the [glossary](../glossary.md).

## Result

| Subject | Proposal |
|---|---|
| Frames | Use one authority for each model part. Do not change the key of the working data. |
| First function for frames | Move objects between two authorities in one commit. |
| Large master data profile | Cut it by profile first, with a [migration package](schema-migration.md#three-types-of-steps). Cut it by region only if different teams own the regions. |
| CGMES 2.4.15 | Keep only CGMES 3.0 and later in the working data. Convert at the border of the system. |
| Converter | Write a Java library with a command line. Build both directions together, and bus-branch grids first. Step C1 is [complete](#result-of-step-c1). |

## Decisions of the project owner

- cimnemom must **receive and send** CGMES 2.4.15. The project owner prefers a converter in OpenCGMES to a full support in the server.
- Values that exist only in 3.0 get lost when we send 2.4.15. The operational limits need attention, because their values moved from EQ to SSH in 3.0.
- The project owner did not examine the concept of frames before this document.
- The target for the largest single profile is 800 MB as CIMXML. The master data of a transmission system operator (TSO) can have 1 GB, possibly in several smaller profiles. The document about [sizes](size-and-scenario-servers.md#targets-of-the-project-owner) contains all targets.

# Part 1: Frames

## The idea

No organization models the complete grid. Each one models its own area and needs simplified or complete models of its neighbors. Frames describe this division before anybody supplies data.

| Word | Meaning | Comparison |
|---|---|---|
| Frame | A named area of responsibility, for example "transmission grid of country A" | An empty picture frame |
| Model part | The data that fills a frame at one time, for example an EQ | The picture |
| Boundary | The small area between frames, with the points that both sides agreed on | The wood between two pictures |
| Edge model | A simplified replacement for a neighbor. For an exchange, this is usually one injection at each boundary point | A grey card in place of a picture |
| Model specification | The list of the frames, the boundaries and the edge models that make one complete model | The plan for the wall |

ENTSO-E defines a frame as the named representation of an area of responsibility. The source is section 3.12 of its [Boundary and Common Data Exchange Specification](https://www.entsoe.eu/Documents/CIM_documents/Grid_Model_CIM/Boundary_and_Common_Data_Exchange_Specification_v1-0-0.pdf). The [NMM guide](https://eepublicdownloads.blob.core.windows.net/public-cdn-container/clean-documents/CIM_documents/Grid_Model_CIM/Network_Model/CIM-based_Network_Model_Management_Implementation_Guide_v1.0.pdf) recommends frames in section 6.2, but does not explain them. Two reports of EPRI from 2014 explain them best. They are [Using the CIM for network analysis data management](https://restservice.epri.com/publicdownload/000000003002002587/0/Product) (chapter 8), and [Network Model Manager requirements](https://restservice.epri.com/publicdownload/000000003002003053/0/Product) (chapter 6).

Two rules make the idea useful:

1. Data in a frame refers only to its own data, to its boundaries and to common data. It never refers directly to the neighbor.
2. The boundary is as small as possible. Usually it contains only connectivity nodes. The equipment and its terminals stay in the frames.

Thus each side can change its data alone. The other side must agree only if the boundary changes.

### Example 1: Two TSOs

```mermaid
flowchart LR
  subgraph A["Frame: TSO A"]
    LA["Half of the line, with its terminal"]
  end
  subgraph B["Boundary A–B"]
    N(("Node X"))
  end
  subgraph C["Frame: TSO B"]
    LB["Half of the line, with its terminal"]
  end
  LA --> N
  LB --> N
```

TSO A models its half of the line up to node X. TSO B does the same. For its own study, TSO A replaces the data of B with an edge model: one injection at node X. For a common study, it uses the full data of B. The data of A is the same in both studies.

### Example 2: One TSO with two DSOs

```mermaid
flowchart TB
  subgraph R["Frame: region"]
    direction TB
    T["Frame: TSO, 380 and 220 kV"]
    X(("Boundary: transformer busbar 1"))
    Y(("Boundary: transformer busbar 2"))
    D1["Frame: DSO 1, 110 kV and below"]
    D2["Frame: DSO 2, 110 kV and below"]
    T --- X --- D1
    T --- Y --- D2
  end
```

The region is a frame that contains three frames. A DSO can divide its frame again, for example by feeder. The boundary is in a substation, and not on a line between countries. ENTSO-E permits this explicitly (section 3.4 of its specification).

If a DSO takes over a 110 kV substation, objects move to its frame, and the boundary also moves. The identifiers of the objects must stay the same.

## What cimnemom has already

| Need | Present state | Source |
|---|---|---|
| Separate data for each part | The key contains the purpose, the profile, the authority and the scenario time | `src/nmm/java/io/github/arnebdt/cimnemom/nmm/model/Part.java`, [ADR 13](../adr/0013-separate-working-data-from-exchanged-models.md) |
| Boundaries and common data | They are separate purposes with the same history and functions | [Model exchange](../design/model-exchange.md) |
| Assembled models | A context combines selected authorities and shows the source of each object | [Contexts](../design/contexts.md) |
| Rights | Each permission names an authority and a profile | [ADR 20](../adr/0020-give-permissions-for-authorities-and-profiles.md) |
| Warning about broken links | The editor shows them before "Save" | [Editing](../design/web-interface-editing.md) |
| Parts of an object | The copy function finds terminals, ends and limits through the schema | `src/ui/lib/parts.js` |
| Change of many graphs in one step | A commit is a version of the complete dataset | [Versions](../design/versions.md) |

These parts are missing: a list of frames, stored model specifications, edge models, and moves between authorities. In the list of ENTSO-E, these are NP-21, NP-23, NP-34, and NP-36 to NP-40. NP-1 and NP-26 are only partly complete. The code does not evaluate the property `dcterms:spatial`, which names the frame in a `dcat:Dataset`.

## Cut by profile or cut by region?

We assume that several smaller profiles are a **cut by profile**: each new profile contains different classes and properties of the same grid. A frame is a **cut by region**: each part contains all classes for a different area. The two cuts are independent, and an organization can use both.

We measured both cuts with the EQ of RealGrid. This is the largest public test grid of ENTSO-E, with 81 MB and 133,041 objects.

| Measurement | Cut by profile | Cut by region |
|---|---|---|
| Part that leaves the main file | Limits: 31 % of the bytes. Short circuit: 9 % of the statements | Seven regions with 8 % to 17 % each, and 8 % that belongs to no region |
| Links across the cut | 18,140 from the limits to the main part, and none back | 142, from 139 lines between regions |

The method for the region is simple: an object belongs to the region of its container or of its node. Real data can give different values.

| Effect | Cut by profile | Cut by region |
|---|---|---|
| Size of the largest graph | Stays large. The connections and the equipment stay together | Becomes much smaller, if the regions are similar |
| Permissions | For a subject, for example "protection team changes limits". This operates today | For an area, for example "DSO 1". This operates today if each region is an authority |
| Queries | A query that names `cgmes:model:EQ` does not find the moved properties. It must also name the new graph | No change. In a context, `cgmes:model:EQ` shows all selected regions |
| Validation | Each profile needs its own schema and rules. The official rules need a union of the profiles | The official rules apply. A check of one region alone reports links to the other regions |
| Merges | The number of conflicts changes little, because a conflict is for one property | The same |
| Export for others | An official EQ needs all profiles in one file. This function does not exist | An official EQ of the organization needs all regions in one file. This function also does not exist |

**Recommendation.** Make the cut by profile now, because the subjects and the teams already exist. Use regions if different teams change different areas, or if one graph becomes too large. For a grid with 800 MB, regions are the only cut that makes the main part much smaller.

## How to store frames

| Option | Advantage | Disadvantage |
|---|---|---|
| **A. One authority for each model part** (recommended) | Permissions, contexts, history, projects and comparisons operate without a change | The authority in the header is then the name of a part. An official file needs the name of the organization at export |
| B. The frame becomes a new element of the key | The authority keeps its meaning | All names of graphs, all permissions, the register and all pages change. Clients also change |
| C. The frame is only a mark on objects, and queries filter with it | No migration | No permissions for an area, and no separate history or export |

With option A, a frame is an entry in a list. The entry has a name, its authorities, its boundaries, and possibly a larger frame. A model specification is a saved selection of these entries.

## The smallest useful function: move objects

A user moves a substation from the TSO to a DSO as follows:

1. The user makes a temporary branch and selects objects, for example one substation.
2. The service adds their parts, with the rule of the copy function.
3. The user selects the new authority. The service shows how many statements move in each profile and scenario time.
4. The service lists each link that now goes from one authority to the other. For each connectivity node in this list, it proposes a move to the boundary.
5. The service writes all changes in one commit. The identifiers stay the same.
6. The usual review follows. An export gives one difference model for each authority.

The **cut by profile** is a [migration package](schema-migration.md#three-types-of-steps) and not this function. It changes the schemas, and it must also apply to unloaded branches, projects and old scenarios. The two use the same internal code to move statements between graphs.

These rules are necessary:

- The user needs the right to delete in the old part and the right to create in the new part.
- Both sides must approve the move of a boundary node. In the first version, a review comment is sufficient.
- An open project that changes a moved object gets a conflict. The service must name these projects before the move.

**Alternative:** an import of two prepared difference models gives the same data. This operates today if both files are correct. But nobody then checks the links or connects the two changes. For one large migration, a SPARQL script is a good alternative.

## Steps for frames

| Step | Content | After it, the user can | Size |
|---|---|---|---|
| F1 | Move of objects to a different authority in a temporary branch, with the list of links | Hand over a substation | M |
| F2 | Export of several authorities or profiles as one official model with one authority | Cut the data and still supply the same files | M |
| F3 | List of frames and saved selections | Select "TSO with DSO 1" with one name | S |
| F4 | Edge models. The document about [network equivalents](network-equivalents.md) divides this step into F4a to F4e | Replace a neighbor for a study, and go back | L |

F2 comes first if you cut the data by profile. Without it, a cut has an effect on each receiver of the files. The cut itself needs MI2 of the [migration](schema-migration.md#steps). F3 and F4 wait until a user needs them.

These parts can wait: automatic boundaries, the exchange of model specifications, and a graphical move. Injections alone are not sufficient when users calculate outages with an edge model. A cut that makes new boundary nodes must also make the injections.

# Part 2: Conversion between CGMES 2.4.15 and 3.0

## Why a converter?

| Option | Advantage | Disadvantage |
|---|---|---|
| **A. Convert at the border of the system** (recommended) | One vocabulary for queries, pages, rules and modules. Other projects can use the library | Some conversions need assumptions. The received file and the working data are different |
| B. Support both versions in the NMM | No loss, and the export is the same as the import | Each page, diagram, rule set, mapping and own query needs two forms. One context cannot join both versions |
| C. Convert through the PowSyBl network | It exists, with both versions for import and export | It changes most objects (see below). It is made for calculations |

Option B is not small. The roadmap tells that the [structure of the grid and the diagrams](../roadmap.md#cgmes-2-4-15) expect the names of CGMES 3.0. The [mapping of time series](time-series.md) also does not accept the older namespace.

A roadmap in preparation at ENTSO-E names [2028](https://eepublicdownloads.entsoe.eu/clean-documents/SOC%20documents/meetings/2026/2600624_SOC_TOP_11.0_D.1_Minutes.pdf) for the start of CGMES services. We assume that this means version 3.0. Thus the converter is useful for some years, and then mainly for archives.

## Existing converters

| Tool | What it does | License | Result for us |
|---|---|---|---|
| [CimPal CGMES Converter](https://github.com/Ch-Ivanov/CimPal-CGMES-Converter) | 2.4.15 to 3.0, and a cut of the boundary for each border. Release 2025.10.13. Its text tells that DC is possibly not complete | EUPL-1.2 | No way back, no tests in the repository, a desktop program with global variables. We must not copy its code into a library with Apache-2.0. We can compare its results |
| [PowSyBl](https://powsybl.readthedocs.io/projects/powsybl-core/en/stable/grid_exchange_formats/cgmes/export.html) | Reads and writes CIM 16 and CIM 100 through its own network model | [MPL-2.0](https://github.com/powsybl/powsybl-core/blob/main/LICENSE.txt) | Good for the test of a result, not for the conversion |
| [pandapower converter](https://www.iee.fraunhofer.de/en/application-fields/energy-grids/cim-cgmes-converter.html) | Imports both versions. The separate export writes only 2.4.15 | The import is open source, the export needs a license | Not a converter between versions |

We found no open source converter from 3.0 to 2.4.15 that keeps the CIM objects. ENTSO-E also tells that the open source tools for this are [not of production quality](https://www.entsoe.eu/Documents/CIM_documents/Grid_Model_CIM/QandA_on_CIM_CGMES_based_data_exchange_implementation_v1-0-1.pdf) (section 8.3).

A trial with PowSyBl 1.18 for Python and the node-breaker SmallGrid showed the limit of option C. The export kept the identifiers of 4,889 of 9,520 objects. A part of the other objects are results without a permanent identifier. But 1,222 connectivity nodes, 369 bays and 784 limits also lost their identifiers. This was the default configuration.

## Differences between the versions

We compared the official RDFS files of both versions with a script. Dynamics has separate numbers, because no power flow needs it.

| Item | Without Dynamics | Only Dynamics |
|---|---|---|
| Classes only in 3.0 | 30 | 26 |
| Classes only in 2.4.15 | 2 | 6 |
| Properties only in 3.0 | 58 | 188 |
| Properties only in 2.4.15 | 32 | 84 |
| Properties in a different profile | 50, together with Dynamics | – |
| Properties with a different cardinality | 45 | 40 |

In total, 3,113 properties have the same name in both versions. Six datatypes and 22 enumerations also changed.

Each of the 122 classes and properties outside of Dynamics that exist in only one version has a proposed rule:

| Type of the rule | 2.4.15 to 3.0 | 3.0 to 2.4.15 |
|---|---|---|
| Nothing to do | 63 | 10 |
| Mechanical, no loss | 6 | 5 |
| Rule or assumption | 39 | 31 |
| Information is lost | 10 | 71 |
| Necessary data is missing | 4 | 5 |

**The way forward is easy. The way back loses all functions that are new in 3.0.**

### What converts without loss

- The two namespaces, and the identifiers of the profiles in the header
- The datatype `Simple_Float`, which became `Float` (268 properties)
- Properties that only moved, for example `EnergySource.voltageAngle` from EQ to SSH
- Diagrams and geographical data, except the main address of a location

### What needs a rule or an assumption

| Subject | 2.4.15 to 3.0 | 3.0 to 2.4.15 |
|---|---|---|
| Boundary | Two files (EQBD and TPBD) become one. Each boundary node gets a `BoundaryPoint` | A TPBD must be made. It needs the TP |
| Values of limits | The value in EQ becomes `normalValue`, and also the value in each SSH | The value of the SSH goes into EQ. See [Limits](#limits) |
| `Equipment.inService` | Mandatory in 3.0. The proposal is `true`, except if SV and terminals show a different state | No such property. The equipment gets open terminals |
| Bus-branch grid | [No new connectivity nodes](#bus-branch-grids-get-no-connectivity-nodes) in the working data | Nothing |
| `GeneratingUnit.initialP`, `tculControlMode` | No place in 3.0 | Mandatory in 2.4.15. Take the power from SSH, and the mode from the control |
| `Terminal.TopologicalNode` | Optional | Mandatory in TP, from the connectivity node |
| Unit of `VsConverter.droop` | Divide by the rated voltage | Multiply |

This table is the first proposal. The [rules of the converter](../conversion-rules.md) apply now.

### What is lost on the way back

Batteries, solar and wind units with power electronics, cuts and clamps, sensors, locked switches, and the switch results in SV have no place in 2.4.15. A battery can become an equivalent injection. Then the power flow stays the same, but the type of the plant is lost. The project owner accepted such losses, and no additional file is necessary.

Before an export, a report names the lost values. Two cases give an error in place of a file: a cut or a clamp, and a terminal without a topological node.

For the public test grids, the table shows the share of statements whose class or property does not exist in the other version. Rules can restore many of them. The files of a grid can contain more than one variant:

| Grid | Direction | Statements | Share |
|---|---|---|---|
| MiniGrid, node-breaker | 2.4.15 to 3.0 | 10,795 | 0.4 % |
| SmallGrid, node-breaker | 2.4.15 to 3.0 | 261,978 | below 0.1 % |
| SmallGrid | 3.0 to 2.4.15 | 167,875 | 4.0 % |
| RealGrid | 3.0 to 2.4.15 | 1,415,406 | 3.7 % |
| FullGrid, with almost all classes | 3.0 to 2.4.15 | 11,849 | 6.2 % |

## Trial with power flows

We wrote a throwaway converter with approximately 15 rules for both directions. We then calculated each grid with PowSyBl before and after the conversion.

| Grid | Conversion | Result compared with the source |
|---|---|---|
| RealGrid, bus-branch (9,070 branches) | 2.4.15 to 3.0, with new nodes, and back | Equal flows and voltages, with differences below 0.00001 MW and kV |
| SmallGrid, node-breaker (115 buses) | 2.4.15 to 3.0, and back | Equal flows and voltages |
| SmallGrid | 3.0 to 2.4.15 | Equal |
| MicroGrid, bus-branch | 2.4.15 to 3.0, with new nodes | Equal |
| MicroGrid | 3.0 to 2.4.15 | Equal |
| Svedala (104 buses) | 3.0 to 2.4.15, without the rule for `inService` | Equal |
| MiniGrid | 2.4.15 to 3.0 | **No comparison of flows.** The calculation did not start, also with the source, because no generator controls the voltage. The numbers of branches and limits are equal |
| MiniGrid | 3.0 to 2.4.15 | **No comparison of flows.** The calculation found no solution, also with the source. The numbers of buses, branches and limits are equal |

PowSyBl counts fewer buses after new nodes: in RealGrid 5,806 in place of 6,051. Without new nodes, it counted 6,051 again, with equal flows. The official 3.0 version of RealGrid also gives 5,806. We did not examine the cause. In the trial, PowSyBl did not control voltages and taps.

These results show that the plan is possible. They also show four traps:

1. **PowSyBl alone rejects a 3.0 grid without connectivity nodes** if its boundary contains some. This occurred with MicroGrid. The module of cimnemom [corrects the type](../adr/0029-find-the-role-of-the-topology-in-the-data.md#decision), but nobody tested it with a converted grid.
2. **An apparently correct rule can make a grid useless.** In one published 3.0 version of Svedala, 1,868 of 1,934 objects have `inService` = `false`. The rule "out of service means open terminals" then disconnected all generators. Without this rule, the power flow was the same.
3. **An equal power flow does not prove everything.** The import of PowSyBl did not use `inService` in this trial. Thus a second check must compare the data.
4. **The TPBD needs the nodes of the boundary.** Without them, the grid got three more lines and buses. The largest difference was only 0.007 MW, thus a weak test does not find this.

## Identifiers and the conversion record

- **Objects keep their identifiers.** New objects get a UUID version 5 from the identifier of their source. Thus each run gives the same result.
- **Identifiers that are not UUIDs** also get a UUID version 5. The record contains the pairs. 2.4.15 permits such identifiers.
- **Each converted model gets a new model identifier.** The content is different, thus the old one is incorrect. The converter calculates it from the source identifier, the version of the rules and the options. It calculates the references in the header in the same way.

**The conversion record.** At import, the converter immediately calculates the way back in the memory. The record contains each statement that is different, the version of the rules, the options, and the identifiers and checksums of the sources. A forgotten rule thus also comes into the record. A lost value returns only if nobody changed the same property since the import.

For unchanged data, the way back with the record is always exact, because the record **is** the difference. This tests only the storage of the record. The test of the rules is the content of the record:

| RealGrid 2.4.15 to 3.0 to 2.4.15, 855,727 statements | Count |
|---|---|
| Lost `initialP` | 1,342 |
| Incorrect `initialP` from the rule | 1,343 |
| Additional `mRID`. The record stores them as one fact | 135,045 |

A test with changed data can fail, and it did not: 40 machines got a new power, and one left the service. The difference then contained 41 statements, all in SSH. Three simulated hours with other values and nodes also came back exactly.

**Headers.** An unchanged model goes out as the original file, byte for byte. A changed model gets a new identifier. Its `Model.Supersedes` and `Model.DependentOn` contain the **original** identifiers, because the receiver does not know those of the converter. A difference model goes out only if the receiver has its base. Otherwise, a full model goes out.

## Both directions in the daily case

The daily case has bus-branch grids with EQ, SSH and TP. Own changes, for example the result of a redispatch, go out as 2.4.15.

**Authority.** A changed model goes out with the same authority as before. One server can have users of several organizations. The [permissions](../design/login.md#permissions) for each authority already limit the changes of a user to the data of the own organization.

### Bus-branch grids get no connectivity nodes

| Option | Advantage | Disadvantage |
|---|---|---|
| **No new nodes in the working data (recommended)** | One EQ is valid for all hours. TP stays an input ([ADR 29](../adr/0029-find-the-role-of-the-topology-in-the-data.md)), and its nodes stay the same after a power flow | Deviates from the guide and from a rule of ENTSO-E |
| A new node for each topological node | Agrees with the guide | If TP changes, EQ also changes. In a [real grid](size-and-scenario-servers.md#test-grids), this occurs each hour. A power flow replaces the topological nodes |

The RDFS of 3.0 permits a terminal without a node (0..1). But the [implementation guide](https://eepublicdownloads.entsoe.eu/clean-documents/CIM_documents/Grid_Model_CIM/CGM%20BUILDING%20PROCESS%20IMPLEMENTATION%20GUIDE_v2.0.pdf) tells in section 14.5 that all models in 3.0 use connectivity nodes. The rule `C:301:EQ:RegulatingControl:terminalConnectivityNode` also gives a violation for each control without a node. RealGrid has 808 such objects.

Thus three conditions apply:

1. Each export as 3.0 to others makes the nodes. The project owner decided this.
2. C1 runs all official 3.0 rules on a converted RealGrid. A list names the rules that do not apply to these grids.
3. **The first task of C1 is a test:** MicroGrid 2.4.15 with its boundary, without nodes, in the PowSyBl module and in the Sparlectra module. Two grids must join at one boundary. If this fails, we make the nodes.

### Limits

`CurrentLimit` and the other limits have `normalValue` in EQ and `value` in SSH in 3.0. In 2.4.15, they have only `value` in EQ. RealGrid has 33,262 limits.

| Direction | Rule |
|---|---|
| Receive | `value` becomes `normalValue` in EQ, and `value` in the SSH of each hour |
| Receive an EQ difference with a changed limit | EQ changes, and also the SSH of each hour that depends on this EQ |
| Send | `value` of the SSH goes into EQ. Without it, `normalValue` goes out |
| Send different limits in different hours | One EQ difference for each hour where the limits change. The SSH refers to the EQ of its hour in `Model.DependentOn` |

In a test with 24 hours of MicroGrid, a limit that changed at 10:00 only gave one EQ and two differences with two statements each. Thus "one full model and 23 differences" stays correct, and a full EQ for each hour is not necessary. If all limits of RealGrid change in one hour, the difference has 66,524 statements. The stored differences between hours contain a limit only if it changes.

## Dependencies between files and hours

| Output | Needs |
|---|---|
| EQ 3.0 | EQ, EQBD |
| SSH 3.0 | SSH, and from EQ: the equipment, the switches and the values of the limits |
| TP 3.0 | TP, TPBD |
| SV 3.0 | SV, and SSH for the positions of the switches |
| EQ 2.4.15 | EQ, and SSH for `initialP` and the limits |
| TPBD 2.4.15 | EQBD and TP |

**Hours.** The converter reads EQ and the boundary one time and keeps a small index. All SSH and TP files of the day then use this index. TP can be different in each hour.

**Difference models.**

| Profile | Direct translation of a difference | Reason |
|---|---|---|
| SSH and TP, receive | Yes | Only names change. In three simulated hours, the result was equal to the difference of the converted grids |
| SSH with `inService`, send | With the index | Open terminals replace the property |
| EQ | With the index | A limit changes SSH, and new equipment needs `inService` |

If a rule needs more context, the converter applies the difference to the full model, converts both states, and calculates a new difference. OpenCGMES already has the class `FastDeltaGraph` for the first step.

## Relation to a missing TP

A function that generates TP from EQ and SSH is a different function. The [roadmap](../roadmap.md#m6-topology-and-operating-cases) contains it. The converter needs it in two cases only:

- A 3.0 grid without TP must become 2.4.15. There, each terminal in TP needs a topological node.
- A boundary has no TP, and 2.4.15 needs a TPBD.

The first converter needs a TP in these cases, or it stops with a clear error. Later, it calls the generator. A generator cannot help a bus-branch grid, because the input has no nodes.

## Check of the result

1. **Structure:** the schema of the target version knows each class and property, and each mandatory property exists.
2. **Rules:** the SHACL rules of ENTSO-E for [3.0](https://github.com/entsoe/CGMES-AP) and for [2.4.15](https://github.com/entsoe/QoCDC-AP). The second repository covers a part of the quality rules (license Apache-2.0). Thus the sentence about rules in the present roadmap is incomplete. We compare the results before and after the conversion, because the source can already have errors.
3. **Power flow:** PowSyBl calculates both versions with the same parameters. The test compares buses, islands, flows, voltages and the number of limits.
4. **Official pairs:** MiniGrid, SmallGrid, MicroGrid and RealGrid exist in both versions. The two files are not exact translations. In SmallGrid, 103 loads have a different class. In RealGrid, no branch has the same identifier, and the total load is different. Thus the pairs help to find rules, but they are not an exact test.

## Speed

A throwaway Java program read the XML stream, changed the namespaces and wrote it into nothing. It reached about 80 MB/s with one thread, and 340 MB/s with eight threads. This is an upper limit: it contains no rules, no index, no archive and no disk. The next table uses the value for eight threads and the 2.4.15 files of RealGrid:

| 35 grids, 24 hours, EQ, SSH and TP | Data | Time only for the conversion, calculated |
|---|---|---|
| One full model and 23 differences with 2 % changes (assumption) | 2.4 GB | 7 s |
| All hours as full models | 13.3 GB | 39 s |

We must measure this again with the real rules. The [time to build a scenario](delivery-archive.md#time-to-build-a-scenario) comes in addition.

The large EQ needs an index with only the necessary values. The converter must not build a complete graph for SSH, TP and SV.

## Architecture

```mermaid
flowchart LR
  subgraph O["OpenCGMES"]
    R["Rules as tables and small Java classes"]
    L["Library cgmes-convert"]
    X["cimxml: parser and writer"]
    K["Command line"]
    R --> L
    X --> L
    L --> K
  end
  subgraph N["cimnemom"]
    I["Import and export"]
    S["Archive of received files"]
  end
  L --> I
  S -- "original files" --> I
```

| Place in cimnemom | Advantage | Disadvantage |
|---|---|---|
| **The NMM service calls the library at import and export** (recommended) | One step for the user. No transfer to a second service | A large conversion uses the memory and the processor of the service |
| An external module | Separate resources, own version | One more container. The import then waits for a module |
| Only the command line | No work in cimnemom | Each user needs a script |

The conversion occurs at the import into a dataset. The archive converts a file [after its arrival](delivery-archive.md#prepared-data) and keeps the original. The converter gives statements directly to the import, without XML between them.

A sketch of the interface:

```java
var converter = CgmesConverter.create(CGMES_3_0, options);
try (var grid = converter.open(equipment, boundaries)) {   // read one time
    for (var hour : hours) {
        Record record = grid.convert(hour.files(), output); // streams, one thread for each hour
    }
}
```

Each rule has a number, a text for users, and a test. Mechanical rules are entries in a table. A program compares this table with the RDFS files. Thus a missing rule for a class makes the build fail.

A [migration](../adr/0012-keep-the-schemas-in-the-datasets.md) changes a dataset, and the converter changes files. The two need no common interface now. A migration package can call the converter as a [module step](schema-migration.md#cgmes-2-4-15-and-3-0) for one permanent change.

## Steps for the converter

The rules exist in pairs, because the record needs the way back at import. Thus each step contains both directions. The numbers C1 to C5 have a new meaning since the answer of the project owner.

| Step | Content | Acceptance test with public data | Size |
|---|---|---|---|
| C1 | Bus-branch grids with EQ, SSH, TP and boundary. Full models, record, limits. Library and command line | MicroGrid with its boundary in both modules comes first. RealGrid: equal flows. The record contains only the known values. Redispatch and limits as in this study | L |
| C2 | Import and export in cimnemom, with full and difference models. Report before the export, original identifiers in the header | A user imports a day, changes some machines, and downloads the changed SSH as 2.4.15. A second dataset with 2.4.15 schemas accepts the files. The official difference models of MicroGrid give the same result as the full models | M |
| C3 | Node-breaker grids, identifiers that are not UUIDs. SV, DL and GL are complete: the project owner wanted them before C2 | SmallGrid and Svedala: equal flows, and a report of all losses. No new errors from the public rules | M |
| C4 | Speed: 35 grids and 24 hours | The time of the conversion does not stop the [target](size-and-scenario-servers.md#targets-of-the-project-owner) | M |
| C5 | Replacements for classes that exist only in 3.0, and [edge models](network-equivalents.md) | The report for FullGrid contains each lost value. An edge model gives equal flows in both versions | S |
| C6 | DC grids and Dynamics, only if a user needs them | FullGrid, and SmallGrid with HVDC. The rules for some machine values need an answer of ENTSO-E | L |

The [2.4.15 test grids](https://www.entsoe.eu/Documents/CIM_documents/Grid_Model_CIM/CGMES_v2.4.15_TestConfigurations_v4.0.3.zip) and the [3.0 test grids](https://www.entsoe.eu/Documents/CIM_documents/Grid_Model_CIM/CGMES_ConformityAssessmentScheme_TestConfigurations_v3-0-3.zip) are public. Their [license](size-and-scenario-servers.md#test-grids) is not clear. The tests can load them at build time.

After C1 and C2, a user can receive and send the present deliveries.

### Result of step C1

The [converter](../design/conversion.md) operates in both directions, as a library and as a command. The [document of the rules](../conversion-rules.md) contains all assumptions. The module is in cimnemom, and a move to OpenCGMES stays possible.

| Test | Result |
|---|---|
| MicroGrid, 2.4.15 to 3.0 and back, with the record | 4,294 statements, no difference |
| RealGrid, the same test | 855,751 statements, no difference |
| 31 official grids of version 2.4.15 (MicroGrid, MiniGrid and SmallGrid), also with switches and nodes, the same test with and without new nodes | No difference. SV, DL and GL were not a part of this test |
| 20 official sets of version 3.0, to 2.4.15 and back, with the record. One set contains 24 hours, and some have no topological node at the boundary | No difference |
| RealGrid with changes in 3.0: 40 machines with a new power, one out of service, three limits | Only these 44 values and the headers are different after the way back |
| Svedala and a second ReliCapGrid model, 3.0 to 2.4.15 and back, with the record | 77,334 statements, no difference |
| Power flow of MicroGrid in PowSyBl: source, 3.0 with nodes, and 2.4.15 without the record | Equal flows and voltages |
| Power flow of RealGrid, the same test | The largest difference is 0.000012 MW and 0.000001 kV |
| Memory for RealGrid (61 MB in three files) | A Java heap of 150 MB is sufficient to 3.0, and 200 MB back with the record |
| One made EQ of 250 MB | 35 s with a heap of 600 MB. A heap of 400 MB is also sufficient |
| One made EQ of 800 MB | 124 s to 3.0 with a heap of 1.8 GB, 175 s back with 2.5 GB. A heap of 1.2 GB is not sufficient |

The next table shows the time for RealGrid after the start phase of Java. Much other work used the computer with 12 threads at the same time. Thus the times are an upper limit.

| Conversion | One thread | Eight threads |
|---|---|---|
| One grid to 3.0 | 15 to 18 s | 14 to 15 s |
| One grid back, with the record | 13 to 18 s | 9 s |
| Eight grids to 3.0 at the same time | – | 13 s, with a heap of 2.4 GB |
| 35 grids to 3.0, calculated | 10 minutes | 1 minute |
| 35 grids with an EQ of 250 MB, calculated | 20 to 40 minutes | 4 minutes, with a heap of 5 GB |

More threads do not help much for one grid, because one thread converts the EQ. They help for many grids and hours. The converter is much slower than the [throwaway program](#speed) without rules. Step C4 must decrease the time.

In the way back without a record, RealGrid loses 1,347 values of `initialP`, and three compensators get the target of their control as set point. With connectivity nodes, 245 ends of lines without a flow have no voltage in the result of PowSyBl.

The step did not test files of daily operation. The large files are copies of a small grid, thus real files of this size can need more memory. The Sparlectra module did not calculate files of this converter.

SV, DL and GL came later, before step C2. They have these results:

| Test | Result |
|---|---|
| 13 official grids of the PowSyBl test library, versions 2.4.15 and 3.0, to the other version and back, with and without the record. This is an automatic test | No difference with the record |
| 21 official sets of version 3.0 with SV, DL and GL, to 2.4.15 and back, with the record | 19 sets: no difference, apart from dynamic data and difference models. The report names these files. FullGrid stops, because 2.4.15 has no place for some of its classes. One set has no EQ |
| 9 grids of ReliCapGrid with SV, to 2.4.15 and back, with the record | 8 grids: no difference. One grid stops, because some of its terminals have no node ([rule T1](../conversion-rules.md#topology-and-containers)) |
| SV, DL and GL with 7.5 million objects and 2 GB, to 3.0 and back, with 384 MB of memory | All objects are present. 81 seconds and 111 seconds with 4 cores |

These parts of the concept changed during the work:

- The terminals decide about `inService`, and the converter does not compare them with SV.
- A lost value returns only if nobody changed the same property. For the state of equipment, nobody must have changed one of its values ([rule H16](../conversion-rules.md#header-namespaces-and-profile-iris)).
- One boundary node keeps one identifier in all grids. Thus two grids join.
- EQ takes nothing from TP in the working data ([rules V3 and V4](../conversion-rules.md#base-voltages-and-equivalent-injections)).
- Some SHACL rules do not apply to converted files. The document of the rules [lists them](../conversion-rules.md#official-shacl-rules-that-converted-files-violate).

## Consequences for the NMM

After step C3, these promises change:

| Present text | New text |
|---|---|
| Roadmap: 2.4.15 operates in the store after the user loads the schemas | The store still accepts each CIM schema. But the pages, diagrams and modules promise only CGMES 3.0 and later |
| Roadmap: "ENTSO-E supplies the SHACL rules for CGMES 3.0" | Rules for 2.4.15 also exist. The converter uses them for its tests |
| Time series study: the profile for 2.4.15 follows later | Delete this promise. The conversion occurs before |
| Known limits for a TP without SSH, for example in [contexts](../design/contexts.md#role-of-a-topology), and Q30 | The converted TP names its SSH if the source files belong together. The limit then applies only to unconverted data |

We do not propose to delete code now. The parser of OpenCGMES reads 2.4.15, and the converter needs this. The two power flow modules also read it at no cost. Before step C3 is complete, the present text must stay.

## Limits of this document

- The rules for DC, Dynamics and short circuit are not tested.
- All trials used published test grids. Real files contain more errors.
- We did not run CimPal on converted files.
- The hours of RealGrid were simulated, and the boundary was not a part of the tests with a record.
- The replacement for power electronics and the chain of model identifiers are not tested.
- The statements about licenses are not legal advice.
- All sizes of steps are estimates.

## Dependencies on other subjects

| Subject | Dependency |
|---|---|
| Changes of schemas | The cut by profile is a [migration package](schema-migration.md). F1 uses the same internal code |
| [Archive](delivery-archive.md) of delivered grid models | It keeps the original 2.4.15 files and prepares converted data |
| Topology | The generator replaces the need for a TP in step C3 |

## Open questions

| Question | Recommendation |
|---|---|
| Are the smaller profiles a cut by class and property, or do different teams or DSOs own different regions? | A cut by class and property, as we assume. Start with limits and short circuit. In RealGrid, nothing refers to the limits. Then only F2 is necessary |

The questions 21, 22 and 23 of the [sequence](next-steps.md#open-questions-for-the-project-owner) are about the converter.

These points are only defaults:

- An authority in cimnemom can be a part of an organization, with one official name at export.
- Equipment with `inService` = `false` gets open terminals in 2.4.15. The converter does not compare this with SV.
- Equal input gives equal output.
- The converter starts in cimnemom. We can propose it to OpenCGMES after C3, with the test results.

## Proposed terms

These terms are proposals for the glossary: "frame", "model part", "edge model" and "model specification" as in [the idea](#the-idea). There are two more:

- **conversion:** the change of a model file from one version of CGMES to a different one
- **conversion record:** the list of the rules, the assumptions and the lost values of one conversion

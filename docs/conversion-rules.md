# Rules for the Conversion between CGMES 2.4.15 and 3.0

This document contains all rules and assumptions of the converter, version 1 of the rules. It is for users who receive or send converted models, and for developers. The [design](design/conversion.md) describes the program. The number of a rule is also in each [record](design/conversion.md#record-of-a-conversion), in the messages and in the code.

The converter reads and writes complete EQ, SSH, TP, SV, DL, GL and boundary files, in both directions. It has rules for bus-branch grids and for the usual data of node-breaker grids. It does not convert DY and difference models.

## The most important rules

| Subject | What the converter does | Rules |
|---|---|---|
| Limits | In 2.4.15, a limit has one value in EQ. In 3.0, it has `normalValue` in EQ and `value` in SSH. Thus EQ and SSH convert together. On the way back, the value of SSH goes out | L1, L6 |
| Values that exist only in 3.0 | They are lost in 2.4.15, and the record names each of them | G2, E4, E13, L2 |
| Data without a place that has an effect on the power flow | The converter stops with an error, and writes no file | G5, E12, U6 |
| Equipment out of service | 2.4.15 has only the state of terminals and switches | E1 to E5 |
| Boundary | 2.4.15 has two files, and 3.0 has one with objects of the class `BoundaryPoint` | B1 to B7 |
| Results | Each switch gets a result in 3.0. The values of nodes, terminals and equipment stay the same | S1 to S6 |
| Diagrams and geographical data | All places stay the same. A reference follows an object that a rule replaces | Y1 to Y5, C1 to C5 |
| Connectivity nodes | The working data of a bus-branch grid contains none. Each file in 3.0 that goes to others must contain them. This is an option | T2, T3 |
| Identifiers | A UUID stays the same. A different identifier gets a UUID, always the same one | I1 to I8 |
| Authority | A changed model keeps its authority and gets a new model identifier | H10, H13 |
| Unknown data | The converter copies it and reports it | H3, M1 |

## Assumptions

An assumption is a rule that no official document gives. The column "Source" names each one. These have the largest effect:

| Assumption | Reason | Rules |
|---|---|---|
| The numbers of the slope of a compensator, and of four short-circuit values of machines, stay the same | The unit in the schema changed. But the official test grids have the same numbers in both versions. This is a question for ENTSO-E | R7, Z1 |
| A time in the header without a zone is in UTC | A local time moves a grid by hours | H12 |
| A load with a negative power stays negative | The value 0 changes the balance of the grid. A rule of 3.0 forbids negative values | R10 |
| Equipment is out of service if all its terminals are disconnected | The official RealGrid in 3.0 agrees with this for each object | E1 |
| Two grids use the same topological node at a boundary point | With one node, the grids join | B4 |
| The sign of the angle of a phase tap changer has the same meaning | The text of 3.0 is more exact, but no document tells about a change | R15 |
| A switch without a state in SSH is closed, if EQ has no normal state | 2.4.15 needs a state for each switch | E3 |
| A limit set without a terminal is for all terminals of the equipment | Otherwise, an overload at the other end is not visible | L5 |
| The state of a switch in SV is the same as in SSH | 3.0 needs a result for each switch, and 2.4.15 has none. The official grids of 3.0 have equal values | S2 |
| The numbers of `SvInjection` stay the same | The definition changed, but unit and sign did not | S3 |
| `initialP` is the power of the machines in SSH, if no record contains the original value | 2.4.15 needs a value | G1 |

The project owner agreed to the rules H12, R10 and B4 on 2026-12-29.

## How to read the rules

- "Copy" means: change the namespace (H1, H2) and the identifiers (I1, I2), and keep the text of the value. For example, `0e+000` stays `0e+000`.
- `Terminal`, `Switch` and similar names are classes of the namespace `cim:`.
- "Nothing" means that the rule has no work in this direction.
- The [table of all classes, properties and values](../src/converter/resources/io/github/arnebdt/cimnemom/converter/items.tsv) contains the rule of each name. If a name has only the rule M1, the converter copies it.

A record contains entries of these kinds:

| Kind | Meaning |
|---|---|
| `lost` | The target version has no place for the value |
| `missing` | The target version needs a value, and the converter did not make one |
| `unknown` | No version contains the name. The converter copied the data |
| `unsupported` | The converter copied the data, but the rules for it are not complete |
| `warning` | The converter copied the data, but the output possibly violates a rule of its version |
| `assumed` | The converter used a value that the source does not contain |
| `changed` | A value, a class or a name is different |
| `moved` | A value is in a different file or at a different object |
| `added` | A new object |

An `error` is not in a record. The converter then writes no file.

## Rules

### Header, namespaces and profile IRIs

| Rule | Subject | 2.4.15 to 3.0 | 3.0 to 2.4.15 | What is lost | Entry in the record | Source |
|---|---|---|---|---|---|---|
| **H1** | Namespace of CIM | `http://iec.ch/TC57/2013/CIM-schema-cim16#` becomes `http://iec.ch/TC57/CIM100#`, for elements and for enumeration values | The opposite | Nothing | None, because the rule always applies | [RDFS24], [RDFS30] |
| **H2** | Namespace of the European extension | `http://entsoe.eu/CIM/SchemaExtension/3/1#` becomes `http://iec.ch/TC57/CIM100-European#` | The opposite | Nothing | None, because the rule always applies | [RDFS24], [RDFS30] |
| **H3** | Other namespaces | Copy the statements without a change | The same | Nothing. But no rule checks them | `unknown`: namespace and number of statements | Assumption |
| **H4** | Profile IRI of EQ | `http://entsoe.eu/CIM/` + `EquipmentCore/3/1`, `EquipmentOperation/3/1`, `EquipmentShortCircuit/3/1` becomes `http://iec.ch/TC57/ns/CIM/` + `CoreEquipment-EU/3.0`, `Operation-EU/3.0`, `ShortCircuit-EU/3.0`. Write each IRI for which the output contains data. CoreEquipment is always present | The opposite, also from the data of the output. EquipmentOperation is necessary if an item of rule P1 is in the output | Nothing | `changed` if the profiles in the header are different from the data | [RDFS24], [RDFS30], [SPEC24] R.4.4.2 |
| **H5** | Profile IRI of EQBD | `EquipmentBoundary/3/1` and `EquipmentBoundaryOperation/3/1` become `EquipmentBoundary-EU/3.0` (one IRI) | Write the two IRIs, because the connectivity nodes of a boundary are in the output | Nothing | None | [RDFS30], [DATA24], [DATA30] |
| **H6** | Profile IRI of TPBD | `TopologyBoundary/3/1` has no equivalent. The converter writes no file. Rule B4 moves the nodes. The record contains the complete file | Rule B5 makes a new model with this IRI, or gives the original one from the record | Nothing, if the record is available | `changed` | [GUIDE] footnote 6, [BD] |
| **H7** | Profile IRI of SSH, TP, SV, DL and GL | `SteadyStateHypothesis/1/1`, `Topology/4/1`, `StateVariables/4/1`, `DiagramLayout/3/1` and `GeographicalLocation/2/1` become `SteadyStateHypothesis-EU/3.0`, `Topology-EU/3.0`, `StateVariables-EU/3.0`, `DiagramLayout-EU/3.0` and `GeographicalLocation-EU/3.0` | The opposite | Nothing | None, because the rule always applies | [RDFS24], [RDFS30] (`owl:priorVersion`) |
| **H8** | Profile IRI of DY, an unknown profile IRI, and difference models | The converter has no rules for these files. The library stops with an error. The command line converts the other files, and tells the names of these files | The same | Nothing | The report names each file | [RDFS24], [RDFS30]. 28 official difference files have a joined IRI (`…/DifferenceModel/1http://entsoe.eu/…`), see [DATA24] |
| **H9** | A header without a profile, or data with the namespace of a different version of CIM | Stop with an error. Do not guess | The same | – | `error` | Assumption |
| **H10** | Identifier of the model (`rdf:about` of `md:FullModel`) | A new UUID of version 5 from the source identifier, the version of the rules and the options. If the content depends on other models, their identifiers are also a part of the calculation: TP for an EQ with new connectivity nodes. A source identifier that is not a UUID is permitted | With a record: the original header, if the content and the named models did not change. Otherwise a new identifier, and `Model.Supersedes` names the original one. An EQ also depends on SSH, because of the limits | Nothing | `changed` if the original header returns. `missing` if a file refers to an EQ whose new identifier depends on other files, and the caller did not give it. The record always contains both identifiers | [SPEC24] R.4.3.4. UUID version 5: assumption |
| **H11** | `md:Model.DependentOn` and `Supersedes` | Translate each identifier with H10, also if the file is not present. Then make the list agree with 3.0: SSH names EQ only, TP names SSH only, EQ names EQBD. If no SSH is given, TP keeps EQ. SV names TP only. DL names EQ, and the TP that it named before. GL names EQ, and EQBD only if it has no EQ | Use the original identifiers. TP refers to EQ and TPBD. SV refers to TP, TPBD and SSH. DL and GL refer to EQ, and to the first one if the hours need more than one EQ. Add the EQBD to EQ and TPBD | The references of TP to EQ, EQBD and TPBD, of SV to SSH and TPBD, and of DL and GL to the boundary | `changed` for each removed reference, `added` for a new one, `missing` if a model is not in the given files | [SHACL30] `C:600:ALL:NA:PROF10`, [DATA24] |
| **H12** | `md:Model.created`, `scenarioTime` | A time without a zone is UTC: add `Z`. Convert a different offset to UTC. Always write the seconds. `created` is the time of the source, not the time of the conversion | Copy the text with `Z`. 2.4.15 also asks for UTC. The original header gives the original text | The original text | `assumed`: old and new text. `warning` if the text is not a time | [SHACL30] `HGEN4`, [RDFS24] FileHeader. Zone: assumption |
| **H13** | `md:Model.modelingAuthoritySet` | Copy | Copy. A changed model keeps its authority | Nothing | None. `missing` if the source has none | Decision of the project owner |
| **H14** | `md:Model.version`, `description` | Copy. Do not write "converted" into the description | Copy | Nothing | None | The header schema is equal in both versions: [RDFS24], [RDFS30]. No text: assumption |
| **H15** | Files that belong together | SSH and TP need EQ. For new connectivity nodes, EQ needs TP. The header selects EQ. If it names no given EQ, the converter uses the EQ of the same authority. It stops if there is more than one, if two EQ files contradict, or if EQ contains no object of the file. The header also selects the TPBD, and the TP and SSH of an SV. If the header of an SV names none, the time and the authority select them. This also applies to each grid whose SSH the header does not name. One TP can belong to more than one grid. Then it names the SSH or EQ of each one. An SV without an authority belongs to all TP and SSH files of its time | The same. EQ needs SSH for the limits: without it, `normalValue` applies | Nothing | `error`. `warning` for an EQ that the header does not name, for an EQ without SSH, and for a TP without its boundary file. `warning` for an SV without its EQ or TP, and for a DL or GL without EQ | Result of the rules L1, E1, T1 and T3 |
| **H16** | Values of an earlier record | The original value returns if the rules give the same value as at the time of the record. If a user changed the value, the new value stays. The values `inService`, `open`, `locked` and `connected` of one piece of equipment belong together. If a user changed one of them, none of the original values returns. A generating unit and its machines are one group, too | The same | Nothing | `changed`: number of values, and each object with a changed state | Decision of the project owner. Groups: assumption. Otherwise, an open switch with a new connection would become closed |

### Identifiers

| Rule | Subject | 2.4.15 to 3.0 | 3.0 to 2.4.15 | What is lost | Entry in the record | Source |
|---|---|---|---|---|---|---|
| **I1** | `rdf:ID` and `rdf:about` of an object, identifier is a UUID | Keep it: `rdf:ID="_<uuid>"` where the profile defines the object, `rdf:about="#_<uuid>"` where the profile describes it | The same | Nothing | None | [SPEC24] R.4.1.2, [SHACL30] `GENC5underscore` |
| **I2** | Identifier is not a UUID in the form 8-4-4-4-12 | UUID version 5 from the exact text without the first `_`, with upper and lower case. All files of the conversion use the same function, so no table is necessary for this way | Use the original identifier from the record. Without a record: keep the UUID. An identifier of 3.0 that is not a UUID stays the same | Without a record: the original identifier | `changed`: number of objects. The record contains each pair | [SHACL30] `GENC4` (severity Info). Function: assumption. 2.4.15 is case sensitive (R.4.1.2.3), 3.0 is not (`GENC5`) |
| **I3** | Other forms of an identifier | Read `urn:uuid:` and `_` without `#` as equal to `#_`. Write `#_`. If EQ or the boundary contains an object only with `rdf:about`, write `rdf:ID`. The same applies to a topological node in TP | The same | The form of the text | `changed`: one count for each form | [QOCDC] section 2, `rdf:about`. No local test grid uses this form for objects of EQ, SSH or TP |
| **I4** | `IdentifiedObject.mRID`: 0..1 becomes 1 in each profile | Write the identifier of I1 or I2 into each object with `rdf:ID`, and into the class `cim:Equipment` in SSH. Replace a different value | Do not write it if it is equal to `rdf:ID` | A different mRID of the source | `assumed`: one count. `changed` for each different value | [RDFS30], [SPEC24] R.4.1.2.3. The SHACL rules of 3.0 do not ask for it in other descriptions: assumption. Not writing it in 2.4.15: assumption, all 2.4.15 test grids do the same |
| **I5** | Object that no file contains: a reference to it, or its description in SSH, TP or SV | Copy the reference or the description with I1 or I2 | The same | Nothing | `missing`: count for each property, and each described object | Assumption |
| **I6** | New object | UUID version 5 from the identifier of its source object and the number of the rule. Thus a later run recognizes it without a record | Remove each object whose identifier is equal to the calculated one | Nothing | `added`: number of objects for each rule | Assumption |
| **I7** | Object with a changed class | No case in this direction | Keep the identifier | The class | `changed`: old and new class | [SPEC24] R.4.2.1.4: the mRID stays if the version of CIM changes the class. R.4.2.1.6 asks for a new mRID only for a change inside one version |
| **I8** | More than one element for one object in a file | Convert each element separately and report. The rules use the values of all elements. The record for the way back can be incomplete | The same | Nothing | `warning`: number of additional elements | Assumption |

### Mechanical rules

| Rule | Subject | 2.4.15 to 3.0 | 3.0 to 2.4.15 | What is lost | Entry in the record | Source |
|---|---|---|---|---|---|---|
| **M1** | Class or property that is equal in both versions (profile, multiplicity, datatype) | Only H1 and H2. Keep the text of the value exactly | The same | Nothing | None. A class or property that is in no version gets a copy and an entry `unknown`. The same applies to an SV, DL or GL with an item of a different profile | [RDFS24], [RDFS30], compared by script |
| **M2** | `Simple_Float` becomes `Float` | Keep the text | The same | Nothing | None | [RDFS24], [RDFS30] |
| **M3** | Datatypes with a different form of the unit and an equal size: `ActivePowerPerFrequency`, `ActivePowerPerCurrentFlow`, `RotationSpeed`, `Frequency`, `Money` | Keep the number | The same. `Money` in 2.4.15 is always EUR | Nothing | None | [RDFS24], [RDFS30]. W/Hz and W·s are the same size, also 1/s and Hz |
| **M4** | `IdentifiedObject.description`, `shortName`, `energyIdentCodeEic` | Copy | Copy. In EQBD and TPBD, `description` and `shortName` are mandatory: take the name if they are missing | `description` in OP | `assumed` for a value from the name | [RDFS24], [RDFS30]. Name: assumption |
| **M5** | `IdentifiedObject.name` in SSH | Remove. 3.0 has no name in SSH | Nothing | The name. The converter does not compare it with EQ | `lost`: each name | [RDFS24], [RDFS30] |
| **M6** | Abstract class of the schema | No data. If an instance exists, copy it and report | The same | Nothing | `unknown`, only if an instance exists | [RDFS24], [RDFS30] |
| **M7** | European property in the CIM namespace, for example `cim:ConnectivityNode.boundaryPoint` or `cim:OperationalLimitType.limitType` | Read it as the property of the European namespace, if this one exists and the CIM one does not | No case | Nothing | `changed`: count | [DATA24]: 2,706 statements in 5 official files (4 difference files, 1 file with intended errors). Rule: assumption |
| **M8** | Length of texts: `name` 32 characters in 2.4.15 and 128 in 3.0, `description` 256, `shortName` 12, EIC 16 | Copy | Copy. Report a longer text, do not cut it | Nothing | `warning` | [SPEC24] R.4.10.11, [SHACL30] `IdentifiedObject.name:stringLength`. No cut: assumption |
| **M9** | Texts of a boolean value: XML permits `true`, `false`, `1`, `0` and spaces around them | Copy the text. The rules use all forms. A different text in the state of equipment has the same effect as no value | The same | Nothing | `warning` for a different text | [XML Schema](https://www.w3.org/TR/xmlschema11-2/#boolean). No value for a different text: assumption |

### Property or class in a different profile

| Rule | Subject | 2.4.15 to 3.0 | 3.0 to 2.4.15 | What is lost | Entry in the record | Source |
|---|---|---|---|---|---|---|
| **P1** | Operation (2.4.15) to EQ (3.0): day types, seasons, schedules, load areas, station supply, `EnergyConsumer.pfixed` and others | Keep the statement in the EQ file | Keep the statement in the EQ file. H4 writes `EquipmentOperation/3/1` | Nothing | None | [RDFS24], [RDFS30] |
| **P2** | EQ (2.4.15) to ShortCircuit (3.0): `EnergySource.r`, `x`, `r0`, `x0`, `rn`, `xn`. `SeriesCompensator.varistor*` | Keep the statement in the EQ file. H4 writes `ShortCircuit-EU/3.0` | Keep the statement. If `varistorRatedCurrent` or `varistorVoltageThreshold` is missing: write 0. If `varistorPresent` is missing: write false | Nothing | `assumed` for each value | [RDFS24], [RDFS30]. 0: assumption |
| **P3** | `EnergySource.voltageAngle`, `voltageMagnitude`: EQ (2.4.15) to SSH (3.0) | Move to the SSH of each hour. 3.0 does not permit a negative value: copy and report | Move the value of the SSH to EQ. Different hours: see L6 | Nothing | `moved`. `warning` for a negative value | [RDFS24], [RDFS30], [SHACL30] `EnergySource.voltageAngle-valueRange`. Copy: assumption |
| **P4** | ShortCircuit (2.4.15) to EQ (3.0): earth fault compensators and grounds | Keep the object in the EQ file | The same. H4 writes `EquipmentShortCircuit/3/1` | Nothing | None | [RDFS24], [RDFS30] |
| **P5** | Substations, voltage levels and bays in EQBD | No case: 2.4.15 has none | Move them to the EQ that uses them. If two EQ files use one, stop | Its place in the boundary | `moved` | [RDFS24], [RDFS30]. Move: assumption |

### Operational limits

| Rule | Subject | 2.4.15 to 3.0 | 3.0 to 2.4.15 | What is lost | Entry in the record | Source |
|---|---|---|---|---|---|---|
| **L1** | `value` of `CurrentLimit`, `VoltageLimit`, `ActivePowerLimit`, `ApparentPowerLimit` | The value in EQ becomes `normalValue` in EQ, and also `value` in the SSH of each hour | `value` of the SSH becomes `value` in EQ. Without it, use `normalValue` | The second value, if `value` and `normalValue` are different | `moved`: one count. `lost`: `normalValue` if the number is different | [RDFS24], [RDFS30], decision of the project owner. Same value in both: [DATA30] |
| **L2** | `LimitTypeKind` becomes `LimitKind`, `limitType` becomes `kind` | Same name of the value: `patl`, `patlt`, `tatl`, `tc`, `tct`, `highVoltage`, `lowVoltage` | The same names. `alarmVoltage`, `warningVoltage`, `operationalVoltageLimit` and `stability` have no equivalent: remove the limit and its type. Do not make a `highVoltage` limit from them | These four kinds with their limits | `lost`: each limit | [RDFS24], [RDFS30]. No replacement: assumption |
| **L3** | `OperationalLimitType.isInfiniteDuration` | `patl`: true. `tatl`: false. `tc`: false, and `acceptableDuration` = 0 if it is missing. `patlt`, `tct`, `highVoltage`, `lowVoltage`: false if the source has `acceptableDuration`, else true. `tatl` without a duration: false, and report | Remove. Keep `acceptableDuration`. Remove the 0 of `tc` if this rule added it | Nothing | `assumed`: one for each limit type. `missing` for a `tatl` without a duration | [SHACL30] `isInfiniteDuration:usage`, `LimitKind.tc:duration`. [DATA30] FullGrid has `lowVoltage` with a duration. `patlt`, `tct`: assumption |
| **L4** | `acceptableDuration` of a `patl` | Remove it. The specification forbids it in both versions, but MiniGrid and SmallGrid have 45000 | Nothing | The number | `lost`: the number | [SHACL30] `acceptableDuration:usage`, [DATA24], [DATA30] |
| **L5** | `OperationalLimitSet.Terminal` and `OperationalLimitType.direction`: 0..1 becomes 1 | Terminal: if a set names only the equipment, it is for all terminals. The set gets the terminal with the lowest sequence number. Each other terminal gets a copy of the set and of its limits (I6), also in SSH. Direction: `high` for `highVoltage`, `low` for `lowVoltage`, else `absoluteValue` | Remove the copies and the terminal, if the limits of all terminals are still equal. Otherwise, keep all sets. Keep the other values | Nothing | `assumed`. `added`: each copy. `missing` without a terminal. Way back: `changed`, or `warning` for different limits | [RDFS30]. Copies and direction: assumption. All 19,945 sets and 307 types of the 2.4.15 test grids have the values |
| **L6** | Limits, and all other values that move from SSH to EQ, are different between hours | No case | One EQ for each group of hours with equal values. `initialP` does not make a new group: it comes from the first hour of the group | Nothing | `warning`: the hours of each EQ | Decision of the project owner. The first hour for `initialP`: assumption |
| **L7** | Negative value, or more than one `patl` in one set | Copy and report | Copy | Nothing | `warning` | [SHACL30] `LimitKind.patl:numberOfLimitType`. Copy: assumption |

### Regulating controls, tap changers and sign conventions

| Rule | Subject | 2.4.15 to 3.0 | 3.0 to 2.4.15 | What is lost | Entry in the record | Source |
|---|---|---|---|---|---|---|
| **R1** | Controls: `mode`, `enabled`, `discrete`, `targetValue`, `targetDeadband`, `targetValueUnitMultiplier` | Copy. The unit, the multiplier and the meaning are equal | Copy | Nothing | None | [RDFS24], [RDFS30] |
| **R2** | Terminal of a control | Copy. The controlled point is the topological node of the terminal. Without a connectivity node, this gives a violation of a rule of 3.0 (T2) | Copy | Nothing | None. Rule T2 gives the number of terminals without a node | [SHACL30] `RegulatingControl:terminalConnectivityNode`. [GUIDE] 14.10 |
| **R3** | More than one `RegulatingControl` for one node | Copy and report. Do not merge them | Copy | Nothing | `warning` in the record of TP: node and controls | [SHACL30] `RegulatingControl:samePoint`, `RegulatingControl:point`. [GUIDE] 14.10 permits it for different dead bands. No merge: assumption |
| **R4** | `minAllowedTargetValue`, `maxAllowedTargetValue` | Nothing | Remove | The two values | `lost` | [RDFS30] |
| **R5** | `RatioTapChanger.tculControlMode` | Remove. The mode of the `TapChangerControl` has the same content | `reactive` if the mode of the control is `reactivePower`, else `volt` | A value that is different from the control. The record keeps it | `changed`: one count. `lost` for each value that the way back does not give | [RDFS24], [RDFS30]. Way back: assumption. All 2.4.15 test grids have `volt` |
| **R6** | `StaticVarCompensator.sVCControlMode`, `voltageSetPoint`: 1 becomes 0..1, and 3.0 does not use them | Copy. A SHACL rule of 3.0 does not permit the two values. But without them, the way back needs an assumption. Report a set point that is different from the target of the control in SSH | The control applies: its `mode` (`voltage` or `reactivePower`), and its `targetValue` × multiplier in kV from the first hour of the EQ. Exception: the original files already had the same target and a different set point. Then the set point stays. Without a voltage control, a missing set point is the nominal voltage | A set point that is different from a new target | `assumed`: each calculated value. `changed`: each replaced value. `warning`: each original difference. `missing` without a nominal voltage | [RDFS30], [GUIDE] 14.16.2, [SHACL30] `C:452:EQ:StaticVarCompensator:controlMode`. Copy, first hour and nominal voltage: assumption |
| **R7** | `StaticVarCompensator.slope`: the datatype changes from kV/MVAr to V/VAr | **Keep the number.** The schema asks for ÷ 1000, but the official MicroGrid has 0.102 in both versions | Keep the number | Nothing | `assumed`: one for each object with slope ≠ 0 | [RDFS24], [RDFS30] against [DATA24], [DATA30]. Question for ENTSO-E |
| **R8** | `StaticVarCompensator.capacitiveRating`, `inductiveRating` | Copy. 3.0 asks for a positive capacitive and a negative inductive value. Do not change a sign | Copy | Nothing | `warning` for an incorrect sign | [SHACL30], [GUIDE] 14.16.1. All 2.4.15 test grids agree |
| **R9** | Sign of P and Q: machines, loads, sources, equivalent and external injections, SVC | Copy. Both versions use the load sign convention: positive means flow out of the node | Copy | Nothing | None | [RDFS24], [RDFS30] |
| **R10** | Negative `EnergyConsumer.p` or `q` | Copy and report. 3.0 forbids negative values, but a different value changes the balance. The official RealGrid 3.0 has 0 for the 255 loads with negative P | Copy | Nothing | `warning`: each load | [SHACL30] `C:456:SSH:EnergyConsumer.p:ValueRange`. Copy: assumption |
| **R11** | `TapChanger`: `stepVoltageIncrement`, `voltageStepIncrement`, `neutralU`, step | Copy. The text changes from "nominal voltage" to "rated voltage of the transformer end". `neutralU` must be equal to `ratedU`, so the number stays | Copy | Nothing | `warning` if `neutralU` ≠ `ratedU` | [RDFS24], [RDFS30]. Equal in all 2.4.15 test grids that the script examined |
| **R12** | Tabular phase tap changer without a table | Copy and report. The converter cannot make a table | Copy | Nothing | `missing` | [RDFS30] (0..1 becomes 1) |
| **R13** | `ShuntCompensator.switchOnCount`, `switchOnDate` | Remove | Nothing | The two values | `lost` | [RDFS24], [RDFS30] |
| **R14** | `ShuntCompensator.aVRDelay`, `SynchronousMachine.qPercent`, `LoadResponseCharacteristic`: new definition text | Copy. If `exponentModel` = true and a frequency exponent is not 0: report, because 3.0 uses this exponent | Copy | Nothing | `warning` for a frequency exponent ≠ 0 | [RDFS24], [RDFS30] |
| **R15** | Phase tap changers. The text of two values is different. `xMin`: in 3.0, `x` of the transformer end applies if the two disagree. 2.4.15 does not tell this. `stepPhaseShiftIncrement` and `angle` of a table: 3.0 defines the sign as a change from the terminal at the end with the tap changer into the transformer. 2.4.15 defines it only in a more general form | Copy. A positive number has the same direction in both versions | The same | Nothing | `warning` if `xMin` ≠ `x` of the end. None for the sign | [RDFS24], [RDFS30]. Equal sign: assumption |

### Generation

| Rule | Subject | 2.4.15 to 3.0 | 3.0 to 2.4.15 | What is lost | Entry in the record | Source |
|---|---|---|---|---|---|---|
| **G1** | `GeneratingUnit.initialP` | Remove | −Σ `RotatingMachine.p` of the machines of the unit, 0 without a machine. If the record contains the value, it always applies, also after a change of the power | Its value. The record keeps it | `lost`: each value. The way back writes `assumed`: one count | [RDFS24], [RDFS30]. Way back: assumption, correct for all units of MicroGrid and SmallGrid |
| **G2** | Optional data that exists only in 3.0: `startupTime`, `dropHeight`, `turbineType`, `pMin`, `pMax` of `EnergySource`, plants | Nothing | Remove | The data | `lost`: each value | [RDFS30] |
| **G3** | `EnergySchedulingType` | The class and the property change from the European namespace to CIM | The opposite. In 2.4.15 it is again in the European namespace | Nothing | None | [RDFS24], [RDFS30] |
| **G4** | `RotatingMachine.ratedS` is mandatory in the 3.0 rules | Do not make a value. Report | Copy | Nothing | `missing` | [SHACL30] `C:600:EQ:RotatingMachine.ratedS:required`. No value: assumption |
| **G5** | Batteries, solar and wind units with power electronics | Nothing | Stop with an error, because P and Q would disappear | – | `error` | [RDFS30]. A replacement can come later |

### Equipment state, switches and terminals

| Rule | Subject | 2.4.15 to 3.0 | 3.0 to 2.4.15 | What is lost | Entry in the record | Source |
|---|---|---|---|---|---|---|
| **E1** | `Equipment.inService` (new, mandatory in SSH) | false if all terminals of the equipment have `connected` = false, else true. The converter does not use SV. SSH has one description for each equipment. Its class is `cim:Equipment` if 3.0 SSH does not contain the class | false: all terminals get `connected` = false, but not for switches (E3). Remove the property and the objects of the class `cim:Equipment` | The difference between "not available" and "disconnected", for equipment that is out of service with connected terminals | `assumed` and `changed`: one count. `changed` for each terminal on the way back, and a `warning` if a connected terminal becomes disconnected. Many of them can show that the source does not use `inService` correctly | [RDFS30], [SHACL30] `Equipment.inService-eqshhCardinality`. Rule: agrees with all 17,414 pieces of equipment in the bus-branch RealGrid 3.0 [DATA30] |
| **E2** | `inService` of a `GeneratingUnit` (no terminal) | false if it has machines and all of them are out of service, else true | false: disconnect all its machines | As E1 | `assumed`, `changed` | Assumption. Agrees with all units of RealGrid, SmallGrid and Svedala 3.0 |
| **E3** | `inService` = false of a switch | See E1. If SSH has no state for a switch, `Switch.normalOpen` in EQ applies. Without it, the switch is closed | `Switch.open` = true. The terminals do not change, because `connected` of a switch must always be true | As E1 | `changed`: old and new value. `assumed` for each switch without a state | [GUIDE] 14.4, [RDFS30] text of `Switch.open` and `Switch.normalOpen`. Closed without a value: assumption |
| **E4** | `Switch.locked` | false | Remove. If it is true, also write `Switch.open` = true | The lock | `assumed`: one count. `lost` for each true | [RDFS30] |
| **E5** | `ACDCTerminal.connected` of a switch | Copy. 3.0 does not examine it. If a terminal of a closed switch is disconnected, also write `Switch.open` = true | Copy | Nothing | `changed` | [GUIDE] 14.4, [RDFS30]. Second sentence: assumption |
| **E6** | `Equipment.normallyInService` | Nothing. It is optional | Remove | The value | `lost` | [RDFS30] |
| **E7** | `Equipment.aggregate` | Copy. 3.0 forbids it for equivalent equipment: remove it there | Copy | The value for equivalent equipment | `lost` | [SHACL30] `Equipment.aggregate:notUsed` |
| **E8** | `ACDCTerminal.sequenceNumber`: 0..1 becomes 1 | Transformer: `endNumber` of the end. One terminal: 1. Two terminals: 1 and 2 in the order of their identifiers | Remove it if this rule added it | Nothing | `assumed`: one for each piece of equipment | [SHACL30] `ACDCTerminal.sequenceNumber:numbering`. Order: assumption. All terminals in the EQ files of the four 2.4.15 grids that we examined have a number |
| **E9** | `Terminal.phases` missing | Copy (nothing). The default is ABC in both versions. For grounds, 3.0 has N as default | Copy | Nothing | None | [RDFS24], [RDFS30] |
| **E10** | Class `cim:Equipment` in SSH | See E1 | Remove the object. Other properties of it move to the real class from EQ | Nothing | None | [RDFS30] |
| **E11** | `Fuse`, `Jumper`, `DisconnectingCircuitBreaker` | Nothing | The nearest superclass of 2.4.15: Fuse and Jumper become `Switch`, DisconnectingCircuitBreaker becomes `Breaker` | The type | `changed`: class | [RDFS30]. Target class: assumption |
| **E12** | `Cut`, `Clamp` | Nothing | Stop with an error | – | `error` | A cut divides a line. Without it, the flow is different |
| **E13** | Sensors, surge arresters, wave traps and other auxiliary equipment | Nothing | Remove them, and the limit sets that refer to them | The objects | `lost`: each statement | [RDFS30] |

### Topology and containers

| Rule | Subject | 2.4.15 to 3.0 | 3.0 to 2.4.15 | What is lost | Entry in the record | Source |
|---|---|---|---|---|---|---|
| **T1** | Terminal to topological node: 1 becomes 0..1 | Copy | Copy. If it is missing: take the node of the connectivity node. A boundary point without a topological node gets the node of B5. Otherwise: error | Nothing | `assumed`: one count. `error` | [RDFS24], [RDFS30], [GUIDE] 14.8 |
| **T2** | Connectivity nodes of a bus-branch grid, working data | Do not make nodes | A terminal at a boundary node of a bus-branch grid loses its connectivity node, because 2.4.15 has this link only in Operation | Nothing | `warning`: one count of terminals without a node | Decision of the project owner. It is different from [GUIDE] 14.5 and [SHACL30] `EXCH8ConnectivityNode` |
| **T3** | Connectivity nodes of a bus-branch grid, export as 3.0 to others (option) | One `ConnectivityNode` for each `TopologicalNode`, with the same container and name. Write `Terminal.ConnectivityNode` in EQ and `ConnectivityNode.TopologicalNode` in TP. A boundary node keeps its existing connectivity node. The option also applies to files that already have version 3.0 | Remove the nodes of this rule (I6). This needs TP. Keep other nodes and write `EquipmentOperation/3/1` | Nothing | `added`: one count. `changed` on the way back | [GUIDE] 14.5, [SHACL30] `EXCH8ConnectivityNode`, decision of the project owner. If TP is different between hours, EQ is also different |
| **T4** | `ConnectivityNode`, its container and `Terminal.ConnectivityNode`: Operation (2.4.15) to EQ (3.0) | Copy | Copy, and write `EquipmentOperation/3/1`. `Terminal.ConnectivityNode` is mandatory there: report a missing one | Nothing | `missing` | [RDFS24], [RDFS30] |
| **T5** | `ConnectivityNode.TopologicalNode`: 0..1 becomes 1 | Copy. Report a missing one | Copy | Nothing | `missing` | [RDFS24], [RDFS30] |
| **T6** | Line segment without a container | Make one `Line` for each segment, with the name of the segment and without a region | Remove the `Line` of this rule (I6) | Nothing | `added`: one count. `changed` on the way back | [SHACL30] `C:452:EQ:Conductor:containment`. The official RealGrid 3.0 does the same. Region: assumption |
| **T7** | Other equipment without a container, or with an incorrect one | Copy and report. Exception: E of rule V4 | Copy | Nothing | `warning` | [SHACL30] `*:containment`. No correction: assumption |
| **T8** | `ControlArea.EnergyArea`: 0..1 in Operation becomes 1 in EQ | Do not make a load area. Report | Copy | Nothing | `missing` | [RDFS24], [RDFS30]. No new object: assumption |
| **T9** | `TieFlow` becomes an `IdentifiedObject` | Add mRID (I4) and the name of the control area | Remove the name and the mRID | Nothing | `assumed`. `changed` on the way back | [RDFS30]. Name: assumption |
| **T10** | Closed switch with `retained` = false between two different topological nodes | Copy and report. If rule T3 makes connectivity nodes, a topology processor can merge these nodes | Copy | Nothing | `warning`: count | [DATA24] RealGrid has 1,137 of them. [GUIDE] 14.6. No correction: assumption |

### Boundary

| Rule | Subject | 2.4.15 to 3.0 | 3.0 to 2.4.15 | What is lost | Entry in the record | Source |
|---|---|---|---|---|---|---|
| **B1** | Boundary connectivity node (EQBD) | For each node with `boundaryPoint` = true: a new `eu:BoundaryPoint` with a reference to the node. Move the six `fromEnd…` and `toEnd…` values. Copy name, description, short name and EIC, and keep them also on the node | Move the six values to the connectivity node, write `boundaryPoint` = true and remove the `BoundaryPoint` | The identifier of a `BoundaryPoint` that this rule did not make | `added` and `moved`: one count. `missing` for a missing end value. Way back: `lost` for the identifier | [RDFS24], [RDFS30], [DATA30], [BD] |
| **B2** | `BoundaryPoint.isDirectCurrent` | true if the description of the node starts with "HVDC", else do not write it | Remove. If it is true and the description does not start with "HVDC": report | The flag | `assumed` for true, `lost` | [GUIDE] 14.11.1, [QOCDC] section 5.9, [RDFS30] |
| **B3** | `BoundaryPoint.isExcludedFromAreaInterchange` | Do not write it (default false) | Remove | The value true | `lost`, only if true | [RDFS30]. Not writing it: assumption. 3.0 then asks for a `TieFlow` on all sides |
| **B4** | Boundary topological node (TPBD) | Copy the node, with the **same** identifier, into the TP of each authority that uses it. Also write `ConnectivityNode.TopologicalNode`. Remove `boundaryPoint` and the six end values, because B1 has them. Nodes that no TP uses: do not write them. If two TPBD files contain a node, the first one applies | See B5 | Nodes that no TP uses, and end values that are different between EQBD and TPBD. The record of the TPBD keeps them | `moved`: one count. `lost`: each different end value. `warning` for two TPBD files with different values | [GUIDE] footnote 6. Same identifier: assumption, it joins two grids at the boundary |
| **B5** | TPBD | See B4 | For each `BoundaryPoint`: move its topological node from TP to a new TPBD, with the end values, `boundaryPoint` = true, name, description and short name. Without a TP for the point: a new node (I6) with the base voltage of the connected line. If two grids have different ones, the first grid applies. TP uses the same node for its terminals at the point. Two TP files with different nodes for one point: use the first in alphabetical order, change the references in the other. With the record of the TPBD, its original values always apply, also if a user changed the boundary | The second identifier | `moved`: one count. `assumed` for a new node, `changed` for a different one. `warning` if an original value is different from the boundary | [RDFS24], [SPEC24] boundary rules. The last cases: assumption |
| **B6** | Length of the names of the boundary: `fromEndName` and others | Copy. 3.0 permits 64 characters | Copy. 2.4.15 permits 32: report longer ones, do not cut them | Nothing | `warning` | [SPEC24], [SHACL30] `stringLength`. No cut: assumption |
| **B7** | Header of the boundary | EQBD of 3.0 gets its identifier from the EQBD of 2.4.15. The version comes from the EQBD | The TPBD gets authority, version and times from the EQBD | Nothing | None | Assumption |

### Base voltages and equivalent injections

| Rule | Subject | 2.4.15 to 3.0 | 3.0 to 2.4.15 | What is lost | Entry in the record | Source |
|---|---|---|---|---|---|---|
| **V1** | `BaseVoltage` | Copy. The boundary contains the common ones. If EQ and EQBD contain one with the same nominal voltage: do not merge them, report | Copy | Nothing | `warning` | [SPEC24] R.4.5.7.2, [QOCDC]. No merge: assumption |
| **V2** | `ConductingEquipment.BaseVoltage` | Keep it for line segments, equivalent branches and series compensators, and for equipment without a voltage level. Remove it if the container is a voltage level or a bay **and** the value is equal. Remove it for transformers | Copy. The record gives the removed reference again | The redundant reference | `changed`: one count. `lost` for each transformer. `warning` for a different value | [SHACL30] `ConductingEquipment.BaseVoltage:usage`, `:whereRequired`, `PowerTransformer:associationNotUsed` |
| **V3** | Base voltage of a line segment without one | Only with the option for connectivity nodes: take it from its topological node. Otherwise report it, because EQ of the working data does not depend on TP | Nothing | Nothing | `assumed`, `missing` | [SHACL30]. Source of the value: assumption |
| **V4** | Container of an `EquivalentInjection` at a boundary node | Only with the option for connectivity nodes: take the container of the topological node at the boundary (a `Line`). Otherwise report it, because EQ of the working data does not depend on TP | Copy. The record removes it again | Nothing | `assumed`, or `warning` (T7) | [SHACL30] `C:452:EQ:EquivalentInjection:containment`. [DATA24] MicroGrid has none, [DATA30] has a line |
| **V5** | `EquivalentInjection.regulationStatus`, `regulationTarget` | If `regulationCapability` = false: remove the two values from SSH. If it is true and a value is missing: status false, and report the target | Copy. The values are optional | Values without an effect | `changed`: one count without an effect. `lost`: a status true or a target ≠ 0. `missing`: no target | [SHACL30] `C:456:SSH:EquivalentInjection:regulation`. [DATA30] |
| **V6** | `EquivalentInjection.p`, `q` at a boundary | Copy. The converter does not set them to 0. This is a task of the assembly | Copy | Nothing | None | [SPEC24] BPPL rules, [BD] |
| **V7** | `EquivalentInjection` with `regulationCapability` = true at an AC boundary point | Copy and report | Copy | Nothing | `warning` | [SHACL30] `EquivalentInjection.regulationCapability:notHvdc`. Copy: assumption |

### Short-circuit data

| Rule | Subject | 2.4.15 to 3.0 | 3.0 to 2.4.15 | What is lost | Entry in the record | Source |
|---|---|---|---|---|---|---|
| **Z1** | `SynchronousMachine.r0`, `x0`, `r2`, `x2`: PU becomes Resistance and Reactance | **Keep the number.** The schema asks for × ratedU² / ratedS. But MiniGrid has the same numbers in both official versions | Keep the number | Nothing | `assumed`: number of machines with a value ≠ 0 | [RDFS24], [RDFS30] against [DATA24], [DATA30]. Question for ENTSO-E |
| **Z2** | Other short-circuit data of machines, lines, transformers, external and equivalent injections | M1. The statements stay in the EQ file | M1 | Nothing | None | [RDFS24], [RDFS30] |

### Enumerations

| Rule | Subject | 2.4.15 to 3.0 | 3.0 to 2.4.15 | What is lost | Entry in the record | Source |
|---|---|---|---|---|---|---|
| **U1** | Equal value in both versions | Only the namespace | The same | Nothing | None | [RDFS24], [RDFS30] |
| **U2** | `UnitSymbol.g` exists only in 2.4.15. 115 units and 10 multipliers exist only in 3.0 | `g`: copy the text and report | Copy the text and report. The value is not valid | Nothing. But the output is not valid | `warning` | [RDFS24], [RDFS30]. Copy: assumption |
| **U3** | `FuelType`: `brownCoalLignite`, `coalDerivedGas`, `peat`, `other` only in 3.0 | Nothing | `brownCoalLignite` becomes `lignite`. For the others, `FossilFuel` has no valid value: remove the object | The type of the fuel | `changed`, `lost` | [RDFS24], [RDFS30]. Choice: assumption |
| **U4** | `PhaseCode`: `none`, `X`, `XY`, `XN`, `XYN` only in 3.0 | Nothing | Remove the property. The default is three phases | The value | `lost` | [RDFS24], [RDFS30]. Assumption |
| **U5** | `BatteryStateKind`, `HydroTurbineKind` only in 3.0. `TransformerControlMode` only in 2.4.15 | See G2, G5, R5 | See G2, G5, R5 | See there | See there | [RDFS24], [RDFS30] |
| **U6** | `VsPpccControlKind.phasePcc`, `VsQpccControlKind.pulseWidthModulation` only in 3.0 | Nothing | Stop with an error | – | `error` | [RDFS30] |

### Measurements and direct current

| Rule | Subject | 2.4.15 to 3.0 | 3.0 to 2.4.15 | What is lost | Entry in the record | Source |
|---|---|---|---|---|---|---|
| **D1** | All classes and properties of DC grids | Copy with H1 and H2, and report that the result is not complete. Values without an equivalent are lost | The same | Values without an equivalent | `unsupported`: each object. `lost`: each value | [RDFS24], [RDFS30]. Report: assumption |
| **D2** | `AnalogValue.value` and three other measured values exist only in 2.4.15 | Remove | Do not write the measurement value, because 2.4.15 needs the number | The measured values | `lost`: each value | [RDFS24], [RDFS30]. Way back: assumption |
| **D3** | `Measurements` of analog and accumulator limit sets: 0..n becomes 1..n | Copy. Report a set without a measurement | Copy | Nothing | `missing` | [RDFS24], [RDFS30] |
| **D4** | `IOPoint` and other new abstract classes | No data | No data | Nothing | None | [RDFS30] |

### Results (SV)

A script compared all classes, properties, datatypes and multiplicities of the two profiles. The rows contain each difference. All other items are equal (M1), and two datatypes change to `Float` (M2). For direct current, see D1.

| Rule | Subject | 2.4.15 to 3.0 | 3.0 to 2.4.15 | What is lost | Entry in the record | Source |
|---|---|---|---|---|---|---|
| **S1** | Result of an object that a different rule removes or replaces | B4 moves only the nodes of the boundary that a grid uses. The result of a different node has no place: remove it, and remove the node from its island | B5 selects one node for each boundary point. The results refer to this node. If the file has two voltages for it, the first one stays. Remove the result of equipment that has no place | These results | `changed`: one count. `lost`: each value, and each second voltage that is different | Result of the rules B4, B5 and E13. First voltage: assumption. In a correct result, the two are equal |
| **S2** | `SvSwitch`: only in 3.0 | Make one for each switch in EQ. The state is the one that the switch has in the new SSH (E3, E4, E5). Identifier: I6 | Remove. SSH contains the state | A state that is different from SSH. The record contains each original object. It returns if the state in SSH did not change | `assumed`: one count. `missing` without EQ or SSH. Way back: `changed` for equal states, `lost` for each different one | [RDFS30], [SHACL30] `C:456:SV:SvSwitch:instance`. State from SSH: assumption |
| **S3** | `SvInjection`: 2.4.15 defines it as an injection in addition to the equipment, and 3.0 as the mismatch of the calculation | Copy. The sign and the unit are equal | Copy | Nothing | `assumed`: number of objects with a value that is not 0 | [RDFS24], [RDFS30]. Equal number: assumption |
| **S4** | `SvVoltage.v`: 3.0 permits only positive values | Copy and report. Some programs write 0 for a node that is not energised | Copy | Nothing | `warning`: one count | [RDFS30], [SHACL30] `C:301:SV:SvVoltage.v:valueRange`. Copy: assumption |
| **S5** | `TopologicalIsland`: 3.0 needs one or more | Copy. Do not make an island | Copy | Nothing | `missing` if the file has none | [SHACL30] `C:456:SV:TopologicalIsland:instance`. No new island: assumption |
| **S6** | `VsConverter.uf` in 2.4.15 is the voltage at the filter. `VsConverter.uv` in 3.0 is the voltage at the valve | Remove `uf`. Do not use it as `uv`, because the two points are different | Remove `uv`. Do not write `uf` | The value. The record contains it | `lost`: each value. `missing`: each converter without the voltage of the target version | [RDFS24], [RDFS30] |

### Diagrams (DL)

A script compared the two profiles, as for SV. The coordinates and their texts stay the same.

| Rule | Subject | 2.4.15 to 3.0 | 3.0 to 2.4.15 | What is lost | Entry in the record | Source |
|---|---|---|---|---|---|---|
| **Y1** | `IdentifiedObject.description` in DL: only in 3.0 | Nothing | Remove | The description | `lost`: each value | [RDFS24], [RDFS30] |
| **Y2** | `Diagram.orientation`: 2.4.15 knows only `negative`, with y from top to bottom. 3.0 also knows `positive`, with y from bottom to top | Copy | Copy `positive` and report. The value `negative` would turn the picture upside down. New coordinates would need a change of each point | Nothing. But a program can ignore the value | `warning`: each diagram | [RDFS24], [RDFS30]. Copy: assumption |
| **Y3** | `VisibilityLayer.VisibleObjects`: 0..n becomes 1..n | Copy a layer without objects and report | Copy | Nothing | `missing`: each layer | [RDFS24], [RDFS30]. Copy: assumption |
| **Y4** | `DiagramObject.IdentifiedObject`: a reference to an object that a different rule removes or replaces | A node of the boundary without a grid (B4): use its connectivity node in EQBD | Use the topological node for a node of rule T3, and the line segment for a line of rule T6. Use the connectivity node for a `BoundaryPoint` (B1), and the first node for a second one (B5). Use the limit of the complete equipment for a copy of it (L5). For all other removed objects, also limits and fuels that 2.4.15 does not know (L2, U3), remove only the reference. The drawing stays | The reference | `changed`: old and new object. `lost`: each reference | Result of these rules. Drawing without a reference: 0..1 in [RDFS24], [RDFS30] |
| **Y5** | `DiagramObjectPoint.sequenceNumber`: 3.0 permits only positive numbers | Copy and report, because the sequence stays correct | Copy | Nothing | `warning`: one count | [SHACL30] `C:301:DL:DiagramObjectPoint.sequenceNumber:valueRange`. Copy: assumption |

### Geographical data (GL)

A script compared the two profiles, as for SV. The converter does not calculate new coordinates.

| Rule | Subject | 2.4.15 to 3.0 | 3.0 to 2.4.15 | What is lost | Entry in the record | Source |
|---|---|---|---|---|---|---|
| **C1** | `Location.PositionPoints`: 1..n becomes 0..n in the schema, but a rule of 3.0 also needs a point | Copy a location without a point and report | The same | Nothing | `missing`: each location | [RDFS24], [RDFS30], [SHACL30] `C:600:GL:NA:position` |
| **C2** | `CoordinateSystem.crsUrn` | The text of 2.4.15 has an example with `uom`: `urn:ogc:def:uom:EPSG::4236`. 3.0 has `crs` at this place. Replace `uom` by `crs`, and keep the number | Copy | The old form of the text | `changed`: old and new text | [RDFS24], [RDFS30]. Replacement: assumption. All test grids of 2.4.15 already have `crs` |
| **C3** | `ServiceLocation` and `WorkLocation`: only in 3.0 | Nothing | Use the class `Location`. All its values stay | The class | `changed`: each object | [RDFS30]. Target class: assumption |
| **C4** | `Location.mainAddress` with the address: only in 3.0 | Nothing | Remove | The address. The record contains it | `lost`: each address | [RDFS30]. 2.4.15 has no address |
| **C5** | `Location.PowerSystemResources`: a reference to an object that a different rule removes or replaces | See Y4 | See Y4 | The reference | `changed`: old and new object. `lost`: each reference | See Y4 |

## Calculated identifiers

All calculated identifiers are UUIDs of version 5 in the namespace `5f3c8f0e-6d0b-5c1d-8a43-6f1d0c0b7e24`. Thus each program can calculate them again. The name is:

| Identifier | Name |
|---|---|
| Object whose identifier is not a UUID (I2) | The identifier without the first `_`, for example `Line-1` |
| New object of a rule (I6) | `rule T6 ` and the identifier of the source object in version 3.0. For rule L5, also a space and the identifier of the terminal |
| Model (H10) | `model 3.0 rules 1 no nodes ` and the identifier of the source model. See the class `HeaderRules` for the other cases |

## Official SHACL rules that converted files violate

The [official SHACL rules of 3.0][SHACL30] ran on the converted MicroGrid and RealGrid with Apache Jena 6.4.0. The tests are local, because the license of these grids is not clear. The rules for SV, DL, GL and their headers ran on the converted MicroGrid, MiniGrid and SmallGrid. The official grids of 3.0 were the comparison. The rules for DY did not run.

These rules do not apply to converted files, or they apply only with the option for connectivity nodes:

| Official rule | Reason | Rule here |
|---|---|---|
| `C:600:EQ:Terminal:EXCH8ConnectivityNode`, `C:301:EQ:RegulatingControl:terminalConnectivityNode`, `C:456:TP:Terminal:switch`, `C:600:EQ:BoundaryPoint:bppl3` | The working data of a bus-branch grid contains no connectivity nodes. With the option, the first three rules have no violations | T2 |
| `C:456:SSH:EnergyConsumer.p:ValueRange`, `C:456:SSH:EnergyConsumer.q:ValueRange` | Loads with a negative power stay the same | R10 |
| `EnergySource.voltageAngle-valueRange`, `EnergySource.voltageMagnitude-valueRange` | A negative value stays the same. The test grids do not contain this case | P3 |
| `C:452:EQ:StaticVarCompensator:controlMode` | The two values for the control of a compensator stay in the file | R6 |
| `ControlArea.EnergyArea-cardinality` | The converter does not make a load area | T8 |
| All rules `…-cardinality` of the file `61970-600-2_ShortCircuit-AP-Con-Simple` | They apply only to a file with short-circuit data. The validation must not use them if the header does not contain this profile | H4 |
| `C:600:ALL:NA:PROF10` | An SV for more than one grid names the TP of each grid. The rule permits one TP. The official merged grids of 3.0 have only one | H11 |
| `VsConverter.uv-cardinality` | 2.4.15 has no value for it | S6 |
| `C:301:SV:SvVoltage.v:valueRange` | A voltage of 0 stays the same | S4 |
| `C:456:SV:TopologicalIsland:instance` | The converter does not make an island | S5 |
| `C:301:DL:DiagramObjectPoint.sequenceNumber:valueRange` | The number 0 stays the same | Y5 |
| `C:301:SV:ACDCConverter.*:valueRange`, `C:301:SV:CsConverter.*:valueRange`, `C:301:SV:VsConverter.delta:valueRange` | Zero and negative results of converters stay the same, and the record does not name them | D1 |
| `Model.modelingAuthoritySet-cardinality` | A header without an authority stays the same | H13 |

These rules also report the official MicroGrid of version 3.0, thus they show no error of the converter:

- `C:452:EQ:EquivalentInjection:containment`: the rule sees only EQ, but the line is in the boundary. Without the option for connectivity nodes, the violation is correct (V4).
- `TopologicalNode.ConnectivityNodeContainer-valueType`: the rule needs the class hierarchy of the schema.
- `C:600:EQ:GeographicalRegion:EQ__4`: the rule expects one region, but two grids have two.
- `Model.profile-datatype`, `Model.modelingAuthoritySet-datatype`, `C:600:ALL:Model.profile:allowedValues`: our test program did not give a datatype to the header.
- `DiagramObject.IdentifiedObject-valueType` and the similar rules for SV and GL: they need the class hierarchy of the schema.
- `C:301:EQ:ACLineSegment:baseVoltage`: a warning for lines with two different nominal voltages.

All other violations come from values of the source that the converter copied. Examples are load models, capability curves, dead bands and target values.

## Known limits

- **State of a switch.** The converter does not compare the original SV with the topology. It uses only SSH for the state (S2).
- **Diagrams of limits.** The hours can have different limits, and then need more than one EQ in 2.4.15. A diagram that shows a copy of a limit (L5) can then refer to an object that is not in each EQ.
- **Two hours with different limits.** Version 2.4.15 then needs one EQ for each group of hours. A difference model for this case comes later.
- **Removed objects.** A value that returns from a record can refer to an object that a user removed in 3.0. The converter does not examine this.
- **The state of equipment after a change.** If a user changes one value of a state, no original value of this state returns. This also applies to values without a relation to the change (H16).
- **Node-breaker grids.** The rules convert the nodes. But 2.4.15 also needs a TP, and the converter does not calculate one (T1).
- **Files with a different header.** Some newer boundary files have a header of the class `dcat:Dataset`. The converter does not read them.
- **Files of daily operation.** The tests use official test grids and small grids. Real files can contain more errors.
- **Texts of IEC.** We did not have the final text of the IEC standards. For 3.0, we used the RDFS, the SHACL rules and a public [draft of the next version][DRAFT]. The 2.4.15 specification of 2014 is public, but IEC TS 61970-600 replaced it in 2017 with some clarifications ([Q&A][QA], section 5.3).

## Sources

- **RDFS24:** [RDFS of 2.4.15, 4 September 2020](https://www.entsoe.eu/Documents/CIM_documents/Grid_Model_CIM/CGMES2415_Components_2020.zip)
- **RDFS30:** [RDFS of 3.0](https://github.com/entsoe/CGMES-AP)
- **SHACL30:** [SHACL rules of 3.0](https://github.com/entsoe/CGMES-AP)
- **SPEC24:** [CGMES 2.4.15, technical specification of 2014](https://eepublicdownloads.entsoe.eu/clean-documents/CIM_documents/Grid_Model_CIM/140807_ENTSOE_CGMES_v2.4.15.pdf)
- **DRAFT:** [Draft of IEC 61970-600, edition 2](https://eepublicdownloads.entsoe.eu/clean-documents/CIM_documents/IOP/CGMES_2_5_TechnicalSpecification_61970-600_Part%201_Ed2.pdf)
- **GUIDE:** [Implementation guide for the building of a common grid model](https://eepublicdownloads.entsoe.eu/clean-documents/CIM_documents/Grid_Model_CIM/CGM%20BUILDING%20PROCESS%20IMPLEMENTATION%20GUIDE_v2.0.pdf)
- **QOCDC:** [Quality rules of ENTSO-E](https://github.com/entsoe/QoCDC-AP)
- **BD:** [Specification for boundary and common data](https://www.entsoe.eu/Documents/CIM_documents/Grid_Model_CIM/Boundary_and_Common_Data_Exchange_Specification_v1-0-0.pdf)
- **QA:** [Questions and answers about CGMES](https://www.entsoe.eu/Documents/CIM_documents/Grid_Model_CIM/QandA_on_CIM_CGMES_based_data_exchange_implementation_v1-0-1.pdf)
- **DATA24:** [Test grids of 2.4.15](https://www.entsoe.eu/Documents/CIM_documents/Grid_Model_CIM/CGMES_v2.4.15_TestConfigurations_v4.0.3.zip)
- **DATA30:** [Test grids of 3.0](https://www.entsoe.eu/Documents/CIM_documents/Grid_Model_CIM/CGMES_ConformityAssessmentScheme_TestConfigurations_v3-0-3.zip)

[RDFS24]: https://www.entsoe.eu/Documents/CIM_documents/Grid_Model_CIM/CGMES2415_Components_2020.zip
[RDFS30]: https://github.com/entsoe/CGMES-AP
[SHACL30]: https://github.com/entsoe/CGMES-AP
[SPEC24]: https://eepublicdownloads.entsoe.eu/clean-documents/CIM_documents/Grid_Model_CIM/140807_ENTSOE_CGMES_v2.4.15.pdf
[DRAFT]: https://eepublicdownloads.entsoe.eu/clean-documents/CIM_documents/IOP/CGMES_2_5_TechnicalSpecification_61970-600_Part%201_Ed2.pdf
[GUIDE]: https://eepublicdownloads.entsoe.eu/clean-documents/CIM_documents/Grid_Model_CIM/CGM%20BUILDING%20PROCESS%20IMPLEMENTATION%20GUIDE_v2.0.pdf
[QOCDC]: https://github.com/entsoe/QoCDC-AP
[BD]: https://www.entsoe.eu/Documents/CIM_documents/Grid_Model_CIM/Boundary_and_Common_Data_Exchange_Specification_v1-0-0.pdf
[QA]: https://www.entsoe.eu/Documents/CIM_documents/Grid_Model_CIM/QandA_on_CIM_CGMES_based_data_exchange_implementation_v1-0-1.pdf
[DATA24]: https://www.entsoe.eu/Documents/CIM_documents/Grid_Model_CIM/CGMES_v2.4.15_TestConfigurations_v4.0.3.zip
[DATA30]: https://www.entsoe.eu/Documents/CIM_documents/Grid_Model_CIM/CGMES_ConformityAssessmentScheme_TestConfigurations_v3-0-3.zip

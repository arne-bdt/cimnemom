# Errors in the Files of ENTSO-E

This list contains errors that we found in published files. It uses [CGMES-AP](https://github.com/entsoe/CGMES-AP) at the commit `e96dd4e` and [NC-AP](https://github.com/entsoe/NC-AP) at the commit `cb2694d`. Nobody reported them to ENTSO-E. An agent compared all names in the shapes with the schemas, and then read each location.

For E1, E2, E6, E7, E9, E17 and E18, the agent also ran the shapes with a small example. For E1, E2, E9 and E18, a corrected copy then gave the expected result. For the others, the effect comes from the text of the shapes.

## Shapes of CGMES 3.0

All files are in the directory `CGMES/SHACL`.

| ID | File | Name in the file | Name in the schema | Effect |
|---|---|---|---|---|
| E1 | `61970-456_StateVariables-AP-Con-Complex-SolvedMAS-SHACL.ttl`, lines 317, 358 and 359 | `SvVoltage.ToplogicalNode`, `ToplogicalNode.BaseVoltage` | `SvVoltage.TopologicalNode`, `TopologicalNode.BaseVoltage` | The two rules for the limits of a voltage never find an error. |
| E2 | `61970-457_Dynamics-AP-Con-Complex-Implicit-CrossProfile-SHACL.ttl` and the file for `Explicit` | class `CSConverter` | `CsConverter` | The rule applies to `CSCUserDefined`, and reports an error for each correct link to a converter. |
| E3 | `61970-600-2_Dynamics-AP-Con-Complex-InverseAssociation-SHACL.ttl`, line 444 | `CSCDynamics.CsConverter` | `CSCDynamics.CSConverter` | The rule never finds an error. |
| E4 | The same file, line 371 | `CrossCompoundTurbineGovernorDyanmics.SynchronousMachineDynamics` | Two properties, for high pressure and for low pressure | The rule never finds an error. |
| E5 | The same file, line 676 | `CrossCompoundTurbineGovernorDynamics.SynchronousMachineDynamics` | Two properties, for high pressure and for low pressure | The rule never finds an error. |
| E6 | The same file, line 84 | `GenICompensationForGenJ.VCompIEEEType2` | `GenICompensationForGenJ.VcompIEEEType2` | The rule reports an error for each correct object. |
| E7 | The same file, shape `WindContQIEC.WindTurbineType3or4IEC-cardinality` | `WindTurbineType3or4IEC.WindContQIEC` | `WindTurbineType3or4IEC.WIndContQIEC` | The rule reports an error for each correct object. The name in the schema is also unusual. |
| E8 | The same file, line 568 | class `GovHydroIEEE1` | `GovHydroIEEE0` and `GovHydroIEEE2` exist | The name has no effect. |
| E9 | `61970-302_Dynamics-AP-Con-Complex-SHACL.ttl`, line 5297 | `ExcDC1A.edfmax` | `ExcDC1A.efdmax` | The comparison of the two limits never finds an error. |
| E10 | The same file, line 1892 | `GovHydroIEEE.pmax` | `GovHydroIEEE0.pmax` | As for E9 |
| E11 | The same file, line 3306 | `PVFArType1IEEEVArController.vvtmax` | `PFVArType1IEEEVArController.vvtmax` | As for E9 |
| E12 | The same file, line 10353 | `PssIEEE4V.vhmax` | `PssIEEE4B.vhmax` | As for E9 |
| E13 | `61970-301_Operation-AP-Con-Complex-SHACL.ttl`, line 77 | `AccumulatorValue.value` | The class has no such property | The rule has no effect. |

## Descriptions of CGMES 3.0

All files are in the directory `CGMES/PROF`.

| ID | File | Problem | Effect |
|---|---|---|---|
| E14 | All 11 files | The identifier of the schema has the end `/vocabulary`. The schema itself has the same `owl:versionIRI` without this end. | A program cannot find the schema with its identifier. |
| E15 | `CGMES-EQ-PROF.rdf` | The description of the equipment contains four files with shapes for the boundary. | With these shapes, usual equipment gets incorrect errors. cimnemom ignores them for EQ. |
| E16 | No file | No description contains the four files `AllProfiles` and the file `61970-600-2_IdentifiedObjectCommon_AP-Con-Complex-SHACL.ttl`. | A program that uses only the descriptions does not find these rules. |

## Shapes of the Network Codes

All files are in the directory `NCP/SHACL`.

| ID | File | Problem | Effect |
|---|---|---|---|
| E17 | `Contingency-AP-Con-Complex-SHACL.ttl`, line 78 | The list contains `PowerElectronicConnection`. The schema has `PowerElectronicsConnection`. | A contingency with this correct class gets a warning. |
| E18 | `SecurityAnalysisResult-AP-Con-Complex-SHACL.ttl`, line 231 | The filter uses the variable `?ra`, but the pattern sets only `?ratype`. It also uses `cim:SchemeRemedialAction` instead of `nc:SchemeRemedialAction`. | The rule never finds an error. |

The schema of the availability plans has the class `AvailablityPlan`, thus with a missing letter. The shapes use the same name, and no rule is incorrect. A correction would change the data of all users.

## Test Models of CGMES 3.0

We read this model from the library `powsybl-cgmes-conformity` 7.5.1 of PowSyBl. It is in the directory `cgmes3-test-models`. An agent counted the values.

| ID | File | Problem | Effect |
|---|---|---|---|
| E19 | `Svedala/20201202T1843Z_1D_Svedala Area_SSH_001.xml` | `Equipment.inService` is false for all 1464 switches, and 1025 of them are closed. It is also false for all 90 lines, 73 loads, 53 transformers, 46 shunts, 2 static var compensators and 128 busbar sections. But 33 of 39 synchronous machines have the value true. | A program that obeys these values gets a grid without connections and loads. cimnemom obeys them. Use the corrected version. |

This is an old version from 2020-12-02. ENTSO-E corrected the model: the version from 2021-04-21 in the test configurations 3.0.3 has useful values. There, 988 switches, all loads and 88 lines are in service. We know no other file with this problem.

The old SSH also does not agree with its SV. For example, 7 of 11 tap changers have a different position. In the newer version, all of them agree. Thus do not use the old version to compare a power flow with its SV.

In other public files, the value false is correct, although the terminals have a connection. An example is ReliCapGrid Espheim, with 5 lines and 2 synchronous machines out of service. A program that reads only the terminals uses this equipment.

## Test Models of ReliCapGrid

| ID | File | Problem | Effect |
|---|---|---|---|
| E20 | `20220615T2230Z_2D_Espheim_SSH_1.xml` | Three units at one node have a target voltage of 220 kV: `TannrsCk SM` and the external network injections 1 and 2. The SV has 231 kV at this node. The reactive power in SSH also belongs to 231 kV. | With 220 kV, the grid is at the limit of its voltage stability. With a distributed imbalance, PowSyBl and Sparlectra find no solution. With 231 kV, both find one. |

## Not Errors

Some shapes use names such as `IDuniqueness` or `AngleReference` as a target. No schema contains them, but this is intentional: the rule then applies one time to all data. Some shapes of the network codes also contain a name in the namespaces of three CIM versions. Not each version has each name.

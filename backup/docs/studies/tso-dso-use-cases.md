# What Can a TSO and a DSO Do with cimnemom?

Date: 2026-12-26

This document compares cimnemom with the processes of ENTSO-E and with the daily work of grid engineers. "Scenario" is the old name of a [study](../glossary.md) in this document. An agent wrote it. It is not a specification, and its proposals are not approved.

The text describes the state of this date. The proposals P1 to P9 were built after it. The column "Since then" tells what changed until 2026-12-28. A dash means no change. The [roadmap](../roadmap.md) contains the present state.

## Result

- **cimnemom is a good base for the work of a TSO before the exchange of models.** An engineer can keep one grid with many hours, calculate a full day, examine it with rules, and export it.
- **Future grids are the second strong point.** Projects with a target date, their order and their conflicts operate. A regulator in Great Britain now asks for exactly these complete future models.
- **A DSO can use cimnemom for medium voltage today, but the last steps are missing.** These steps are the update of one feeder from a GIS, low voltage with separate phases, and very large grids. The first one was built after this date (P1).
- **cimnemom is not a digital twin.** It can supply the structure for one. Measurements and the estimate of the state come from other systems.

These five parts have the largest effect. The section [Proposals](#proposals) contains all of them.

| Rank | Missing part | Who needs it | Since then |
|---|---|---|---|
| 1 | Combine two differences that start from the same version, or reject the second one | DSO, and each TSO with more than one source system | Built (P1) |
| 2 | Export a future grid with its own scenario time | TSO and DSO | Built (P2) |
| 3 | Show violated limits after a power flow, then calculate outages (N-1) | TSO and DSO | Built (P3, P5) |
| 4 | Export all hours of a day in one step, with usual file names | TSO | Built (P4) |
| 5 | New equipment with its terminals and nodes, and copies of equipment | TSO and DSO | Partly built (P6). A copy gets its terminals, but a new line from an empty form gets none |

The first two parts were more than a missing function. In the examined state, they could cause an incorrect grid without a message.

## Method

1. We read public documents of ENTSO-E, of regulators and of research organizations. Each statement about a process has a link.
2. We compared them with the [requirements](../requirements/features.md) and the [roadmap](../roadmap.md).
3. We did the typical tasks with the demo grids and the real interfaces. The section [Experiments](#experiments) contains the results.

We did not speak with engineers of a TSO or a DSO. The two roles are a careful assumption. An interview with one person of each role can change the ranks.

## ENTSO-E processes and cimnemom

A TSO makes an individual grid model (IGM). A regional coordination centre combines the models to a common grid model (CGM).

| Process | What it needs from the NMM | cimnemom today | What is missing | Since then |
|---|---|---|---|---|
| [IGM for the day ahead](https://neso.energy/document/125391/download), one model for each hour | One EQ version with 24 SSH, TP and SV models. A deadline | All steps operate. The demo grid needs less than 10 seconds for a day | One export for all hours. Usual file names. A list that shows which hour is ready | One export for all hours, with usual file names (P4) |
| [Year-ahead models](https://www.uregni.gov.uk/files/uregni/documents/2025-10/Annex%201%20-%20SOGL.pdf), usually eight scenarios | A grid for a date in the future, with a load case | Projects, future grids and scenarios | The scenario time of a future grid. Saved load cases | The scenario time (P2) |
| [Quality rules](https://www.entsoe.eu/data/cim/cim-for-grid-models-exchange/) before the exchange | Rules in SHACL, and a report | Rule sets, a report with links to the objects, and a check before the merge | The user must load the official rules. We did not measure them with a complete national grid | – |
| [Coordinated security analysis](https://www.acer.europa.eu/sites/default/files/documents/Individual%20Decisions_annex/ACER_Decision_07-2024_Second_CSAM_Amendment-Annex_I.pdf), with two runs in one evening | Permanent identifiers, because contingencies and remedial actions refer to EQ objects. New hours in some minutes | The data of each profile with a schema, also the Network Code profiles. Permanent identifiers | Calculation of outages. A page for contingencies and remedial actions | The calculation of outages (P5) |
| [Capacity calculation](https://www.entsoe.eu/bites/ccr-core/day-ahead/), 24 models two days ahead | The same as for the day ahead | The same as for the day ahead | Critical elements and shift keys are only data. No function uses them | – |
| [Outage planning](https://eepublicdownloads.entsoe.eu/clean-documents/SOC%20documents/SAFA_for_RG_CE/SAFA_for_RG_CE_-_06_-_Annex_04-C1_-_Policy_on_COP_-_Target_OPC_Process_Implementation_document_190414.pdf) | A state that changes for a period, not a change of the equipment | A scenario can contain this state | A list of planned outages that changes the SSH data of each hour | – |
| [Ten-year plan](https://eepublicdownloads.entsoe.eu/clean-documents/CIM_documents/Grid_Model_CIM/TYNDP_2020_ENTSO-E_dataset_specificationv01.pdf) | Complete grids for future years | Projects and future grids | The scenario time of a future grid. Values from a market simulation | The scenario time (P2) |
| [Boundaries](https://www.entsoe.eu/Documents/CIM_documents/Grid_Model_CIM/Boundary_and_reference_data_exchange_specification_v1.0.pdf), agreed between two parties | One version for each border | Each border is a unit with its own version | Boundaries inside a company, for example between TSO and DSO, with a function that divides a grid | – |
| [Exchange of structural data](https://neso.energy/document/136666/download) between TSO and DSO, at least each six months | A comparison between the data of two parties | An import shows its changes. A review shows old and new values | A report that compares the data of two sources | A page that compares any two states (P7) |
| Dynamic studies and [short circuit](https://www.uregni.gov.uk/files/uregni/documents/2025-10/Annex%201%20-%20SOGL.pdf) | Data for the calculation | It stores the data | No module calculates it | – |

The deadlines in some of these documents are proposals from 2016 to 2018. Later versions can differ. We found no official date for the change from CGMES 2.4.15 to CGMES 3.0. A [plan of ENTSO-E](https://eepublicdownloads.entsoe.eu/clean-documents/SOC%20documents/meetings/2026/2600624_SOC_TOP_11.0_D.1_Minutes.pdf) names 2028 for the start of the new models. Thus a TSO needs the two versions for some years.

### The test cases of the ENTSO-E guide

The [NMM Implementation Guide](https://eepublicdownloads.blob.core.windows.net/public-cdn-container/clean-documents/CIM_documents/Grid_Model_CIM/Network_Model/CIM-based_Network_Model_Management_Implementation_Guide_v1.0.pdf) of ENTSO-E contains eleven cases for a test. This is our own estimate, not an official test.

| Case | cimnemom | Remark | Since then |
|---|---|---|---|
| Import and export without a loss | operates | | – |
| Import of a difference with a conflict | partly | A difference that does not fit its base is an error. A second difference from the same base replaces the first one | The server rejects the second difference. A merge combines the two and shows the conflicts (P1) |
| Export of differences and old versions | partly | The comparison uses only the last exchanged version | A difference can start from each earlier exchange, or from the last data of a receiver |
| Projects and future models | partly | The export of a future grid needs a permanent branch, and its scenario time is not correct | The user selects the scenario time (P2). The export still needs a permanent branch, but one button makes it |
| Dependent projects and changed dates | operates | | – |
| Move objects to a different authority | missing | | – |
| Roles, and work at the same time | partly | There are roles, branches and conflicts, but no locks. Exchanged files have no signature. No test uses many users | – |
| Register of objects and their other names | missing | | Partly built. There are lists of names for each system, but no service that tells about changes (P8) |
| Own rules, and rules in levels | partly | Own rule sets operate. There is no separate result for each level | – |
| Late corrections, and data that becomes valid later | partly | An old model can arrive late. There is no separate time for a correction of the past ([Q7](../review.md#questions)) | – |
| Export for programs without CIM | partly | JSON-LD and CSV operate. A bus-branch export is missing | – |

## A day of a TSO engineer

I am responsible for the grid model of my control area. My model goes to a regional centre, and people see each error in it.

| What I want to do | How I do it with cimnemom | Does it operate? | Since then |
|---|---|---|---|
| **T1. Make the model for tomorrow.** 24 hours, with a deadline in the evening | I import the SSH data of all hours. I calculate all times in one step and see each hour in a table. I adopt the results | Yes. I then export each hour separately | One export for all hours (P4) |
| **T2. Find the error in hour 14.** The calculation has no solution | I open this hour, compare it with hour 13, and look at the changes | Partly. The page shows the failure, but it does not compare two hours, and it gives no reason | A page compares two hours (P7). There is still no reason for the failure |
| **T3. See if the grid is safe.** Overloads and voltages, also after an outage | I open the result on a diagram. It shows the largest loadings | Partly. There is no list of violated limits and no calculation of outages | Yes. There is a list of violated limits, and a calculation of outages (P3, P5) |
| **T4. Correct the master data.** A line has a new conductor | I change the line in a copy, start the validation, and propose the change. A colleague approves it | Yes | – |
| **T5. Plan the grid for 2033.** Ten projects of different teams | Each project is a branch with a date. I see conflicts early, and I calculate the grid for a date | Yes, except for the time in the export | Yes (P2) |
| **T6. Answer a question about the past.** Which model did we send in March, and why? | The history shows each version, its author and each export | Yes | – |
| **T7. Agree the border with a neighbor.** | The boundary has its own versions, and I see which grids use it | Yes | – |
| **T8. Study a variant** without an effect on others | I make a scenario for a period, change it, and compare it with its start | Yes | – |

What would convince me: T1 to T3 without a second tool, and the report about limits as the first page after the calculation.

## A day of a DSO engineer

My grid changes each day. Most changes come from the geographical information system (GIS) and from field work. I have more stations than a TSO, but fewer data for each one.

| What I want to do | How I do it with cimnemom | Does it operate? | Since then |
|---|---|---|---|
| **D1. Take over the changes of one feeder from the GIS** | The GIS sends a difference model, and I see its changes in the history | Partly. Two differences from the same base are the usual case for me, and the second one replaces the first one | The server combines the two differences (P1). A list connects the numbers of the GIS with the objects (P8) |
| **D2. Answer a request for a connection.** Can this station take 2 MW more? | I make a scenario, add the load, and calculate | Partly. New equipment needs many manual steps, and I must look for the violated limits | A copy of equipment has its terminals. A list shows the violated limits (P3, P6) |
| **D3. Publish the free capacity.** At least [each quarter](https://boe.es/doue/2024/1711/L00001-00018.pdf) | I calculate each station with increasing power | No. A program can do this through the interfaces | Yes, for balanced grids (P9). A program must publish the values |
| **D4. Publish the plan for the next years.** Each year a complete model | Projects with dates supply each year. In [Great Britain](https://www.ofgem.gov.uk/sites/default/files/2026-11/LTDS-stage-3-request-decision.pdf), a DSO must publish five future years as complete models, without geographical data | Partly. The export can omit a profile. The time of the future grid is not correct | The time of the future grid is correct (P2) |
| **D5. Give my part to the TSO** | I export only my authority, and the boundary connects the grids | Yes, for a part with its own authority | – |
| **D6. Know the usual state and the state now** | EQ contains the usual position of a switch, and SSH the position for a time | Yes, but the times must come from a different system | – |
| **D7. Calculate low voltage.** [§ 14a EnWG](https://vde.com/resource/blob/2362514/6d2f09af6831c5905cc957dd6fc0da9f/vde-fnn-hinweis-standardisiertes-vorgehen-fuer-die-durchfuehrung-der-netzzustandsermittlung-data.pdf) in Germany needs topology, equipment data and limits | cimnemom can store such data if a schema contains it. The schemas of CGMES have no separate values for each phase of a line | No. The module calculates only balanced grids | – |
| **D8. Find gaps between the GIS and my model** | I write queries and rules | Partly. There is no report that compares two sources | Partly built. Two pages show the differences and the names without an object (P7, P8) |

What would convince me: D1 without manual work, and D2 in five minutes.

### Size of a distribution grid

We found no reliable public number for the size of a complete DSO model. The public anchors are test grids, for example one with [9500 nodes](https://www.pnnl.gov/main/publications/external/technical_reports/PNNL-33471.pdf). cimnemom keeps the loaded data in memory. In our measurements, 19 million triples needed 3 GB. Thus medium voltage fits in one server. For low voltage, a DSO probably needs one unit for each region, and it loads only some of them.

## Digital twins of a grid

ENTSO-E and the EU DSO Entity describe [four use cases](https://eudsoentity.eu/wp-content/uploads/2026/01/260130_JTF_TSO-DSO_Technical_Report_Use_cases_digital_twin_solutions_v3.pdf): flexibility of consumers, planning with capacity for connections, resilience, and coordinated security analysis. For the security analysis, the first stage is mainly a store for data and a tool for simulations. Data in real time follows in the second stage.

| Part of a digital twin | Who supplies it |
|---|---|
| Structure of the grid with all versions, now and in the future | cimnemom |
| Rules for the quality of the data, and who changed what | cimnemom |
| Simulation of a state | Modules of cimnemom. The power flow exists |
| Messages when the structure changes | cimnemom. Clients can already [subscribe](../design/contexts.md#messages-about-changes) to a context |
| Link between a measurement and an object | Partly. The profile OP of CGMES contains the measurements, but there was no register for the names in other systems. Now there are [lists of external names](../design/external-names.md) (P8) |
| Measurements, and the estimate of the state | Control system, outside of cimnemom |
| Control of the grid | Control system, outside of cimnemom |

We recommend to keep this limit. The [guide of ENTSO-E](https://eepublicdownloads.blob.core.windows.net/public-cdn-container/clean-documents/CIM_documents/Grid_Model_CIM/Network_Model/CIM-based_Network_Model_Management_Implementation_Guide_v1.0.pdf) also places decisions in real time outside of an NMM. The most useful next step for a digital twin is the register of names, because it connects the measurements with the objects.

## Proposals

The project owner decides which proposals become requirements. The effort is an estimate relative to the parts that exist.

| Number | Proposal | Use cases | Effort |
|---|---|---|---|
| P1 | **Differences from the same base.** The server rejects the second one with an explanation. On request, it combines the two and shows only real conflicts, as it does for branches | D1, guide case 2 | small, then medium |
| P2 | **Scenario time of a future grid.** The user selects it, and the export uses it for all new models. An export without a permanent branch becomes possible | T5, D4 | medium |
| P3 | **Report about limits.** After each calculation, a table shows overloads and voltages outside of their limits, also for all hours | T1, T3, D2 | small |
| P4 | **Export of many times** in one archive, with a pattern for the file names | T1 | small |
| P5 | **Outages (N-1)** as a second function of a module. PowSyBl contains such a calculation | T3 | medium |
| P6 | **New equipment with terminals and nodes**, and copies of equipment with its parts | T4, D2 | medium |
| P7 | **Compare any two states**: two hours, two versions, two results or two sources | T2, D8 | medium |
| P8 | **Register of names** for objects in the GIS, the control system and the asset management | D1, digital twin | medium |
| P9 | **Capacity for connections**: increase the power at each station until a limit is violated | D3 | medium, after P3 |
| P10 | **Load cases and outages from time series** | T1, outage planning | large. The project owner agreed to the [concept](time-series.md) |
| P11 | **Frames and moves between authorities** | TSO with DSO, D5 | large. There is a [concept](move-between-models.md) for the moves |
| P12 | **Phases and low voltage**: a schema with phases, a module that calculates unbalanced grids, and a view by region | D7 | large |

P1 to P4 were first, because they remove two dangers and complete the daily work of a TSO. P5 answers the next question after a power flow. P7 shows why two hours or two results are different. With P6, new equipment is a copy of similar equipment. P9 answers requests for new connections. With P8, a planner finds an object with its number in the GIS. For a DSO, P1, P3, P6 and P9 together make the first complete product. P12 needs a partner with real data.

## Experiments

We used the two demo grids of ReliCapGrid on one computer with 12 processor cores. The rows without a remark show the state before P1 to P9.

| Experiment | Result |
|---|---|
| Import 24 hours of SSH data | 1.3 s, one commit |
| Calculate 24 hours | 5.6 s, all with a solution |
| Adopt the 24 results | 1.3 s |
| Export one hour | 0.8 s, seven files. Their names contain only the identifiers |
| Export without a time | An error that asks for one time |
| Two differences of one line from the same base: 1.5 Ω, then 1.6 Ω | The server accepts both. The current value is 1.6 Ω, and nothing tells that 1.5 Ω disappeared. The history contains it |
| Two projects for 2032 and 2034 that change the same line | The grid for 2033 contains the first project. The grid for 2035 names the conflict and omits the second project |
| Export the grid for 2033 | It operates after the user makes a permanent branch. The file has the scenario time of the current grid |
| Export only one profile | It operates |
| Put a second transformer in parallel to one with a load of 143 % (P6, later) | One copy of 9 objects. The next power flow has no overload there |
| Outages of 167 elements (P5, measured later) | 1.2 s. 16 outages violate a limit |
| Outages of 8880 elements of a grid with 95 MB, 4 threads | 523 s with the exact method, 193 s with the quick one. Both find the same number of problems |
| Free capacity of 107 places (P9, measured later) | 3 to 7 s. We compared 122 results with separate power flows. A later examination found places where a smaller power already violates a limit. Since then, the search starts from below |
| Free capacity of 1400 places of the grid with 95 MB, from 200 kV, 4 threads (P9, measured later) | 510 s |

## Open points

- The current deadlines for the exchange of models, and the date for CGMES 3.0.
- The size of DSO grids, and how many changes a DSO has each day.
- The experience of European DSOs with CIM in low voltage.

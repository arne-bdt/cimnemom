# Concept: Values from Time Series

Date: 2026-12-27

This study describes how values from a time series database can enter a scenario. An agent wrote it. It is not a specification, and nothing of it exists in the code.

The project owner agreed to the concept on 2026-12-27, with changes. The table [Decisions of the project owner](#decisions-of-the-project-owner) contains them. [ADR 31](../adr/0031-read-time-series-through-providers.md) contains the choice of the interfaces and of the data structure.

You do not need knowledge about databases for the first part. It ends before [Words in this study](#words-in-this-study).

## What is new

- **The mapping is usual data.** It has a small profile of its own. See its three tables in [The mapping](#the-mapping). You edit it with the same pages as the grid, and you save the two together. See [Edit the mapping](#edit-the-mapping).
- **Each provider is an object in the mapping.** A separate model for each provider causes problems in the present service. See [One mapping for each authority](#one-mapping-for-each-authority) and [question 1](#questions).
- **A page shows the coverage**: problems, gaps, and similar objects without a series. See [What the mapping covers](#what-the-mapping-covers).
- **The mapping has no CSV format of its own.** But the present CSV import cannot add or delete objects. Thus we extend it for all data. See [Tables for all data](#tables-for-all-data).
- **A merge does not find each double series.** The import always examines the sums, thus a value cannot count two times. See [Sums from more than one provider](#sums-from-more-than-one-provider).

The first five [steps](#steps) need no database and no examples of real series. Two short [questions](#questions) are open.

**If you know the previous version, read only the sections with these links.** The values of the example did not change.

## The idea and the example

### The idea

A different system keeps plans and forecasts as time series. Each series has a name, for example `PLAN.HAELLAN.P`. The **mapping** tells which object and which property gets the values of a series. It is usual grid data: you edit it with the same pages as a machine or a load.

1. You open a scenario and select "Import values".
2. You select a group of series, for example `forecast` or `measured`.
3. You select which values you want: the latest ones, the ones that were known at an earlier moment, or the ones of a different day.
4. The preview shows the old and the new value of each property.
5. You save. The new values replace the old values. The history keeps the old version.
6. You make your own changes **after** the import. The next import replaces them again.

If a series has no value for a time, the old value stays, and the preview tells you.

### The series

The scenario is the demo grid Svedala on Friday, 17 June 2022, at 01:30 in Brussels. The operating data (SSH) applies to one hour, thus to the time from 01:00 to 02:00. All series and their values are invented. The solar forecast comes from the provider `SOLAR`, and all other series come from the provider `PLANS`.

| Series | What it describes | Unit | 01:00 | 01:15 | 01:30 | 01:45 | Used value |
|---|---|---|---|---|---|---|---|
| `PLAN.HAELLAN.P` | Plan of the power plant HÄLLAN. Generation is positive | MW | 1500 | 1520 | 1560 | 1580 | average **1540** |
| `WIND.NORTH.P` | Forecast for a wind area with 20 machines. Generation is positive | MW | 30.0 | 29.2 | 28.4 | 27.6 | average **28.8** |
| `LF.FT61.T3.P` | Load forecast for one transformer station | kW | 122000 | 121000 | 119000 | 118000 | average **120000** |
| `LF.FT41.T1.P` | Load forecast for a different station | MW | 109 | 108 | 106 | 105 | average **107** |
| `PV.FT41.T1.P` | Solar forecast for this station. At night, it is zero | MW | 0 | 0 | 0 | 0 | average **0** |
| `LF.FT44.T1.P` | Load forecast for a third station. It did not arrive | MW | – | – | – | – | **no value** |
| `AVAIL.RUTHUVUD.G1` | Is the machine available? 1 = yes. It contains only changes | – | 0 since 00:00 | | 0 | | last value **0** |
| `PLAN.FT61.FL10.CLOSED` | Planned position of a breaker. 1 = closed. It contains only changes | – | 0 since 00:00 | | 0 | | last value **0** |

A power gets the **average** of the hour. A switch gets the **last value** before the scenario time of 01:30.

### The mapping

The mapping has three tables. The first table contains the **providers**. A provider is a program that reads series from one database:

| Provider | Group |
|---|---|
| `PLANS` | `forecast` |
| `SOLAR` | `forecast` |

The second table contains the **series** of each provider. Name and age occur only one time, also if a series supplies 20 machines. These are three of its eight rows:

| Series | Provider | Maximum age |
|---|---|---|
| `PLAN.HAELLAN.P` | `PLANS` | 30 hours |
| `LF.FT41.T1.P` | `PLANS` | – |
| `PV.FT41.T1.P` | `SOLAR` | – |

The third table contains the **targets**. One row connects one series with one property of one object. The new value is the value of the series × share × factor.

- The **share** tells which part of the series the object gets.
- The **factor** changes the sign or the unit. It is correct only for the **unit** in the same row.
- The **parts** tell how many series the service adds for this property. Usually, this is 1.

| Series | Object | Property | Rule | Share | Unit | Factor | Parts | Why |
|---|---|---|---|---|---|---|---|---|
| `PLAN.HAELLAN.P` | HÄLLAN_G1 | `RotatingMachine.p` | average | 33 % | MW | −1 | 1 | In CIM, generation is negative |
| `PLAN.HAELLAN.P` | HÄLLAN_G2 | `RotatingMachine.p` | average | 45 % | MW | −1 | 1 | The same |
| `PLAN.HAELLAN.P` | HÄLLAN_G3 and G4 | `RotatingMachine.p` | average | 11 % each | MW | −1 | 1 | The same |
| `WIND.NORTH.P` | Wind machines 1 to 12, 3.0 MW each | `PowerElectronicsConnection.p` | average | 4.1667 % each | MW | −1 | 1 | 3.0 of 72 MW in the area |
| `WIND.NORTH.P` | Wind machines 13 to 20, 4.5 MW each | `PowerElectronicsConnection.p` | average | 6.25 % each | MW | −1 | 1 | 4.5 of 72 MW in the area |
| `LF.FT61.T3.P` | FT61_T3_LAST | `EnergyConsumer.p` | average | 100 % | kW | 0.001 | 1 | From kW to MW |
| `LF.FT61.T3.P` | FT61_T3_LAST | `EnergyConsumer.q` | average | 100 % | kW | 0.000092785 | 1 | The reactive power follows the active power |
| `LF.FT41.T1.P` | FT41_T1_LAST | `EnergyConsumer.p` | average | 100 % | MW | 1 | **2** | The load is the consumption minus the solar power |
| `PV.FT41.T1.P` | FT41_T1_LAST | `EnergyConsumer.p` | average | 100 % | MW | −1 | **2** | The second part of this sum |
| `LF.FT44.T1.P` | FT44_T1_LAST | `EnergyConsumer.p` | average | 100 % | MW | 1 | 1 | – |
| `AVAIL.RUTHUVUD.G1` | RUTHUVUD_G1 | `Equipment.inService` | last value | – | – | same | – | – |
| `PLAN.FT61.FL10.CLOSED` | FT61_FL10-S | `Switch.open` | last value | – | – | opposite | – | The series tells "closed", and CIM needs "open" |

For an area, the web interface suggests the first shares from the **rated power** of the machines, and you can change them. For HÄLLAN, the rated power (1500, 1500, 750 and 750 MVA) gives 33 %, 33 %, 17 % and 17 %. In the example, an engineer changed these shares, because G2 usually supplies more than G1.

### The result with the latest values

| Object | Property | Old | New | Calculation |
|---|---|---|---|---|
| HÄLLAN_G1 | p (MW) | −492.812 | **−508.2** | 1540 × 0.33 × −1 |
| HÄLLAN_G2 | p (MW) | −687.31 | **−693.0** | 1540 × 0.45 × −1 |
| HÄLLAN_G3 | p (MW) | −172.161 | **−169.4** | 1540 × 0.11 × −1 |
| HÄLLAN_G4 | p (MW) | −172.161 | **−169.4** | 1540 × 0.11 × −1 |
| Wind machines 1 to 12 | p (MW) | not in Svedala | **−1.2** each | 28.8 × 0.041667 × −1 |
| Wind machines 13 to 20 | p (MW) | not in Svedala | **−1.8** each | 28.8 × 0.0625 × −1 |
| FT61_T3_LAST | p (MW) | 131.191 | **120.0** | 120000 × 0.001 |
| FT61_T3_LAST | q (Mvar) | 12.1726 | **11.1342** | 120000 × 0.000092785 |
| FT41_T1_LAST | p (MW) | 112.449 | **107.0** | Sum of two series: 107 − 0 |
| FT44_T1_LAST | p (MW) | 74.9657 | 74.9657 | The forecast is missing. The old value stays |
| RUTHUVUD_G1 | in service | true | **false** | 0 = not available |
| FT61_FL10-S | open | false | **true** | 0 = not closed, thus open |

Svedala contains no wind machines. We added 20 invented machines to its equipment and its operating data. The names and the old values of all other objects are from the demo data.

The preview also shows sums. The plant HÄLLAN changes from −1524.4 MW to −1540 MW. But RUTHUVUD_G1 supplied 455 MW and is now out of service. An import does not correct this difference. A power flow or a [rule](../design/web-interface-validation.md) must find it.

### Sums from more than one provider

The load FT41_T1_LAST needs two series from two providers. These rules apply to each sum:

- **An import reads one group.** It asks all providers of the group `forecast` and adds their values. A measurement of the same load is in the group `measured`, thus the import cannot add it.
- **If a provider does not answer, nothing changes.** The import stops and names the provider. It never writes half of a sum.
- **If one part has no value, the old value of this load stays.** All other objects get their new values. A zero is a value, but a gap is not. Thus a solar series must contain the zeros of the night.
- **The number of parts must agree.** If a colleague connects a second load forecast with this load, there are three rows, but they tell 2 parts. The old value stays, and the report tells the reason.
- **The same series cannot count two times** for one property. Such a double row is an error, and the old value also stays. A series is the same if its name, its provider and its group are equal.

When you connect a second series with a property, the page asks if you want a sum. After your answer, it sets the number of parts in all rows.

### Three selections of values

| Selection | The question that it answers | Example |
|---|---|---|
| **Latest** | What do we know now about this hour? | The usual case |
| **Transaction time** | What did the provider know at a certain moment? | Repeat the study of yesterday morning with the values of that time |
| **Valid time** | What are the values of a different period? | A scenario for a day in the future, with the values of last Tuesday |

You can combine the last two: "the values for last Tuesday, as the provider knew them on Monday at 12:00".

We assume that the valid time selects a source period, and that the scenario keeps its own time. The details contain the [values for each selection](#values-for-each-selection).

The valid time also applies to outages and switches. If you want the loads of Tuesday but the outages of the plan, make two groups and two imports.

## What the mapping covers

A page with the name "Time series" answers four questions. The numbers are the result of the example mapping in the grid Svedala, without the invented wind machines.

**1. Is something incorrect?** This list is at the top, because such rows give no value or an incorrect value. Examples are a target without an object, an incorrect number of parts, or shares with a sum of 95 %.

**2. How much has no series?** The page shows one group, for example `forecast`. An object has a series only if its target has no error and is in the mapping of the same authority.

| Type and property | With a series | Without | Power without a series |
|---|---|---|---|
| Synchronous machine, active power | 4 of 39 | 35 | 8,347 of 9,872 MW |
| Load, active power | 3 of 73 | 70 | 7,924 of 8,243 MW |
| Load, reactive power | 1 of 73 | 72 | 2,333 of 2,345 Mvar |
| Synchronous machine, in service | 1 of 39 | 38 | – |
| Breaker, open | 1 of 439 | 438 | – |

**3. Where are the gaps?** You open a row and group it, for example by region:

| Region | Machines with a series | Power without a series | What it probably means |
|---|---|---|---|
| ZON_EXTERN | 4 of 5 | 258 MW, only JAURAS_G1 | One machine is forgotten |
| ZON_NORR | 0 of 14 | 3,641 MW | The plans of a complete region are missing |
| ZON_MITT | 0 of 11 | 2,933 MW | The same |
| Three other regions | 0 of 9 | 1,515 MW | The same |

**4. Which one is next?** The list of the objects without a series starts with the largest value. "Connect" opens the form of a target with the object and the property.

A **similar** object has the same type as an object with a series, and a value for the same property. Thus the program needs no list of CIM types. Other types with this property are visible only on request. For example, 12 other types also have the property "in service".

The values come from one scenario time. A machine that is out of service has 0 MW at this time. Thus the page does not hide such objects, but it has a filter for them.

The page of an object also gets a section "Values from series". For HÄLLAN_G1, it shows the series, the share of 33 %, and the sum of all shares of this series.

A later step adds a mark with a reason for objects that intentionally have no series. Without it, the list never becomes empty, and a new machine disappears in it.

## Edit the mapping

**With the master data.** You add a machine and its series, and you save them together. Other users see the two at the same time. A project for a future grid also contains the two. The merge and the history also include them.

With a login, a user needs a permission that names the profile `TSM`. The usual permission `*` is not sufficient, because a mapping can show secret values. See [Permissions](#permissions).

**With a table.** You export the targets as a CSV file, change them in a spreadsheet, and import the file again. Today, this function changes only objects that exist. We extend it [for all data](#tables-for-all-data).

**With a file.** Export and import in CIMXML also operate. An import of a full model replaces the complete mapping of an authority, with **all** its providers. Thus use a table for the series of one provider.

## Decisions of the project owner

| Topic | Decision of 2026-12-27 |
|---|---|
| Mapping | From the name of a series to an identifier (mRID) and a property |
| Form of the mapping | Data of an own profile (RDFS). Users edit it together with the master data |
| Instances | Each provider can have an instance of this profile. See [one mapping for each authority](#one-mapping-for-each-authority) |
| Views | Users see what the mapping covers, and which similar objects have no series |
| Import and export | No separate CSV format. The functions for all data must be sufficient |
| Examples of real series | Not available at the moment. Until then, the [defaults](#defaults-until-there-are-examples) of the agent apply |
| Providers | TimescaleDB is the first one. Others use the same interface later |
| Selection | Latest, transaction time and valid time. A provider tells what it supports |
| Areas | One series can have many targets, with a factor for each target |
| Values that a person changed | The service does not look for them. An import replaces the values of all mapped properties |
| Rules | The average for a power, the last value for a switch |
| Missing values | The old value stays, and the preview reports it |
| Solar series at night | They typically return zeros. Thus a missing value is a real gap |
| Record | The commit contains the run of the forecast that the import used |
| Start | First a button with a preview, later a schedule |

## Words in this study

These words are not in the [glossary](../glossary.md). See the [questions](#questions).

| Word | Meaning |
|---|---|
| Series | A sequence of values with one name |
| Provider | A small program that reads series from one database |
| Group | A name for series that one import reads together, for example `forecast` |
| Run | All values that a source supplies together, for example the forecast of 18:00 |
| Covered period | The period for which a run tells the values. It can have no end |
| Step | The distance between two values, for example 15 minutes. A run that contains only changes has no step |
| Issue time | The time at which the source made the run |
| Transaction time | The time at which the database received a run |
| Valid time | The time for which a value applies |
| Target | The connection of one series with one property of one object |
| Part | One of the series that the service adds for one property |

## Values for each selection

These are the values of the same example with each selection. All times are local times:

| Series | Latest | Transaction time: Thursday 12:00 | Valid time: Tuesday 01:00 to 02:00 | The two together: Tuesday 01:00 to 02:00, as known on Monday 12:00 |
|---|---|---|---|---|
| `PLAN.HAELLAN.P` | 1540 | no value, the plan came at 14:32 | 1400 | no value, the plan came at 14:32 |
| `WIND.NORTH.P` | 28.8 | 36 | 48 | 60 |
| `LF.FT61.T3.P` | 120000 | 126000 | 128000 | 132000 |
| `LF.FT41.T1.P` | 107 | no value | 100 | no value |
| `PV.FT41.T1.P` | 0 | 0 | 0 | 0 |
| `LF.FT44.T1.P` | no value | no value | no value | no value |
| `AVAIL.RUTHUVUD.G1` | 0 | 1, the outage was planned for later | 1 | 1 |
| `PLAN.FT61.FL10.CLOSED` | 0 | 0 | 1 | 1 |
| → HÄLLAN_G1, p | −508.2 | −492.812, the old value | −462.0 | −492.812, the old value |
| → Wind machines 1 to 12, p | −1.2 | −1.5 | −2.0 | −2.5 |
| → Wind machines 13 to 20, p | −1.8 | −2.25 | −3.0 | −3.75 |
| → FT61_T3_LAST, p | 120 | 126 | 128 | 132 |
| → FT41_T1_LAST, p | 107 | 112.449, the old value | 100 | 112.449, the old value |

These values give the averages in this table. Each cell contains the four values from 01:00 to 01:45. Each run covers one local day:

| Series | Latest | Transaction time: Thursday 12:00 | Valid time: Tuesday | The two together |
|---|---|---|---|---|
| `PLAN.HAELLAN.P` | 1500, 1520, 1560, 1580 | – | 1380, 1390, 1410, 1420 | – |
| `WIND.NORTH.P` | 30, 29.2, 28.4, 27.6 | 37, 36.4, 35.6, 35 | 50, 48, 47, 47 | 62, 61, 59, 58 |
| `LF.FT61.T3.P` | 122000, 121000, 119000, 118000 | 128000, 127000, 125000, 124000 | 130000, 129000, 127000, 126000 | 134000, 133000, 131000, 130000 |
| `LF.FT41.T1.P` | 109, 108, 106, 105 | – | 102, 101, 99, 98 | – |
| `PV.FT41.T1.P` | 0, 0, 0, 0 | 0, 0, 0, 0 | 0, 0, 0, 0 | 0, 0, 0, 0 |

The two series that contain only changes have these runs. Each run covers the time from its issue time, without an end. A run is in the database two minutes after its issue time:

| Series | Issue time | Content |
|---|---|---|
| `AVAIL.RUTHUVUD.G1` | Sunday 10:00 | Available since Sunday 10:00 |
| `AVAIL.RUTHUVUD.G1` | Thursday 10:00 | Available since Thursday 10:00, outage on Friday from 04:00 to 10:00 |
| `AVAIL.RUTHUVUD.G1` | Thursday 14:00 | Available since Thursday 14:00, outage on Friday from 00:00 to 06:00 |
| `PLAN.FT61.FL10.CLOSED` | Sunday 10:00 | Closed since Sunday 10:00 |
| `PLAN.FT61.FL10.CLOSED` | Thursday 10:00 | Closed since Thursday 10:00, open on Friday from 00:00 to 06:00 |

## Details of the mapping

### The profile

The product supplies a small profile with the keyword `TSM`. Its address is `https://arne-bdt.github.io/cimnemom/time-series-mapping#`. The service itself needs no list of CIM classes, and administrators still supply the schemas of the grid. We found no standard for the complete task. The profile uses `IdentifiedObject` of CIM and the class `PropertyReference`, which the network code profiles also use for a reference to a property.

| Class | Properties |
|---|---|
| `TimeSeriesProvider` | Name in the configuration of the service, group |
| `TimeSeries` | Exact name of the series, provider, minimum coverage, maximum age |
| `NumberTarget` | Series, object, property, profile, rule, share, unit, factor, parts |
| `BooleanTarget` | Series, object, property, profile, conversion |

These are the solar series and its target as RDF. The other rows have the same structure:

```turtle
<urn:uuid:a83e6a5b-75d1-542e-bcdf-b8f883579270> a tsm:TimeSeries ;
    cim:IdentifiedObject.name "PV.FT41.T1.P" ;
    tsm:TimeSeries.TimeSeriesProvider <urn:uuid:fe5bc158-4fa0-56e5-a8c6-94a9f118948c> .
<urn:uuid:c6d62a8b-649c-58a2-92c9-7c790305ba23> a tsm:NumberTarget ;
    tsm:TimeSeriesTarget.TimeSeries <urn:uuid:a83e6a5b-75d1-542e-bcdf-b8f883579270> ;
    tsm:TimeSeriesTarget.IdentifiedObject <urn:uuid:e338a5e5-a3ef-4e0a-a789-43d41bb76658> ;
    tsm:TimeSeriesTarget.PropertyReference cim:EnergyConsumer.p ;
    tsm:TimeSeriesTarget.profile "SSH" ;
    tsm:NumberTarget.rule tsm:TimeSeriesRule.mean ;
    tsm:NumberTarget.share 1 ; tsm:NumberTarget.unit "MW" ; tsm:NumberTarget.factor -1 ; tsm:NumberTarget.parts 2 .
```

- **Property.** The value is the identifier of the property in its schema. Thus a query can find its type and unit. The form needs a new input that offers only the numbers and booleans of the selected object.
- **Profile.** Some properties occur in more than one profile. With CGMES 3.0 and the network code profiles, these are 48 properties, for example `AvailabilitySchedule.priority`.
- **Unit.** The factor of a target is correct only for the unit of this target. If the values have a different unit, the import does not use them. Otherwise, a change from kW to MW would make the load of FT61_T3_LAST 1000 times too small. Values without a unit have the unit `1`. The unit is not at the series, because a [merge](#two-changes-of-the-mapping-at-the-same-time) could then separate it from the factor.
- **Minimum coverage.** The smallest part of the time slot for which an [average](#average-or-last-value) needs values. The default is 100 %.
- **Maximum age.** The largest permitted [age of the newest run](#checks). Without it, each age is permitted. It must be larger than the usual distance between two runs plus their delay. For a plan that arrives each day, 24 hours is too small.
- **CIM versions.** The namespace of `IdentifiedObject` must agree with the grid. The draft loads with the namespaces of CGMES 3.0 and of CIM 18. The service rejects it with the namespace of CGMES 2.4.15, because this version needs a different header. Thus grids in CGMES 2.4.15 need an additional step.

### One mapping for each authority

You asked for an instance of the profile for each provider. In our proposal, each provider is an **object** in the mapping, and all its series refer to it. Each authority of a grid has one mapping with all its providers. The web interface can show each provider separately.

We tested the alternative, a separate model for each provider:

| Structure | Result of the test |
|---|---|
| Two models with the same authority | The second model replaces the first one without a message, because the [name of the graph](../design/model-exchange.md#names-of-graphs) contains only the profile and the authority |
| An authority for each provider, with a link to the grid | After a new version of the equipment, a request for all authorities fails. A request for the grid does not contain the mapping |
| An authority for each provider, without a link | A request for the authority of the grid does not contain the mapping |
| A copy of the profile for each provider, with its own keyword | This operates. But each new provider needs an administrator, and all pages and rules must know all keywords |
| **One model for each authority, with providers as objects** | This operates without a change of the service, also after a new version of the equipment |

The mapping has **no scenario time and no link to the equipment**. Thus it applies to all times, and a new version of the equipment does not affect it. Its header has the same form as the headers of the grid.

The service must enforce this. In a test, a mapping with a start time hid the mapping without a time, and no message told it. Thus the service rejects a mapping with a time, a period or a link, at each import and update. The present function for the first data of a profile copies the time of the grid and adds a link. Step 3 must change this for the mapping.

**A mapping changes only the data of its own authority.** The import rejects a target if the entry of the object is in the data of a different authority. It never adds values from the mappings of two authorities. Thus no value can count two times, and nobody can connect series with the objects of a different authority.

The rule set reads the mappings of all authorities together, and it cannot find the authority of an object. If a foreign target names the same property, the rule set reports an incorrect number of parts at the two targets. As a rule for merges, it then stops the merge. This is correct, because the foreign target is always an error.

A scenario contains a copy of the mapping of its authorities. A test showed that this operates today, because the mapping is usual working data. The copy also respects the [permissions of its creator](../design/login.md#permissions-for-scenarios). After that, a correction in the master data does not reach a scenario that exists.

If the creator cannot read the mapping, the scenario contains no mapping, also for other users. "Import values" then stops and names the authority without a mapping. A person with the [necessary rights](#permissions) can export the mapping from the master data and import it into the scenario.

### Tables for all data

The web interface exports the objects of one type as a [CSV file](../design/web-interface-editing.md#csv-files) and imports it again. This operates for each profile, but only for objects that exist. We propose these additions for all types, and not only for the mapping:

| Need | Today | Proposal |
|---|---|---|
| Add objects | Error | A row with an empty identifier is a new object, and the page makes the identifier. If more than one authority has this profile, the page asks for one. An unknown identifier stays an error |
| First objects of a type | No export, and each column is an error | The columns come from the schema. The page supplies an empty file with all columns. A file contains one type, thus the targets for numbers and for booleans need two files |
| Delete objects | Not possible | The column `Action` contains `delete`. A missing row never deletes an object |
| German spreadsheet | Error for `0,5` | The user selects the decimal comma for the export and the import. The separator is then a semicolon. A number with a point is an error, because `1.500` has two meanings |
| Read the file | Only identifiers | The export adds the names in additional columns. The import ignores them |
| Links in new rows | Only identifiers | A name is permitted if exactly one object has it. In Svedala, "HÄLLAN_G1" is the name of four objects |
| Properties, for example of a target | Only the complete address | The short name is permitted, for example `EnergyConsumer.p`, if the schemas contain it one time |
| More than 5,000 objects | Error, and the export is not complete | Step 1 measures larger tables and increases the limit. Above the limit, use CIMXML |
| Preview | Only the number of objects | New, changed, deleted and equal objects, and the number of deleted values |
| The same file again | No effect | A warning, because its new rows would make the objects a second time |

### Two changes of the mapping at the same time

A conflict of a merge is about [one property of one object](../design/versions.md#three-way-merge). We tested these cases with the merge of the service. The data was in memory, and not in PostgreSQL:

| Branch A | Branch B | Result of the merge |
|---|---|---|
| Gives a series a new name | Gives it a different new name | **Conflict** |
| Gives a series a new name | Deletes it and makes a new one | **Conflict** |
| Connects a target with a different series | Connects it with a third series | **Conflict** |
| Changes the share | Changes the factor | Both changes apply |
| Adds a target | Adds the same target with the same series | Both exist. **The value would count two times** |
| Adds a target | Adds the same target with a different series | Both exist. **The service would add the two series** |
| Changes unit and factor of the targets from kW to MW | Adds a target of the same series, for kW | Both apply. **One of the two factors is incorrect** |

Thus the merge alone is not sufficient. Two protections find the last three cases:

1. **Each import examines the rules** for the parts, the units and double series. It does this always, also after a SPARQL update. If a rule fails, the old value stays, and the report tells the reason. Nobody can switch this off.
2. **The product supplies a rule set with the profile.** It shows the problem earlier, for example on the page of a [project](../design/projects.md#rules-for-the-future-grids). It stops a merge only if an administrator [requires it for merges](../design/validation.md).

We tested this rule set as "required for merges". It stopped the last three cases of the table. It also stopped a merge after which a sum had too many parts or too few, or shares above 100 %. It permitted the correct sum of two providers.

The merge code needs no change. If one branch changes the share and the other one the factor, the result is usually correct, because the two have different meanings. The preview of the import shows the new value.

A branch can also delete a load while the other branch connects it with a series. A test with an earlier draft of the profile merged the two changes without a conflict. For two projects, the service showed a conflict before the first merge. After it, the service showed nothing if the load was still in the SSH. Thus the import must search for the object in the equipment, and not only in all data.

### Exports and calculations

Four functions treat the mapping as usual grid data, and this is not correct. The tests showed:

- A full export and the archive of a scenario contain the mapping. Thus the names of the series would go to partners.
- PowSyBl reads the mapping. The mapping changes only two lines of metadata in the network, but each change of the mapping makes a new network. If the mapping has a different form of the header than the grid, the calculation fails.
- A permission with `*` includes the change of the mapping. See [Permissions](#permissions).
- ["Copy an object"](../design/web-interface-editing.md#copy-of-an-object-with-its-parts) also copies the targets. After a copy of HÄLLAN_G1, the shares of its series have a sum of 133 %.

A setting such as `nmm.internal-profiles=TSM` changes this. An **internal profile** is in an export only if the user selects it, and the page tells which profiles it leaves out. Calculation modules do not get it. A copy of an object leaves it out, and the page tells this. The setting contains only keywords, thus the code stays free of names of profiles. The [backup](../design/operation.md#backup) copies the complete database and does not depend on this setting.

### Average or last value

Each target of a number must contain a rule. The service has no hidden default, because an incorrect rule changes the result without an error.

- `mean` is the average over the time slot. Each value counts for the time that it has in the slot. In a series that contains only changes, a value applies until the next change. The service writes an average only if the values fill the necessary part of the slot.
- `last` is the value that applies at the scenario time of the model. This is not the end of the time slot.

A measurement for each second often loses some values. With one lost value, the coverage of an hour is 99.97 %. For such a series, an engineer sets a smaller coverage, for example 95 %. The preview tells the coverage of each average below 100 %.

The web interface suggests `mean` for active and reactive power. It suggests nothing for a different type, and nothing for a limit. It finds the limits in the schema, as subclasses of `OperationalLimit`. Thus a person must select the rule. A boolean property always uses the last value.

**Why limits are dangerous:** a line has a limit of 1000 A until 01:30, and 600 A after that. The average is 800 A, and it hides an overload in the second half of the hour. In CGMES 3.0, the limits are in SSH, and `ActivePowerLimit.value` even has the type of a power. A position of a tap changer also must not become 7.5. The service rejects `mean` for an integer. But CGMES uses the type Float for the position, thus the service cannot find this error.

If the profile has no time resolution, there is no time slot. Then `mean` also uses the value at the scenario time, and the preview tells it. The [request](#interface-of-a-provider) then contains the rule `LAST`. In the example, an administrator must first set the resolution of SSH:

```json
{"timeZone": "Europe/Brussels", "profiles": {"SSH": "hourly"}}
```

The demo data does not contain this setting. Without it, HÄLLAN gets 1560 MW and not 1540 MW, FT61_T3_LAST gets 119 MW and not 120 MW, and the wind area gets 28.4 MW.

### Switches and other boolean properties

The value 0 is false, and 1 is true. The target has no share and no factor. Its conversion is `same` or `not`, and `not` exchanges the two values. Many control systems use 1 for "closed", but CIM asks if a switch is open. Only one target is possible for each group. All other values are errors in the preview, and the old value stays. Some control systems use the numbers 0 to 3 for a position. Their provider must change them to 0 and 1.

### Checks

After an error, the old value of the property stays, and the report tells the reason. The column "Rule set" shows which errors a user can see before an import:

| Check | Rule set | Import |
|---|---|---|
| Each target has one series, one object, one property and one profile | yes | yes |
| An authority has only one mapping. It has [no time and no link](#one-mapping-for-each-authority) | – | yes |
| The name of a provider occurs only one time for each group of an authority | – | yes |
| The name of a series occurs only one time for each provider | yes | yes |
| The number of targets of a property in a group agrees with their parts. They have the same rule and different series | yes | yes |
| The object exists in the equipment. The grid can be older than the mapping | warning | yes |
| The sum of the shares of a series is not more than 100 % for each property | yes | yes |
| This sum is not less than 100 % | warning | report |
| All targets of a series have the same unit | yes | – |
| The profile and the property exist in the schemas of the dataset. The profile is an input, and not a result such as SV | – | yes |
| The profile does not have the time resolution `global`. One value for all times cannot contain 24 different hours | – | yes |
| The property has the correct type for its target. The class of the object can have it. A load has no `RotatingMachine.p` | – | yes |
| The configuration of the provider [permits the series](#permissions) for this authority | – | yes |
| The object has an entry in the SSH of this time, in the data of the [same authority](#one-mapping-for-each-authority) | – | yes |
| The unit of the values is equal to the unit of the target | – | yes |
| The newest run is not older than the maximum age | – | yes |

The rule set does not know which profile contains a fact. Thus it searches for the name of the object, because the SSH contains no names. It cannot examine the authority or the entry in the SSH. The page with the [problems](#what-the-mapping-covers) examines these two points.

The import makes no entry in the SSH, because an entry needs more values than the mapping supplies. If the entry exists but the property is missing, the import adds the property. The preview then shows an empty old value.

A sum of 95 % for the shares of an area shows that 5 % of the power is missing. This is only a warning, because it can be intentional. A sum above 100 % is an error, because a part of the power counts two times. Then all targets of this series and property keep their old values. Rounded shares can differ from 100 % by 0.05 %.

The maximum age finds a forecast system that stopped. The age ends at the transaction time, or at the start of the slot if this is earlier. Without a slot, the scenario time replaces its start. The age starts at the issue time of the newest run of the series, also if this run does not cover the slot.

### Signs of properties that you possibly map

| Property | Sign or meaning in CGMES 3.0 |
|---|---|
| `RotatingMachine.p`, `PowerElectronicsConnection.p` | Generation is **negative** |
| `EnergyConsumer.p` | A load is positive |
| `EquivalentInjection.p` | Positive flows out of the node |
| `ControlArea.netInterchange` | Positive flows **into** the area. But [the documents disagree](../review.md#questions) (Q10) |
| `Switch.open` | true = open |
| `TapChanger.step`, `ShuntCompensator.sections` | A position. Do not use the average |
| `CurrentLimit.value` and the other limits | Zero or positive. Do not use the average |

A synchronous machine has no property `SynchronousMachine.activePower`. It uses `RotatingMachine.p`.

## Details of an import

### Sequence

1. The user selects one group, the authorities, the times of the scenario and the values. "Latest" is the transaction time of this moment. The page suggests all authorities for which the user has the [necessary rights](#permissions).
2. The service reads the mapping of each selected authority and asks all its providers of this group. If an authority has no mapping, or the configuration does not contain a provider, the import stops.
3. After **all** answers are complete, the service calculates the sums separately for each authority. If an answer is not complete, the import stops without a commit and names the provider.
4. The service writes the new values into a [temporary branch](../design/versions.md#temporary-branches), as one commit for all times.
5. The page shows the report and the changes. "Save" merges the branch, and "Discard" deletes it.

After the save, the voltages and flows (SV) of these times do not agree with their inputs. They leave the [context](../design/contexts.md#resolution-of-a-context) until the next power flow. This function exists.

The import has no protection for values that a person changed before. The preview shows the old value, thus the user can see what the import replaces. If somebody saves a change *during* the preview, the merge shows the usual conflict.

### Report

- The number of new, equal and missing values, and the reason for each missing value
- Each property that is a sum of more than one series, with its parts
- For each property, the sum before and after, and the ten largest changes
- For each series, the oldest and the newest issue time, the smallest coverage, and the sum of the shares
- The targets that got no value because of a failed [check](#checks), for example an incorrect number of parts

The page for changes does not show [more than 8 MB](../design/web-interface-editing.md). Thus a large import needs this report.

The message of the commit contains the transaction time, the source period, and the oldest and the newest issue time. It does not name a provider or a series, because each reader of the data can read the message.

The service stores the full report for the commit, with the mapping and the providers with their versions. Only a person who can read the mapping and the changed data can read the report.

The values themselves are also in the commit, and they are the exact record. Thus a scenario stays the same, also if the provider deletes old runs. A new request with the same transaction time can give [different values](#time-of-arrival).

### Which run applies?

**For each time, the newest run that covers this time applies.** This is the same for the two kinds of series. Outside its covered period, a run has no effect:

| Case | Runs | Result |
|---|---|---|
| Daily plan after a weekly plan | The weekly plan contains an outage on Wednesday. After it, a plan for Tuesday arrives | The outage on Wednesday stays, because the plan for Tuesday does not cover it |
| Moved outage | Both plans cover all times from Thursday. The new one contains a later outage | Only the later outage. The old one disappears |
| Cancelled outage | The new plan covers the same time and contains no outage | No outage |
| Correction of a measured switch | The correction covers only the time from 01:00 to 02:00 | The changes before and after this time stay |
| Changed step or unit | Old runs have 60 minutes and kW, new runs have 15 minutes and MW | Each run keeps its own step and unit |

Inside its covered period, a run must be complete. Thus a run that contains only changes must start with the state at the start of the period. If it does not, the value is missing until the first change. The provider does not look into an older run, and the preview reports the gap.

### Valid time and local days

The user selects the first day of the source period. The service moves all times by complete days in the time zone of the dataset. Thus 08:00 in the scenario reads 08:00 of the source day, also if a change to summer time is between them. A provider gets only times in UTC, and it does not know the time of the scenario.

The service moves the start of each time slot and then calculates the end:

- A slot of one hour or less keeps its length.
- A daily slot ends one local day after its new start. Thus it has 23, 24 or 25 hours.

| Time change | Example in Brussels | Source |
|---|---|---|
| The hour occurs two times in the scenario | 30 October 2022, 02:00, source seven days before | The two hours read the same source hour |
| The hour occurs two times on the source day | 6 November 2022, 02:00, source 30 October | The first of the two hours, thus 00:00 UTC |
| The hour does not exist on the source day | 3 April 2022, 02:00, source 27 March | No value |

Without a time zone in the [settings of the dataset](../design/scenarios.md#interface-for-time-resolutions), the service calculates in UTC. The morning peak then moves by one hour after a time change. If the user selects a different day, the preview warns about this.

### Permissions

A person who can change a mapping can connect a secret series with a load, and then read its values in the preview. Thus two protections are necessary:

- **An explicit permission.** To change a mapping, a person needs a [permission](../design/login.md#permissions) that names the profile `TSM`. A permission with `*` includes the reading of an [internal profile](#exports-and-calculations), but not its change. Today, `*` also includes the change. A modeler who edits the master data and the mapping needs a permission for the two.
- **Permitted series.** The configuration of a provider tells for each authority the name patterns of the series that its mapping can use, for example `LF.*`. Without an entry, an authority can use no series. Only the operator changes this configuration.

Without a [login](../design/login.md#login-with-openid-connect), each user has all rights. Then only the configuration of the provider protects the series.

| Function | Necessary right |
|---|---|
| Read or export a mapping, and see what it covers | A permission that includes the profile `TSM`. For this, `*` is sufficient |
| Change a mapping | The explicit permission. In a protected branch, also "Approve" |
| Search for series | The explicit permission. The service returns only names that the configuration permits for this authority |
| Import values | "Edit" for the profiles that the import changes, and the right to read the mapping |
| Read the report of an import | The right to read the mapping and all changed data |

A person who cannot read a mapping does not see its series and gets no report. This agrees with the requirement for [secret profiles](../requirements/login.md). A test showed that permissions with the name `TSM` operate today for reading, for changes and for new scenarios. Each person who can read the operating data can also read the imported values.

## Interface of a provider

A provider is a small program with HTTP, as a [calculation module](../design/power-flow.md#interface-of-a-module) is. It knows nothing about CIM, identifiers or scenarios. It only reads, and only the NMM service can connect to it.

| Request | Function |
|---|---|
| `GET /description` | Title, version, and what it supports |
| `GET /series?text=HAELLAN&after=NAME&limit=100` | Names and titles of series, with the unit and the step of the newest run |
| `POST /values` | Values for many series and time slots |

```json
{"title": "Plans and forecasts", "version": "1.0", "transactionTime": true, "oldestTime": "2022-01-01T00:00:00Z"}
```

If `transactionTime` is false, the provider supplies only its latest values, and the page does not offer this selection. `oldestTime` is the oldest time for which it has values. A different source period is always possible after this time, because the service moves the times.

This request is the last column of the table [Values for each selection](#values-for-each-selection), with one unknown series:

```json
{"slots": [{"start": "2022-06-13T23:00:00Z", "end": "2022-06-14T00:00:00Z", "at": "2022-06-13T23:30:00Z",
            "transactionTime": "2022-06-13T10:00:00Z"}],
 "series": [{"name": "LF.FT61.T3.P", "rule": "MEAN"},
            {"name": "PLAN.HAELLAN.P", "rule": "MEAN"},
            {"name": "AVAIL.RUTHUVUD.G1", "rule": "LAST"},
            {"name": "LF.OLD", "rule": "MEAN"}]}
```

Each slot has its own transaction time. The page first offers one moment for all slots. A selection such as "one day before, at 12:00 local time" can follow without a change of this interface.

If a profile has no time resolution, there is no time slot. The service then sends the rule `LAST`, and each slot contains only `at` and `transactionTime`. Profiles with different time resolutions get separate requests.

The answer has exactly one line for each entry in `series`, with the index of the entry. A line contains one value for each slot, in the sequence of the request. The last line shows that the answer is complete:

```json
{"index": 0, "values": [{"value": 132000, "unit": "kW", "coverage": 1, "oldestIssue": "2022-06-13T06:00:00Z", "newestIssue": "2022-06-13T06:00:00Z", "lastIssue": "2022-06-13T06:00:00Z"}]}
{"index": 1, "values": [{"state": "NO_VALUE"}]}
{"index": 2, "values": [{"value": 1, "unit": "1", "oldestIssue": "2022-06-12T08:00:00Z", "newestIssue": "2022-06-12T08:00:00Z", "lastIssue": "2022-06-12T08:00:00Z"}]}
{"index": 3, "state": "UNKNOWN_SERIES"}
{"complete": true, "lines": 4}
```

- `oldestIssue` and `newestIssue` describe the runs that supplied the value. `lastIssue` is the newest run of the series at the transaction time, for the check of the maximum age.
- `UNKNOWN_SERIES` applies to a complete line. `NO_VALUE` applies to one slot. `NOT_POSSIBLE` tells that the rule gives no correct value, for example with two units in one slot.
- For `MEAN`, the provider returns the average of the known part and its `coverage`. The service compares it with the minimum coverage of the series. For a complete slot, `coverage` must be exactly 1. Thus a provider must not add seconds with rounding errors.
- A request contains a maximum of 1,000,000 values (series × slots). The service divides a larger import. A provider rejects a larger request with the status 413.
- A provider has five minutes for an answer. The operator can change this time in the service.
- After an error, a timeout or an answer without its last line, the complete import stops without a commit.

The rule `MEAN` agrees with `mean` of the mapping, and `LAST` with `last`. The provider calculates the average, because a measurement for each second is too much data for a transfer. Thus each provider must implement the two rules. One common test with constant data must pass for each provider. It contains these cases:

- The four selections of the example, an unknown series, and an answer that stops
- Daily plan after a weekly plan, moved outage, cancelled outage, and correction
- Changed step and changed unit, also inside one slot
- An empty value in the newest run. It is a missing value, and the provider does not use the older run
- A slot that starts between two steps, and a slot that is shorter than a step. There is no interpolation
- An average of a series that contains only changes
- A complete slot with changes at times in milliseconds. The coverage is exactly 1
- A request without a time slot, thus only with `at`
- A measurement with a lost value, and one with inexact times

## TimescaleDB as the first provider

This section is for the person who installs the database.

### Tables

```sql
CREATE TABLE series (
  id integer GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  name text NOT NULL UNIQUE,
  title text);
CREATE TABLE run (
  series_id integer NOT NULL REFERENCES series,
  issued timestamptz NOT NULL,                       -- issue time
  recorded timestamptz NOT NULL DEFAULT now(),       -- transaction time
  covers_from timestamptz NOT NULL,                  -- start of the covered period
  covers_to timestamptz NOT NULL,                    -- its end. Infinity: no end
  step interval CHECK (step > '0' AND date_trunc('day', step) = '0'),  -- empty: only changes
  unit text NOT NULL,
  CHECK (issued <= recorded AND covers_from < covers_to),
  PRIMARY KEY (series_id, issued) INCLUDE (recorded, covers_from, covers_to, step, unit));
CREATE TABLE run_value (
  series_id integer NOT NULL,
  issued timestamptz NOT NULL,
  start timestamptz NOT NULL,                        -- valid time
  value double precision,
  PRIMARY KEY (series_id, issued, start),
  FOREIGN KEY (series_id, issued) REFERENCES run);
```

- **Covered period.** Its end has no default. The program that fills the table must write `infinity` intentionally. A forgotten end would cancel [later outages](#which-run-applies) without a message.
- **Step.** Its length is constant. The table rejects days and months, because a local day can have 23 or 25 hours. A series with one value for each local day has runs that contain only changes.
- **Measurements.** A measured change is a run that starts at its time and has no end. Measurements with a step arrive in groups, for example one run for each hour.
- **Corrections.** Rows are only added, and never changed. A correction is a new run with its own issue time. It covers only the time that it corrects.
- **Issue time.** A series has only one run for each issue time. A run cannot arrive before its issue time, and the table rejects it. The queries need this rule for their speed.

The tables are usual tables of PostgreSQL, and not hypertables. A hypertable divides its data into parts by time, and a query looks into each part. In our test, this was [approximately 3 to 14 times slower](#what-we-measured).

### Time of arrival

The transaction time uses the column `recorded`, and not `issued`. A forecast of 06:00 that arrives at 09:00 was not known at 08:00.

`now()` is the start of a database transaction, and not its end. An import during a long load does not see the new rows. But a later request with the same transaction time sees them. A test showed this. Thus the program that fills the database must first prepare its data, and then add each run in one short transaction. Then the difference is rare, but it can still occur.

If a database with other tables exists, its operator makes three views with these columns. Without a time of arrival, the provider does not support the transaction time. The provider gets a database user that can only read these views.

### Queries

The provider writes the slots of a request into the temporary table `slot` with the columns `nr`, `begins`, `ends`, `at` and `known`. The last one is the transaction time. `$1` contains the names of the series.

The last value:

```sql
SELECT nr, name, value, unit, issued
FROM slot CROSS JOIN series
CROSS JOIN LATERAL (
  SELECT issued, step, unit FROM run
  WHERE series_id = series.id AND issued <= known AND recorded <= known
    AND covers_from <= at AND covers_to > at
  ORDER BY issued DESC LIMIT 1) AS applies
CROSS JOIN LATERAL (
  SELECT start, value FROM run_value
  WHERE series_id = series.id AND issued = applies.issued AND start <= at
  ORDER BY start DESC LIMIT 1) AS newest
WHERE name = ANY ($1) AND start + coalesce(step, 'infinity') > at;
```

The condition `issued <= known` changes no result, because no run arrives before its issue time. But without it, the search reads all runs after the transaction time.

The average:

```sql
SELECT nr, name, sum(value * seconds) / sum(seconds) AS mean,
       sum(seconds) / extract(epoch FROM ends - begins) AS coverage,
       array_agg(DISTINCT unit) AS units, min(issued) AS oldest, max(issued) AS newest
FROM slot CROSS JOIN series
CROSS JOIN LATERAL (               -- the runs, each with the parts of the slot for which it applies
  SELECT issued, step, unit,
         tstzmultirange(tstzrange(greatest(covers_from, begins), least(covers_to, ends)))
         - coalesce(range_agg(tstzrange(covers_from, covers_to)) OVER newer, '{}') AS parts
  FROM run
  WHERE series_id = series.id AND issued <= known AND recorded <= known
    AND covers_from < ends AND covers_to > begins
    AND issued >= coalesce((       -- older runs than this one cannot apply
      SELECT issued FROM run
      WHERE series_id = series.id AND issued <= known AND recorded <= known
        AND covers_from <= begins AND covers_to >= ends
      ORDER BY issued DESC LIMIT 1), '-infinity')
  WINDOW newer AS (ORDER BY issued DESC ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING)) AS applies
CROSS JOIN LATERAL unnest(parts) AS part
CROSS JOIN LATERAL (               -- the values, each with its time in this part
  SELECT value, extract(epoch FROM
           least(upper(part), start + step, lead(start) OVER (ORDER BY start)) - greatest(lower(part), start)) AS seconds
  FROM run_value
  WHERE series_id = series.id AND issued = applies.issued AND start < upper(part)
    AND start >= coalesce((
      SELECT max(start) FROM run_value
      WHERE series_id = series.id AND issued = applies.issued AND start <= lower(part)), lower(part))) AS v
WHERE name = ANY ($1) AND value IS NOT NULL AND seconds > 0
GROUP BY nr, name, begins, ends;
```

A value ends after its step, at the next value, or at the end of its part, whichever is first. Thus one query is sufficient for the two kinds of series. More than one entry in `units` gives the state `NOT_POSSIBLE`.

The query adds the seconds as exact numbers (`numeric`). With `double precision`, the coverage of a complete slot is often a little below 1. The default coverage then rejects a correct average.

The newest run of each series, for `lastIssue`:

```sql
SELECT nr, name, (SELECT max(issued) FROM run
                  WHERE series_id = series.id AND issued <= known AND recorded <= known) AS last_issue
FROM slot CROSS JOIN series
WHERE name = ANY ($1);
```

The provider switches the just-in-time compiler of PostgreSQL off for its connection, with `SET jit = off`. For a small request, the compiler needs [more time than the query](#what-we-measured).

### Edition and license

TimescaleDB [2.32.3](https://github.com/timescale/timescaledb/releases/tag/2.32.3) operates with PostgreSQL 18, the version that cimnemom uses. The tables and the queries need no function of TimescaleDB, thus the [Apache edition](https://www.tigerdata.com/docs/about/latest/timescaledb-editions) and a usual PostgreSQL are sufficient. The [license](https://github.com/timescale/timescaledb/blob/main/tsl/LICENSE-TIMESCALE) of the Community edition has limits for a company that offers the database as a service. We did not examine it in detail.

## What we measured

We executed the example in a temporary container with TimescaleDB 2.32.3 (Apache edition) and PostgreSQL 18.

| Test | Result |
|---|---|
| All values in the table [Values for each selection](#values-for-each-selection), with the factors of the powers | As in this study |
| All cases in the table [Which run applies?](#which-run-applies) | As in the table |
| An hourly value of 100 for 30 minutes, then a new run with the quarters 200 and 300 | 175 |
| An hourly series with the values 0 to 47, for a day from 23:30 to 23:30 | 35.0. A usual average of the 24 values gives 35.5, an error |
| A slot with an empty value, and a slot that continues after the last value | Coverage of 75 % and 50 % |
| A measurement for each second with one lost value, and one with inexact times | Coverage of 99.97 % and 99.3 % |
| 200 complete slots with changes at times in milliseconds | Coverage of exactly 1. With `double precision`, 65 were below 1 |
| One value for each local day, on a day with 25 hours | Correct in the last hour |
| 900 random combinations of a series and a slot, compared with a simple calculation for each minute | No difference |
| The time changes in the table [Valid time and local days](#valid-time-and-local-days), calculated with Python | As in the table |

For the speed of the last value, 2000 series that contain only changes had 700 runs each, one for each 15 minutes. All data was in memory. We repeated the tests of the averages in a usual PostgreSQL 18 without the just-in-time compiler:

| Query for 2000 series | 1 slot | 24 slots |
|---|---|---|
| Newest values | 0.02 s | 0.6 s |
| Transaction time one week earlier | **0.02 s** | 0.3 s |
| The same without the condition `issued <= known` | 0.13 s to 0.2 s | – |
| Valid time six or seven days earlier, latest run | 0.15 s | 3.3 s |
| Newest values as averages | 0.08 s | 2.5 s to 3.2 s |
| The same with the just-in-time compiler, the default of PostgreSQL | 0.5 s to 0.7 s | 3.4 s to 3.6 s |
| Newest values from a hypertable with 8 parts | 0.08 s | 1.6 s to 2.0 s |
| Values from a hypertable with 44 parts | 0.28 s | – |

The structure before this one needed 1.3 s for the transaction time one week earlier.

We also tested one year of such runs. The transaction time one year earlier is as quick as the newest values. But a valid time one year earlier needs approximately 6 ms for each series and slot, because the search reads all newer runs.

For the forecasts, we used 10,000 series with 96 values and three runs each, thus 2.88 million rows:

| Query for 10,000 series | Time |
|---|---|
| Averages for 24 hours, newest run | 4.7 s to 6.1 s |
| Averages for 96 quarters of an hour, thus 960,000 values | 15 s to 16 s |

Other programs used the computer at the same time. Thus the times are not exact.

We tested the mapping with a draft of the profile and the code of the NMM service, with the data in memory:

| Test | Result |
|---|---|
| Schema, import, queries, export in CIMXML, and the copy into a scenario | No change of the service is necessary |
| The example with 31 targets in Svedala, examined with the rule set | No errors and no warnings. Two notes about the sum of load and solar power |
| The objects of these 31 targets, examined with a query | All are in the equipment and in the SSH of Svedala, with a value for the property |
| The overview "How much has no series?" for 30 copies of Svedala with 47,460 loads, machines and switches | 3.0 s |
| The lists of gaps and of problems for the same data | 0.5 s at most for each list |

**We did not test these points:**

- No code of cimnemom calculated the example. The conversion of the boolean values was done by hand.
- The commit of 960,000 changed values in 96 graphs. This can be the slowest part, and we must measure it before step 6.
- A real database with its own tables. If its tables are hypertables, the views can be slow.
- The checks that only the import does, because no import exists.
- The coverage with more than one group or authority, and without targets that have errors.
- The mapping in PostgreSQL, in the browser and with Sparlectra. The program code of Sparlectra shows that it would load the mapping as equipment.

## Steps

Each step is a release of its own. Steps 1 to 5 need no database and no examples of real series.

| Step | Content | After it, the user can | Necessary requirements |
|---|---|---|---|
| 1 | Tables with new rows, an empty file for the first objects, deletions, decimal comma, names and a complete preview | Exchange each type of data with a spreadsheet | A new revision of `req~ui-csv~1` |
| 2 | Setting for internal profiles | Keep internal data out of exports, calculations and copies of objects | Internal profiles in exports, in modules, in copies of objects, and with the permission `*` |
| 3 | The profile and its rule set, the first mapping of an authority, selection of a property, readable names in "Your changes" | Edit, exchange and examine a mapping | Supplied profile. One mapping for each authority, without a time and a link. Input for a property. Correct sums |
| 4 | Section on the page and in the form of an object. Today, each form makes its own commit in a [temporary branch](../design/web-interface-editing.md#temporary-branch-for-changes) | See the series of a machine, and change them with it in one commit | Series of an object. One commit for the two |
| 5 | Page with problems, coverage and gaps | Find forgotten objects | Problems of a mapping. Coverage. Similar objects without a series |
| 6 | Interface of a provider, provider for TimescaleDB, common test, permitted series | Search for a series by its name | Interface and its test. Permitted series. Search |
| 7 | Import of the latest values, with all checks, preview and report | Import values into the times of a scenario | Import of a group. Average and last value. Gaps. Complete answers. Report and its permission |
| 8 | Transaction time and valid time | Repeat an old study, or use the values of a different day | The two selections. Time changes |
| 9 | "Connect an area", with shares from the rated power | Connect 20 machines in one step | Suggested shares |
| 10 | Missing times from a template, in one commit | Make all hours of tomorrow | New times of a scenario |

These parts can follow later, in a sequence that depends on the need:

- A schedule in the service, and more providers
- The mark for objects that intentionally have no series, and a list of the series that nothing uses
- The profile for grids in CGMES 2.4.15

These parts are not in this concept:

- The import of data into TimescaleDB
- Results that go back to the database
- Estimates for missing values, and the estimate of the state from measurements

## Defaults until there are examples

Examples of real series are not available at the moment. Thus these defaults apply. Each of them can change later without a new structure of the mapping:

| Topic | Default |
|---|---|
| Valid time | It selects a source period. The group `forecast` reads the last forecast for this period, and `measured` reads measurements |
| Covered period of a run | A run with a step covers the time of its values. A run with only changes has no end, unless the source tells it |
| Missing part of a measured hour | Nothing can be missing. An engineer can permit less for each series |
| A wind machine is out of service | Nobody gets its share. Thus the area supplies less than the forecast |
| New hours | First, the import changes the hours that exist. Until step 10, a user can copy one hour to a [different time](../design/contexts.md#copy-to-a-different-time) |
| Study of a week | All days use the same transaction time |
| Database with its own tables | Its operator makes three [views](#time-of-arrival) |
| Headers of time series in the master data | None. The mapping replaces them |

## Questions

Two questions still need the project owner. Step 1 and step 2 do not wait for them.

| Question | Default |
|---|---|
| **1. Is one mapping for each authority sufficient, with each provider as an object in it?** Or does a provider need its own file, or its own permissions? ([Q36](../review.md#questions)) | One mapping for each authority |
| **2. Are the words of this study, the keyword `TSM` and the [address of the profile](#the-profile) correct for you?** After the first release, a change is difficult ([Q37](../review.md#questions)) | The glossary stays unchanged, and we do not publish the profile |

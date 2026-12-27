# Concept: Values from Time Series

Date: 2026-12-27

This study describes how values from a time series database can enter a scenario. An agent wrote it. It is not a specification, and nothing of it exists in the code.

The project owner decided the main points. The table [Decisions of the project owner](#decisions-of-the-project-owner) contains them. All other points are proposals. [ADR 31](../adr/0031-read-time-series-through-providers.md) contains the choice of the interfaces, and it waits for the project owner.

## The idea and the example

You do not need knowledge about databases for this section. **Please correct each line that is different in your work.**

### The idea

A different system keeps plans and forecasts as time series. Each series has a name, for example `PLAN.HAELLAN.P`. A table, the **mapping**, tells which object and which property gets the values of a series.

1. You open a scenario and select "Import values".
2. You select a mapping, for example `forecast` or `measured`.
3. You select which values you want: the latest ones, the ones that were known at an earlier moment, or the ones of a different day.
4. The preview shows the old and the new value of each property.
5. You save. The new values replace the old values. The history keeps the old version.
6. You make your own changes **after** the import. The next import replaces them again.

If a series has no value for a time, the old value stays, and the preview tells you.

### The series

The scenario is the demo grid Svedala on Friday, 17 June 2022, at 01:30 in Brussels. The operating data (SSH) applies to one hour, thus to the time from 01:00 to 02:00. All series and their values are invented.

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

One line of the mapping connects one series with one property of one object. The new value is the value of the series × share × factor.

- The **share** tells which part of the series the object gets.
- The **factor** changes the sign or the unit.

| Series | Object | Property | Rule | Share | Factor | Why |
|---|---|---|---|---|---|---|
| `PLAN.HAELLAN.P` | HÄLLAN_G1 | `RotatingMachine.p` | average | 33 % | −1 | In CIM, generation is negative |
| `PLAN.HAELLAN.P` | HÄLLAN_G2 | `RotatingMachine.p` | average | 45 % | −1 | The same |
| `PLAN.HAELLAN.P` | HÄLLAN_G3 and G4 | `RotatingMachine.p` | average | 11 % each | −1 | The same |
| `WIND.NORTH.P` | Wind machines 1 to 12, 3.0 MW each | `PowerElectronicsConnection.p` | average | 4.1667 % each | −1 | 3.0 of 72 MW in the area |
| `WIND.NORTH.P` | Wind machines 13 to 20, 4.5 MW each | `PowerElectronicsConnection.p` | average | 6.25 % each | −1 | 4.5 of 72 MW in the area |
| `LF.FT61.T3.P` | FT61_T3_LAST | `EnergyConsumer.p` | average | 100 % | 0.001 | From kW to MW |
| `LF.FT61.T3.P` | FT61_T3_LAST | `EnergyConsumer.q` | average | 100 % | 0.000092785 | The reactive power follows the active power |
| `LF.FT41.T1.P` | FT41_T1_LAST | `EnergyConsumer.p` | average | 100 % | 1 | – |
| `PV.FT41.T1.P` | FT41_T1_LAST | `EnergyConsumer.p` | average | 100 % | −1 | The load is the consumption minus the solar power |
| `LF.FT44.T1.P` | FT44_T1_LAST | `EnergyConsumer.p` | average | 100 % | 1 | – |
| `AVAIL.RUTHUVUD.G1` | RUTHUVUD_G1 | `Equipment.inService` | last value | – | 1 | – |
| `PLAN.FT61.FL10.CLOSED` | FT61_FL10-S | `Switch.open` | last value | – | NOT | The series tells "closed", and CIM needs "open" |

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

Svedala contains no wind machines. We added 20 invented machines to the example. The names and the old values of all other objects are from the demo data.

**A zero is a value, but a gap is not.** If a part of a sum is missing, the old value also stays. Thus a solar series must contain the zeros of the night.

The preview also shows sums. The plant HÄLLAN changes from −1524.4 MW to −1540 MW. But RUTHUVUD_G1 supplied 455 MW and is now out of service. An import does not correct this difference. A power flow or a [rule](../design/web-interface-validation.md) must find it.

### Three selections of values

| Selection | The question that it answers | Example |
|---|---|---|
| **Latest** | What do we know now about this hour? | The usual case |
| **Transaction time** | What did the provider know at a certain moment? | Repeat the study of yesterday morning with the values of that time |
| **Valid time** | What are the values of a different period? | A scenario for a day in the future, with the values of last Tuesday |

You can combine the last two: "the values for last Tuesday, as the provider knew them on Monday at 12:00".

> **Assumption, please correct it:** "Valid time" is our reading of the words of the project owner. We assume that it selects a source period, and that the scenario keeps its own time.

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

The [values for each quarter of an hour](#inputs-of-the-example) are in the details.

The valid time also applies to outages and switches. If you want the loads of Tuesday but the outages of the plan, make two mappings and two imports.

## Decisions of the project owner

| Topic | Decision of 2026-12-27 |
|---|---|
| Mapping | From the name of a series to an identifier (mRID) and a property |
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
| Run | All values that a source supplies together, for example the forecast of 18:00 |
| Covered period | The period for which a run tells the values. It can have no end |
| Step | The distance between two values, for example 15 minutes. A run that contains only changes has no step |
| Issue time | The time at which the source made the run |
| Transaction time | The time at which the database received a run |
| Valid time | The time for which a value applies |
| Target | One property of one object in one profile |

## Inputs of the example

These values give the averages in the table [Three selections of values](#three-selections-of-values). Each cell contains the four values from 01:00 to 01:45. Each run covers one local day:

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

### The file

A mapping has a name, for example `forecast`. It is a CSV file, as the [external names](../design/external-names.md) are. A file always replaces the complete mapping. The minus signs and the decimal points are the usual ones of a computer:

```csv
Identifier,Profile,Property,Provider,Series,Rule,Share,Factor,Unit,Coverage,MaxAge
4e0971d4-db4c-441d-a9f2-c88d4c04f60b,SSH,RotatingMachine.p,PLANS,PLAN.HAELLAN.P,MEAN,0.33,-1,MW,,PT30H
5584a48f-9ca2-4727-a32d-19a2147d2a0a,SSH,RotatingMachine.p,PLANS,PLAN.HAELLAN.P,MEAN,0.45,-1,MW,,PT30H
2a35657f-a1a8-45dc-911e-e71535b35d87,SSH,RotatingMachine.p,PLANS,PLAN.HAELLAN.P,MEAN,0.11,-1,MW,,PT30H
a768e8a2-14b3-45a0-919c-86156a1c66c2,SSH,RotatingMachine.p,PLANS,PLAN.HAELLAN.P,MEAN,0.11,-1,MW,,PT30H
51207649-0b17-483c-ae62-7204a6e9cc94,SSH,EnergyConsumer.p,PLANS,LF.FT61.T3.P,MEAN,1,0.001,kW,,
51207649-0b17-483c-ae62-7204a6e9cc94,SSH,EnergyConsumer.q,PLANS,LF.FT61.T3.P,MEAN,1,0.000092785,kW,,
e338a5e5-a3ef-4e0a-a789-43d41bb76658,SSH,EnergyConsumer.p,PLANS,LF.FT41.T1.P,MEAN,1,1,MW,,
e338a5e5-a3ef-4e0a-a789-43d41bb76658,SSH,EnergyConsumer.p,PLANS,PV.FT41.T1.P,MEAN,1,-1,MW,,
c9f0d51f-bde8-44fa-9b5c-4d719fb19447,SSH,EnergyConsumer.p,PLANS,LF.FT44.T1.P,MEAN,1,1,MW,,
1c29fef9-c40a-40e6-904f-7c24624068c7,SSH,Equipment.inService,PLANS,AVAIL.RUTHUVUD.G1,LAST,,1,1,,
fb539da8-8434-4dd8-8e97-64fc10b65ec5,SSH,Switch.open,PLANS,PLAN.FT61.FL10.CLOSED,LAST,,NOT,1,,
```

The 20 lines of the wind area are missing here, because their objects do not exist in Svedala.

- **Profile.** One property name can occur in two profiles. For example, `Equipment.inService` is in SSH and in the profile "Steady State Instruction" of the network codes. Their complete names are different.
- **Provider.** Each line names its provider. Thus the load can come from one database and the solar power from a different one.
- **Unit.** The factor is correct only for this unit. If the values have a different unit, the import does not use them. Otherwise, a change from kW to MW would make the load of FT61_T3_LAST 1000 times too small.
- **Coverage.** The smallest part of the time slot for which an [average](#average-or-last-value) needs values. The default is 1, thus 100 %.
- **MaxAge.** The largest permitted [age of the newest run](#checks). Without it, each age is permitted. It must be larger than the usual distance between two runs plus their delay. For a plan that arrives each day, 24 hours is too small.
- **More lines for one target.** The service adds their values. They must have the same rule and different series. For a switch or another boolean property, only one line is possible.
- **More lines for one series.** These are the targets of an area or of a plant. The page shows the sum of the shares for each series and property. For the wind area, it is 100 %. A sum of 95 % shows that 5 % of the power is missing.

### Average or last value

Each line must contain a rule. The service has no hidden default, because an incorrect rule changes the result without an error.

- `MEAN` is the average over the time slot. Each value counts for the time that it has in the slot. In a series that contains only changes, a value applies until the next change. The service writes an average only if the values fill the necessary part of the slot.
- `LAST` is the value that applies at the scenario time of the model. This is not the end of the time slot.

A measurement for each second often loses some values. With one lost value, the coverage of an hour is 99.97 %. For such a series, an engineer sets a smaller coverage, for example 95 %. The preview tells the coverage of each average below 100 %.

The web interface suggests `MEAN` for active and reactive power, and `LAST` for a boolean property. It suggests nothing for a different type, and nothing for a limit. It finds the limits in the schema, as subclasses of `OperationalLimit`. Thus a person must select the rule.

**Why limits are dangerous:** a line has a limit of 1000 A until 01:30, and 600 A after that. The average is 800 A, and it hides an overload in the second half of the hour. In CGMES 3.0, the limits are in SSH, and `ActivePowerLimit.value` even has the type of a power. A position of a tap changer also must not become 7.5. The service rejects `MEAN` for a boolean and for an integer. But CGMES uses the type Float for the position, thus the service cannot find this error.

If the profile has no time resolution, there is no time slot. Then `MEAN` also uses the value at the scenario time, and the preview tells it. The [request](#interface-of-a-provider) then contains the rule `LAST`. In the example, an administrator must first set the resolution of SSH:

```json
{"timeZone": "Europe/Brussels", "profiles": {"SSH": "hourly"}}
```

The demo data does not contain this setting. Without it, HÄLLAN gets 1560 MW and not 1540 MW, FT61_T3_LAST gets 119 MW and not 120 MW, and the wind area gets 28.4 MW.

### Switches and other boolean properties

The value 0 is false, and 1 is true. The share is empty, and the factor must be `1` or `NOT`. `NOT` exchanges the two values, because many control systems use 1 for "closed". All other values are errors in the preview, and the old value stays. Some control systems use the numbers 0 to 3 for a position. Their provider must change them to 0 and 1.

### Checks

After an error in the file, the service rejects the complete file and tells the line. After an error in the import, the old value of the target stays, and the report tells the reason.

| Check | File | Import |
|---|---|---|
| The profile and the property exist in the schemas of the dataset. The profile is an input, and not a result such as SV | yes | yes |
| The profile does not have the time resolution `global`. One value for all times cannot contain 24 different hours | yes | yes |
| The property is a number or a boolean. The rule, the share and the factor agree with it | yes | yes |
| The class of the object can have the property. A load has no `RotatingMachine.p` | yes | yes |
| The configuration of the provider [permits the series](#permissions) for this authority | yes | yes |
| The object exists in the selected data. The grid can be older than the mapping | – | yes |
| The object has an entry in the SSH of this time. The import makes no entry, because an entry needs more values than the mapping supplies | – | yes |
| This entry is in the data of the [same authority](#where-the-mapping-is) as the mapping | if the object exists | yes |
| The unit of the values is equal to the unit in the line | – | yes |
| The newest run is not older than `MaxAge` | – | yes |

The import repeats the checks of the file, because a SPARQL update can change the graph without a file.

`MaxAge` finds a forecast system that stopped. The age ends at the transaction time, or at the start of the slot if this is earlier. Without a slot, the scenario time replaces its start. The age starts at the issue time of the newest run of the series, also if this run does not cover the slot.

If the entry exists but the property is missing, the import adds the property. The preview then shows an empty old value.

### Where the mapping is

Each authority has its own graph for a mapping, for example `cgmes:timeseries:forecast:svedala.sd_CGMES`. Thus a mapping has versions and branches. It contains lines of all providers, because the service must add all parts of a sum in one import.

**A mapping changes only the data of its own authority.** The service rejects a line if the entry of the object is in the data of a different authority. It never adds values from the graphs of two authorities. Thus no value can count two times, and nobody can connect series with the objects of a different authority.

The subject of a statement is the target. All lines of the target are texts with the same predicate, and a text contains all other columns:

```turtle
<cgmes:target:e338a5e5-a3ef-4e0a-a789-43d41bb76658:SSH:EnergyConsumer.p> <cgmes:line>
    "PLANS,LF.FT41.T1.P,MEAN,1,1,MW,," , "PLANS,PV.FT41.T1.P,MEAN,1,-1,MW,," .
```

**Two changes of one target are always a conflict.** The [key of a conflict](../design/versions.md#three-way-merge) is the graph, the subject and the predicate. Here, this key is exactly the target, because a target has no other statements. For example, the series `LF.OLD` gets a new name:

| | Deleted | Added |
|---|---|---|
| Branch A | the text with `LF.OLD` | the text with `LF.NEW` |
| Branch B | the text with `LF.OLD` | the text with `LF.VENDOR2` |

The two sides changed the same key in different ways, thus the merge reports a conflict. Two other structures fail:

- If the series is a part of the subject, the two new lines have different keys. The merge then contains the two lines, and the load gets twice its value.
- If each line is an object with its own properties, one branch can change the share and the other one the factor. The merge reports no conflict.

We tested these three structures with the merge code of the store. In our structure, two different additional lines are also a conflict. The same change on the two sides is not a conflict. Changes of different targets are also not a conflict, thus the sum of the shares can become incorrect after a merge. The report of each import shows this sum.

A new scenario must contain a copy of the mappings that its [creator can read](#permissions), because the import operates in the scenario. **The service does not do this today.** It [copies](../design/scenarios.md#copy-of-the-data) only the working data, the schemas, the rules, the time resolutions and the register. Thus step 1 must also change the design and the code of this copy. After that, a correction of a mapping in the master data does not reach a scenario that exists.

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

1. The user selects one mapping, its authorities, the times of the scenario and the values. "Latest" is the transaction time of this moment. The page suggests all authorities for which the user has the [necessary rights](#permissions).
2. The service reads the graph of each selected authority and asks all providers in it.
3. After **all** answers are complete, the service calculates the sums separately for each authority. If an answer is not complete, the import stops without a commit.
4. The service writes the new values into a [temporary branch](../design/versions.md#temporary-branches), as one commit for all times.
5. The page shows the report and the changes. "Save" merges the branch, and "Discard" deletes it.

After the save, the voltages and flows (SV) of these times do not agree with their inputs. They leave the [context](../design/contexts.md#resolution-of-a-context) until the next power flow. This function exists.

The import has no protection for values that a person changed before. The preview shows the old value, thus the user can see what the import replaces. If somebody saves a change *during* the preview, the merge shows the usual conflict.

### Report

- The number of new, equal and missing values, and the reason for each missing value
- Each property that is a sum of more than one series, with its parts
- For each property, the sum before and after, and the ten largest changes
- For each series, the oldest and the newest issue time, the smallest coverage, and the sum of the shares
- The mapping lines that have no object, a different unit or an object of a different authority

The page for changes does not show [more than 8 MB](../design/web-interface-editing.md). Thus a large import needs this report.

The message of the commit contains the transaction time, the source period, and the oldest and the newest issue time. It does not name the mapping or a series, because each reader of the data can read the message.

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

- **An explicit permission.** To change a mapping, a person needs a permission that names it, for example `timeseries:forecast` in the position of the profile. A permission with `*` includes the reading of the mappings, but not their change. Thus with a login, nobody can change a mapping after an upgrade, before an administrator permits it.
- **Permitted series.** The configuration of a provider tells for each authority the name patterns of the series that its mappings can use, for example `LF.*`. Without an entry, an authority can use no series. Only the operator changes this configuration.

Without a [login](../design/login.md#login-with-openid-connect), each user has all rights. Then only the configuration of the provider protects the series.

| Function | Necessary right |
|---|---|
| Read or download a mapping | A permission that includes the mapping. For this, `*` is sufficient |
| Change a mapping | The explicit permission. In a protected branch, also "Approve" |
| Search for series | The explicit permission. The service returns only names that the configuration permits for this authority |
| Import values | "Edit" for the profiles that the import changes, and the right to read the mapping |
| Read the report of an import | The right to read the mapping and all changed data |

The names of series are data of the mapping. Thus a person who cannot read a mapping does not see it in the selection, and gets no report. This agrees with the requirement for [secret profiles](../requirements/login.md).

A [new scenario](../design/login.md#permissions-for-scenarios) contains only the mappings that its creator can read. The permissions of the source also apply there. Step 1 must change the design of the [permissions](../design/login.md#permissions), because `*` means all there. Each person who can read the operating data can also read the imported values.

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

This request is the last column of the table [Three selections of values](#three-selections-of-values), with one unknown series:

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

- `oldestIssue` and `newestIssue` describe the runs that supplied the value. `lastIssue` is the newest run of the series at the transaction time, for the check of `MaxAge`.
- `UNKNOWN_SERIES` applies to a complete line. `NO_VALUE` applies to one slot. `NOT_POSSIBLE` tells that the rule gives no correct value, for example with two units in one slot.
- For `MEAN`, the provider returns the average of the known part and its `coverage`. The service compares it with the necessary coverage of the mapping line. For a complete slot, `coverage` must be exactly 1. Thus a provider must not add seconds with rounding errors.
- A request contains a maximum of 1,000,000 values (series × slots). The service divides a larger import. A provider rejects a larger request with the status 413.
- A provider has five minutes for an answer. The operator can change this time in the service.
- After an error, a timeout or an answer without its last line, the complete import stops without a commit.

The provider calculates the average, because a measurement for each second is too much data for a transfer. Thus each provider must implement the two rules. One common test with constant data must pass for each provider. It contains these cases:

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
| All values in the table of the three selections, with the factors of the powers | As in this study |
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

**We did not test these points:**

- No code of cimnemom calculated the example. The conversion of the boolean values was done by hand.
- The commit of 960,000 changed values in 96 graphs. This can be the slowest part, and we must measure it first.
- A real database with its own tables. If its tables are hypertables, the views can be slow.

## Steps

| Step | Content | After it, the user can |
|---|---|---|
| 0 | Answers to the questions, and a measurement of the large commit | – |
| 1 | Mapping as a file, its permissions, its copy in a new scenario, provider for TimescaleDB, import with the three selections, preview | Import values into the times of a scenario |
| 2 | Page for the mapping, with the search for series and shares from the rated power | Connect an area without a spreadsheet |
| 3 | Missing times from a template, in one commit | Make all hours of tomorrow |
| 4 | A schedule in the service, and more providers | Get new values without a click |

These parts are not in this concept:

- The import of data into TimescaleDB
- Results that go back to the database
- Estimates for missing values, and the estimate of the state from measurements

## Questions

If there is no answer, the default applies.

| Question | Default |
|---|---|
| **1. Can you send 5 to 10 examples of real series?** We need their name, unit, sign, step and meaning. Does the database exist with its own tables? | The example of this study is correct. An existing database gets three views |
| **2. Is our reading of "valid time" correct?** For last Tuesday, do you want the last forecast or the measured values? | It selects a source period. The user selects the mapping: `forecast` reads the last forecast, and `measured` names other series |
| **3. A wind machine is out of service. Who gets its share?** | Nobody. The shares stay constant. Thus the area supplies less than the forecast |
| **4. Do you need new values for hours that exist, or new hours for tomorrow?** | First the hours that exist. New hours follow in step 3. Today, a user can copy one hour to a [different time](../design/contexts.md) |
| **5. Does the master data need headers of time series?** The mapping can replace them ([Q24](../review.md#questions)) | No headers |
| **6. Can the words of this study become terms of the glossary?** | They are only in this study until you agree |
| **7. Do your plans tell which period they cover?** For example, does a plan for Tuesday tell that it changes nothing on Wednesday? If a plan does not tell its end, the plan for Tuesday cancels an outage on Wednesday. No message tells this | A run with a step covers the time of its values. A run with only changes has no end, unless the source tells it |
| **8. Who can connect series, and which series can each authority use?** | With a login, nobody, until an administrator permits it. The operator writes the name patterns for each authority |
| **9. Which part of an hour can be missing in a measured power?** | Nothing. An engineer can permit less for each line |
| **10. For a study of a week, do you need for each day the forecast of the day before?** | Not in step 1. All slots use the same moment |

# Design: Conversion between CGMES 2.4.15 and 3.0

The requirements are in [conversion.md](../requirements/conversion.md). All rules and assumptions are in [Rules for the Conversion](../../../components/converter/conversion-rules.md). This document explains the program.

The module `src/converter` is a Java library with a command. It does not use Spring, a dataset or the other modules. The import and the export of the NMM service do not use it at this time. This is step C2 of the [concept for the conversion](../studies/frames-and-conversion.md#steps-for-the-converter).

## Rules

### Rules as Data
`dsn~conversion-rules~1`

Status: approved

Each rule has a number, for example `L1`. The code, the messages and the record contain only the number. The [document](../../../components/converter/conversion-rules.md) contains the text of each rule one time.

A test compares the document with the numbers in the code and the version of the rules. It also compares the kinds of entries and the namespace of the identifiers.

If a change of a rule gives a different output, the version of the rules increases. It is a part of the calculated model identifiers.

Covers:
- `req~conversion-rules~1`

Needs: impl, utest

### Table of Classes and Properties
`dsn~conversion-items~1`

Status: approved

The file [items.tsv](../../../components/converter/src/main/resources/io/github/arnebdt/cimnemom/converter/items.tsv) contains each class, property and enumeration value of both versions. It gives the profiles in each version and the rule. It comes from the official RDFS files. A rule without calculations needs only this table.

If a name is not in the table, the converter copies the data and writes an entry `unknown`. If a name exists only in the other version, and no rule converts it, the entry is `lost` or `unsupported`. Thus nothing disappears without an entry.

Covers:
- `req~conversion~2`
- `req~conversion-record~1`

Needs: impl, utest

### Identifiers after a Conversion
`dsn~conversion-identifiers~1`

Status: approved

A UUID stays the same. All other identifiers become a UUID of version 5, and so do those of new objects and models. The [document of the rules](../../../components/converter/conversion-rules.md#calculated-identifiers) contains the calculation. It needs no table, thus each file can convert without the others. The record contains the pairs for the way back.

Covers:
- `req~conversion~2`
- `req~conversion-streams~1`

Needs: impl, utest

### Rules for Equipment
`dsn~conversion-equipment~1`

Status: approved

These classes convert EQ: `EquipmentTo3` and `EquipmentTo2`. To 2.4.15, EQ takes the limits and some other values from an SSH.

Covers:
- `req~conversion~2`
- `req~conversion-limits~1`

Needs: impl, utest

### Rules for the State
`dsn~conversion-state~1`

Status: approved

These classes convert SSH: `StateTo3` and `StateTo2`. To 3.0, SSH takes the limits, the class of each equipment and the terminals from EQ. An SSH without its EQ gives an error.

Covers:
- `req~conversion~2`
- `req~conversion-limits~1`

Needs: impl, utest

### Rules for the Topology
`dsn~conversion-topology~1`

Status: approved

These classes convert TP: `TopologyTo3` and `TopologyTo2`. The rules also report data that gives different results in different programs, for example a closed switch between two topological nodes.

Covers:
- `req~conversion~2`

Needs: impl, utest

### Rules for the Results
`dsn~conversion-results~1`

Status: approved

These classes convert SV: `VariablesTo3` and `VariablesTo2`. Each file with results refers to the objects of the other files. The class `References` finds the objects that the conversion of EQ, TP or the boundary removes or replaces. It uses the same calculations as these conversions, and not their output. Thus SV can convert at the same time as the other files.

To 3.0, each switch gets a result. Its state comes from SSH. To 2.4.15, these results are only in the record if they are different from SSH.

SV without its EQ, TP or SSH gives no error, because the values themselves need no other file. The record then contains a warning.

Covers:
- `req~conversion~2`

Needs: impl, utest

### Rules for the Diagrams
`dsn~conversion-diagrams~1`

Status: approved

The class `Diagrams` converts DL in both directions. A diagram shows objects of the other files. If a rule removes such an object, the class `References` finds the one that takes its place. An example is the topological node for a connectivity node of rule T3. Some rules remove an object because of its values, for example a kind of limit that 2.4.15 does not know. The class also finds these objects. If there is no replacement, the drawing stays without a reference, and the record contains the lost one.

A diagram belongs to no hour. Its header names EQ, and only the TP that its source names. A grid can have more than one diagram. Thus the authority alone does not select the record of a diagram. The model identifier must agree. If it does not, the name of the file and the authority must agree.

Covers:
- `req~conversion~2`

Needs: impl, utest

### Rules for the Geographical Data
`dsn~conversion-locations~1`

Status: approved

The class `Locations` converts GL in both directions. Its references follow the same rules as those of a [diagram](#rules-for-the-diagrams).

An address is the only property of all profiles that contains other elements. The reader keeps these elements as one text. Thus the record contains the complete address, and the way back writes it again.

Covers:
- `req~conversion~2`

Needs: impl, utest

### Rules for the Boundary
`dsn~conversion-boundary~1`

Status: approved

2.4.15 has two boundary files, and 3.0 has one. To 3.0, the topological nodes of the boundary go into the TP of each grid that uses them, always with the same identifier. Thus two grids join at this node. To 2.4.15, a new TPBD contains these nodes. It needs EQBD and the TP of all grids.

Covers:
- `req~conversion~2`

Needs: impl, utest

### Connectivity Nodes as an Option
`dsn~conversion-nodes~1`

Status: approved

| Option | Result in 3.0 |
|---|---|
| `Options.WORKING_DATA` | No new connectivity nodes. One EQ is valid for all hours |
| `Options.EXCHANGE` | One connectivity node for each topological node of a bus-branch grid. Each EQ then belongs to one TP |

The second option also reads files of version 3.0. Thus an export can add the nodes to the working data. The base voltage and the container of a line also come from TP only with the second option. Without it, the record contains a warning.

Covers:
- `req~conversion-nodes~1`

Needs: impl, utest

## Files

### Reading and Writing
`dsn~conversion-streams~1`

Status: approved

The converter reads each file more than one time, because it keeps only a small part of it in the memory. The first time gives a `FileIndex`. It contains only the values that other files need, and hash values of the content. An identifier that is a UUID needs no other memory. An index does not change, and more than one thread can use it. The second time converts one object after the other and writes it immediately. The third time calculates the [way back](#way-back). With a record, one more time finds out if the content changed. SSH can need one more time for the state of the equipment. If an object has more than one element in the file, the record contains a warning (rule I8).

The XML parser does not read external entities or a document type. A text or an attribute that CIMXML does not permit gives an error, thus it cannot disappear. If a file is damaged, the error contains the file and the line.

Covers:
- `req~conversion-streams~1`

Needs: impl, utest

### Files and Their Profiles
`dsn~conversion-files~2`

Status: approved

The class `CgmesConverter` converts one file with its dependencies. The header of a file gives its profile and its version. If they are unknown or do not agree with the data, the converter stops with an error.

| Output | Needs |
|---|---|
| EQ 3.0 | EQ and EQBD. With connectivity nodes, also TP |
| SSH 3.0 | SSH and EQ |
| TP 3.0 | TP, EQ, EQBD and TPBD |
| EQ 2.4.15 | EQ, EQBD and SSH. For the nodes of rule T3, also TP |
| SSH 2.4.15 | SSH and EQ |
| TP 2.4.15 | TP, EQ and EQBD |
| TPBD 2.4.15 | EQBD, and the TP and EQ of all grids |
| SV 3.0 | SV, TP, SSH, EQ and TPBD |
| SV 2.4.15 | SV, SSH, EQ, EQBD, and the TP of all grids |
| DL and GL | The file, EQ, EQBD, TP and TPBD, for the references. To 2.4.15 also SSH, for copies of limits |

Without EQ, SSH and TP give an error. Without the boundary, the record contains a warning (rule H15). SV, DL and GL also give only a warning.

The new identifier of an EQ in version 2.4.15 also depends on its SSH, and with connectivity nodes on its TP. A caller that converts single files must thus put this identifier into `Dependencies.models` for SSH and TP. It comes from the result of the conversion of EQ, or from `CgmesConverter.targetModel`. Without it, the record contains an entry of the kind `missing` (rule H10).

Covers:
- `req~conversion~2`

Needs: impl, utest

### Files that Belong Together
`dsn~conversion-delivery~2`

Status: approved

The class `Delivery` converts all files of a delivery. It finds the dependencies in `Model.DependentOn`. If the header does not name them, it uses the authority and the scenario time. If more than one EQ is then possible, it stops (rule H15). An SV or a TP can belong to more than one grid. If it has no authority, it belongs to all TP files of its time. SV converts after TP and SSH, because its header contains their new identifiers. DL and GL get the EQ, SSH, TP and boundary files of the complete delivery. The class converts the files in parallel, and the result does not depend on the number of threads.

To 2.4.15, the hours of one grid can have different limits. Hours with equal numbers then get one EQ together. Each SSH refers to the EQ of its hour.

Covers:
- `req~conversion-limits~1`
- `req~conversion-streams~1`

Needs: impl, utest

### Header of a Converted Model
`dsn~conversion-header~2`

Status: approved

A converted model gets a new identifier, because its content is different. All references in the header get the same calculation, also if the file is not available. `Model.modelingAuthoritySet` and `Model.version` stay the same.

If the record shows that nobody changed the content and the dependencies, the original header returns. Otherwise the model gets a new identifier. `Model.Supersedes` and `Model.DependentOn` then contain the original identifiers, because the receiver does not know those of the converter.

Covers:
- `req~conversion-way-back~1`

Needs: impl, utest

## Record

### Record of a Conversion
`dsn~conversion-record~1`

Status: approved

Each source file has one record. The file `conversion-record.json` contains `format` with the value `cimnemom conversion record 1`, and the list `records`. One record contains:

| Name | Content |
|---|---|
| `file`, `kind` | The name of the source file and its profile |
| `from`, `to`, `options`, `rules` | The versions of CGMES, the option for nodes, and the version of the rules |
| `source`, `target` | The identifier and the hash value of each model. The source also has the SHA-256 checksum of the file. A TPBD has no target in 3.0 |
| `dependencies` | The other files that the conversion used, with their checksums |
| `header` | The header of the source |
| `entries` | The facts for the user: `rule`, `kind`, `message`, `count` and `items`. An item can contain the object, the property, and the values before and after |
| `identifiers` | Each identifier of the target that is different in the source |
| `restore` | The statements that the way back does not give, or gives differently |

The document of the rules explains the [kinds of entries](../../../components/converter/conversion-rules.md#how-to-read-the-rules). An entry with many equal facts has only a count. The report as text contains the same entries.

Covers:
- `req~conversion-record~1`

Needs: impl, utest

### Way Back
`dsn~conversion-way-back~1`

Status: approved

During a conversion, the converter also calculates the way back for each object, and compares it with the source. The part `restore` of the record contains each difference. Thus a defect in a rule also comes into the record, and does not cause a loss.

On the way back, an original value returns only if the rules give the same value as at the time of the record. If a user changed the value, the changed value stays.

The state of equipment is in more than one object. The class `StateGroups` compares all values of a state together. The record contains each value of such a state, also the equal ones (rule H16).

Rules B5 and G1 are different: for these values, the original always applies.

Covers:
- `req~conversion-way-back~1`

Needs: impl, utest

## Command

### Command for the Conversion
`dsn~conversion-command~2`

Status: approved

```bash
mvn package -pl src/converter
java -jar dist/converter/cimnemom-converter-0.1.0-SNAPSHOT-app.jar convert --to 3.0 --output converted delivery
java -jar dist/converter/cimnemom-converter-0.1.0-SNAPSHOT-app.jar convert --to 2.4.15 --record converted/conversion-record.json --output back converted
```

| Part | Meaning |
|---|---|
| `convert --to VERSION --output DIRECTORY FILE...` | Converts XML files, ZIP files and directories. The output directory must be new or empty |
| `FILE...` | A directory includes its subdirectories |
| `--nodes` | Adds connectivity nodes to a bus-branch grid. Only for version 3.0 |
| `--record FILE` | Uses the record of an earlier conversion. More than one record is possible |
| `report FILE` | Shows a record as text |

The output contains the converted files, `conversion-record.json` and `conversion-report.txt`. The last part of the report has one line for each given file:

| Line | Meaning |
|---|---|
| `Converted` | The output contains the new version of the file. For a TPBD without its own output, the line tells that the TP files contain its content |
| `Copied` | The file already has the target version. The output contains the same bytes. If no file needs a conversion, the command gives an error |
| `Not converted` | The converter has no rules for this file: an unknown profile, dynamic data, a difference model, or a ZIP file in a ZIP file. The file is not in the output |
| `Ignored` | A file of a different type, or a second copy of a file |

The command also shows the last three on the screen. If the conversion stops with an error, the message also names the files without rules. One of them can be the reason.

| Exit code | Meaning |
|:-:|---|
| 0 | All files are converted. The report can contain lost values |
| 1 | An error. There is no output |
| 2 | The arguments are incorrect |
The command also shows the last three on the screen. An error message also names the files without rules, because one of them can be the reason for the error.

The command writes into a hidden directory and changes its name at the end. Thus an output directory is always complete.

Covers:
- `req~conversion-command~2`

Needs: impl, utest

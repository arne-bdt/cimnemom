# Requirements: Conversion between CGMES 2.4.15 and 3.0

The [concept for the conversion](../studies/frames-and-conversion.md#part-2-conversion-between-cgmes-2-4-15-and-3-0) describes the need.

### Conversion in Both Directions
`req~conversion~2`

Status: approved

The converter must convert full models from CGMES 2.4.15 to 3.0, and from 3.0 to 2.4.15. This applies to the profiles EQ, SSH, TP, SV, DL and GL, and to the boundary. A power flow must give the same result before and after the conversion. A conversion in both directions, one after the other, must keep all values that both versions know.

Rationale: Many partners exchange models in CGMES 2.4.15. They also exchange the results, the diagrams and the geographical data.

Covers:
- `feat~conversion~1`

Needs: dsn

### Values of Limits
`req~conversion-limits~1`

Status: approved

The converter must keep the values of the operational limits in both directions, although they are in EQ in 2.4.15 and in SSH in 3.0.

Rationale: Without this function, a conversion of one file loses the limits.

Covers:
- `feat~conversion~1`

Needs: dsn

### Record of a Conversion
`req~conversion-record~1`

Status: approved

Each conversion must give a record of all lost, assumed and changed values. A user must be able to read it, and a program must be able to use it. If the input contains unknown data, the converter must report it. If a loss changes the power flow, the converter must stop with an error.

Rationale: 2.4.15 has no place for some values of 3.0. The user accepts this, but must know the values.

Covers:
- `feat~conversion~1`

Needs: dsn

### Way Back with the Record
`req~conversion-way-back~1`

Status: approved

With the record, the way back must give all original values, identifiers and headers that nobody changed. A changed model must keep its authority and refer to the original models.

Rationale: The receiver compares the model with the files that it sent before.

Covers:
- `feat~conversion~1`

Needs: dsn

### Connectivity Nodes in a Converted Grid
`req~conversion-nodes~1`

Status: approved

The converter must have an option that adds connectivity nodes to files of version 3.0. Without the option, a bus-branch grid must stay without them.

Rationale: The working data needs no nodes, because the EQ then stays valid for all hours. But the partners expect them in 3.0.

Covers:
- `feat~conversion~1`

Needs: dsn

### Document of All Rules
`req~conversion-rules~1`

Status: approved

One document must contain each rule and each assumption of the converter, with its number and its source. A test must fail if a rule is not in the document.

Rationale: The user must be able to examine all assumptions without the code.

Covers:
- `feat~conversion~1`

Needs: dsn

### Conversion as a Command
`req~conversion-command~2`

Status: approved

A user must be able to convert files with a command. The command must not need a server or a database. Its exit code must tell if the result is complete. Its report must name each given file, and tell if the command converted, copied or did not convert it.

Rationale: Scripts can then convert the deliveries that arrive today. No file gets lost without a message.

Covers:
- `feat~conversion~1`

Needs: dsn

### Conversion of Many Files
`req~conversion-streams~1`

Status: approved

The converter must read and write the files as streams, and convert more than one file at the same time. Equal input must always give equal output.

Rationale: One day of a region contains some hundreds of files, and the largest EQ can have 800 MB.

Covers:
- `feat~conversion~1`

Needs: dsn

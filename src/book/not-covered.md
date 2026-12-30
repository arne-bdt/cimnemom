# What this book does not cover

This book explains how to read, question and check a grid model for a power flow. CIM and CGMES can do more. Here is what we left out, and where you find it.

## Parts of CGMES

| Subject | What it is | Where to look |
|---|---|---|
| Short circuit (SC) | More values for the same equipment, for example the zero-sequence resistance of a line | The dictionary `cgmes:schema:SC` is in this book, so you can [ask it](./dictionary). The data of Svedala has no such values. |
| Dynamics (DY) | How machines and controllers behave in the seconds after a fault | [Application profiles for CGMES 3.0](https://github.com/entsoe/CGMES-AP) |
| Operation (OP) | Measurements, and their link to the equipment | The dictionary `cgmes:schema:OP` is in this book, but no data |
| Direct current | Converters and lines for direct current. Their classes are in EQ, and their set points are in SSH. | The dictionaries. Svedala has only alternating current. |
| Drawings and maps (DL, GL) | We only [tell you what they are](./exchange#a-drawing-and-a-map). | The same application profiles |
| Exchange of an area | `cim:ControlArea` and `cim:TieFlow` say how much power an area must import or export. | The dictionary, but read the warning below. |

::: warning The sign of the net interchange
The vocabulary says that a positive `cim:ControlArea.netInterchange` is an import. The ENTSO-E guide for the common grid model says that a positive net position is an export. The Svedala data follows the vocabulary: Svedala exports 623 MW, and the value is −622.5. Agree with your partner before you use this value.
:::

## Around CGMES

- **Processes of the network codes.** Contingencies, remedial actions, schedules and the availability of equipment have their own profiles, the [network code profiles](https://github.com/entsoe/NC-AP). They refer to the objects of EQ by their [identifiers](./identity). We use only the classes for [boundary points](./boundaries).
- **Low voltage and single phases.** CGMES describes grids with three balanced phases. CIM has more classes for distribution grids, in the IEC 61968 series.
- **Markets.** The IEC 62325 series describes them.
- **Older models.** The page about your own grid lists the [differences of CGMES 2.4.15](./own-data#older-models).

## Not a subject of this book at all

- **The mathematics of a power flow.** We only [read its result](./power-flow).
- **A test of your software.** ENTSO-E has a scheme for this, the [conformity assessment](https://www.entsoe.eu/data/cim/cim-conformity-and-interoperability/).
- **The rules that you must obey.** We name some documents, but only the current version of each document counts. Most of them are in the [CGMES library](https://www.entsoe.eu/data/cim/cim-for-grid-models-exchange/) of ENTSO-E.

*Sources: the CGMES 3.0 vocabularies; ENTSO-E CGM Building Process Implementation Guide, version 2.0, on the net position; the linked pages of ENTSO-E.*

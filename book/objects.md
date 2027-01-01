# Objects, classes and associations

Open the door of Hammarvattnet and look around. What is in there?

<cim-example src="hammarvattnet-equipment.rq"></cim-example>

Each row is an **object**: one thing with an identity. The second column shows its **class**, the kind of thing that it is. The class decides what you can say about the object. A breaker can be open. A busbar cannot.

`cim:` in front of a class means that the word comes from CIM. You can read `cim:ConformLoad` as "a load, in the sense of CIM". Conform means that it follows the daily pattern of its region.

## Three things to say about an object

- Its **class**: this is a `cim:Breaker`.
- Its **attributes**: simple values, such as the name "FS50-ST3_L1-S".
- Its **associations**: links to other objects, such as the voltage level that it sits in.

The names of attributes and associations have two parts, with a dot between them. `cim:Switch.open` is the attribute `open` of the class `Switch`. `cim:Equipment.EquipmentContainer` is the association from a piece of equipment to its container.

## Boxes in boxes

Containers give a model its order. The largest box is at the top:

| Level | Class | Here |
|---|---|---|
| Region | `cim:GeographicalRegion` | Svedala |
| Sub-region | `cim:SubGeographicalRegion` | ZON_TYPNÄT_50 |
| Substation | `cim:Substation` | HAMMARVATTNET ST3 |
| Voltage level | `cim:VoltageLevel` | HAMMARVATT_5_ST3 |
| Equipment | `cim:Breaker` and others | FS50-ST3_L1-S |

Is the largest box a country? Not exactly. It stands for the grid of **one operator**, and each operator sends exactly one such box. If several operators share a country, each of them has its own region. Each region needs an identifier of its own, and it is best to give it a name of its own too. The rules of ENTSO-E permit two regions with the same name, but people would mix them up.

The operator usually decides how to divide its region into sub-regions. There are exceptions: a direct-current link to another grid gets its own sub-region. So does each part of a grid that is not synchronous with the rest, because the merging process must tell them apart.

You will not find the top box in the equipment file of Svedala. The sub-regions only point to it. All operators must agree on these regions, so they are in a separate file with [common data](./boundaries).

Look at the result of the query again. One thing from the diagram is missing: the transformer. It connects two voltage levels, so it cannot sit in one of them. It sits directly in the substation. Lines have a similar problem. They connect two substations, so they get a container of their own, a `cim:Line`.

Boxes tell you where a thing *is*. They do not tell you what it is *connected to*. This is a different question, with its [own page](./terminals).

## How many kinds of things are there?

<cim-example src="svedala-classes.rq"></cim-example>

38 classes are enough for the equipment of a whole transmission grid. CIM knows many more, but nobody uses all of them.

The winner is not the breaker and not the line. It is `cim:Terminal`, with 3,536 objects. It must be important, and we have not even mentioned it yet.

::: tip Try it
Change `"HAMMARVATTNET ST3"` in the first query to `"STORFORS AT131"`. How many busbars does it have?
:::

*Sources: IEC 61970-301 for the classes; the descriptions in the CGMES 3.0 vocabularies. For the regions: the CGMES 3.0 rule C:600:EQ:GeographicalRegion:EQ__4; ENTSO-E Quality of CGMES Datasets and Calculations, version 4.1.4; ENTSO-E Boundary and Common Data Exchange Specification, version 1.0.0.*

Next: [Terminals and nodes](./terminals)

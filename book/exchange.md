# From one grid to the whole picture

You know what is in a model. Now we send it to somebody.

A breaker was built in 1998 and will stay for decades. Its position changes on a Tuesday. The voltage next to it is different every second. Nobody wants to send all of that in one file each time. So CGMES cuts a model into **profiles**. A profile is an agreed selection of classes and properties for one purpose.

| Short name | Profile | It answers |
|---|---|---|
| EQ | Core Equipment | What did we build, and how is it connected? |
| SSH | Steady State Hypothesis | What do we assume for this moment? Switch positions, loads, generation. |
| TP | Topology | Which parts are electrically one point? |
| SV | State Variables | What did the calculation find? Voltages and flows. |

Where two grids meet, a small extra model describes the common points. It is the [boundary](./boundaries). Older files use a special profile for it, Equipment Boundary (EQBD). New files use EQ.

There are more profiles: Short Circuit (SC), Operation (OP), Dynamics (DY), and [two for pictures](#a-drawing-and-a-map), Diagram Layout (DL) and Geographical Location (GL).

The equipment stays the same for a long time. For the next hour, you send only a new SSH, TP and SV.

<ProfileSheets />

## A drawing and a map

EQ knows that a breaker is connected to a busbar. It does not know where to draw it. Two profiles add this:

- **DL** is for drawings. A `cim:Diagram` contains diagram objects. Each of them can point to an object of the grid, and its points have an x and a y on the drawing. One breaker can be on many drawings, each time at a different place.
- **GL** is for maps. A `cim:Location` belongs to an object of the grid, and its points are coordinates in the real world. A substation needs one point, and a line can have a long row of them. The location also names its coordinate system.

So DL is about what is easy to read, and GL is about where things are. A power flow needs neither of them, because the length of a line is a value in EQ. The files are optional, and you can exchange them separately. Take care with GL: exact locations of a real grid are often confidential.

The sample data of this book contains no DL and no GL. The drawings on these pages belong to the book, and not to the data.

## A label on each file

A file must say what it is. Its **header** names the profile, the moment that it describes, and the other files that it needs. These are the headers of Svedala:

<cim-example src="svedala-headers.rq"></cim-example>

Two dates, and they do not mean the same thing. The model describes a night in June 2022. The files were written in February 2025. The page about the [model header](./model-header) shows what can go wrong here.

## From individual to common

Each operator sends an **individual grid model** (IGM): its own grid, and only a simple replacement for the neighbours. A coordination centre puts all of them together into the **common grid model** (CGM). For the day ahead, this is a routine with a fixed rhythm:

1. Each operator prepares its forecast. There is one state for each hour, and all of them share one equipment file.
2. The coordination centre collects the models and checks them.
3. It connects them at the borders. The [boundary](./boundaries) says where these points are.
4. It adjusts the exchanges between the grids, so that they fit together.
5. It calculates the flows in the whole grid.
6. It sends back the result: an updated state for each operator, and one common set of voltages and flows.

Then the real work starts: what happens if this line fails?

Svedala has everything for this story. It has the neighbour Belgovia, a boundary between them, and a coordination centre with the name Jotunheim. In the [last third](./boundaries) of the book, we follow a model through these steps.

## What you need to remember

- CIM gives the words, and CGMES says how to use them for an exchange.
- Things are objects with a class, attributes and associations.
- Terminals and nodes say what is connected.
- A model comes in profiles, and each file has a header.

That is enough to ask real questions.

*Sources: IEC 61970-600-1 and 600-2, with the CGMES 3.0 vocabularies for DL and GL. ENTSO-E CGM Building Process Implementation Guide, version 2.0.*

Next: [Everything is a triple](./what-is-rdf)

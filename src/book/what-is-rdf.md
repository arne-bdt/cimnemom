# Everything is a triple

You have already queried a grid. Time to look at what you queried.

CIM data is RDF. RDF stands for Resource Description Framework, and it has exactly one trick: it says everything in sentences of three parts.

| Subject | Predicate | Object |
|---|---|---|
| North 380 kV | is in substation | North |
| North | is a | Substation |
| North | has the name | "North" |

Such a sentence is called a triple. There are no tables, no columns and no nested records. A grid model with ten million facts is a pile of ten million triples.

## Look at one substation

This query asks for each triple that mentions North, on either side.

<cim-example src="triples-of-north.rq"></cim-example>

North itself knows very little: its type and its name. It does not have a list of its voltage levels. The voltage levels point to North, and that is enough. A question can follow an arrow in both directions.

This surprises people who come from object models. In CIM, the "many" side usually holds the reference. So you look for the children of an object in the triples *of the children*.

## Things and values

An object can be one of two things:

- **An IRI**, such as `ex:north`. It is the identifier of a thing. Other triples can say more about it. `ex:` is a prefix, a short form for `http://example.org/grid#`.
- **A literal**, such as `"North"`. It is a value: text, a number, a date or a boolean. The trail ends there.

Triples that share an IRI connect to each other. That makes a graph. Nobody had to design it as a graph. It happens because two sentences talk about the same thing.

## What is CIM, then?

RDF gives you the grammar. CIM, the Common Information Model, gives you the words: `cim:Breaker`, `cim:VoltageLevel.Substation` and a few thousand more. The standard behind it for transmission grids is IEC 61970-301. CGMES (the Common Grid Model Exchange Standard, IEC 61970-600-1 and 61970-600-2) selects the words that grid operators use when they exchange models.

A name with a dot is a property, and the part before the dot is the class that owns it. `cim:Equipment.EquipmentContainer` belongs to `cim:Equipment`, and a breaker inherits it. [Classes and inheritance](./classes) tells you more.

## A query can write triples too

`CONSTRUCT` does not return a table. It returns new triples. Here we make a shortcut from each breaker to its substation:

<cim-example src="new-triples.rq"></cim-example>

The predicate `ex:standsIn` did not exist until a moment ago. We made it up, and RDF did not object. This freedom is useful, and it is also the reason why you need [rules](./validate-the-breakers).

::: tip Try it
Turn the arrow around. Change the first line to `CONSTRUCT { ?substation ex:contains ?equipment }`. Which substation has more breakers?
:::

Next: [Who are you? Identity in CIM](./identity)

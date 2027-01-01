# Everything is a triple

CIM gives us the words. Now we need sentences.

CIM data is RDF. RDF stands for Resource Description Framework, and it has exactly one trick: it says everything in sentences of three parts.

| Subject | Predicate | Object |
|---|---|---|
| the 50 kV level | is in substation | Hammarvattnet |
| Hammarvattnet | is a | Substation |
| Hammarvattnet | has the name | "HAMMARVATTNET ST3" |

Such a sentence is called a triple. There are no tables, no columns and no nested records. The equipment model of Svedala is a pile of 47,725 triples, and nothing else.

## Look at one substation

This query asks for each triple that mentions Hammarvattnet, on either side.

<cim-example src="triples-of-hammarvattnet.rq"></cim-example>

The substation itself knows very little: its class, its name, its identifier and its region. It does not have a list of its voltage levels. The voltage levels point to the substation, and that is enough. A question can follow an arrow in both directions.

This surprises people who come from object models. In CIM, the "many" side usually holds the reference. So you look for the children of an object in the triples *of the children*.

## Things and values

The object of a triple can be one of two things:

- **An IRI**, such as `uuid:090b0ce5-…`. It is the identifier of a thing. Other triples can say more about it.
- **A literal**, such as `"HAMMARVATTNET ST3"`. It is a value: text, a number, a date or a boolean. The trail ends there.

IRIs are long. The table shortens them: `uuid:` stands for `urn:uuid:`, and `cim:` stands for `http://iec.ch/TC57/CIM100#`. Point at a cell to see the full text. A query makes the same abbreviation with `PREFIX`.

Triples that share an IRI connect to each other. That makes a graph. Nobody had to design it as a graph. It happens because two sentences talk about the same thing.

## Folders for triples

A grid model has several files, and we want to know which triple came from which file. RDF has a tool for this: the **named graph**. It is a set of triples with a name, like a folder. In this book, the names always follow the same pattern:

| Graph | Content |
|---|---|
| `cgmes:model:EQ` | The equipment of the grid. `SSH`, `TP` and `SV` have their own graphs. |
| `cgmes:header:EQ` | The header of the equipment file |
| `cgmes:schema:EQ` | The [dictionary](./dictionary) of the equipment profile |

`GRAPH cgmes:model:EQ { … }` in a query means: look into this folder. That is why it is in almost every example. A query that names no graph finds nothing here.

## A query can write triples too

`CONSTRUCT` does not return a table. It returns new triples. Here we make a shortcut from each breaker to its substation:

<cim-example src="new-triples.rq"></cim-example>

The predicate `ex:standsIn` did not exist until a moment ago. We made it up, and RDF did not object. This freedom is useful, and it is also the reason why you will need [rules](./validate-the-breakers).

::: tip Try it
Turn the arrow around. Change the first line to `CONSTRUCT { ?substation ex:contains ?equipment }`. Then change `cim:Breaker` to `cim:Disconnector`. How many disconnectors does Hammarvattnet have?
:::

Next: [Find the breakers](./find-the-breakers)

# One grid, many profiles

You met the profiles in the [introduction](./exchange): EQ is what we built, SSH is what we assume, TP is what is electrically one point, and SV is what the calculation found. Each one has its own graph. These are all graphs of Svedala and its dictionaries, with the number of objects in each:

<cim-example src="list-graphs.rq"></cim-example>

The first part of a name tells what the data is for, and the second part is the profile. `cgmes:model:EQ` is a grid. `cgmes:common:EQ` contains [objects that all grids share](./boundaries#a-model-with-holes), such as the standard voltages. `cgmes:boundary:EQ` is the [border between two grids](./boundaries).

## Join across profiles

How much power does the load in Hammarvattnet use, and at which voltage? The name is in EQ, the load is in SSH, the bus is in TP and the voltage is in SV. No single file can answer.

<cim-example src="join-profiles.rq"></cim-example>

The variables do the work. `?consumer` is in EQ and SSH, `?terminal` is in EQ and TP, and `?b` is in TP and SV. This works because all profiles use the same identifiers.

::: tip Try it
Move the line with `cim:EnergyConsumer.p` from the SSH graph into the braces of the EQ graph. Zero rows. The property is real, but the query looks in the wrong folder. Always check the profile when a query returns nothing.
:::

## Or pour everything into one bowl

If the origin does not matter, `FROM` merges graphs for one query. These are the largest loads of Svedala:

<cim-example src="merge-graphs.rq"></cim-example>

Shorter, and a path can now walk through all profiles. The price: you no longer see which profile said what.

## Folders or one pile?

`GRAPH` and `FROM` look similar, but a path can go further with one than with the other. Think of folders on a desk:

```
GRAPH: look into one folder
┌─ EQ ─┐ ┌─ TP ─┐ ┌─ SV ────┐
│ load │ │ bus  │ │ voltage │
└──────┘ └──────┘ └─────────┘
A path cannot leave its folder.

FROM: put the pages on one pile
┌─ EQ + TP + SV ────────────┐
│ load ──► bus ──► voltage  │
└───────────────────────────┘
A path can walk through all.
```

- **`GRAPH`** opens one folder. Everything inside its braces must be in that folder, also each step of a path. To go on in a different folder, you need a second `GRAPH` and a variable that is in both.
- **`FROM`** takes the pages out of the named folders and puts them on one pile. The pile is the **default graph** of the query. It is what a pattern sees when no `GRAPH` is around it.

The two do not mix. With `FROM`, there are no folders on the desk any more, so a `GRAPH` in the same query finds nothing. If you need both, name the folders again with `FROM NAMED`.

If a path finds nothing, ask first: do all its steps lie in the same folder?

::: tip Try it
Remove all four lines with `FROM`. Without `GRAPH` and without `FROM`, a query sees only the default graph, and in this book the default graph is empty. Some servers show the union of all graphs instead. This is a setting, and it explains many "works on my machine" moments.
:::

## Two profiles, one object

An object can be in several graphs. This is what they say about one breaker in Storfors:

<cim-example src="shared-objects.rq"></cim-example>

EQ and SSH both say that it is a `cim:Breaker`. EQ knows the name and the normal position, and SSH knows the current one. When you merge the graphs, the repeated statement becomes one statement. RDF does not count how often somebody says the same thing.

## Who creates, and who only describes?

You want to edit the breaker, or simply count all breakers. Which of the two graphs do you ask? It would be nice if the data told you that the breaker is born in EQ, and that SSH only adds something to it.

The dictionaries know. A class that can have objects carries the mark `uml:concrete`. If the profile only adds facts to objects from somewhere else, the class also carries the word `Description`:

<cim-example src="who-creates.rq"></cim-example>

EQ creates breakers, and SSH describes them. A connectivity node comes from EQ, or from a boundary, which has its own dictionary EQBD. TP then says to which bus it belongs. The bus itself, the topological node, is a creation of TP.

This is a very useful trick for programs. A property such as `cim:IdentifiedObject.name` is in many profiles. A form that shows it once for each profile confuses everybody. Ask the profile that creates the object, and you get one object with one name. Our [web interface](https://github.com/arne-bdt/cimnemom/tree/main/backup) does exactly this.

Now join the dictionaries with the data. How many objects does each graph of Svedala create?

<cim-example src="created-objects.rq"></cim-example>

Look at SSH. It describes thousands of objects, as it should. But it also seems to create 279 objects. What does an assumption about the grid create?

<cim-example src="hidden-equipment.rq"></cim-example>

Nothing. These are lines, busbars and transformers from EQ. SSH wants to say whether they are in service, but its dictionary has no class for them. So it uses the general class `cim:Equipment`, and the published dictionary does not mark this class as a description.

You can repair the rule with a little logic: a profile that only describes breakers cannot create equipment in general, because a breaker *is* equipment. If a subclass has the mark, treat the class as marked too. In all profiles of CGMES 3.0, this changes only this one class.

::: tip Try it
Change `cim:Breaker` in the first query of this section to `cim:PowerTransformer`. Where is SSH? Now you know why it needed `cim:Equipment`.
:::

*Sources: IEC 61970-600-2 for the profiles; the CGMES 3.0 vocabularies.*

Next: [Read the label: the model header](./model-header)

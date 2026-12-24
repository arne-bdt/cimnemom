# One grid, many profiles

You met the profiles in the [introduction](./exchange): EQ is what we built, SSH is what we assume, TP is what is electrically one point, and SV is what the calculation found. Each one has its own graph. These are all graphs of Svedala and its dictionaries, with the number of objects in each:

<cim-example src="list-graphs.rq"></cim-example>

The first part of a name tells what the data is for, and the second part is the profile. `cgmes:model:EQ` is a grid. `cgmes:common:EQ` contains [objects that all grids share](./boundaries#a-model-with-holes), such as the standard voltages. `cgmes:boundary:EQ:Svedala-Belgovia` is the [border between two grids](./boundaries).

## Join across profiles

How much power does the load in Hammarvattnet use, and at which voltage? The name is in EQ, the load is in SSH, the bus is in TP and the voltage is in SV. No single file can answer.

<cim-example src="join-profiles.rq"></cim-example>

The variables do the work. `?consumer` is in EQ and SSH, `?terminal` is in EQ and TP, and `?b` is in TP and SV. This works because all profiles use the same identifiers.

::: tip Try it
Move the line with `cim:EnergyConsumer.p` from the SSH graph into the braces of the EQ graph. Zero rows. The property is real, but it is in the wrong folder. Always check the profile when a query returns nothing.
:::

## Or pour everything into one bowl

If the origin does not matter, `FROM` merges graphs for one query. These are the largest loads of Svedala:

<cim-example src="merge-graphs.rq"></cim-example>

Shorter, and a path can now walk through all profiles. The price: you no longer see which profile said what.

::: tip Try it
Remove all four lines with `FROM`. Without `GRAPH` and without `FROM`, a query sees only the default graph, and in this book the default graph is empty. Some servers show the union of all graphs instead. This is a setting, and it explains many "works on my machine" moments.
:::

## Two profiles, one object

An object can be in several graphs. This is what they say about one breaker in Storfors:

<cim-example src="shared-objects.rq"></cim-example>

EQ and SSH both say that it is a `cim:Breaker`. EQ knows the name and the normal position, and SSH knows the current one. When you merge the graphs, the repeated statement becomes one statement. RDF does not count how often somebody says the same thing.

*Sources: IEC 61970-600-2 for the profiles; the CGMES 3.0 vocabularies.*

Next: [Read the label: the model header](./model-header)

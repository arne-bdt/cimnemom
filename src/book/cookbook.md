# The SPARQL cookbook

Short recipes to copy, change and take home. Each one runs here on [Svedala](./meet-svedala), if the text does not say something else.

**Before you use a recipe on your own data:** compare the graph names. [This query](./profiles) shows what you have. If your server keeps everything in the default graph, remove the `GRAPH` and `FROM` parts.

## What is in this model?

The first query for each unknown data set. Look for classes that you did not expect, and for classes that are missing.

<cim-example src="svedala-classes.rq"></cim-example>

## Everything about one object

With the graph, so you see which profile says what.

<cim-example src="recipe-one-object.rq"></cim-example>

## Who points to this object?

The same question from the other side. In CIM, half of the knowledge about an object is in the objects that refer to it.

<cim-example src="recipe-who-refers.rq"></cim-example>

## All equipment of a substation

Equipment is in a voltage level, or directly in the substation, as transformers often are. `UNION` collects both. If your model also has bays (`cim:Bay`), add a third pattern for them.

<cim-example src="recipe-equipment-per-substation.rq"></cim-example>

## Where do the lines of a substation go?

Walk from the substation to its nodes, along each line, and look at the other end. The tie line `TieLine_SD-EH2` has no substation there, because it ends at a boundary point.

<cim-example src="recipe-line-ends.rq"></cim-example>

## Which values are missing?

Here: breakers without a normal position. Change the class and the property to look for other gaps. This recipe and the next one use the broken model from [What does "valid" mean?](./validity)

<cim-example src="recipe-missing-value.rq"></cim-example>

## Which references lead nowhere?

All references to objects that have no class in this graph. If you look for a reference into another profile, add that graph with `FROM`.

<cim-example src="recipe-lost-references.rq"></cim-example>

## Does each bus balance?

What flows in must flow out. This query shows only buses with more than 1 MW too much or too little.

<cim-example src="recipe-bus-balance.rq"></cim-example>

Two buses, and the same number with opposite signs. The 203 MW flow from one to the other. The connection is the retained breaker that you met in [Walk the network](./topology#check-the-topology-processor). Breakers are not in the list of classes, so the query does not count their flow.

## Which lines lose the most?

Add the flows at both ends of a line. What remains stays there as heat.

<cim-example src="recipe-losses.rq"></cim-example>

## More recipes in the chapters

| Question | Page |
|---|---|
| Which breakers does a substation have? | [Find the breakers](./find-the-breakers) |
| How do I find all subclasses of a class? | [Classes and inheritance](./classes) |
| What does this property mean, and what is its unit? | [Look it up in the dictionary](./dictionary) |
| Which profile is in which graph? | [One grid, many profiles](./profiles) |
| Which models does this result need? | [The model header](./model-header) |
| Which switches are not in their normal position? | [Is the switch open?](./switch-state) |
| What is connected to this node? | [Terminals and nodes](./terminals) |
| What can I reach from this node? | [Walk the network](./topology) |
| Which limits are violated? | [Numbers that lie](./numbers) |
| Which buses have no voltage, and how full is a line? | [Read a power flow result](./power-flow) |
| Who has a line at the border? | [The border between two grids](./boundaries#does-everybody-show-up) |
| Do the neighbours agree? | [Assemble several grids](./assembly) |
| What does a difference model change? | [Send only the changes](./differences) |

## When a query returns nothing

SPARQL does not warn you. Go through this list:

1. Is each property name correct? `cim:Switch.opne` is legal, and it matches nothing.
2. Is the namespace correct? `http://iec.ch/TC57/CIM100#` belongs to CGMES 3.0. Older models use a different one.
3. Do you look in the correct [graph](./profiles)? A query without `GRAPH` or `FROM` sees only the default graph.
4. Do you ask for a superclass, but the data names the [subclass](./classes)?
5. Do both sides of the join have the same [identifiers](./identity)?
6. Do you compare [text with a number](./numbers)?
7. Is a value missing in the data, and did you forget `OPTIONAL`?

Remove one line after the other until rows appear. The last line that you removed is the culprit.

# The SPARQL cookbook

Short recipes to copy, change and take home. Each one runs here on the grid of [Norvia](./profiles#meet-norvia), if the text does not say something else.

**Before you use a recipe on your own data:** the graph names such as `ex:graph-eq` are ours. Replace them with yours. The query [One profile, one graph](./profiles#one-profile-one-graph) tells you what you have. If your server keeps everything in the default graph, remove the `GRAPH` and `FROM` parts.

## What is in this model?

The first query for each unknown data set. Look for classes that you did not expect, and for classes that are missing.

<cim-example src="recipe-count-classes.rq"></cim-example>

## Everything about one object

With the graph, so you see which profile says what.

<cim-example src="recipe-one-object.rq"></cim-example>

## Who points to this object?

The same question from the other side. In CIM, half of the knowledge about an object is in the objects that refer to it.

<cim-example src="recipe-who-refers.rq"></cim-example>

## All equipment of a substation

Equipment can be in a bay, in a voltage level or directly in the substation, as transformers often are. The `?` after a step means "zero or one time", so one path finds all three.

<cim-example src="recipe-equipment-per-substation.rq"></cim-example>

## Where does each line go?

`cim:ACDCTerminal.sequenceNumber` tells the two ends apart. The end of the tie line is not in a substation, but in the line container of the boundary.

<cim-example src="recipe-line-ends.rq"></cim-example>

## Which values are missing?

Here: switches in EQ without a position in SSH. Change the two properties to look for other gaps.

<cim-example src="recipe-missing-value.rq"></cim-example>

## Which references lead nowhere?

This recipe uses the broken model from [What does "valid" mean?](./validity). The second filter leaves out the values that belong to the vocabulary itself.

<cim-example src="recipe-lost-references.rq"></cim-example>

## Does each bus balance?

What flows in must flow out. Each sum must be near zero. A large value means a missing flow or a wrong sign.

<cim-example src="recipe-bus-balance.rq"></cim-example>

## How large are the losses?

Add the flows at both ends of a line or transformer. What remains stays there as heat.

<cim-example src="recipe-losses.rq"></cim-example>

## More recipes in the chapters

| Question | Page |
|---|---|
| Which breakers does a substation have? | [Find the breakers](./find-the-breakers) |
| How do I find all subclasses of a class? | [Classes and inheritance](./classes) |
| Which profile is in which graph? | [One grid, many profiles](./profiles) |
| Which models does this result need? | [The model header](./model-header) |
| Which switches are not in their normal position? | [Is the switch open?](./switch-state) |
| What can I reach from this node? | [Walk the network](./topology) |
| Which limits are violated? | [Numbers that lie](./numbers) |
| Do the neighbours agree? | [Assemble several grids](./assembly) |
| What does a difference model change? | [Send only the changes](./differences) |

## When a query returns nothing

SPARQL does not warn you. Go through this list:

1. Is each property name correct? `cim:Switch.opne` is legal, and it matches nothing.
2. Is the namespace correct? `http://iec.ch/TC57/CIM100#` belongs to CGMES 3.0. Older models use a different one.
3. Do you look in the correct [graph](./profiles)?
4. Do you ask for a superclass, but the data names the [subclass](./classes)?
5. Do both sides of the join have the same [identifiers](./identity)?
6. Do you compare [text with a number](./numbers)?
7. Is a value missing in the data, and did you forget `OPTIONAL`?

Remove one line after the other until rows appear. The last line that you removed is the culprit.

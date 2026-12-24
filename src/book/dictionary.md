# Look it up in the dictionary

What does `cim:ACLineSegment.bch` mean? You can search the web, or you can ask the data.

CGMES publishes a vocabulary for each profile. It is a dictionary in RDF: each class and each property has an entry with a description. In this book, the dictionaries are in the graphs `cgmes:schema:EQ`, `cgmes:schema:SSH` and so on.

<cim-example src="dictionary.rq"></cim-example>

So `bch` is the charging susceptance of the line. The text comes from the people who made the standard. No page of this book can compete with that, so make it a habit to look here first.

::: tip Try it
Change `cim:ACLineSegment` to `cim:Conductor`. A line inherits its length from there.
:::

## Values and their units

The data says that line CL13 has `x = 16`. Sixteen what? The dictionary knows the type of each property, and the type has a unit. Join the model with its dictionary:

<cim-example src="dictionary-values.rq"></cim-example>

The multiplier `k` before the unit `m` makes kilometres. Read the last row twice: the line CL13 is 0.01 km long. Ten metres, for a line between two substations? We will [come back to this](./validity#step-3-can-this-be-true).

## The same word in two dictionaries

Where can a model say that something is open?

<cim-example src="dictionary-profiles.rq"></cim-example>

In two profiles, with two meanings. One is an input for a calculation, and the other one is its result. Which profile a statement comes from is a part of its meaning.

::: tip Try it
Change `"open"@en` to `"p"@en`. How many different things in CGMES have a `p`? The `@en` is a language tag: the text is English.
:::

*Source: the CGMES 3.0 vocabularies in the ENTSO-E Application Profiles Library.*

Next: [One grid, many profiles](./profiles)

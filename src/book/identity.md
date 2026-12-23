# Who are you? Identity in CIM

A breaker appears in one file with its name. It appears in a second file with its switch state. How does a computer know that both files mean the same breaker?

Not by the name. Try it: how often does each name occur?

<cim-example src="same-name.rq"></cim-example>

Two breakers are called "Line bay". They are in different substations, and that is perfectly legal. CGMES describes a name as text for people that is possibly not unique.

## The mRID

The reliable identifier is the mRID, the master resource identifier. The CGMES vocabulary strongly recommends a UUID for it: a long random number that nobody else will ever draw. It looks like this:

```
4cbe4280-a569-49f9-8ba4-8bf0573c9d58
```

In CIMXML, the exchange format of IEC 61970-552, the mRID becomes the RDF identifier of the object. It has two spellings:

```xml
<!-- Equipment file: here is a new object. -->
<cim:Breaker rdf:ID="_4cbe4280-a569-49f9-8ba4-8bf0573c9d58">

<!-- State file: more facts about an object that you know. -->
<cim:Breaker rdf:about="#_4cbe4280-a569-49f9-8ba4-8bf0573c9d58">
```

`rdf:ID` introduces an object. `rdf:about` adds something to an object from another file. The `#` is not a mistake: `rdf:ID="_4c…"` and `rdf:about="#_4c…"` mean the same thing, *if both files have the same base address*. The underscore is there because an XML identifier must not start with a digit.

## The trap

CIMXML files do not declare a base address (`xml:base`). A general RDF tool then takes the next best thing: the location of the file. This is the result of loading `eq.xml` and `ssh.xml` with such a tool.

<cim-example src="same-breaker-twice.rq"></cim-example>

No breaker has a state. There is no error message either. The data is complete, but each breaker exists twice: once as `file:///models/eq.xml#_4cbe…` and once as `file:///models/ssh.xml#_4cbe…`. For RDF, two different IRIs are two different things until somebody says otherwise.

The part after `#_` is still the same, so we can rescue the join:

<cim-example src="compare-identifiers.rq"></cim-example>

This is first aid and not a cure. It is slow on large models, and every query needs it. The cure is to give the parser one fixed base address for all files of a model. Then the identifiers agree from the start.

::: tip Try it
In the example with the empty states, change `SELECT ?name ?open` to `SELECT ?breaker ?open`. Now you see the full address. Would you have found the problem without it?
:::

## Three habits

- Join by identifier. Show the name to people, but never join by it.
- When a join returns nothing, print the raw IRIs of both sides first.
- Do not make a new mRID each time you export. A new identifier means a new object to everybody who receives the file.

The rest of this book uses short identifiers such as `ex:breaker-1`, because you want to read the results. Real models use UUIDs.

*Source: ENTSO-E RDF-Syntax User Guide, version 2.0.0, on `rdf:ID`, `rdf:about` and `xml:base`.*

Next: [Classes and inheritance](./classes)

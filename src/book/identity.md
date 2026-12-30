# Who are you? Identity in CIM

A breaker appears in one file with its name. It appears in a second file with its switch state. How does a computer know that both files mean the same breaker?

Not by the name. Try it: how often does each name occur?

<cim-example src="same-name.rq"></cim-example>

1,185 objects have the name "Terminal". That is perfectly legal. CGMES describes a name as text for people, and it is possibly not unique. Even a good name can mislead you. Who is CL13?

<cim-example src="who-is-cl13.rq"></cim-example>

One line, and the two sets of limits at its ends.

## The mRID

The reliable identifier is the mRID, the master resource identifier. It is a UUID: a long random number that nobody else will ever draw. It looks like this:

```
090b0ce5-64cc-4cd5-a0b6-e81bb3ba6ba5
```

In CIMXML, the exchange format of IEC 61970-552, the mRID becomes the RDF identifier of the object. It has two spellings:

```xml
<!-- Equipment file: here is a new object. -->
<cim:Breaker rdf:ID="_7b87dfc6-4aa5-474d-939c-f6769c447758">

<!-- State file: more facts about an object that you know. -->
<cim:Breaker rdf:about="#_7b87dfc6-4aa5-474d-939c-f6769c447758">
```

`rdf:ID` introduces an object. `rdf:about` adds something to an object from another file. The `#` is not a mistake: `rdf:ID="_7b…"` and `rdf:about="#_7b…"` mean the same thing, *if both files have the same base address*. The underscore is there because an XML identifier must not start with a digit.

A tool that knows CIMXML turns both spellings into `urn:uuid:7b87dfc6-…`. This is the form that you see in this book. In files for CGMES 2.4.15, you can also find identifiers that are not UUIDs. Then a tool must make a different address.

## The trap

CIMXML files do not declare a base address (`xml:base`). A general RDF tool then takes the next best thing: the location of the file. This is Hammarvattnet, loaded with such a tool:

<cim-example src="same-breaker-twice.rq"></cim-example>

No breaker has a state. There is no error message either. The data is complete, but each breaker exists twice: once as `file:///models/Svedala_EQ.xml#_7b87…` and once as `file:///models/Svedala_SSH.xml#_7b87…`. For RDF, two different IRIs are two different things until somebody says otherwise.

The part after `#_` is still the same, so we can rescue the join:

<cim-example src="compare-identifiers.rq"></cim-example>

This is first aid and not a cure. It is slow on large models, and every query needs it. The cure is to give the parser one fixed base address for all files of a model.

::: tip Try it
In the example with the empty states, change `SELECT ?name ?open` to `SELECT ?breaker ?open`. Now you see the full address. Would you have found the problem without it?
:::

## Written twice, and different

The model repeats the identifier as a value, `cim:IdentifiedObject.mRID`. So each object says its number twice. Do both always agree? Let us ask all graphs:

<cim-example src="mrid-differs.rq"></cim-example>

One object does not. It is a boundary point, and this is a small slip in the published test data. The model still works, because all references use the identifier of the object and not the value. A program that joins by the value gets into trouble.

## Three habits

- Join by identifier. Show the name to people, but never join by it.
- When a join returns nothing, print the raw IRIs of both sides first.
- Do not make a new mRID each time you export. A new identifier means a new object to everybody who receives the file.

*Source: ENTSO-E RDF-Syntax User Guide, version 2.0.0, on `rdf:ID`, `rdf:about` and `xml:base`.*

Next: [Classes and inheritance](./classes)

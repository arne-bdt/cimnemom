# The switch that does not exist

This bay has a breaker, a disconnector, an earthing switch and a combined switch. Four switches. Ask for them:

<cim-example src="switch-exact.rq"></cim-example>

Zero rows. The query is correct, and the data is correct too. What happened?

## A breaker does not say that it is a switch

In CIM, a breaker is a kind of protected switch, and a protected switch is a kind of switch. The class tree looks like this:

```
IdentifiedObject
└─ PowerSystemResource
   └─ Equipment
      └─ ConductingEquipment
         └─ Switch
            ├─ Disconnector
            ├─ GroundDisconnector
            └─ ProtectedSwitch
               ├─ LoadBreakSwitch
               └─ Breaker
                  └─ DisconnectingCircuitBreaker
```

But the data only says `ex:breaker-1 a cim:Breaker`. Each object states its most specific class and nothing more. You and I add the rest in our heads. SPARQL does not. It matches the triples that are there.

## Bring the tree

The tree itself is also RDF. The vocabulary files of each profile contain triples such as `cim:Breaker rdfs:subClassOf cim:ProtectedSwitch`. If you load them next to your model, a query can climb:

<cim-example src="switch-subclasses.rq"></cim-example>

The star in `rdfs:subClassOf*` means "zero or more steps". Zero steps matters: it keeps objects that are directly a `cim:Switch`.

Some servers can do this climb for you. They call it inference or reasoning. Then the first query works as well. Know which kind of server you have, because the same query gives different answers.

::: tip Try it
Replace `cim:Switch` with `cim:ConductingEquipment` in the second query. Which object joins the list? Then change the star to a plus sign (one or more steps) and use `cim:Breaker`. Who disappears?
:::

## The other direction: which class owns the property?

Properties are inherited, but they keep the name of the class that defined them. A breaker has `cim:Switch.open` and `cim:Equipment.inService`. There is no `cim:Breaker.open`. Write it anyway and you get an empty result without an error.

This gives you a handy trick. A property can find the switches without any class tree:

```sparql
?x cim:Switch.normalOpen ?position
```

Everything that has a normal position is a switch. This works only if each switch really has the value. One in our bay does not.

## Shapes and subclasses

By the SHACL standard, a shape for `cim:Switch` also applies to its subclasses, if the class tree is in the data that you validate. In practice, tools look for the tree in different places, and often it is not loaded at all. Then the shape checks nothing and reports success.

The shapes that ENTSO-E publishes for CGMES 3.0 avoid the question. They name each class:

<cim-example src="switch-shape.ttl"></cim-example>

The shape finds the combined switch, which has no normal position. The list is longer than one word, and it works everywhere. But you must keep it complete: remove `cim:DisconnectingCircuitBreaker` from the list, and this page no longer finds the mistake.

*Sources: the CGMES 3.0 vocabulary and shapes in the ENTSO-E Application Profiles for the Conformity Assessment Scheme, version 3.0.2.*

Next: [One grid, many profiles](./profiles)

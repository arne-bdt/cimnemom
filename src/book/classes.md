# The switch that does not exist

Svedala has breakers and disconnectors. Both are switches. So let us ask for all switches:

<cim-example src="switch-exact.rq"></cim-example>

Zero rows. The query is correct, and the data is correct too. What happened?

## A breaker does not say that it is a switch

In CIM, a breaker is a kind of protected switch, and a protected switch is a kind of switch. This is a part of the class tree:

```
IdentifiedObject
└─ PowerSystemResource
   └─ Equipment
      └─ ConductingEquipment
         └─ Switch
            ├─ Disconnector
            ├─ GroundDisconnector
            ├─ Fuse
            └─ ProtectedSwitch
               ├─ LoadBreakSwitch
               └─ Breaker
                  └─ DisconnectingCircuitBreaker
```

But the data only says that a thing `a cim:Breaker`. Each object states its most specific class and nothing more. You and I add the rest in our heads. SPARQL does not. It matches the triples that are there.

## The quick way: ask for a property

You do not need the tree for a first answer. Everything that has a normal position is a switch. So ask for the property, and leave the class open:

<cim-example src="switch-by-property.rq"></cim-example>

There they are: 1,470 switches. Properties are inherited, but they keep the name of the class that defined them. So a breaker has `cim:Switch.open` and `cim:Equipment.inService`. There is no `cim:Breaker.open`. Write it anyway and you get an empty result without an error.

This trick works only if each switch really has the value. You cannot find a missing value with the property that is missing. For a check, you need the tree.

## Bring the tree

The tree itself is also RDF. It is in the dictionary of each profile, and here that is the graph `cgmes:schema:EQ`. You can climb from the breaker to the top:

<cim-example src="class-tree.rq"></cim-example>

Now combine both graphs. The first pattern finds all kinds of switches, and the second one finds the objects:

<cim-example src="switch-subclasses.rq"></cim-example>

The same numbers. The star in `rdfs:subClassOf*` means "zero or more steps". Zero steps matters: it keeps objects that are directly a `cim:Switch`.

Some servers can do this climb for you. They call it inference or reasoning. Then the first query works as well. Know which kind of server you have, because the same query gives different answers.

::: tip Try it
Replace `cim:Switch` with `cim:ConductingEquipment` in the last query. How many kinds of equipment can conduct electricity in Svedala? Then use `cim:Breaker`, and change the star to a plus sign (one or more steps). Who disappears?
:::

*Source: the class tree of the CGMES 3.0 vocabularies.*

Next: [Look it up in the dictionary](./dictionary)

# Find the breakers

Our sample grid has two substations, three voltage levels and three breakers. Which breaker belongs to which substation?

Press **Run**.

<cim-example src="breakers.rq"></cim-example>

## How the query finds the way

A breaker does not know its substation. It knows only the container it sits in, and here that container is a voltage level. The voltage level knows the substation. The query walks both steps in one line:

```sparql
?b cim:Equipment.EquipmentContainer/cim:VoltageLevel.Substation ?s
```

The `/` means "then follow". It is called a property path.

## The missing switch state

Breaker 3 shows a dash because the data does not say whether it is open. Without `OPTIONAL`, the breaker would disappear from the result, and nobody would tell you.

Try it: remove the word `OPTIONAL` together with its braces, keep the line inside, and run the query again. How many breakers are left?

Next: [Check the breakers](./validate-the-breakers)

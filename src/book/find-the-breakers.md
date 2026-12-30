# Find the breakers

Now you write queries yourself. We start small: what are the breakers of Svedala called?

<cim-example src="first-query.rq"></cim-example>

A SPARQL query is a pattern with gaps. You write triples, and you put a variable with a question mark where you do not know the answer.

- `?breaker a cim:Breaker` matches each thing that is a breaker. The little word `a` means "is a".
- `?breaker cim:IdentifiedObject.name ?name` matches its name. It is the same variable, so it must be the same breaker.
- `SELECT` says which variables you want to see. `ORDER BY` sorts, and `LIMIT` stops after ten rows.

::: tip Try it
Remove the line with `LIMIT`. The book shows a maximum of 100 rows, so you do not see all 439 breakers. To count them, change `SELECT ?name` to `SELECT (COUNT(?name) AS ?n)` and remove `ORDER BY ?name` too.
:::

## Which substation, and is it open?

A list of names is not very useful. Let us look at two substations, Hammarvattnet and Storfors, and add the state.

<cim-example src="breakers.rq"></cim-example>

All breakers of Hammarvattnet are closed. In Storfors, one is open. [Remember it](./switch-state).

A breaker does not know its substation. It knows only the container it sits in, and that container is a voltage level. The voltage level knows the substation. The query walks both steps in one line:

```sparql
cim:Equipment.EquipmentContainer/cim:VoltageLevel.Substation ?s
```

The `/` means "then follow". It is called a property path.

The last pattern looks into a second graph. The breaker is in EQ, and its position is in SSH. The variable `?b` connects them.

`VALUES` gives the query a list to start with. It is also the reason why this query is fast: it looks at two substations and not at 56.

The semicolon is an abbreviation too. It means "and the same subject also …".

## The substations that disappear

How many breakers does each substation have?

<cim-example src="breakers-per-substation.rq"></cim-example>

`GROUP BY` makes one row for each substation, and `COUNT` counts its breakers. The [next page](./count-and-add) explains both. Here, look at the numbers.

Many small stations have none at all. You see them only because of the word `OPTIONAL`. It means: add this if you can, but keep the row in any case.

::: tip Try it
Remove `OPTIONAL` together with its braces and keep the two lines inside. The smallest number in the list is now 2. The stations without a breaker are gone, and nobody told you.
:::

This is the most frequent surprise in SPARQL. A pattern without a match is not an error. The row just is not there.

Next: [Count and add](./count-and-add)

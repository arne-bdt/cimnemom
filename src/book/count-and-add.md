# Count and add

A list of 439 breakers answers few questions. "How many are open?" and "How much load does each city take?" are better ones. For them, a query must put rows into groups.

## One row for each group

Each breaker has a position in SSH. Let us count the open ones and the closed ones:

<cim-example src="breaker-states.rq"></cim-example>

Read it from the inside to the outside:

1. The pattern finds 439 rows, one for each breaker.
2. `BIND` calculates a new value for each row and gives it a name. Here, `IF` makes a word from `true` or `false`.
3. `GROUP BY ?position` puts the rows with the same word together.
4. `COUNT(?breaker)` counts the rows of each group.

After `GROUP BY`, only the groups are left. So `SELECT` can show the thing that you group by, and results that are calculated from the group. A single breaker is not visible any more.

::: tip Try it
Add `?breaker` to the `SELECT` line. The query stops with an error, because the group "closed" has 375 breakers. Which one would you like to see?
:::

Besides `COUNT`, there are `SUM`, `AVG`, `MIN` and `MAX`. They all work in the same way.

## Add the megawatts

The power of a load is in SSH, and the way to its substation is in EQ. Which substations take more than 500 MW?

<cim-example src="load-per-substation.rq"></cim-example>

Hällan needs as much as a large city. The rest of the list is much smaller.

Two things are new here:

- **`HAVING`** is a filter for groups. `FILTER` looks at one row before the rows are added, so it cannot know the sum. `HAVING` looks at the group afterwards.
- **`xsd:decimal(STR(?p))`** looks strange. It takes the number exactly as it is written and calculates with these digits. A simple `SUM(?p)` also works, but its last digits can be different in different tools. [Numbers that lie](./numbers#never-ask-floats-for-equality) tells you why.

The query groups by `?s`, the substation itself, and also by its name. If two substations had the same name, the name alone would add them together. This is not a theoretical problem, as you see on the [next page](./identity).

::: tip Try it
Replace the line with `HAVING` by `FILTER (?p > 100)`, and put it before the last brace instead. Now you get 19 substations. In Stupet, the query adds only the larger one of two loads. The question is different, and no error tells you.
:::

## Count the right thing

A sum is correct only if each thing is in it one time. Imagine that you want to add the load, and you also ask for the breakers of the same substation. Then each load gets one row *for each breaker*, and the sum explodes.

So look at the rows before you add them. Remove `GROUP BY` and the sum, and read the first ten rows. Does an object appear two times? Then the query asks for too much at once.

Next: [Who are you? Identity in CIM](./identity)

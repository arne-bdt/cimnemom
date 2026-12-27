# Two people, one grid

Ada plans maintenance at Hammarvattnet. So does Ben. Both take the same model on Monday morning, and both send back a changed one on Friday. Which file do you take?

If you take the newer one, the work of the other person disappears. Nobody gets a warning.

The cure is to keep the state from Monday. With three versions, you can see who did what:

<cim-example src="who-changed-what.rq"></cim-example>

Without the old state, you see only that the two files are different. You cannot tell a change by Ada from a change that Ben did *not* make.

## Put the changes together

This is called a three-way merge. The recipe has two parts: keep what nobody removed, and add what somebody added.

<cim-example src="merge-plans.rq"></cim-example>

Look at the load, `ST3_T1_LAST`. Ada and Ben had the same idea, 0.9 MW, so it is there once. That is not a conflict.

Now look at the generator. It has two values. Ada wants 2.5 MW and Ben wants 3.5 MW, and no computer can know who is right. **A good tool stops here and asks a person.** A bad tool takes one of the two and says nothing.

::: tip Try it
Change the first query so that it shows only the conflicts: the same object and property, changed by both, with different results. You need the old state and both plans in one pattern.
:::

::: details Show a solution
```sparql
PREFIX cgmes: <cgmes:>
PREFIX cim: <http://iec.ch/TC57/CIM100#>

SELECT ?name ?property ?ada ?ben
WHERE {
  GRAPH cgmes:model:SSH { ?object ?property ?before }
  GRAPH cgmes:model:SSH:Ada { ?object ?property ?ada }
  GRAPH cgmes:model:SSH:Ben { ?object ?property ?ben }
  FILTER (?ada != ?before && ?ben != ?before && ?ada != ?ben)
  GRAPH cgmes:model:EQ { ?object cim:IdentifiedObject.name ?name }
}
```

This works because each property here has one value. A property with several values needs a comparison of the complete sets. The query also misses one more conflict: Ada changes a value, and Ben deletes it. Then there is no `?ben` to compare.
:::

## No conflict, and still dark

Look at the merged result once more, and at the station:

<HammarvattnetDiagram />

Ada opened the breaker of the first line, `FS50-ST3_L1-S`. Ben opened the breaker of the second one, `FS50-ST3_L2-S`. They changed different objects, so there is no conflict at all.

And Hammarvattnet is cut off from the grid. Its small generator now stands alone with one load.

A merge compares statements. It does not know what a grid is. So the same rule applies as for [difference models](./differences): check the *result*. Run your [rules](./validity), and then a power flow, on the merged model. Two correct plans can make an incorrect one.

## Do it every day

Network model management is mostly this, repeated for years with many people. Some habits make it bearable:

- Give each person or project a private copy to work in. Software people call it a **branch**.
- Never overwrite a version. Add a new one, and write down who, when and why.
- Give a name to each version that left the house. When somebody asks about it next year, you can still open it.
- Merge early. Conflicts grow with time.

[cimnemom](./own-data#with-cimnemom), the server that belongs to this book, does these things for CIM models. The queries on this page show the idea behind it.

*Source: ENTSO-E CIM-based Network Model Management Implementation Guide, version 1.0, on versions and change sets. Ada, Ben and their plans are invented. They are not a part of the ENTSO-E data.*

Next: [Check the breakers](./validate-the-breakers)

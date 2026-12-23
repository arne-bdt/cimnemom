# Two people, one grid

Ada plans maintenance in Norvia. So does Ben. Both take the same model on Monday morning, and both send back a changed one on Friday. Which file do you take?

If you take the newer one, the work of the other person disappears. Nobody gets a warning.

The cure is to keep the state from Monday. With three versions, you can see who did what:

<cim-example src="who-changed-what.rq"></cim-example>

Without the old state, you see only that the two files are different. You cannot tell a change by Ada from a change that Ben did *not* make.

## Put the changes together

This is called a three-way merge. The recipe has two parts: keep what nobody removed, and add what somebody added.

<cim-example src="merge-plans.rq"></cim-example>

Look for the new name of Breaker 3. Ada and Ben had the same idea, so it is there once. That is not a conflict.

Now look at `ex:limit-1`. It has two values. Ada wrote 1000 and Ben wrote 900, and no computer can know who is right. **A good tool stops here and asks a person.** A bad tool takes one of the two and says nothing.

::: tip Try it
Change the first query so that it shows only the conflicts: the same subject and predicate, changed by both, with different results. You need the base and both plans in one pattern.
:::

::: details Show a solution
```sparql
PREFIX ex: <http://example.org/grid#>

SELECT ?subject ?predicate ?ada ?ben
WHERE {
  GRAPH ex:graph-base { ?subject ?predicate ?before }
  GRAPH ex:graph-ada { ?subject ?predicate ?ada }
  GRAPH ex:graph-ben { ?subject ?predicate ?ben }
  FILTER (?ada != ?before && ?ben != ?before && ?ada != ?ben)
}
```

This works because each property here has one value. A property with several values needs a comparison of the complete sets.
:::

## No conflict, and still dark

Look at the merged result once more. Ada opened the first supply of South. Ben opened the second one. They changed different objects, so there is no conflict at all.

And South has no electricity.

A merge compares statements. It does not know what a grid is. So the same rule applies as for [difference models](./differences): check the *result*. Run your [shapes](./validity), and then a power flow, on the merged model. Two correct plans can make an incorrect one.

## Do it every day

Network model management is mostly this, repeated for years with many people. Some habits make it bearable:

- Give each person or project a private copy to work in. Software people call it a **branch**.
- Never overwrite a version. Add a new one, and write down who, when and why.
- Give a name to each version that left the house. When somebody asks about it next year, you can still open it.
- Merge early. Conflicts grow with time.

[cimnemom](./own-data#with-cimnemom), the server that belongs to this book, does these things for CIM models. The queries on this page show the idea behind it.

*Sources: ENTSO-E CIM-based Network Model Management Implementation Guide, version 1.0, on versions and change sets. The example is invented.*

Next: [What does "valid" mean?](./validity)

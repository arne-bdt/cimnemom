# Send only the changes

The coordination centre Jotunheim has put the grids together. Now it adjusts the exchanges at the borders and tells Svedala the result. The new state of Svedala has 15,891 statements. Twenty of the old ones changed. Do we send everything again?

IEC 61970-552 has a smaller envelope: the difference model. It has two lists.

- `dm:reverseDifferences`: statements that were true and are not true any more. Remove them.
- `dm:forwardDifferences`: statements that are true from now on. Add them.

```xml
<dm:DifferenceModel rdf:about="urn:uuid:5be95f39-9369-4e53-b665-f28af861a72e">
  <md:Model.Supersedes rdf:resource="urn:uuid:059a126a-83f5-4f6e-b591-130ffc4503c1"/>
  <dm:reverseDifferences rdf:parseType="Statements">
    <rdf:Description rdf:about="#_7b87dfc6-4aa5-474d-939c-f6769c447758">
      <cim:Switch.open>false</cim:Switch.open>
    </rdf:Description>
  </dm:reverseDifferences>
  <dm:forwardDifferences rdf:parseType="Statements">
    <rdf:Description rdf:about="#_7b87dfc6-4aa5-474d-939c-f6769c447758">
      <cim:Switch.open>true</cim:Switch.open>
    </rdf:Description>
  </dm:forwardDifferences>
</dm:DifferenceModel>
```

This is only a sketch, and some properties of the header are missing. RDF has no "update": to change a value, you take one statement out and put a different one in.

The value `Statements` for `rdf:parseType` is special to CIMXML. By the rules of RDF/XML, a general tool reads the content as one piece of XML text and not as triples. You need a tool that knows difference models.

## Find the difference

Jotunheim sends full models in this example. So we calculate the difference: everything in the new state that is not in the old one.

<cim-example src="make-difference.rq"></cim-example>

`MINUS` takes away everything that was already in the old state. Sixteen statements are left to add. Swap the two graphs, and you get the twenty statements to remove. We stored both lists in their own graphs, `cgmes:forward:SSH` and `cgmes:reverse:SSH`. Side by side, with names, they tell the story:

<cim-example src="compare-states.rq"></cim-example>

Jotunheim changed the power at each border point. It switched on two controllers. And it dropped two limits, `Limit_export` and `Limit_import`. They have an old value and no new one.

## Apply it

The new state is the old one, without the removed statements, plus the added ones. This query applies the difference and shows the border points:

<cim-example src="apply-difference.rq"></cim-example>

::: tip Try it
What happens if you forget to remove the old values? Delete the whole line with `FILTER NOT EXISTS`. Now each border point has two values for `p` at the same time. RDF does not mind. Your power flow does. A [rule](./validity) with `sh:maxCount 1` catches it.
:::

## Check before you apply

A difference fits only one old model. Each statement that it removes must be there, and each statement that it adds must be new. This query counts the problems:

<cim-example src="check-difference.rq"></cim-example>

No rows, no problems. But what if somebody applies the same difference twice?

::: tip Try it
Replace `cgmes:model:SSH` with `cgmes:model:SSH:Jotunheim` in both filters. This is the state *after* the change. Now all 36 statements are a problem.
:::

A difference is worth nothing without its exact base. So:

- Read `md:Model.Supersedes` and make sure that you have exactly this model.
- Run the check above.
- Validate the *result*. The difference alone is never a complete model.

## When is it worth it?

Differences are attractive for large models with small changes. They also make the receiver responsible for the history: lose one, and everything after it is wrong. A full model is larger, but you can always start with it. Ask your partners what they support before you plan with differences.

*Sources: IEC 61970-552; ENTSO-E CGM Building Process Implementation Guide, version 2.0, on applying difference files. The two lists are calculated for this book from the two published states.*

Next: [Two people, one grid](./parallel-plans)

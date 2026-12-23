# Send only the changes

One breaker opened. Do you send the whole country again?

IEC 61970-552 has a smaller envelope: the difference model. It has two lists.

- `dm:reverseDifferences`: statements that were true and are not true any more. Remove them.
- `dm:forwardDifferences`: statements that are true from now on. Add them.

```xml
<dm:DifferenceModel rdf:about="urn:uuid:5be95f39-9369-4e53-b665-f28af861a72e">
  <md:Model.Supersedes rdf:resource="urn:uuid:059a126a-83f5-4f6e-b591-130ffc4503c1"/>
  <dm:reverseDifferences rdf:parseType="Statements">
    <rdf:Description rdf:about="#_d87d0bb0-1378-4214-8a13-b2a28205a539">
      <cim:Switch.open>true</cim:Switch.open>
    </rdf:Description>
  </dm:reverseDifferences>
  <dm:forwardDifferences rdf:parseType="Statements">
    <rdf:Description rdf:about="#_d87d0bb0-1378-4214-8a13-b2a28205a539">
      <cim:Switch.open>false</cim:Switch.open>
    </rdf:Description>
  </dm:forwardDifferences>
</dm:DifferenceModel>
```

Some properties of the header are missing here. RDF has no "update": a change is always one statement out and one statement in.

The value `Statements` for `rdf:parseType` is special to CIMXML. By the rules of RDF/XML, a general tool reads the content as one piece of XML text and not as triples. You need a tool that knows difference models.

## Apply it

In the sample, the old state and the two lists are each in their own graph. The new state is the old one, without the removed statements, plus the added ones:

<cim-example src="apply-difference.rq"></cim-example>

Breaker 2 is now closed, and Breaker 5 is new.

::: tip Try it
Forget to remove. Delete the whole line with `FILTER NOT EXISTS`. Breaker 2 is now open *and* closed. RDF does not mind. Your power flow does. A shape with `sh:maxCount 1` catches it.
:::

## Check before you apply

Breaker 4 did not change, although the difference model mentions it. Look closer:

<cim-example src="check-difference.rq"></cim-example>

The sender wanted to remove "closed", but our Breaker 4 is not closed. It wanted to add "open", but it is already open. The result looks right by accident. The message is clear: this difference was made for a *different* old model than the one we have. Perhaps an update in between got lost.

A difference is worth nothing without its exact base. So:

- Read `md:Model.Supersedes` and make sure that you have exactly this model.
- Run the check above. Each removed statement must exist, and each added statement must be new.
- Validate the *result*. The difference alone is never a complete model.

## When is it worth it?

Differences are attractive for large models with small changes. They also make the receiver responsible for the history: lose one, and everything after it is wrong. A full model is larger, but you can always start with it. Ask your partners what they support before you plan with differences.

*Sources: IEC 61970-552; ENTSO-E CGM Building Process Implementation Guide, version 2.0, on applying difference files.*

Next: [Two people, one grid](./parallel-plans)

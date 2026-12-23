# Check the breakers

The query on the [previous page](./find-the-breakers) showed a dash for Breaker 3. A person can see that. A machine needs a rule.

SHACL is a language for such rules. A rule is called a shape. This shape says: each breaker has exactly one value for `cim:Switch.open`, and the value is true or false.

<cim-example src="breaker-shapes.ttl"></cim-example>

The result names the object that breaks the rule (the focus node), the kind of rule, and the property. Breaker 1 and Breaker 2 are fine, so they do not appear.

## Break it

- Change `cim:Switch.open` to `cim:Switch.opne` and run the shape again. Now every breaker fails. The shape cannot know that you made a typing error. It only sees that nobody has a value for this property.
- Change `sh:targetClass cim:Breaker` to `sh:targetClass cim:Braker`. Now there are no violations at all. That is the dangerous version of the same typing error: a shape that checks nothing always succeeds.

You will meet more rules in [What does "valid" mean?](./validity)

Next: [Everything is a triple](./what-is-rdf)

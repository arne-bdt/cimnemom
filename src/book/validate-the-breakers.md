# Check the breakers

So far, you looked for problems yourself. You read a table and noticed that something was strange. A machine cannot be surprised. It needs a rule.

SHACL is a language for such rules. A rule is called a shape. This shape says: each breaker has exactly one value for `cim:Switch.open`, and the value is true or false.

<cim-example src="breaker-shape.ttl"></cim-example>

No results. All 439 breakers of Svedala follow the rule.

## Read the shape

- `sh:targetClass cim:Breaker`: check each breaker.
- `sh:path cim:Switch.open`: look at this property.
- `sh:minCount 1` and `sh:maxCount 1`: there must be exactly one value.
- `sh:datatype xsd:boolean`: it must be true or false.
- `sh:message`: say this when it goes wrong.

Below the shape is a list of graphs. The rule can only see the data in these graphs, and it sees them as one. We need two of them: EQ and SSH. Here, we knew that. [Later](./validity#who-tells-you-which-graphs), you see how a program can find out.

## Break it

A check that finds nothing is boring, and suspicious. Does it work at all? Change something and find out.

- Change `cim:Switch.open` to `cim:Switch.opne`. Now every breaker fails. The shape cannot know that you made a typing error. It only sees that nobody has a value for this property. The table shows the object that breaks the rule (the focus node), the kind of rule, and the property.
- Reset. Change `cim:Breaker` to `cim:Braker`. No results. That is the dangerous version of the same typing error: a shape that checks nothing always succeeds.
- Reset. Remove `cgmes:model:SSH` from the list of graphs. Every breaker fails again. The data is fine, but the rule cannot see it.

The second case is the reason for a good habit: test each new rule with data that must fail.

Next: [What does "valid" mean?](./validity)

# What does "valid" mean?

"The file is valid." A comforting sentence, until you ask: valid against what?

Think of a letter. It can have correct spelling, correct grammar, a sensible message, and still be a lie. Grid models are the same. We climb the ladder with one small and quite broken model.

## Step 1: are the values there?

Is each required value present? Is it a number where a number must be? ENTSO-E generates such rules directly from the profile, and calls them "simple" constraints.

<cim-example src="required-values.ttl"></cim-example>

One breaker has no normal position. Another one says "closed" where the profile wants true or false. A person understands it. A program does not, and that is the point of a standard.

## Step 2: do the pieces fit?

Now we look at connections. Does a breaker have two sides? Does each terminal lead to a node that exists?

<cim-example src="connections.ttl"></cim-example>

The second result needs care. The node is not in *this* data. If it is in the boundary model, everything is fine, and we only validated too little. A shape sees the data that you give it, and nothing else. Whenever a reference crosses profiles, decide first which models belong into the check.

## Step 3: can this be true?

The model is complete and connected. Is it also reasonable?

<cim-example src="plausible-values.ttl"></cim-example>

These rules contain SPARQL inside SHACL, because they compare two values. The first one is a rule from the CGMES vocabulary: end 1 of a transformer has the highest voltage. The second one is our own rule of thumb for overhead lines, so it is only a warning. SHACL knows three levels: `sh:Violation`, `sh:Warning` and `sh:Info`. The table on this page does not show the level, but a full SHACL report does. Use the levels. If everything is an error, people stop reading.

::: tip Try it
The limit of 0.05 ohm per km is a guess. Change it to 0.5. Now an innocent line gets a warning too. A rule of thumb needs a good thumb.
:::

## Step 4: does it calculate?

A model can pass each shape, and the power flow still finds no solution. Or it finds one with 40 kV in a 110 kV grid. No shape replaces the calculation.

ENTSO-E sorts all these questions for its common grid model process into eight levels. The rules in that document are for CGMES 2.4, but the order makes sense for each version:

| Level | Question |
|---|---|
| 1 | Is the file name correct? |
| 2 | Are the syntax and the header correct? |
| 3 | Is each file correct on its own? |
| 4 | Can we put the files together? |
| 5 | Do the profiles agree with each other? |
| 6 | Are the values plausible? |
| 7 | Do the neighbours agree with each other? |
| 8 | Does the power flow converge, and is the result plausible? |

The order saves time. Nobody needs a power flow for a file that has no header.

## What no rule can find

If the state says that a breaker is closed, and the breaker outside is open, the model is valid on all eight levels. It is just wrong. Valid means "follows these rules". It never means "true".

And when a check reports no problems, ask one more question: did it check anything? You have met the [shape with the typing error](./validate-the-breakers#break-it).

*Sources: ENTSO-E Quality of CGMES Datasets and Calculations, version 4.1.4, for the levels; ENTSO-E Application Profiles, version 3.0.2, for the constraints.*

Next: [The SPARQL cookbook](./cookbook)

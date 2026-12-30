# What does "valid" mean?

"The file is valid." A comforting sentence, until you ask: valid against what?

Think of a letter. It can have correct spelling, correct grammar, a sensible message, and still be a lie. Grid models are the same. So let us check them step by step.

Svedala is too well made for this page. So we took Hammarvattnet and broke it. **The errors in Hammarvattnet are ours**, and not a part of the ENTSO-E data.

## Step 1: are the values there?

Is each required value present? Is it a number where a number must be? ENTSO-E publishes such rules for each profile.

<cim-example src="required-values.ttl"></cim-example>

One breaker has no normal position. Another one says "closed" where the profile wants true or false. A person understands it. A program does not, and that is the point of a standard.

## Step 2: do the pieces fit?

Now we look at connections. Does a breaker have two sides? Does each terminal lead to a node that exists?

<cim-example src="connections.ttl"></cim-example>

The second result needs care. The node is not in *this* data. If it is in the boundary model, everything is fine, and we only validated too little. Whenever a reference crosses profiles, decide first which graphs belong in the check.

## The border needs a check too

A [boundary](./boundaries) is a model like any other. This check uses the real, unchanged data. Does each point have a node and a border? Are the two sides of a border different?

<cim-example src="boundary-rules.ttl"></cim-example>

All points are complete. But one border has the country code `EH` on both sides, although its name says Espheim and Svedala. This is a small slip in the published test data. No calculation needs the code, so no calculation complains.

The list of graphs below the example contains only the boundaries. To check the equipment for missing nodes, as in step 2, write the equipment *and* the boundaries there.

## Step 3: can this be true?

The model is complete and connected. Is it also reasonable?

<cim-example src="plausible-values.ttl"></cim-example>

This rule comes from the CGMES vocabulary: end 1 of a transformer has the highest voltage. We exchanged the two voltages of our transformer, so the rule finds it.

This rule looks different from the others. The simple words of SHACL look at one value at a time, and here we compare the values of two objects. So the rule contains a SPARQL query. Read it like this:

- `sh:sparql` says: the rule is a query. The text of the query follows `sh:select`.
- `$this` is the object that the rule checks at the moment. `sh:targetClass` supplies all of them, one after the other.
- **Each row of the result is an error.** So the query describes the wrong case, and not the correct one. No row means that all is good.
- The query is a text of its own, so it has its own `PREFIX` lines. Published rules often use `sh:prefixes` for this. Many of them also return `?value`, and the report then shows this value.

Now a rule of our own, for the real Svedala. The reactance of an overhead line is usually well below 1 ohm for each kilometre. Do the [ten metres of line CL13](./dictionary#values-and-their-units) make sense?

<cim-example src="line-length.ttl"></cim-example>

They do not, and CL13 is not alone: 90 of 97 lines fail. All lines inside Svedala have a length of 0.01 km. Only the seven lines to the neighbours have a real one. The 0.01 must be a placeholder. The power flow does not need the length, so nobody noticed or cared. But a program that calculates the cost of a line from this value is in trouble.

The rule is only a warning. SHACL knows three levels: `sh:Violation`, `sh:Warning` and `sh:Info`. The first column of the table shows the level. Use the levels. If everything is an error, people stop reading.

## Step 4: does it calculate?

A model can pass each shape, and the power flow still finds no solution. Or it finds one with 40 kV in a 135 kV grid. No shape replaces the calculation.

For its common grid model process, ENTSO-E has a guide that sorts all these questions into eight levels. The rules in it are for CGMES 2.4, but the order makes sense for each version:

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

## The rule that sees nothing

This shape asks each `cim:Switch` for its normal position. We know that one breaker has none. Run it:

<cim-example src="switch-shape.ttl"></cim-example>

No results, and it is wrong. You know this trap from the [classes](./classes): nothing in the data says that a breaker is a switch. By the SHACL standard, a shape also applies to all subclasses, but only if the class tree is in the data that you validate.

::: tip Try it
Add ` cgmes:schema:EQ` to the list of graphs. Now the rule knows the tree, and it finds the breaker.
:::

Not all tools do this in the same way. The shapes that ENTSO-E publishes for CGMES 3.0 avoid the question and name each class: `sh:targetClass cim:Breaker, cim:Disconnector, …`. The list is longer, and it works everywhere. But somebody must keep it complete.

## Who tells you which graphs?

Three times now, a check needed more data than you first thought: the state of the breakers, the boundary, and the class tree. Each time, somebody had to know it. A program cannot guess it, and a missing graph often gives no error. So the profile itself needs a label that says: "to understand me, you also need these".

There is a vocabulary for such labels. The W3C published it in 2019, and its short name is DX-PROF. ENTSO-E already supplies one small file in this form for each profile of CGMES 3.0. It is RDF, so you can ask it:

<cim-example src="profile-needs.rq"></cim-example>

SSH builds on EQ. Power flow results build on three profiles. The equipment stands alone.

The same file also lists what belongs to a profile, and gives each part a role. `vocabulary` is the dictionary, with the class tree that we just missed. `constraints` and `validation` are files with SHACL rules.

<cim-example src="profile-files.rq"></cim-example>

With this, a program can do the work alone. You say "check this SSH". It finds the rules, sees that it also needs EQ, and loads the two dictionaries.

::: warning Not everything is there yet
- **The boundary is missing.** The description of EQ names no other profile. So nobody warns you about the lost node from step 2.
- **The Network Code profiles have descriptions too**, for example for contingencies and remedial actions. But as of December 2026, none of them says which other profiles it needs. A contingency without its grid is only half of the story.
- **A label is about profiles, not about files.** It says "EQ". It does not say whose EQ, or for which hour. For that, you still need the [model header](./model-header).
:::

This is the direction for the future. ENTSO-E's specification for metadata expects that the header of a dataset names the description of its profile. The receiver then knows all the rules that apply, without a list in an e-mail. Until each description is complete, treat it as a good start, and still ask: is all the data here?

## What no rule can find

If the state says that a breaker is closed, and the breaker outside is open, the model is valid on all eight levels. It is just wrong. Valid means "follows these rules". It never means "true".

And when a check reports no problems, ask one more question: did it check anything?

*Sources: ENTSO-E Quality of CGMES Datasets and Calculations, version 4.1.4, for the levels; ENTSO-E Application Profiles, version 3.0.2, for the constraints and the descriptions of the profiles; ENTSO-E Network Code Application Profile Library; ENTSO-E Metadata for Dataset and Distribution Specification, version 2.4.0; W3C, [The Profiles Vocabulary](https://www.w3.org/TR/dx-prof/), a Working Group Note of 2019.*

Next: [The SPARQL cookbook](./cookbook)

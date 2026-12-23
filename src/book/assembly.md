# Neighbours: assemble several grids

Power does not stop at the border. Models do. Each grid operator describes its own grid in an individual grid model (IGM). Somebody then puts the pieces together into a common grid model (CGM). It is a jigsaw puzzle, and the edges must fit.

## The agreed edge

Both sides first agree on the points where they meet. These points are in a separate small model, the boundary (profile EQBD). It belongs to neither side. A `eu:BoundaryPoint` marks a connectivity node as such a meeting point.

```
Norvia                  boundary                 Estmark
line ── terminal ──►  node X1  ◄── terminal ── line
```

The trick is the shared identifier. Both models point to the same node X1. Merge the triples, and the two lines are connected. No glue is needed. If one side invents its own X1, the merged model looks complete and has a hole in the middle.

The prefix `eu:` is no typing error. The boundary point is a European extension of CIM and lives in the namespace `http://iec.ch/TC57/CIM100-European#`.

## Does everybody show up?

Each boundary point needs a line from both sides. Count them:

<cim-example src="boundary-sides.rq"></cim-example>

X3 has one side only. Perhaps Estmark forgot the line. Perhaps it is not built yet in their model. Both files are valid on their own, so only this check across models finds it.

::: tip Try it
Return the names instead of the number: use `SELECT ?point ?name`, add `cim:IdentifiedObject.name ?name` to the line, and remove `GROUP BY`. Which line is alone?
:::

## Does everybody tell the same story?

While Norvia works alone, it does not know the grid of Estmark. It puts a `cim:EquivalentInjection` at the boundary: "the rest of the world gives me this much power here". Estmark does the same from its side.

What leaves one grid must arrive in the other. So the two values must have the same size and opposite signs:

<cim-example src="boundary-balance.rq"></cim-example>

- X1 is fine. Norvia receives 96.5 MW and Estmark sends 96.5 MW.
- At X2, 7.5 MW get lost at the border. Usually the two sides made their forecasts at different times.
- At X3, there is no partner. A sum with a missing value is missing too. It is not 12.

Such a difference is normal when the individual models arrive. The merging process must align the values before it calculates the flow of the whole grid.

## Before you merge

- Do all models use the same version of the boundary? Compare `md:Model.DependentOn` in the [headers](./model-header).
- Do they describe the same moment? Compare `md:Model.scenarioTime`.
- Do two models describe the same object? Outside the boundary, the answer must be no.
- Keep each model in its own graph. When the sum is wrong, you want to know whom to call.

*Sources: ENTSO-E Boundary and Common Data Exchange Specification, version 1.0.0; ENTSO-E CGM Building Process Implementation Guide, version 2.0.*

Next: [Send only the changes](./differences)

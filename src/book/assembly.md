# Neighbours: assemble several grids

Power does not stop at the border. Models do. Svedala describes only Svedala, and its neighbour Belgovia describes only Belgovia. Now somebody puts the pieces together. It is a jigsaw puzzle, and the edges must fit.

## The agreed edge

Both sides first agree on the points where they meet. These points are in a separate small model, the boundary. It belongs to neither side. In this book, it is in the graph `cgmes:model:EQBD:Svedala-Belgovia`.

```
Svedala                 boundary                Belgovia
line ── terminal ──►  common node  ◄── terminal ── line
```

The trick is the shared identifier. Both models point to the same node. Merge the triples, and the two lines are connected. No glue is needed. If one side invents its own node, the merged model looks complete and has a hole in the middle.

## Does everybody show up?

Two boundary models are loaded, and two grids. For each boundary point, who has a line there?

<cim-example src="boundary-sides.rq"></cim-example>

- The three `Bouchala` points are fine. A line arrives from each side.
- The four `Parila` points have a line from Svedala only. This is the border with Espheim, and nobody gave us the model of Espheim. In a real process, you now ask for it.
- `Madgar4-Leyva1` has no line at all. The boundary knows a point that neither model uses.

Each file is correct on its own. Only a check across all models finds the gaps.

::: tip Try it
Remove the word `OPTIONAL` together with its braces and keep the lines inside. How many rows are left? And why is this version of the query dangerous?
:::

## Does everybody tell the same story?

While Svedala works alone, it does not know the grid of Belgovia. It puts a `cim:EquivalentInjection` at the boundary: "the rest of the world takes this much power here". Belgovia does the same from its side.

What leaves one grid must arrive in the other. So the two values must have the same size and opposite signs:

<cim-example src="boundary-balance.rq"></cim-example>

The first two points are perfect. The third one has a difference of 0.02 MW. That is nothing, and it is still interesting: the first two numbers were matched, and the third one probably was not.

In real life, the differences are much larger when the individual models arrive, because the two sides made their forecasts separately. The merging process must align the values before it calculates the flow of the whole grid.

## Before you merge

- Do all models use the same version of the boundary? Compare `md:Model.DependentOn` in the [headers](./model-header).
- Do they describe the same moment? Compare `md:Model.scenarioTime`.
- Do two models describe the same object? Outside the boundary, the answer must be no. Check it:

<cim-example src="shared-identifiers.rq"></cim-example>

Zero rows. For once, this is what we want.

- Keep each model in its own graph. When the sum is wrong, you want to know whom to call.

::: details Boundary points have a new address
Older boundary models mark the common points with `eu:BoundaryPoint`. The boundary models of this book follow the newer ENTSO-E specification and use `nc:BoundaryPoint` from a different namespace. If your query finds no boundary points, look at the prefix first.
:::

*Sources: ENTSO-E Boundary and Common Data Exchange Specification, version 1.0.0; ENTSO-E CGM Building Process Implementation Guide, version 2.0.*

Next: [Send only the changes](./differences)

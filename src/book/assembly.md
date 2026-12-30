# Neighbours: assemble several grids

Power does not stop at the border. Models do. Svedala describes only Svedala, and its neighbour Belgovia describes only Belgovia. Now somebody puts the pieces together. It is a jigsaw puzzle, and the edges must fit.

## The agreed edge

The [boundary](./boundaries) contains the points where both sides meet. The trick is the shared identifier. Both models point to the same node. Merge the triples, and the two lines are connected. No glue is needed.

You [already know](./boundaries#does-everybody-show-up) the first question: does each side have a line at each point? For the border between Svedala and Belgovia, the answer is yes. So we can go on.

## Does everybody tell the same story?

While Svedala works alone, it does not know the grid of Belgovia. It puts a `cim:EquivalentInjection` at the boundary: "the rest of the world takes this much power here". Belgovia does the same from its side.

What leaves one grid must arrive in the other. So the two values must have the same size and opposite signs:

<cim-example src="boundary-balance.rq"></cim-example>

The first two points are perfect. The third one has a difference of 0.02 MW. That is nothing, and it is still interesting: the first two numbers were matched, and the third one probably was not.

In real life, the differences are much larger when the individual models arrive, because the two sides made their forecasts separately. The merging process must align the values before it calculates the flow of the whole grid.

## Before you merge

- Do all models use the same version of the boundary and of the common data? Compare `md:Model.DependentOn` in the [headers](./model-header).
- Do they describe the same moment? Compare `md:Model.scenarioTime`.
- Do two models describe the same object? Outside the boundary, the answer must be no. Check it:

<cim-example src="shared-identifiers.rq"></cim-example>

Zero rows. For once, this is what we want.

- Keep each model in its own graph. When the sum is wrong, you want to know whom to call.

*Sources: ENTSO-E Boundary and Common Data Exchange Specification, version 1.0.0; ENTSO-E CGM Building Process Implementation Guide, version 2.0.*

Next: [Send only the changes](./differences)

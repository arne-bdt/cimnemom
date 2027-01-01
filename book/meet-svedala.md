# Meet Svedala

This is Svedala. You will spend the rest of the book there.

<SvedalaMap />

Svedala is a synthetic grid. ENTSO-E publishes it as a part of ReliCapGrid, a set of models for testing software. In the north, rivers drive the generators. The middle needs the most power. So the power flows south.

## Take the tour

Press **Run**. Never mind how the query works, that comes later. This one lists all substations with their region.

<cim-example src="svedala-substations.rq"></cim-example>

There are 56 of them. The regions are called zones: `ZON_NORR` is the north, `ZON_MITT` the middle and `ZON_SYDVÄST` the southwest. The two `TYPNÄT` zones are typical regional and local networks with 50 kV and 10 kV.

## Who makes the power, and who takes it?

<cim-example src="power-balance.rq"></cim-example>

The query counts and adds. You learn that [later](./count-and-add). A negative number means that power goes *into* the grid. So 33 machines supply 9,073 MW. The 73 loads take 8,243 MW, and 623 MW leave Svedala through seven lines to its neighbours.

This does not add up. About 208 MW are missing. Where are they?

<cim-example src="svedala-losses.rq"></cim-example>

These megawatts heat the air around lines and transformers. Engineers call them **grid losses**. Almost everything is accounted for, and you have just done your first plausibility check of a grid model.

## Meet your home substation

Nobody knows a grid of 56 substations by heart. One small station is easier. At the bottom of the map, at the end of a thin line, is Hammarvattnet:

<HammarvattnetDiagram />

Two lines arrive with 50 kV. A transformer brings the voltage down to 10 kV. There, a small hydro generator produces 4.2 MW, a load takes 0.75 MW, and the rest goes out into the grid.

We come back to this place again and again: we look for its breakers, walk through it, plan maintenance in it and, near the end, break it.

::: tip Try it
In the first query, change `ORDER BY DESC(?voltageLevels) ?substation` to `ORDER BY ?region ?substation`. Which region has the most substations?
:::

Next: [Objects, classes and associations](./objects)

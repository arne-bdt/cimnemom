# Transformers and voltage control

A line connects two places with the same voltage. A transformer connects two voltages. It is also the tool that keeps the voltage right, because an operator can change its ratio while it is in service.

Let us take one: `FT42_T401` in Norrås. It connects 400 kV to 130 kV.

## The ends do the work

<cim-example src="transformer-ends.rq"></cim-example>

A `cim:PowerTransformer` is almost empty. It has a name and a place. The electrical values belong to its **ends**, one `cim:PowerTransformerEnd` for each winding. Each end has its own terminal, and that is how the transformer gets into the grid. A transformer with three windings simply has three ends.

End 1 is the end with the highest voltage. The value `ratedU` is the voltage for which the winding was made. It is 135 kV at end 2, although the bus belongs to the 130 kV grid. The two numbers of the ends give the ratio, and not the nominal voltages of the buses.

Look at `x`: 2.67 Ω at end 1 and 0 at end 2. The second value is not missing. With two windings, a model gives the impedance of the complete transformer at end 1, seen from the high-voltage side. A program that takes only end 2 finds a transformer without any impedance.

## The tap changer

Some windings have **taps**. These are connection points at different places of the winding. The tap in use decides how many turns of the wire count. The device that selects a tap is the **tap changer**. With each tap, the ratio changes by a small step:

<cim-example src="tap-positions.rq"></cim-example>

Only 11 transformers of Svedala have one. The facts are in three profiles again:

| Profile | It says |
|---|---|
| EQ | Which steps exist, which one is neutral, and how much one step changes |
| SSH | The step that we assume before the calculation |
| SV | The step that the calculation found |

At the neutral step, the rated voltages are correct as they are. Each step away from it changes the voltage of *its own end* by `stepVoltageIncrement`, in per cent. `FT42_T401` is 12 steps below neutral, with 1 % for each step. So the factor is 0.88.

**Check it by hand.** The 400 kV bus of Norrås has 446.3 kV. The other side must have approximately

446.3 · (135 · 0.88) / 400 = 132.6 kV

And SV says 132.571 kV. Now you know that you understood the ratio correctly.

::: warning At which end is the tap changer?
The column `end` matters. `FT42_T401` has its taps at end 2, so a lower step gives a lower voltage there. `ST5_T1` has them at end 1. There, a lower step gives a *higher* voltage at end 2. Exchange the two, and your voltage control goes in the wrong direction.
:::

## Who controls the voltage?

Nobody wants to turn the tap changer by hand. A `cim:TapChangerControl` does it. It has a target and watches one terminal. For a tap changer, a target is always a band, because the steps are not infinitely small. With a target of 100 kV and a dead band of 2 kV, everything from 99 to 101 kV is good.

Does each control reach its target?

<cim-example src="voltage-targets.rq"></cim-example>

Five of ten do not. The four large transformers all want approximately 130 kV and get more than 132 kV. Is the calculation wrong?

Look at the table of the tap positions again. These four are at step 1, and 1 is the lowest step. The control did everything it could. The 400 kV grid is so high at this moment that the taps are not sufficient. This is a real message to an engineer: look at the voltage of the 400 kV grid, and not at the transformer.

`ST6_T1` is a different case. It misses its band only by 0.04 kV, and it still has free steps. The data does not tell us why the program stopped there.

::: tip Try it
`cim:TapChangerControl` is a special kind of `cim:RegulatingControl`. Generators and shunt compensators use the general class. Write `cim:RegulatingControl` in the first pattern, and remove the line with `targetDeadband` and the two lines with `BIND`. Take `?band` and `?result` out of the query too. Two rows have a target of 0, at a bus with more than 400 kV. What do they control? The property `cim:RegulatingControl.mode` in EQ tells you. The generators in this list get [their own page](./generators).
:::

A control can also be off. `cim:RegulatingControl.enabled` in SSH says so, and the query above asks only for controls that are on. The one that is missing in the table with the targets is `XT201-T1`. Before you wonder about a voltage, look at this value.

*Source: classes and properties of the CGMES 3.0 vocabularies (IEC 61970-600-2). The sign and the unit of each value are in the [dictionary](./dictionary).*

Next: [Generators and their voltage](./generators)

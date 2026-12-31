# Read a power flow result

You know what is built, and you know which switches are closed. Where does the power go? Nobody tells the lines how much to carry. Physics decides, and a **power flow** calculates the answer.

## What goes in, what comes out

A power flow calculates the grid at one moment, in a steady state. It needs three things:

| Input | It answers | Example |
|---|---|---|
| EQ | What is there? | The resistance of a line |
| SSH | What do we assume? | The load of a town, the output of a generator, the position of a switch |
| TP | What is one bus? | A [topology processor](./topology#from-nodes-to-buses) makes it from the switches. Many tools do this as their first step. |

The unknown values are the voltages: one magnitude and one angle for each bus. As soon as you know them, you can calculate each flow with a formula. The result is the SV profile. These are its objects in Svedala:

| Class | Objects | Meaning |
|---|---|---|
| `cim:SvVoltage` | 118 | Size (kV) and angle (degrees) of the voltage at a topological node |
| `cim:SvPowerFlow` | 2,409 | Active power (MW) and reactive power (Mvar) at a terminal |
| `cim:SvTapStep` | 11 | The position of a tap changer of a transformer |
| `cim:SvShuntCompensatorSections` | 46 | How many sections of a compensator are on |
| `cim:SvSwitch` | 1,470 | The [position of a switch](./switch-state) in the calculation |
| `cim:SvStatus` | 1,916 | Is this equipment in service in the calculation? |
| `cim:TopologicalIsland` | 2 | Buses that are connected with each other |

None of these objects has a name that helps you. An SV object is a sticky note on something from EQ or TP. Without these profiles, it is only a number.

## Start with the voltages

These are the ten highest voltages of the 400 kV grid. The last column compares each one with the nominal voltage:

<cim-example src="power-flow-voltages.rq"></cim-example>

454 kV! In most of Europe, the usual range for a 400 kV grid ends at 105 %, and that is 420 kV. So the calculation is mathematically fine, and the grid is not. Luckily, this is test data, and no equipment was damaged.

::: tip Try it
Change `DESC(?percent)` to `?percent`, and remove the line with `FILTER`. Now you see the lowest voltages of all buses. The lowest one has 96.2 %.
:::

The angle is less familiar, but it tells more about the flow. Active power usually goes from the bus with the larger angle to the bus with the smaller one. Think of water that runs downhill. Only the *difference* has a meaning. So somebody must say where zero is.

## Islands, and the bus where zero is

A topological island is a group of buses with a connection between them. Each island has one bus as its angle reference, `cim:TopologicalIsland.AngleRefTopologicalNode`. This query starts with all buses of TP and looks for their islands:

<cim-example src="power-flow-islands.rq"></cim-example>

Read it from the bottom:

- `Island_002` has two buses. It is the tie line `TieLine_SD_BO3` with a voltage from the other side of the border. Its end in Svedala is not connected to the rest of the grid.
- `Island_001` is the main grid, with 116 buses.
- The first row has no island. These 119 buses have no voltage, and one of them is the lonely [busbar C130](./topology#from-nodes-to-buses) in Storfors.

A missing voltage does not mean 0 kV. It means that the calculation says nothing about this bus. Do not fill the gap with a zero.

## Somebody must pay the difference

Before the calculation, nobody knows the losses. So nobody can say in advance how much all generators must produce together. The usual trick: one place does not keep its assumed value and takes the difference. It is called the **slack**. Some tools share the difference between several generators.

We find it when we compare the assumption in SSH with the result in SV:

<cim-example src="power-flow-slack.rq"></cim-example>

Only one machine is different. `HÄLLAN_G1` was assumed to produce 493 MW and produces 94 MW. (Why does the table show a minus sign? See the next section.) Its bus is also the angle reference, with exactly 0 degrees. The two jobs often go together, but they are not the same: one is about megawatts, and the other one is about angles.

Now look at the size. The slack moved by 399 MW, and all other machines kept their values. The assumptions did not fit together: they had 399 MW too much generation, although the losses are already included. A large slack is a good reason to look at the inputs again.

## Which way does it flow?

`cim:SvPowerFlow.p` belongs to a terminal, and [its sign is a direction](./numbers#the-sign-is-a-direction). Positive means: from the bus into the equipment. So a load is positive, and a generator is negative. A line has two terminals, so it has two values:

<cim-example src="power-flow-line-ends.rq"></cim-example>

At end 1, the line CL1 takes 491.567 MW from its bus. At end 2, it has −480.449 MW, so it gives power back. The flow is from end 1 to end 2, from 14.3 to 2.6 degrees. Downhill.

<DownhillLine />

In FL11, the flow is from end 2 to end 1. The numbers of the ends say nothing about the direction. Only the sign does.

**Add the two values**, and you have the losses:

- CL1: 491.567 − 480.449 = 11.118 MW
- FL11: 410.045 − 391.892 = 18.153 MW

This heats the air. For the active power, the sum must not be negative, because a line does not produce energy. Do the same with the last column, and you get −50 Mvar for CL1. That is not an error. A long line is also a capacitor. As long as it carries less than its natural load, it supplies reactive power. At 400 kV, this can be true for several hundred megawatts.

The [cookbook](./cookbook#which-lines-lose-the-most) finds the lines with the largest losses. For the whole grid, you saw the sum in [Meet Svedala](./meet-svedala#who-makes-the-power-and-who-takes-it): 208 MW.

## How full is a line?

For the loading, you need a current and a limit. SV has no current, so calculate it from power and voltage as in [Numbers that lie](./numbers#is-the-line-overloaded). Then divide it by the permanent limit. A line has a different current at each end, and the larger one counts.

<cim-example src="power-flow-loading.rq"></cim-example>

SPARQL has no square root, so the last column is the *square* of the loading. A value above 1 is an overload. The root of 1.183 is 1.09: CL5 carries 109 % of its limit. The next line has 0.514, and that is 72 %.

::: tip Try it
Change `MAX(?square)` to `MIN(?square)` in the `SELECT` line and in the `ORDER BY` line. Now the end with the smaller current counts. What does CL5 look like from there?
:::

## Did it converge?

There is no direct formula for the voltages. A tool starts with a guess, looks at the error at each bus, improves the guess, and repeats this. When the error at each bus is below a small tolerance, the calculation has **converged**. It has a solution.

Sometimes the error does not get smaller. Then the calculation *diverges*, and there is no result that you can use. Typical causes:

- The grid cannot carry the assumed power. This is a real finding about the grid.
- An input is wrong: a load in kW instead of MW, or a resistance with a lost decimal point.
- An island has no generator that controls the voltage.
- The first guess was too far away. A different start can help.

What do you see in the data? Perhaps no SV model at all, or voltages for only some of the islands. `cim:SvStatus.inService` does not answer the question. Its description says that the equipment can be in service, although nobody solved its island. So count the voltages, as in the example with the islands.

And the other way round: converged does not mean good. The result of Svedala has 454 kV and an overloaded line. The calculation accepts both.

## What if a line fails?

A grid without an overload can still be in danger. Imagine two transformers side by side, each at 70 % of its limit. One of them fails. Its power does not disappear, it takes the other way, and the second transformer now carries approximately 140 %. If the protection switches this one off too, the next element gets even more. Large blackouts start like this.

So an operator asks a second question after each power flow: *does the grid survive the failure of any single element?* This is the **N-1 criterion**: of the N elements, one is absent. European rules make it a daily duty of the transmission system operators.

There is no trick in the data for this. A tool takes away one element, calculates the power flow again, compares the result with the limits, and puts the element back. Then it does the same with the next one. A grid with 9,000 elements needs 9,000 power flows.

Three kinds of answers are bad news:

- **An overload or a wrong voltage** somewhere else in the grid.
- **A part of the grid without a supply**, because the element was its only connection.
- **No solution at all.** The calculation diverges, and perhaps the real grid does too. Look at such a case first.

A limit for a short time helps here. If the second transformer can carry 140 % for ten minutes, the operator has ten minutes to act. This is why a limit in EQ has a type with a [duration](./numbers#is-the-line-overloaded).

[Work with cimnemom](./work-with-cimnemom#calculate-a-power-flow) shows a server that does these calculations.

## A result has an expiry date

An SV model answers one question: what happens with *exactly this* EQ, SSH and TP? Its [header](./model-header#follow-the-chain) names the TP model that it needs, and this one leads to the SSH and the EQ.

Now somebody changes one load in SSH. The SV file is still valid and still has a date. But it describes a grid that nobody assumes any more. Each voltage can be different, also far away from the change. If a switch moved, the buses can change too, and some notes of SV stick to nothing.

So there are three rules:

- Never combine a result with newer inputs. [The result that is too old](./model-header#the-result-that-is-too-old) shows this trap in the data of Svedala.
- After each change of an input, calculate again.
- Do not correct a value in SV by hand. Change the input.

A server for models can watch this for you. [Work with cimnemom](./work-with-cimnemom#calculate-a-power-flow) shows one that leaves out old results and calculates new ones.

*Sources: descriptions in the CGMES 3.0 vocabularies of the [ENTSO-E Application Profiles Library](https://github.com/entsoe/CGMES-AP) (IEC 61970-600-2). IEC 61970-456 describes solved states. The voltage ranges and the N-1 criterion are in [Regulation (EU) 2017/1485](https://eur-lex.europa.eu/eli/reg/2017/1485/oj), Annex II and Article 35.*

Next: [The border between two grids](./boundaries)

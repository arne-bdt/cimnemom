# Generators and their voltage

A generator does two jobs. It supplies megawatts, and it holds the voltage at its connection. CIM describes the two jobs with different objects, and a third object says what the target is.

## One generator, two objects

| Object | It answers | Example of a value |
|---|---|---|
| `cim:GeneratingUnit` | Where does the power come from, and how much is possible? | `maxOperatingP` |
| `cim:SynchronousMachine` | What is connected to the grid? It has the terminal. | `ratedS`, `minQ`, `maxQ` |

There is one class of units for each source: hydro, thermal, nuclear, wind and solar. One unit can have more than one machine. This is why the two are separate.

These are the machines of Svedala that are in service:

<cim-example src="generating-units.rq"></cim-example>

One machine has no unit. Is this an error? No. `DALBO_G1` has the type `condenser`: it turns without a turbine, supplies no megawatts and only helps with the voltage. If you look for generators only through their units, you miss it.

## Who holds the voltage?

The machine does the work, but the target is in an object of its own, the `cim:RegulatingControl`:

```
machine ──► regulating control ──► terminal
            target 18.7 kV         here we measure
```

The arrows are associations. So several machines can share one control, and the terminal can be at a different place than the machine. Here are the two machines of Norrsele:

<cim-example src="machine-controls.rq"></cim-example>

There are two on/off values for one function, both in SSH. `?takesPart` is `cim:RegulatingCondEq.controlEnabled`: does this machine take part? `?enabled` is `cim:RegulatingControl.enabled`: is the control on at all? A machine controls the voltage only if **both** say true. The control of `NORRSELE_G2` is off, although the machine says true. A program that reads only one of the two gets it wrong.

## A target is only a wish

A machine holds the voltage with reactive power. To raise the voltage, it supplies more. To lower it, it takes some from the grid. Both have a limit, `maxQ` and `minQ`. What does the calculation say?

<cim-example src="reactive-limits.rq"></cim-example>

Compare `?supplied` with `?minQ`:

- **Good, 14 machines.** They are between their limits and have exactly the target voltage.
- **Too high, 14 machines.** Each of them is at its lower limit. It cannot take more reactive power, and some machines may not take any. So the voltage stays too high. This fits the [very high voltages](./power-flow#start-with-the-voltages) of the 400 kV grid.
- **Too low, 5 machines.** They are at the lower limit too, and this does not make sense. Their voltage is too low, so they should supply more, and they have a lot of room. The calculation accepted a state that a real controller would leave.

None of these rows is an invalid value. You see the problem only when you put target, result and limit next to each other.

::: warning Mind the sign
SSH and SV count reactive power as [flow into the equipment](./numbers#the-sign-is-a-direction). The limits count the other way round, as power that the machine supplies. So the query changes the sign of `q` before you compare.
:::

::: tip Try it
In the SSH part, write `?control cim:RegulatingControl.enabled false .` below the line with `inService`. One machine is left. It still has exactly its target, although its control is off. Did the program that calculated this result look at both values?
:::

## Traps

- **Look at `inService` first.** Six machines are out of service. Five of them have a target of 0.001 kV, and two still have a power in SSH, together 400 MW. If you add the generation without this check, you count power that nobody produces.
- **A deadband only belongs to steps.** If `cim:RegulatingControl.discrete` is false, as for all machines here, ignore `targetDeadband`. [Tap changers](./transformers#who-controls-the-voltage) need it.
- **An injection is not a generator.** The `cim:EquivalentInjection` objects at the [border](./assembly) replace the neighbours. In Svedala, they have a fixed power and do not control a voltage.

*Sources: descriptions in the CGMES 3.0 vocabularies of the [ENTSO-E Application Profiles Library](https://github.com/entsoe/CGMES-AP) (IEC 61970-600-2), and its rules for the sign of the reactive limits. ENTSO-E Quality of CGMES Datasets and Calculations, version 4.1.4, on the two on/off values of a control.*

Next: [Read a power flow result](./power-flow)

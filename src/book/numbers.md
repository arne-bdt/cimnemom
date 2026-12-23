# Numbers that lie

Which is more, 20 or 110? Ask a computer that thinks both are text:

<cim-example src="text-or-number.rq"></cim-example>

The query sorts by the text, and "110" comes before "20", as in a dictionary.

## Where the text comes from

CIMXML writes `<cim:BaseVoltage.nominalVoltage>110</…>`. It does not say that this is a number. The type is in the vocabulary of the profile, and there it is a voltage with a floating-point value. A tool that knows CGMES looks it up. A general RDF tool does not, and every value becomes text.

::: tip Try it
Add `FILTER (?text > 100)` before the last brace. All rows disappear, without an error, because text and number cannot be compared. Change it to `FILTER (xsd:float(?text) > 100)`.
:::

By the way, `3.8E2` is just 380 in formal clothes. It is the standard spelling of a floating-point number.

## Units are not in the data

A value never carries its unit. The vocabulary fixes it once for all:

| Quantity | Unit | Example |
|---|---|---|
| Voltage | kV | `cim:SvVoltage.v` |
| Current | A | `cim:CurrentLimit.value` |
| Active, reactive and apparent power | MW, Mvar, MVA | `cim:SvPowerFlow.p` |
| Resistance, reactance | ohm | `cim:ACLineSegment.r` |
| Susceptance | S | `cim:ACLineSegment.bch` |
| Length | km | `cim:Conductor.length` |

Resistance is for the whole line, not for one kilometre. Voltage is in kV, but current is in A and not in kA. Mix them, and you are wrong by a factor of 1000.

## The sign is a direction

`cim:SvPowerFlow.p` is positive when power leaves the bus and goes into the equipment. The same convention holds for loads and machines. A load of 95 MW has `p = 95`. A generator that produces 95 MW has `p = -95`. Read it as "how much does this thing take from the bus".

## Is the line overloaded?

A limit in amperes has no direct partner in the results. SV has power and voltage. For three phases, S = √3 · U · I. Standard SPARQL has no square root, so we compare squares:

<cim-example src="line-limits.rq"></cim-example>

Line 1 carries about 492 A. The permanent limit is 480 A, so the answer is yes. The limit for 15 minutes is 550 A, so there is time to react. How much time? That is in `cim:OperationalLimitType.acceptableDuration`, in seconds.

There is a trap here too. In CGMES 3.0, a limit has two values: `cim:CurrentLimit.normalValue` in EQ and `cim:CurrentLimit.value` in SSH. It is a hot day in Norvia, and the value in SSH is lower. With the normal value of 560 A, the overload is invisible.

::: tip Try it
Prove it. Change `ex:graph-ssh` to `ex:graph-eq` and `cim:CurrentLimit.value` to `cim:CurrentLimit.normalValue`.
:::

## Never ask floats for equality

Floating-point numbers are rounded. A sum that must be zero is often `0.0000001`. Compare with a tolerance: write `ABS(?sum) < 0.01` and not `?sum = 0`. Decide on the tolerance together with the people who use the result.

*Source: units, signs and limit values from the CGMES 3.0 vocabularies (IEC 61970-600-2).*

Next: [Neighbours: assemble several grids](./assembly)

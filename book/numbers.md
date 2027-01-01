# Numbers that lie

Which is more, 20 or 110? Ask a computer that thinks both are text:

<cim-example src="text-or-number.rq"></cim-example>

These are the standard voltages of the grid. The query sorts by the text, and "110" comes before "20", as in a dictionary.

## Where the text comes from

CIMXML writes `<cim:BaseVoltage.nominalVoltage>110</…>`. It does not say that this is a number. The type is in the [dictionary](./dictionary) of the profile, and there it is a voltage with a floating-point value. A tool that knows CGMES looks it up. A general RDF tool does not, and every value becomes text. We loaded the data of this one example without the types.

::: tip Try it
Add `FILTER (?text > 100)` before the last brace. All rows disappear, without an error, because text and number cannot be compared. Change it to `FILTER (xsd:float(?text) > 100)`.
:::

By the way, some tools and files write 380 as `3.8E2`. It is the same number in formal clothes.

## The sign is a direction

`cim:SvPowerFlow.p` is positive when power leaves the bus and goes into the equipment. The same convention holds for loads and machines. The load in Hammarvattnet takes 0.75 MW and has `p = 0.749655`. Its generator produces 4.2 MW and has `p = -4.20678`. Read it as "how much does this thing take from the bus".

So you can add the flows of everything that is connected to one bus, and the sum is zero. Or almost.

## Never ask floats for equality

Floating-point numbers are rounded, and they are rounded once more when somebody writes them to a file. A sum that must be zero is often `0.0004`. Compare with a tolerance: write `ABS(?sum) < 0.01` and not `?sum = 0`. Decide on the tolerance together with the people who use the result.

Two tools can also give two different sums, because one of them adds with more digits. For the losses of Svedala, one tool says 207.553062 MW and another one 207.55316 MW. Nobody in a control room notices. If you do need the same digits everywhere, write `SUM(xsd:decimal(STR(?p)))`. It takes each number exactly as it is written and calculates with decimal numbers.

Can you see the effect? A limit has two values in CGMES 3.0: `cim:CurrentLimit.normalValue` in EQ and `cim:CurrentLimit.value` in SSH. On a hot day, the second one can be lower. Where are they different in Svedala?

<cim-example src="limit-values.rq"></cim-example>

Not a hot day. The differences are in the last digit. It looks as if somebody rounded twice, and in different ways.

## Is the line overloaded?

A limit in amperes has no direct partner in the results. SV has power and voltage. For three phases, S = √3 · U · I. Standard SPARQL has no square root, so we compare squares:

<cim-example src="line-limits.rq"></cim-example>

So many overloaded lines! Before you call the control room, look at the numbers. The names begin with `tatl` or `patl`. PATL is the current that a line can carry permanently, and TATL is a limit for a short time, here 600 seconds. Almost all violations are of a TATL of exactly 500 A.

::: tip Try it
Is that plausible? Take line CL13. Replace everything after `WHERE` with this:

```sparql
{
  GRAPH cgmes:model:EQ {
    ?l cim:OperationalLimit.OperationalLimitSet/cim:OperationalLimitSet.Terminal
        /cim:Terminal.ConductingEquipment/cim:IdentifiedObject.name ?name ;
      cim:IdentifiedObject.name ?limit .
    FILTER (?name = "CL13")
  }
  GRAPH cgmes:model:SSH { ?l cim:CurrentLimit.value ?ampere }
}
```
:::

The line can carry 3,600 A for ever, but only 500 A for ten minutes? That cannot be correct, because a short time permits *more* current. Did somebody exchange the two values? No: each short-time current limit in Svedala is exactly 500 A, at 11 kV and at 400 kV. So 500 A looks like a placeholder in the test data, and the line is fine.

One line remains with a violation of its permanent limit: CL5. There, the limit is 600 A.

*Source: units, signs and limit values from the CGMES 3.0 vocabularies (IEC 61970-600-2).*

Next: [Transformers and voltage control](./transformers)

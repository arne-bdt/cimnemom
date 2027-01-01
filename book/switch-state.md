# Is the switch open?

A simple question. CGMES has three answers.

| Property | Profile | Meaning |
|---|---|---|
| `cim:Switch.normalOpen` | EQ | The position on a normal day |
| `cim:Switch.open` | SSH | The position that we assume for this moment |
| `cim:SvSwitch.open` | SV | The position in the calculated result |

We go to Storfors in the north, where a large hydro generator feeds two lines.

<SwitchPositions />

Here are the three answers for each switch:

<cim-example src="three-positions.rq"></cim-example>

## Read it like a detective

Four switches are open. Look where they are in the diagram: together, they block every way to the lower busbar, C130. So this busbar is cut off. Nothing is broken. The station can run on one busbar, and the other one is free, perhaps for maintenance.

The normal position of these four is *closed*. If you only read `normalOpen`, you believe that both busbars are in service.

The calculated position agrees with the assumed one everywhere. It should. A calculation starts from the assumed positions, and a difference would need a good explanation.

::: tip Try it
Change `"STORFORS_1_AT131"` to `"HAMMARVATT_5_ST3"`. What is the position of the switches in our home substation?
:::

## A normal day?

Does Svedala use this difference between normal and now on purpose? Count the combinations:

<cim-example src="normal-positions.rq"></cim-example>

Not one switch is normally open, but 432 are open now. In a real grid, some switches are open for years, and their normal position should say so. Here, somebody probably never filled in the value with care, and wrote `false` everywhere. The data is valid. You just cannot learn much from it.

That is a useful reflex: before you trust a property, count its values.

## What a missing value does

In Svedala, each switch has all three values. Your data will not be so friendly. If a position is missing, it does not mean closed. It does not mean open. It means that nobody told us.

It is tempting to fill the gap:

```sparql
BIND (COALESCE(?assumed, ?normal) AS ?position)
```

`COALESCE` takes the first value that exists. The line is short and practical, but it hides the problem. An assumption now looks like a fact. If you must use a default, add a column that says so.

Filters have a trap too. `FILTER (?assumed != true)` does not keep the rows without a value. A comparison with a missing value is neither true nor false. It is an error, and `FILTER` drops the row. To find missing values, ask for them: `FILTER (!BOUND(?assumed))`.

## More traps

- `cim:SvSwitch` is not a switch. It is a separate object that points to a switch with `cim:SvSwitch.Switch`.
- `cim:ACDCTerminal.connected` also sounds like a switch position. The CGMES vocabulary says that it must not be used to decide if a switch conducts.
- `cim:Equipment.inService false` means that calculations treat the equipment as if it is not in the model, no matter how the switch stands. In Svedala, this is true for 46 closed switches. Remember them for the next page.

*Source: descriptions in the CGMES 3.0 vocabularies for Core Equipment, Steady State Hypothesis and State Variables (IEC 61970-600-2).*

Next: [Walk the network](./topology)

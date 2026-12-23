# Is the switch open?

A simple question. CGMES has three answers.

| Property | Profile | Meaning |
|---|---|---|
| `cim:Switch.normalOpen` | EQ | The position on a normal day |
| `cim:Switch.open` | SSH | The position that we assume for this moment |
| `cim:SvSwitch.open` | SV | The position in the calculated result |

Here they are, side by side:

<cim-example src="three-positions.rq"></cim-example>

## Read it like a detective

**Breaker 2** is open, and that is normal. Line 2 is a reserve.

**Disconnector 2** is normally closed, but the state says open. Somebody isolated Line 2, perhaps for maintenance. If you only read `normalOpen`, you miss it.

**Breaker 3** has no assumed position. The dash does not mean closed. It does not mean open. It means that nobody told us. The profile requires exactly one value for `cim:Switch.open`, so this model is not complete.

But there is a clue. The result says that Breaker 3 is closed. Whoever calculated it made a choice. Was it a default value? The normal position? You cannot tell from the data, so you ask.

## Careful with defaults

It is tempting to fill the gap:

```sparql
BIND (COALESCE(?open, ?normal) AS ?position)
```

`COALESCE` takes the first value that exists. The line is short, practical, and it hides the problem. An assumption now looks like a fact. If you must use a default, say so in the result:

<cim-example src="position-report.rq"></cim-example>

::: tip Try it
Add `FILTER (?open = false)` at the end of the `WHERE` part to keep the closed switches. Breaker 3 disappears. Now use `FILTER (?open != true)` instead. Did you expect Breaker 3 to come back?
:::

It does not come back. A comparison with a missing value is neither true nor false. It is an error, and `FILTER` drops the row. Whoever counts "all switches that are not open" this way counts wrong. To find missing values, ask for them: `FILTER (!BOUND(?open))`.

## More traps

- `cim:SvSwitch` is not a switch. It is a separate object that points to a switch with `cim:SvSwitch.Switch`.
- `cim:Switch.locked` is a second value in SSH. Do not put it into the same `OPTIONAL` as `open`. If one of them is missing, you lose both.
- `cim:ACDCTerminal.connected` also sounds like a switch position. The CGMES vocabulary says that it must not be used to decide if a switch conducts.
- `cim:Equipment.inService false` means that calculations treat the equipment as if it is not in the model, no matter how the switch stands.

*Source: descriptions in the CGMES 3.0 vocabularies for Core Equipment, Steady State Hypothesis and State Variables (IEC 61970-600-2).*

Next: [Walk the network](./topology)

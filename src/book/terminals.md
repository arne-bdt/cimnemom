# Terminals and nodes

A line does not know its neighbours. A breaker does not know which line it protects. So how does a model know what is connected?

Think of plugs and socket strips.

- Each piece of equipment has **terminals**. These are the plugs. A breaker has two, a line has two, a load has one.
- A **connectivity node** is the socket strip. Everything that is plugged into the same node is connected, without any resistance between.

<PlugsAndSockets />

Here is the same part of our home substation as a table, with one row for each plug:

<cim-example src="hammarvattnet-terminals.rq"></cim-example>

Read it from the bottom. Four plugs are in the node ST3_A10_HAMMARVA: the busbar and one side of three breakers. Now take one breaker, `FS10-ST3_LAST-S`. Its side 2 is in the node $BUS_1531, together with the load ST3_T1_LAST. So the way from the busbar to the load is:

```
ST3_A10_HAMMARVA ── breaker FS10-ST3_LAST-S ── $BUS_1531 ── load ST3_T1_LAST
```

Compare this with the right half of the [diagram](./meet-svedala#meet-your-home-substation). It is the same information. The diagram is for you, and the table is for the computer.

## Why so complicated?

A direct link from the breaker to the load would be shorter. But it is not good enough:

- A node can have any number of plugs. Direct links between ten things on a busbar would need 45 links.
- A breaker has two sides, and it matters which side is which. A plug has a number, `cim:ACDCTerminal.sequenceNumber`.
- The interesting measurements belong to the plugs. A line has a different power at each end, because it loses some on the way.

So that is why the terminal is the most frequent object in the model.

## The arrows point away from the terminal

The terminal knows its equipment (`cim:Terminal.ConductingEquipment`) and its node (`cim:Terminal.ConnectivityNode`). The equipment and the node know nothing about the terminal. This is typical for CIM, and it surprises almost everybody. Luckily, a query can follow an arrow in both directions.

::: tip Try it
Look at the other side of the transformer. Change `"HAMMARVATT_G_ST3"` to `"HAMMARVATT_5_ST3"`. You find the ends of two lines. What are their names?
:::

*Source: descriptions of the classes in the CGMES 3.0 vocabularies.*

Next: [From one grid to the whole picture](./exchange)

# Walk the network

A line does not know its neighbours. A breaker does not know which line it protects. So how does a model know what is connected?

<GridDiagram />

## Plugs and sockets

Each piece of equipment has terminals. Think of plugs: a line has two, a load has one. A `cim:ConnectivityNode` is the socket strip. Everything that is plugged into the same node is connected.

```
Breaker 3 ── terminal ── S110-2 ── terminal ── South town
```

Both arrows start at the terminal: `cim:Terminal.ConductingEquipment` points to the equipment, and `cim:Terminal.ConnectivityNode` points to the node. So one step from node to node is four hops. Go back to the terminal, on to the equipment, back to its other terminal, on to the next node. The `^` means "against the arrow".

Start at the boundary point X1 and walk as far as you can:

<cim-example src="walk-the-grid.rq"></cim-example>

One property path, and we reach all ten nodes, through lines, switches and the transformer.

Too good to be true? Yes. We walked straight through Breaker 2 and Disconnector 2, and they are open. A property path looks only at the arrows. It cannot stop in the middle and ask for a switch position.

## From nodes to buses

The tool that can is called a topology processor. It takes the nodes of EQ and the switch positions of SSH, and glues nodes together where a closed switch connects them. Each lump is a `cim:TopologicalNode`. Engineers call it a bus. The result is the TP profile.

<cim-example src="nodes-and-buses.rq"></cim-example>

Ten nodes became six buses. The two ends of Line 2 are alone and have no voltage, because no closed switch leads to them. In the SV profile, they are not part of the `cim:TopologicalIsland`, the set of buses with power.

EQ stays the same when somebody operates a switch. TP does not. Never reuse the topology of 10:30 for the state of 11:30.

## Check the topology processor

We can test its work. The two sides of a closed switch must be on the same bus. The two sides of an open switch are usually on different buses. (This holds for switches with `cim:Switch.retained false`. A retained switch stays visible in the calculation, so it gets two buses even when it is closed.)

<cim-example src="switch-between-buses.rq"></cim-example>

Look at Breaker 3 again. The state is missing, but both sides are on one bus. The topology processor treated it as closed. That is the second clue from the [previous page](./switch-state), and it agrees with the first.

::: tip Try it
Turn the query into an alarm that shows only contradictions. Add `FILTER (?open = ?sameBus)` at the end of the `WHERE` part. No rows is good news here.
:::

A row for an open switch is not always a mistake. If a second, closed path leads around the switch, both sides are on one bus anyway. ENTSO-E therefore treats this check as a warning and not as an error.

## Two kinds of model

Models with connectivity nodes and switches are called node-breaker models. Some models have no switches at all: the terminals go directly to buses. They are called bus-branch models. You can calculate a bus-branch model from a node-breaker model. You cannot go back, because the switches are gone.

*Sources: descriptions in the CGMES 3.0 vocabularies; ENTSO-E Quality of CGMES Datasets and Calculations, version 4.1.4, for the rules on switches and buses.*

Next: [Numbers that lie](./numbers)

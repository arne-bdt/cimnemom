# Walk the network

You know [terminals and nodes](./terminals). One step from node to node is four hops: back to the terminal, on to the equipment, back to its other terminal, on to the next node. The `^` means "against the arrow".

This is one step from A130, the main busbar of [Storfors](./switch-state):

<cim-example src="one-step.rq"></cim-example>

Now put a star behind the step, and walk as far as you can. We start at the generator:

<cim-example src="walk-the-grid.rq"></cim-example>

One property path, and we reach all 13 nodes of the station. It works inside one graph, because terminals, equipment and nodes are all in EQ. A path [cannot leave its graph](./profiles#folders-or-one-pile).

Too good to be true? Yes. `AT131_C130_STORF` is in the list, the busbar that is [cut off](./switch-state). We walked straight through open switches. A property path looks only at the arrows. It cannot stop in the middle and ask for a switch position.

::: warning Only one station
This example uses a file with only the substation Storfors. On the whole of Svedala, the walk visits 1,192 nodes, and the small engine in this page does not finish in time.
:::

## From nodes to buses

The tool that respects the switch positions is called a topology processor. It takes the nodes of EQ and the switch positions of SSH, and glues nodes together where a closed switch connects them. Each group is a `cim:TopologicalNode`. Engineers call it a bus. The result is the TP profile. (There are models that work differently. They come at the end of this page.)

<cim-example src="nodes-and-buses.rq"></cim-example>

This query looks only at the 135 kV level. Its twelve nodes became two buses. The first one has 143.3 kV. The second one is the busbar C130, alone and without a voltage.

<BusFinder />

EQ stays the same when somebody operates a switch. TP does not. Never reuse the topology of 10:30 for the state of 11:30.

## Check the topology processor

We can test its work. The two sides of a closed switch must be on the same bus. The two sides of an open switch are usually on different buses.

<cim-example src="switch-between-buses.rq"></cim-example>

Perfect: where `?open` is true, `?sameBus` is false, and the other way round.

And in the rest of the grid? Let us look for closed switches between two different buses. There should be none.

<cim-example src="switch-contradictions.rq"></cim-example>

Forty-seven! Is the topology of Svedala wrong? Look at the second column. All but one of them are *out of service*. A calculation must ignore such a switch, so it does not connect anything. The topology processor was right, and our rule was too simple.

One suspect is left: `FT41_SVC-S(1)`. It is in service and closed, and it still has two buses. The answer is one more property.

::: tip Try it
Add `cim:Switch.retained ?retained ;` after `?s cim:Switch.normalOpen ?normal ;` and add `?retained` to the `SELECT` line. Only one switch says `true`. Guess which one.
:::

A **retained** switch stays visible in the calculation, so it gets two buses even when it is closed. Case closed. A check that finds something is not always right. But it always teaches you something about the data, or about the check.

## Two kinds of model

Models with connectivity nodes and switches are called node-breaker models. Some models have no connectivity nodes, and at most the retained switches: the terminals go directly to buses. They are called bus-branch models. Here TP is no result: nobody can calculate it, so somebody has to keep it, just like EQ. You can calculate a bus-branch model from a node-breaker model. You cannot go back, because the switches are gone.

*Sources: descriptions in the CGMES 3.0 vocabularies; ENTSO-E Quality of CGMES Datasets and Calculations, version 4.1.4, for the rules on switches and buses.*

Next: [Numbers that lie](./numbers)

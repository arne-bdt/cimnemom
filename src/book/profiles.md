# One grid, many profiles

The breaker was built in 1998 and will stay for decades. Its position changes on a Tuesday. The voltage next to it is different every second. Nobody wants to send all of that in one file each time.

So CGMES cuts the model into profiles. A profile is an agreed selection of classes and properties for one purpose.

| Short name | Profile | It answers |
|---|---|---|
| EQ | Core Equipment | What did we build, and how is it connected? |
| SSH | Steady State Hypothesis | What do we assume for this moment? Switch positions, loads, limits in force. |
| TP | Topology | Which parts are electrically one bus? |
| SV | State Variables | What did the power flow calculate? |
| EQBD | Equipment Boundary | Where do two grids meet? |

There are more: Short Circuit (SC), Operation (OP), Dynamics (DY), Diagram Layout (DL) and Geographical Location (GL).

## Meet Norvia

From here on, the examples use the grid of Norvia, a country that you will not find on a map. It imports power from its neighbour Estmark and supplies one town.

<GridDiagram />

## One profile, one graph

The triples of each profile must not get mixed up. RDF has a tool for this: the named graph. It is a set of triples with a name, like a folder. Let us see which folders we have.

<cim-example src="list-graphs.rq"></cim-example>

We chose the graph names ourselves. CGMES does not define any. If you use your own server, look at its names first.

## Join across profiles

How much power does South town use, and at which voltage? The name is in EQ, the load is in SSH, the bus is in TP and the voltage is in SV. No single file can answer.

<cim-example src="join-profiles.rq"></cim-example>

The variables do the work. `?consumer` is in EQ and SSH, `?terminal` is in EQ and TP, and `?bus` is in TP and SV. This works because all profiles use the same identifiers.

::: tip Try it
Move the line with `cim:EnergyConsumer.p` from the SSH graph into the braces of the EQ graph. Zero rows. The property is real, but it is in the wrong folder. Always check the profile when a query returns nothing.
:::

## Or pour everything into one bowl

If the origin does not matter, `FROM` merges graphs for one query:

<cim-example src="merge-graphs.rq"></cim-example>

Shorter, and a path can now walk through all profiles. The price: you no longer see which profile said what.

Two details to remember:

- Without `GRAPH` and without `FROM`, a query sees only the default graph. In this sample, the default graph is empty. Some servers show the union of all graphs instead. This is a setting, and it explains many "works on my machine" moments.
- The word `DISTINCT` is there for a reason. EQ and SSH both say that the town is a `cim:EnergyConsumer`. After a clean merge, this is one statement. Some engines still count it twice. The one in this page does.

*Sources: IEC 61970-600-2 for the profiles; the profile vocabularies in the ENTSO-E Application Profiles, version 3.0.2.*

Next: [Read the label: the model header](./model-header)

# The border between two grids

A tie line starts in Svedala and ends in Belgovia. Who owns the point in the middle? If each side invents its own point, the line has a gap that nobody sees. If one side decides alone, the other one must follow each change.

The answer of CGMES is a small extra model, the **boundary**. Both sides agree on it, and both sides refer to it.

```
Svedala                 boundary                Belgovia
line ── terminal ──►  common node  ◄── terminal ── line
```

## What is in it?

Very little, and this is intended. Svedala has two boundaries, one for each neighbour:

<cim-example src="boundary-points.rq"></cim-example>

Three classes do the work:

- `cim:ConnectivityNode` is the electrical point. The lines of both sides connect here.
- `nc:BoundaryPoint` says that this node is special. It names the place on each side.
- `nc:BoundaryPointBorder` groups the points and names the two parties.

## How do you recognise a boundary?

For a long time, this was easy. A boundary had its own profile. Now look at the headers of these two files:

<cim-example src="boundary-headers.rq"></cim-example>

The keyword `BD` tells you that this is a boundary. Do not rely on the profile for this, because the rules changed over time:

| Version | Profile of a boundary | Keyword of the profile |
|---|---|---|
| CGMES 2.4.15 | Equipment Boundary and Topology Boundary | EQBD and TPBD |
| CGMES 3.0, first edition | Equipment Boundary | EQBD |
| CGMES 3.0 with the boundary specification of 2024 | Core Equipment, the same profile as for a grid. Equipment Boundary is only for the transition. | EQ |

So the profile answers "which words are in the file?" and no longer "what is the file for?". The keyword in the newer header answers the second question. ENTSO-E gives exactly this example: a boundary and a grid can use the same profile, and different keywords keep them apart. An old header has no such keyword. Then you must know it from somewhere else.

::: warning The content is not a proof
A grid model can repeat the boundary points that it uses. So "it contains boundary points" does not mean "it is a boundary".
:::

This book gives boundaries their own graph names. Then no query mixes them up with a grid, whichever profile the file names:

| Graph | Content |
|---|---|
| `cgmes:model:EQ` | The equipment of the grid Svedala |
| `cgmes:boundary:EQ` | All boundaries of Svedala together |
| `cgmes:boundary-header:EQ` | Their headers |

Svedala has two boundary files, but the queries see one graph. So the same query works for a grid with one neighbour and for a grid with ten. The class `nc:BoundaryPointBorder` still tells you which point belongs to which border.

::: tip Look for the class, not for the name
Older boundaries mark their points with `eu:BoundaryPoint`. The newer ones use `nc:BoundaryPoint`, from a different namespace. If your query finds no boundary points, look at the prefix first.
:::

## A model with holes

The column `needs` of the headers shows one more file: the **common data**. It contains things that belong to everybody, for example the standard voltages and the regions. All parties agree on them, and nobody changes them alone.

Common data has the same problem as a boundary. Its file uses the profile Core Equipment, so it looks like a grid. In this book, it is in the graphs `cgmes:common:EQ` and `cgmes:common-header:EQ`.

::: warning Older boundaries contain the common data
The separate file is a rule of the newer ENTSO-E specification, and it works with CGMES 3.0. In older data, the standard voltages and the regions are inside the boundary. If `cgmes:common:EQ` is empty, look for them in `cgmes:boundary:EQ`.
:::

In the newer files, common data must not be in the boundary. Otherwise, each border has its own idea of 380 kV.

So the equipment of Svedala is not complete without the other files. How often does it refer to them?

<cim-example src="boundary-references.rq"></cim-example>

Look at the boundaries first. Svedala has seven tie lines. At the end of each one, there is also an injection that replaces the neighbour. That makes 14 pieces of equipment, and all of them use a node and a container from a boundary.

Without the boundary, these 14 terminals lead to nowhere. Without the common data, no line knows its voltage. **Load the boundaries and the common data first, and only then judge the model.**

## Does everybody show up?

Now we add the grid of Belgovia. For each boundary point, who has a line there?

<cim-example src="boundary-sides.rq"></cim-example>

- The three `Bouchala` points are fine. A line arrives from each side.
- The four `Parila` points have a line from Svedala only. This is the border with Espheim, and nobody gave us the model of Espheim. In a real process, you now ask for it.
- `Madgar4-Leyva1` has no line at all. The boundary knows a point that neither model uses.

Each file is correct on its own. Only a check across all models finds the gaps.

::: tip Try it
Remove the word `OPTIONAL` together with its braces and keep the lines inside. How many rows are left? And why is this version of the query dangerous?
:::

## One line, two halves

Each side describes its own half of a tie line. The complete line exists in no file. You get it only through the common node:

<cim-example src="tie-lines.rq"></cim-example>

The two halves are in series, so the reactances add up. The variable `?voltage` occurs in both grids and in the common data. A row appears only if both sides use the same standard voltage. This works because no side has its own copy of "380 kV".

::: tip Try it
Divide `?x1` by `?km1`, and `?x2` by `?km2`. For which line do both halves have the same value for each kilometre?
:::

## Good to know

- **The identifier of the node is a promise.** If it changes, all grids at this border must change too. Agree on a new version of the boundary first.
- **The version in a header is only a hint.** Not everybody gets a new boundary on the same day. A merge uses [one official version](./assembly#the-boundary-is-an-exception) for all models, also if a header names an older one.
- **One file for each border** is practical. A change between Svedala and Espheim then does not touch Belgovia.
- **A copy can be correct.** If the border is inside a substation, both grids can repeat the shared objects of the boundary. They must keep the same identifiers. The program that merges the grids must recognise them. The same is true for common data, and there the common file is always right.
- **Boundaries have errors too.** After you know SHACL, we [check the border](./validity#the-border-needs-a-check-too) and find one.

*Sources: ENTSO-E Boundary and Common Data Exchange Specification, version 1.0.0; ENTSO-E Metadata for Dataset and Distribution Specification, version 2.4.0; the CGMES 3.0 vocabularies.*

Next: [Neighbours: assemble several grids](./assembly)

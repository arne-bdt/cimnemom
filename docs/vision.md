# Vision

cimnemom keeps the network models of grid operators in one place. Engineers see the grid of today, plan the grid of later years and calculate the next days. They always know which data they use and who changed it.

## For whom

- **Grid engineers** of transmission and distribution system operators. They look, plan, change and compare.
- **Operational planners.** They make a study from the data of many operators, for some hours or for a week.
- **Administrators.** They decide which profiles the master data contains and who can read or change what.
- **Other programs.** They deliver and request files, and ask questions with SPARQL.

## The five words

| Word | Meaning |
|---|---|
| **Master data** | The grid of today, with its complete history. It has no times |
| **Project** | Changes that are not yet in the master data. A target date is possible |
| **Study** | A separate copy of the grid for a period, with operating data for each time |
| **Change** | What one person saves in one step. You can see it, compare it and undo it |
| **Result** | Data that a calculation made. It tells which data it used |

Other words of the system, for example the names of its internal parts, do not appear on a page.

## What a day looks like

- You open the page and see all operators as tiles, with their main numbers. Each click shows more details.
- You find a power line by a part of its name.
- You change a value, see the old and the new one, and save. If you were wrong, you undo it.
- Two people can work at the same time. If their changes do not fit together, the system tells it before the second person saves. This includes two correct changes that together disconnect a substation.
- You ask for the grid in May 2031 and read which projects are in it.
- You drop the files of 35 operators on a page. After approximately two minutes, the complete day is ready and saved.

## What makes it different

- It works with each RDFS profile: CGMES, the profiles for network codes, and your own.
- It is fast, because similar grids share their data in memory.
- Power flow, conversion, rules, workflows and other solutions are components. You install only the ones that you need.
- It is open source.

## What it deliberately is not

- **Not a control system.** It receives no live measurements and switches nothing.
- **Not a calculation program.** Components and external programs calculate.
- **Not a general database.** It stores grids, and components store their own data.
- **Not a product for many companies in one installation.** One installation has one master data.
- **Not a collection of all ideas.** A new function comes only if somebody needs it, and without a new basic rule.

The [rules](rules.md) tell what always applies. The [plan](plan.md) tells what comes first.

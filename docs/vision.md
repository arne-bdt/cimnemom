# Vision

cimnemom keeps the grid models of all your grid operators in one place. You see the grid of today, plan the grid of later years and prepare the calculations for the next days. You always know which data you use and who changed it.

## For whom

- **Grid engineers** of transmission and distribution system operators. They look, plan, change and compare.
- **Operational planners.** They make a study from the data of many operators, for some hours or for a week.
- **Administrators.** They decide which profiles the master data contains and who can read or change what.
- **Other programs.** They deliver and request files, and ask questions with SPARQL.

## The five words

| Word | Meaning |
|---|---|
| **Master data** | The grid of today, with its complete history |
| **Project** | A planned change of the grid, for example a new line. It can have a target date |
| **Study** | Your own copy of the grid for some hours or days, with the loads and the generation for each time |
| **Change** | Everything that you save with one click. You can see it, compare it and undo it |
| **Result** | What a calculation found, for example voltages. It tells which data it used |

Pages use these five words and the usual words of grid engineers. They never use words of the software.

## What a day looks like

- You open the page and see all operators as tiles, with their main numbers. Each click shows more details.
- You find a power line by a part of its name.
- You change a value, see the old and the new one, and save. If you were wrong, you undo it.
- If two people change the same value, the second person sees both values before the save and selects one. The system also shows if two correct changes together disconnect a substation.
- You select May 2031 and see the grid of this month, with a list of the projects in it.
- You drop the files of 35 operators on a page. After approximately two minutes, the complete day is ready and saved.

## What makes it different

- It reads each type of CIM data that has an RDFS file: CGMES, the network codes and your own profiles.
- It opens many similar grids quickly, for example the 24 hours of one day.
- Power flow, conversion, rules, workflows and other solutions are components. You install only the ones that you need.
- It is open source.

## What it deliberately is not

- **Not a control system.** It receives no live measurements and switches nothing.
- **Not a calculation program.** Components and external programs calculate.
- **Not a general database.** It stores grids, and components store their own data.
- **Not a product for many companies in one installation.** One installation is for one organization and has one master data.
- **Not a collection of all ideas.** We add a function only if a user needs it.

The [rules](rules.md) tell what always applies. The [plan](plan.md) tells what comes first.

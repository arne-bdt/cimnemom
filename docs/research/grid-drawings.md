# Research: Drawings of Grids

Date: 2026-12-25. This page collects how other programs show a grid, and which of these methods we use. The [design](../design/web-interface.md) contains the result.

## What other programs do

| Source | What it shows |
|---|---|
| [PowSyBl, network area diagrams](https://powsybl.readthedocs.io/projects/powsybl-diagram/stable/network_area_diagrams/styleProvider/styleProvider.html) | One color for each range of nominal voltages, or one shade for each electrical node. Overloaded lines and voltages out of the limits get a mark. |
| [PowSyBl, single line diagrams](https://powsybl.readthedocs.io/projects/powsybl-diagram/stable/single_line_diagrams/index.html) | One diagram for a voltage level or a substation, made from the data of the grid |
| [pandapower](https://pandapower.readthedocs.io/en/stable/plotting/plotly/built-in_plots.html) | Lines in the color of their loading, and nodes in the color of their voltage, each with a scale |
| [PyPSA](https://docs.pypsa.org/latest/user-guide/plotting/explore/) | An interactive map. The width and the color of a line can show its flow or its loading, and [arrows](https://pypsa.readthedocs.io/en/stable/examples/flow-plot.html) show the direction. |
| [ENTSO-E grid map](https://www.entsoe.eu/data/map/) | A schematic map of the transmission grid. The locations are not exact. |

## What experiments tell us

- Overbye and others compared numbers with colored areas for voltages. Numbers were the quickest for simple tasks. Colored areas helped to find the worst value. Source: [paper of 2000](https://documents.pserc.wisc.edu/documents/publications/papers/2000_general_publications/overbye.pdf).
- Moving arrows can help with some tasks. For simple tasks about flows, they had no clear advantage. Source: [paper of 2005](https://overbye.engr.tamu.edu/wp-content/uploads/sites/146/2022/11/Human-factor-aspects-of-power-system-flow-animation.pdf).
- Guides for control rooms recommend a quiet grey picture, with strong colors only for unusual states. A color must not be the only signal. Sources: [ISA](https://blog.isa.org/the-high-performance-hmi), [Control Automation](https://control.com/technical-articles/going-gray/). Other authors [disagree](https://www.automationworld.com/article/technologies/hmi-software/great-graphics-debate-going-gray-good-hmis) about the grey picture.

## What we use

| Mode | Reason |
|---|---|
| Voltage levels | It is the usual picture, and each reader knows it. |
| Loading | It answers the question "Which line is near its limit?". A list with the highest values is next to the drawing. |
| Voltage | Colored areas show where the voltage is high or low. The numbers stay visible. |
| Supply | It shows the effect of open switches, also without a power flow. |
| Direction of the power flow | Arrows without movement. The user can use them together with each mode. |

All modes obey three rules:

1. A color never is the only signal. There is also a number, a width, a dash or a word.
2. A mode shows no value if the data does not contain it, and it tells the reason.
3. Objects without a value are grey.

We do not use moving arrows, because the experiments show no clear advantage and the movement disturbs a reader.

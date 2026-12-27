# 30. Calculate with Sparlectra in a second module

Date: 2026-12-27

## Status

Accepted. The [design](../design/sparlectra.md) contains the parts that exist.

## Context

The project owner wants a second library for the power flow, and a comparison with PowSyBl. Sparlectra.jl has the license Apache 2.0. It is a library for Julia, and [ADR 28](0028-connect-calculation-modules-through-http.md) permits a module in any language. But this project uses Java ([ADR 3](0003-use-java-for-cimnemom.md)), and Julia needs its own tools, tests and container.

## Options

1. Julia code in a container of its own, with the interface of all modules.
2. A Java program that starts Julia for each calculation and exchanges CIMXML files. Each start then loads Julia again, and the files need XML.
3. A Java translation of Sparlectra. Then we compare PowSyBl with our own program, and we must maintain it.

## Decision

We will use option 1. Julia is only in `src/sparlectra`, its tests and its container. No other part of the project needs it.

- **Optional:** `compose.sparlectra.yaml` adds the module. The usual start stays the same.
- **Data:** the module reads Jelly with a small decoder of its own. There is no Jelly library for Julia. CIMXML would also operate, but ADR 28 found that it needs much more time.
- **Generators:** the module controls the reactive limits itself where Sparlectra gives a wrong result.
- **Outages:** the module contains its own loop. The authors of Sparlectra announced the license AGPL for their function. The packages for diagrams and for many calculations already have this license, thus the module does not use them. The build deletes their files, because the package of Sparlectra contains them.
- **Image:** the base is Wolfi, because Julia needs the C library glibc. Debian also has it, but 15 of its packages had known vulnerabilities without a correction. R268 rejected Wolfi because of BusyBox, thus our image does not contain BusyBox. The build deletes the parts of Julia that the module does not need.

### Comparison of the results

Svedala is the sample grid of the comparison, and its files contain an SV model. Without a correction, the results of Sparlectra differed from it by a maximum of 0.087 per unit and 2.5 degrees. The reason was the import of Sparlectra 2.1.2. It makes reactive limits symmetrical, thus generators kept voltages that they cannot keep.

With the correct limits and one slack generator, the largest differences of the module are 0.028 per unit and 0.42 degrees. The remaining reason is the selection of the generators that stay at a limit. There, five generators do not reach their voltage. In an experiment, each generator got the state that it has in the SV model. Then the differences were 0.011 per unit and 0.12 degrees. In this state, five generators also do not reach their voltage, but not the same ones.

The test in `tests/containers/compare-modules.py` calculates Svedala with both modules and the usual parameters:

| Result | Largest difference | Median |
|---|---|---|
| Voltage | 0.0068 per unit | 0.0029 per unit |
| Angle | 0.32 degrees | 0.04 degrees |
| Power flow | 10.4 MVA | 0.2 MVA |
| Loading of the one overload | 126.3 % and 127.5 % | |
| Highest loading after an outage, for 16 outages with violated limits | 5.8 percentage points | 0.8 percentage points |
| Lost load and generation after an outage | 8.1 MW | 0 MW |
| Loading of the one overload with the control of tap changers | 126.2 % and 127.4 % | |

Both modules find the same overload and the same 16 outages. PowSyBl examines 167 outages and Sparlectra 176, because the modules define an element in operation differently. The largest difference in power has one reason. In PowSyBl, a generator without voltage control compensates a part of the imbalance.

The two neighbour grids of the demo together are more difficult. Many generators are at their lowest reactive power. There, four generators do not reach their voltage in the Sparlectra module, by a maximum of 0.046 per unit. The highest loading is 133 %, but 110 % with PowSyBl. We do not know which result is better. With the control of tap changers and one slack generator, the Sparlectra module finds no solution for the two grids, but PowSyBl finds one.

### Comparison of the speed

The script `tests/containers/measure-modules.py` measures both modules through the service. These values are preliminary, because other programs used the computer at the same time. Each module had three threads. The grid is Svedala. The scenario times have different loads.

| Measurement | PowSyBl | Sparlectra |
|---|---|---|
| First power flow after the start | 4.6 s | 3.4 s |
| Next power flow with different loads, median of 5 | 0.50 s | 0.43 s |
| Same power flow again without a change, median of 5 | 0.28 s | 0.40 s |
| 24 times | 5.0 s | 3.9 s |
| 96 times | 10.7 s | 15.1 s |
| All outages | 1.8 s | 6.0 s |
| Largest memory | 1544 MiB | 494 MiB |

If no value changed, PowSyBl returns its last result and calculates nothing. Sparlectra always calculates. Thus that row does not compare the same work.

The first calculation without compiled code needed 43 s. With the control of tap changers, all outages need 114 s with Sparlectra, but only 1.3 s with PowSyBl. For three of them, Sparlectra finds no solution.

## Consequences

- A user can compare two independent programs. An error in one of them becomes visible.
- The project needs persons who can read Julia. The module has approximately 2400 lines of it.
- The image is large, 1 GB (308 MB for the transfer), because Julia contains its compiler. Its build needs several minutes.
- Julia contains older libraries of C with [known vulnerabilities](../design/operation.md#known-vulnerabilities). The module does not use them to exchange data.
- Two libraries of Julia have the licenses GPL and LGPL. They are only in this container. The directory `/licenses` of the image contains the license files.
- The module uses functions of Sparlectra that are not a part of its public interface. A new version can change them, thus the tests must operate first.
- The errors of Sparlectra are not reported yet. This is an open question in the [review](../review.md#questions).

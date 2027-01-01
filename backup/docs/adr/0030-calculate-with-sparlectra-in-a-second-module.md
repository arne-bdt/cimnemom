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
- **Generators:** the module controls the reactive limits itself where Sparlectra gives a wrong result. It also calculates the part of each generator in the compensation of the imbalance.
- **Outages:** the module contains its own loop. The authors of Sparlectra announced the license AGPL for their function. The packages for diagrams and for many calculations already have this license, thus the module does not use them. The build deletes their files, because the package of Sparlectra contains them.
- **Image:** the base is Wolfi, because Julia needs the C library glibc. Debian also has it, but 15 of its packages had known vulnerabilities without a correction. R268 rejected Wolfi because of BusyBox, thus our image does not contain BusyBox. The build deletes the parts of Julia that the module does not need.

### Comparison of the results

Svedala is the sample grid of the comparison, and its files contain an SV model. Without a correction, the results of Sparlectra differed from it by a maximum of 0.087 per unit and 2.5 degrees. The reason was the import of Sparlectra 2.1.2. It makes reactive limits symmetrical, thus generators kept voltages that they cannot keep.

With the correct limits and one slack generator, the largest differences of the module are 0.028 per unit and 0.42 degrees. The remaining reason is the selection of the generators that stay at a limit. There, five generators do not reach their voltage. In an experiment, each generator got the state that it has in the SV model. Then the differences were 0.011 per unit and 0.12 degrees. In this state, five generators also do not reach their voltage, but not the same ones.

The test in `tests/containers/compare-modules.py` calculates Svedala with both modules and the usual parameters:

| Result | Largest difference | Median |
|---|---|---|
| Voltage | 0.0037 per unit | 0.0008 per unit |
| Angle | 0.05 degrees | 0.02 degrees |
| Power flow | 2.7 MVA | 0.02 MVA |
| Loading of the one overload | 126.3 % and 126.2 % | |
| Highest loading after an outage, for 16 outages with violated limits | 0.5 percentage points | 0 percentage points |
| Lost load and generation after an outage | 0 MW | 0 MW |
| Loading of the one overload with the control of tap changers | 126.3 % and 126.2 % | |

These values are from after the [corrections below](#differences-with-two-grids). Before them, the largest difference after an outage was 5.8 percentage points.

Both modules find the same overload and the same 16 outages.

### Differences with two grids

The two neighbour grids of the demo together are more difficult, because many generators are at their lowest reactive power. At first, the loading of the line CT31_T401 was 133 % with Sparlectra, but 110 % with PowSyBl. Both values were wrong. A separate calculation started with the result of Sparlectra and changed one assumption at a time:

| Change | Loading of CT31_T401 |
|---|---|
| None: the result of Sparlectra | 133.1 % |
| All generators in operation compensate the imbalance | 128.7 % |
| The same generators are at a limit as in PowSyBl | 126.7 % |
| Closed switches that are out of service conduct, as in PowSyBl | 109.3 % |

Thus there were two errors, and both modules now correct their part:

- **PowSyBl** ignores the service status of all equipment. In Svedala, 46 closed switches are out of service. PowSyBl connected a tie line through them, although it is not in operation. The module now [opens these switches](../design/power-flow.md#equipment-out-of-service-in-powsybl), and disconnects other equipment that is out of service.
- **Sparlectra** distributed the imbalance only to the generators that control a voltage. The module now [calculates the parts](../design/sparlectra.md#distribution-of-the-imbalance) itself.

After the corrections, the results are:

| Calculation of both grids | Loading of CT31_T401 | Generators that do not reach their voltage |
|---|---|---|
| Sparlectra module, from the files | 128.7 % | 3 |
| PowSyBl module, through the service | 126.7 % | 3 |
| PowSyBl with the same correction, from the files | 128.8 % | 2 |

The first result of Sparlectra was thus nearer to the correct value than the first result of PowSyBl. The remaining difference of 2 percentage points comes from the generators at a limit. The libraries stop with different ones, and these states are not fully correct. In the files, PowSyBl does not find the boundary, but the module finds it. Without the distribution of the imbalance, both ways give 131.9 % with PowSyBl.

In the Sparlectra module, the largest error of a voltage is 0.033 per unit. We found no state with normal voltages in which all generators obey their limits and reach their voltage. This does not prove that no such state exists. Both modules tell the user the number of these generators.

A variant of the two grids without two capacitors has a correct state. There, both corrected programs give 128.4 %, and all generators reach their voltage.

With the control of tap changers and one slack generator, the Sparlectra module now also finds a solution for the two grids.

For ReliCapGrid Espheim, no module finds a solution with the usual parameters. The reason is a [target voltage in the data](../../../docs/entsoe-findings.md#test-models-of-relicapgrid).

### Comparison of the speed

The script `tests/containers/measure-modules.py` measures both modules through the service. The values are from 2026-12-28, after the [corrections](#differences-with-two-grids). No other test used the computer, a laptop with six cores. Each module had four threads. The grid is Svedala, and the scenario times have different loads. The table contains the second of two measurements. The first one gave similar values, except for the first power flow of PowSyBl, which needed 6.7 s.

| Measurement | PowSyBl | Sparlectra |
|---|---|---|
| First power flow after the start | 4.5 s | 2.8 s |
| Next power flow with different loads, median of 5 | 0.49 s | 0.42 s |
| Same power flow again without a change, median of 5 | 0.24 s | 0.41 s |
| 24 times | 4.5 s | 3.4 s |
| 96 times | 10.1 s | 12.8 s |
| All outages | 1.4 s | 6.5 s |
| Largest memory | 1534 MiB | 550 MiB |

For one power flow, the two modules have almost the same speed. PowSyBl is more than four times faster for outages, and Sparlectra needs approximately a third of the memory. The measurement of a [larger grid](../review.md#questions) is open.

Both modules find the same 55 outages with a problem. Sparlectra examines nine more lines. These lines have a connection at only one end, thus PowSyBl does not let them fail.

If no value changed, PowSyBl returns its last result and calculates nothing. Sparlectra always calculates. Thus that row does not compare the same work.

The first calculation without compiled code needed 43 s. With the control of tap changers, all outages needed 114 s with Sparlectra, but only 1.3 s with PowSyBl. For three of them, Sparlectra found no solution. The first corrections increased this number to 8 of 176. The module now [holds tap changers](../design/sparlectra.md#voltages-and-reactive-limits) that never stop, and finds a solution for all 176 outages. This needs approximately 135 s with three threads. For both grids together, the number decreased from 18 to 0 of 193, and all outages need approximately 94 s. Other programs used the computer at the same time.

## Consequences

- A user can compare two independent programs. An error in one of them becomes visible.
- The project needs persons who can read Julia. The module has approximately 2500 lines of it.
- The image is large, 1 GB (308 MB for the transfer), because Julia contains its compiler. Its build needs several minutes.
- Julia contains older libraries of C with [known vulnerabilities](../design/operation.md#known-vulnerabilities). The module does not use them to exchange data.
- Two libraries of Julia have the licenses GPL and LGPL. They are only in this container. The directory `/licenses` of the image contains the license files.
- The module uses functions of Sparlectra that are not a part of its public interface. A new version can change them, thus the tests must operate first.
- The errors of Sparlectra are not reported yet. The project owner permitted a report to its authors, see R340 in the [review](../review.md#decisions).

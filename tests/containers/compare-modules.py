"""Calculate the same grid with both modules, and compare the results.

Start the system with compose.yaml and compose.sparlectra.yaml first, without a login.
"""
# [utest->dsn~sparlectra-power-flow~1]
# [utest->dsn~sparlectra-outages~1]

import sys
import time

from modules import calculate, call, make_dataset, query, svedala

AUTHORITY = "http://svedala.sd/CGMES"
CIM = "PREFIX cim: <http://iec.ch/TC57/CIM100#>"
# The largest permitted differences. The modules use different rules for the control of a voltage by more than one generator.
VOLTAGE, ANGLE, POWER, LOADING, LOADING_AFTER_OUTAGE, LOST = 0.012, 0.5, 15.0, 3.0, 7.0, 15.0
# The modules have different names for the control of the tap changers.
TAP_CHANGERS = {"powsybl": {"transformerVoltageControlOn": "true"}, "sparlectra": {"tapChangerControlOn": "true"}}


def voltages(dataset, branch):
    """The nominal voltage in kV, the calculated one and its angle at each terminal. The modules can make different topological nodes."""
    rows = query(dataset, branch, CIM + """SELECT ?t ?u ?v ?a {
        GRAPH ?g1 { ?t cim:Terminal.TopologicalNode ?n } GRAPH ?g2 { ?n cim:TopologicalNode.BaseVoltage ?b } GRAPH ?g3 { ?b cim:BaseVoltage.nominalVoltage ?u }
        GRAPH ?g4 { ?s cim:SvVoltage.TopologicalNode ?n ; cim:SvVoltage.v ?v ; cim:SvVoltage.angle ?a } }""")
    return {row["t"]: (float(row["u"]), float(row["v"]), float(row["a"])) for row in rows if float(row["v"]) > 0}


def flows(dataset, branch):
    rows = query(dataset, branch, CIM + "SELECT ?t ?p ?q { GRAPH ?g { ?s cim:SvPowerFlow.Terminal ?t ; cim:SvPowerFlow.p ?p ; cim:SvPowerFlow.q ?q } }")
    return {row["t"]: complex(float(row["p"]), float(row["q"])) for row in rows}


def median(values):
    return sorted(values)[len(values) // 2]


def largest(name, differences, limit):
    key = max(differences, key=differences.get)
    print(f"{name}: {len(differences)} values, largest difference {differences[key]:.4f}, median {median(differences.values()):.4f}, permitted {limit}")
    return differences[key] <= limit


def main():
    dataset = f"compare-{int(time.time())}"
    make_dataset(dataset, svedala())
    results = {}
    for module in ("powsybl", "sparlectra"):
        answer = calculate(dataset, module, authority=AUTHORITY)
        outages = calculate(dataset, module, "OUTAGES", authority=AUTHORITY)["runs"][0]["result"]["outages"]
        with_control = calculate(dataset, module, authority=AUTHORITY, parameters=TAP_CHANGERS[module])["runs"][0]["result"]
        results[module] = (voltages(dataset, answer["branch"]), flows(dataset, answer["branch"]), answer["runs"][0]["result"], outages, with_control)
    first, second = results["powsybl"], results["sparlectra"]
    common = first[0].keys() & second[0].keys()
    # The nominal voltage at a boundary can be different too, because the boundary contains none. Thus the comparison uses one of them.
    # Each module selects a different node for the angle 0. Thus all angles have the same offset.
    offsets = {key: second[0][key][2] - first[0][key][2] for key in common}
    offset = median(offsets.values())
    # A small part of the grid without a connection to the other parts has its own reference node.
    island = {key for key in common if abs(offsets[key] - offset) > 5}
    print(f"{len(island)} of {len(common)} terminals are in a part of the grid with a different reference node.")
    main_part = common - island
    terminals = {key for key in first[1].keys() & second[1].keys() if key in main_part}
    is_correct = [
        len(main_part) > 200 and len(island) < 0.05 * len(common),
        largest("Voltage (pu)", {key: abs(first[0][key][1] - second[0][key][1]) / first[0][key][0] for key in main_part}, VOLTAGE),
        largest("Angle (degrees)", {key: abs(offsets[key] - offset) for key in main_part}, ANGLE),
        largest("Power (MVA)", {key: abs(first[1][key] - second[1][key]) for key in terminals}, POWER),
        compare_violations(first[2]["violations"], second[2]["violations"]),
        compare_outages(first[3], second[3]),
        compare_violations(first[4]["violations"], second[4]["violations"], " with the control of tap changers"),
    ]
    call("DELETE", f"/datasets/{dataset}")
    if not all(is_correct):
        sys.exit("The results of the modules are too different.")


def compare_violations(first, second, case=""):
    print(f"Violations{case}:", *(f"{item['name']} {item['percent']} %" for item in first), "and", *(f"{item['name']} {item['percent']} %" for item in second))
    return [item["object"] for item in first] == [item["object"] for item in second] and all(abs(a["percent"] - b["percent"]) <= LOADING for a, b in zip(first, second))


def compare_outages(first, second):
    """Both modules must find the same outages with violated limits."""
    problems = [{item["object"]: item["violations"][0]["percent"] for item in outages if item["violations"]} for outages in (first, second)]
    print(f"Outages with violated limits: {len(problems[0])} and {len(problems[1])}")
    lost = [{(item["object"], name): item[name] for item in outages for name in ("lostLoad", "lostGeneration") if item["lostLoad"]} for outages in (first, second)]
    is_correct = lost[0].keys() == lost[1].keys() and largest("Lost load and generation (MW)", {key: abs(lost[0][key] - lost[1][key]) for key in lost[0]}, LOST)
    return is_correct and problems[0].keys() == problems[1].keys() and largest("Loading after an outage (%)", {key: abs(problems[0][key] - problems[1][key]) for key in problems[0]}, LOADING_AFTER_OUTAGE)


if __name__ == "__main__":
    main()

"""Measure the calculation modules with the same data, and print a table in Markdown.

Start the system without a login, and with the same number of threads for all modules:

  export SPARLECTRA_CALCULATIONS=4 POWSYBL_CALCULATIONS=4
  docker compose -f compose.yaml -f compose.sparlectra.yaml up --build --wait
  python3 tests/containers/measure-modules.py

Without files, the script uses the grid Svedala of the demo. A different grid with CGMES 3.0 comes from files, or from a dataset that exists:

  python3 tests/containers/measure-modules.py --common common.zip --boundary boundary.zip --grid grid.zip --outage-voltage 220
  python3 tests/containers/measure-modules.py --dataset NAME

The script copies the SSH models of a dataset that it made to more scenario times. Each copy has different loads. The repetitions use a different time
each time, because PowSyBl returns its last result if no value changed. Other programs on the computer change the results.
"""

import argparse
import io
import json
import re
import statistics
import subprocess
import threading
import time
import uuid
import zipfile

from modules import calculate, call, files, make_dataset, svedala


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--modules", nargs="+", default=["powsybl", "sparlectra"])
    parser.add_argument("--dataset", help="a dataset that exists. The script then does not measure other scenario times.")
    for kind in ("grid", "common", "boundary"):
        parser.add_argument(f"--{kind}", nargs="+", default=[], help=f"files of the kind {kind}")
    parser.add_argument("--authority", help="the authority of the result, if the grid contains more than one")
    parser.add_argument("--times", type=int, nargs="*", default=[24, 96], help="numbers of scenario times")
    parser.add_argument("--repetitions", type=int, default=5)
    parser.add_argument("--outage-voltage", default="0", help="the lowest nominal voltage in kV of the elements that fail")
    options = parser.parse_args()
    if options.dataset:
        rows = [measure(options.dataset, module, options, []) for module in options.modules]
    else:
        dataset = f"measure-{int(time.time())}"
        contents = files([(kind, path) for kind in ("common", "boundary", "grid") for path in getattr(options, kind)]) if options.grid else svedala()
        try:
            make_dataset(dataset, contents)
            times = add_times(dataset, contents, max([options.repetitions + 1, *options.times]))
            rows = [measure(dataset, module, options, times) for module in options.modules]
        finally:
            call("DELETE", f"/datasets/{dataset}")
    print("| Measurement |", " | ".join(options.modules), "|")
    print("|---|" + "---|" * len(rows))
    for name in rows[0]:
        print(f"| {name} |", " | ".join(row[name] for row in rows), "|")


def add_times(dataset, contents, number):
    """Copy each SSH model to more scenario times, 15 minutes apart. Each copy has loads of its own, because the store finds equal models.

    The differences are small. With 91 % of the loads, PowSyBl has no solution for Svedala.
    """
    models = [model for _, content in contents for model in texts(content) if re.search(r"Model\.profile>[^<]*SteadyStateHypothesis", model)]
    times = [f"2030-01-{1 + index // 96:02}T{index % 96 // 4:02}:{index % 4 * 15:02}:00Z" for index in range(number)]
    for index, moment in enumerate(times):
        output = io.BytesIO()
        with zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED) as archive:
            for place, model in enumerate(models):
                model = re.sub(r'(FullModel rdf:about=")[^"]*', rf"\g<1>urn:uuid:{uuid.uuid4()}", model)
                model = re.sub(r"(<\w+:Model\.scenarioTime>)[^<]*", rf"\g<1>{moment}", model)
                model = re.sub(r"(<\w+:EnergyConsumer\.[pq]>)([^<]*)", lambda match: f"{match[1]}{float(match[2]) * (0.95 + 0.05 * (index % 24) / 24):.6g}", model)
                archive.writestr(f"{place}.xml", model)
        call("POST", f"/{dataset}/cimxml", output.getvalue(), "application/zip")
    return times


def texts(content):
    if not content.startswith(b"PK"):
        return [content.decode()]
    archive = zipfile.ZipFile(io.BytesIO(content))
    return [archive.read(name).decode() for name in archive.namelist() if name.endswith(".xml")]


def seconds(milliseconds):
    return f"{milliseconds / 1000:.2f} s"


def timed(function):
    begin = time.monotonic()
    answer = function()
    return answer, 1000 * (time.monotonic() - begin)


def steps(answer):
    """The largest duration of each step"""
    results = [run["result"]["milliseconds"] for run in answer["runs"]]
    return ", ".join(f"{name} {seconds(max(result.get(name, 0) for result in results))}" for name in ("load", "calculate", "outages", "store") if name in results[0])


def measure(dataset, module, options, times):
    settings = {"authority": options.authority}
    if times:
        settings["times"] = times[:1]
    container = subprocess.run(["docker", "compose", "ps", "--quiet", module], capture_output=True, text=True, check=False).stdout.strip()
    if container:
        # A new process has no network in its memory. Thus the first calculation shows all work.
        subprocess.run(["docker", "restart", container], check=True, capture_output=True)
        while not next(item for item in json.load(call("GET", "/modules")) if item["name"] == module)["available"]:
            time.sleep(0.2)
    row = {}
    answer, duration = timed(lambda: calculate(dataset, module, **settings))
    row["First power flow after the start"] = f"{seconds(duration)} ({steps(answer)})"
    if times:
        others = [timed(lambda moment=moment: calculate(dataset, module, **settings | {"times": [moment]})) for moment in times[1:options.repetitions + 1]]
        row[f"Different loads, median of {options.repetitions}"] = f"{seconds(statistics.median(duration for _, duration in others))} (last: {steps(others[-1][0])})"
        row["Iterations with different loads"] = ", ".join(item["value"] for other, _ in others for item in other["runs"][0]["result"]["values"] if item["name"] == "Iterations")
        # The next measurement needs a result for the same data.
        calculate(dataset, module, **settings)
    repeated = [timed(lambda: calculate(dataset, module, **settings)) for _ in range(options.repetitions)]
    row[f"No change, median of {options.repetitions}. PowSyBl returns its last result"] = f"{seconds(statistics.median(duration for _, duration in repeated))} (last: {steps(repeated[-1][0])})"
    for number in options.times if times else []:
        with Memory(container) as memory:
            answer, duration = timed(lambda: calculate(dataset, module, **settings | {"times": times[:number]}))
        failed = sum(run["status"] != "DONE" for run in answer["runs"])
        row[f"{number} times"] = f"{seconds(duration)}, {memory}" + (f", {failed} without a solution" if failed else "")
    with Memory(container) as memory:
        answer, duration = timed(lambda: calculate(dataset, module, "OUTAGES", **settings, parameters={"outageMinNominalVoltage": options.outage_voltage}))
    values = {item["name"]: item["value"] for item in answer["runs"][0]["result"]["values"]}
    row["Outages"] = f"{seconds(duration)} for {values['Examined outages']}, {values['Outages with a problem']} with a problem, {memory}"
    return row


class Memory:
    """The largest memory of a container during a block"""

    def __init__(self, container):
        self.container, self.largest, self.end = container, 0, threading.Event()

    def __enter__(self):
        self.thread = threading.Thread(target=self.watch)
        self.thread.start()
        return self

    def __exit__(self, *_):
        self.end.set()
        self.thread.join()

    def watch(self):
        while self.container and not self.end.wait(0.2):
            text = subprocess.run(["docker", "stats", "--no-stream", "--format", "{{.MemUsage}}", self.container], capture_output=True, text=True, check=False).stdout
            match = re.match(r"([\d.]+)([KMG])iB", text)
            if match:
                self.largest = max(self.largest, float(match[1]) * {"K": 1 / 1024, "M": 1, "G": 1024}[match[2]])

    def __str__(self):
        return f"memory {self.largest:.0f} MiB" if self.largest else "memory unknown"


if __name__ == "__main__":
    main()

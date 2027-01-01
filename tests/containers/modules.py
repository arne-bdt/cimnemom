"""Functions for the tests and the measurements of the calculation modules. The service must have no login."""

import csv
import io
import json
import os
import pathlib
import re
import time
import urllib.parse
import urllib.request
import uuid
import zipfile

URL = f"http://localhost:{os.environ.get('CIMNEMOM_PORT', '8080')}"
ROOT = pathlib.Path(__file__).parents[2]
# The programs of this repository call only this computer. Thus they do not use a proxy.
OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}))


def call(method, path, body=None, content_type="application/json", accept="application/json"):
    data = json.dumps(body).encode() if isinstance(body, dict) else body
    request = urllib.request.Request(URL + path, data, {"Content-Type": content_type, "Accept": accept}, method=method)
    try:
        return OPENER.open(request, timeout=600)
    except urllib.error.HTTPError as error:
        raise SystemExit(f"{method} {path}: {error.code} {error.read().decode()}") from None


def make_dataset(name, contents, dataset_type="STUDY"):
    """Make a dataset from pairs of a kind and the content of a file. The kind is grid, common or boundary."""
    call("PUT", f"/datasets/{name}?type={dataset_type}")
    for schema in sorted((ROOT / "tests/nmm/resources/schemas").glob("cgmes-3.0*/*.rdf")):
        call("POST", f"/{name}/schemas", schema.read_bytes(), "application/rdf+xml")
    # The same decisions as in the demo. A study contains all profiles, thus it has only the second decision.
    choices = json.loads((ROOT / "src/demo/profile-choices.json").read_text(encoding="utf-8"))
    if dataset_type == "STUDY":
        for choice in choices["profiles"].values():
            del choice["inMasterData"]
    call("PATCH", f"/{name}/profile-choices", json.dumps(choices).encode(), "application/json")
    for kind, content in contents:
        content_type = "application/zip" if content.startswith(b"PK") else "application/rdf+xml"
        call("POST", f"/{name}/cimxml" + ("" if kind == "grid" else f"?kind={kind}"), content, content_type)


def svedala():
    """The grid Svedala of the demo, without its neighbour and without the given results."""
    source = zipfile.ZipFile(ROOT / "src/demo/grids.zip")
    names = [name for name in source.namelist() if name.startswith("Boundary_") or "Svedala" in name and name.endswith(("_EQ_1.xml", "_SSH_1.xml"))]
    return [("common", (ROOT / "src/demo/common.zip").read_bytes())] + [("grid", source.read(name)) for name in names]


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


def files(paths):
    """Read files from pairs of a kind and a path."""
    return [(kind, pathlib.Path(path).read_bytes()) for kind, path in paths]


def start(dataset, module, function="POWER_FLOW", authority=None, times=None, parameters=None):
    body = {"module": module, "function": function, "authority": authority, "scenarioTimes": times, "parameters": parameters or {}}
    return call("POST", f"/{dataset}/calculations", {name: value for name, value in body.items() if value is not None}).headers["Location"]


def wait(address, limit=1800):
    """Wait for the end of a calculation. The answer contains its results."""
    change, end = -1, time.monotonic() + limit
    while time.monotonic() < end:
        answer = json.load(call("GET", f"{address}?after={change}"))
        change = answer["change"]
        if answer["status"] in ("DONE", "FAILED"):
            return answer
    raise SystemExit(f"The calculation {address} did not end.")


def calculate(*arguments, **options):
    answer = wait(start(*arguments, **options))
    if answer["status"] != "DONE":
        raise SystemExit(f"The calculation failed: {json.dumps(answer)}")
    return answer


def query(dataset, branch, text, authority=None):
    parameters = {"branch": branch, "view": "files"} | ({"mas": authority} if authority else {})
    answer = call("POST", f"/{dataset}/sparql?{urllib.parse.urlencode(parameters)}", text.encode(), "application/sparql-query", "text/csv")
    return list(csv.DictReader(io.TextIOWrapper(answer, "utf-8")))

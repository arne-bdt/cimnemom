"""Functions for the tests and the measurements of the calculation modules. The service must have no login."""

import csv
import io
import json
import os
import pathlib
import time
import urllib.parse
import urllib.request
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


def make_dataset(name, contents):
    """Make a dataset from pairs of a kind and the content of a file. The kind is grid, common or boundary."""
    call("PUT", f"/datasets/{name}")
    for schema in sorted((ROOT / "tests/nmm/resources/schemas/cgmes-3.0").glob("*.rdf")):
        call("POST", f"/{name}/schemas", schema.read_bytes(), "application/rdf+xml")
    for kind, content in contents:
        content_type = "application/zip" if content.startswith(b"PK") else "application/rdf+xml"
        call("POST", f"/{name}/cimxml" + ("" if kind == "grid" else f"?kind={kind}"), content, content_type)


def svedala():
    """The grid Svedala of the demo, without its neighbour and without the given results."""
    source = zipfile.ZipFile(ROOT / "src/demo/grids.zip")
    names = [name for name in source.namelist() if name.startswith("Boundary_") or "Svedala" in name and name.endswith(("_EQ_1.xml", "_SSH_1.xml"))]
    return [("common", (ROOT / "src/demo/common.zip").read_bytes())] + [("grid", source.read(name)) for name in names]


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

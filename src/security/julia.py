"""The parts list (SBOM, CycloneDX) of the Sparlectra module, and its comparison with the known vulnerabilities at https://osv.dev.

"julia.py FILE" writes the list. "julia.py --check" compares it. The other tools do not know Julia.
"""

import datetime
import json
import pathlib
import sys
import tomllib
import urllib.request

MODULE = pathlib.Path(__file__).parents[1] / "sparlectra"
# The script src/sparlectra/build.sh deletes these libraries. Thus the image does not contain them.
DELETED = {"LibGit2_jll", "p7zip_jll"}


def parts():
    manifest = tomllib.loads((MODULE / "Manifest.toml").read_text())
    libraries = [(name, entry["version"], entry["uuid"]) for name, entries in manifest["deps"].items() for entry in entries if "version" in entry and name not in DELETED]
    return [("julia", manifest["julia_version"], None), *libraries]


# [impl->dsn~parts-lists~2]
def write(path):
    components = [
        {"type": "library", "bom-ref": f"{name}@{version}", "name": name, "version": version, "purl": f"pkg:julia/{name}@{version.replace('+', '%2B')}?uuid={uuid}"} if uuid
        else {"type": "platform", "bom-ref": name, "name": name, "version": version, "cpe": f"cpe:2.3:a:julialang:julia:{version}:*:*:*:*:*:*:*"}
        for name, version, uuid in parts()
    ]
    pathlib.Path(path).write_text(json.dumps({"bomFormat": "CycloneDX", "specVersion": "1.6", "version": 1, "metadata": {"component": {"type": "application", "name": "cimnemom-sparlectra"}}, "components": components}, indent=2))


def ask(names):
    queries = [{"package": {"name": name, "ecosystem": "Julia"}, "version": version} for name, version in names]
    request = urllib.request.Request("https://api.osv.dev/v1/querybatch", json.dumps({"queries": queries}).encode(), {"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=60) as answer:
        results = json.load(answer)["results"]
    return [f"{name} {version}: https://osv.dev/{item['id']}" for (name, version), result in zip(names, results, strict=True) for item in result.get("vulns", [])]


# [impl->dsn~vulnerability-check~2]
def check():
    # An empty answer can also be an error. Thus the database must first find a known vulnerability.
    if not ask([("HTTP", "1.10.0")]):
        sys.exit("The database did not find a known vulnerability of a Julia library.")
    libraries = [(name, version) for name, version, uuid in parts() if uuid]
    exceptions = {
        item["name"] for item in tomllib.loads((MODULE.parent / "security/vulnerabilities.toml").read_text()).get("PackageOverrides", [])
        if item["ecosystem"] == "Julia" and item["effectiveUntil"] > datetime.date.today()
    }
    found = ask([item for item in libraries if item[0] not in exceptions])
    accepted = ask([item for item in libraries if item[0] in exceptions])
    print(f"Julia: {len(libraries)} libraries, {len(found)} known vulnerabilities, and {len(accepted)} more with an exception")
    if found:
        sys.exit("\n".join(found))


if __name__ == "__main__":
    check() if sys.argv[1] == "--check" else write(sys.argv[1])

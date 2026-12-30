"""Start the supplied workflow "basic-study" with the grid Svedala, and look at its result in different situations.

  docker compose up --build --detach --wait
  python3 tests/containers/basic-study.py

The system must have no login. The test stops some containers for a short time, and it starts them again.
"""
# [utest->dsn~basic-study~1]
# [utest->dsn~example-modules~1]
import json
import subprocess
import time
import uuid

from modules import add_times, call, make_dataset, svedala

AUTHORITY = "http://svedala.sd/CGMES"
SHAPES = """@prefix sh: <http://www.w3.org/ns/shacl#> . @prefix cim: <http://iec.ch/TC57/CIM100#> . @prefix : <http://example.org/> .
:Line a sh:NodeShape ; sh:targetClass cim:ACLineSegment ; sh:property :R . :R a sh:PropertyShape ; sh:path cim:ACLineSegment.r ; sh:minExclusive %s ."""
INPUTS = {"workflow": "basic-study", "inputs": {"authority": AUTHORITY}}
RULES = "Rules of the profiles: The data has errors, or the validation is not complete."
OTHER = "Version of CGMES: Something else. The workflow calculates no power flow."


def docker(*arguments):
    subprocess.run(["docker", "compose", *arguments], check=True, capture_output=True, stdin=subprocess.DEVNULL)


def read(path):
    return json.load(call("GET", path))


def wait(run, condition=lambda run: run["status"] not in ("QUEUED", "RUNNING"), limit=600):
    end = time.monotonic() + limit
    while not condition(run := read(f"/runs/{run['id']}")):
        assert time.monotonic() < end, json.dumps(run, indent=1)
        time.sleep(0.5)
    return run


def begin(dataset, study=None, end="2030-01-01T00:30:00Z"):
    """Make a study and start the workflow, or start it in a study that exists."""
    if study is None:
        return json.load(call("POST", f"/{dataset}/runs", INPUTS))
    return json.load(call("POST", f"/{dataset}/studies", {"name": study, "start": "2030-01-01T00:00:00Z", "end": end, **INPUTS}))


def test(title, run, steps, status="DONE", reason=None):
    """The word for each step is its status, or the answer of a check."""
    run = wait(run)
    found = " ".join((step.get("result") or {}).get("answer", step["status"]) for step in run["steps"])
    print(f"{title}: {run['status']}: {found}: {run.get('reason', '-')}", flush=True)
    for step in run["steps"]:
        print(f"    {step['title']}: {step.get('statusName', step['status'])}. {(step.get('result') or {}).get('text', '')} {step.get('skipped', '')}", flush=True)
    assert (found, run["status"], run.get("reason")) == (steps, status, reason), json.dumps(run, indent=1)
    return run


def user_of(service):
    return subprocess.run(["docker", "compose", "exec", "-T", service, "id", "-u"], check=True, capture_output=True, text=True, stdin=subprocess.DEVNULL).stdout.strip()


def reaches(service, target):
    host, port = target.split(":")
    return subprocess.run(["docker", "compose", "exec", "-T", service, "nc", "-z", "-w", "3", host, port], capture_output=True, stdin=subprocess.DEVNULL).returncode == 0


def main():
    name = f"basic-{uuid.uuid4().hex[:8]}"
    contents = svedala()
    make_dataset(name, contents)
    add_times(name, contents, 4)
    call("PUT", f"/{name}/data?graph=cgmes:shapes:EQ600", (SHAPES % "-1").encode(), "text/turtle")
    assert [item["isSupplied"] for item in read(f"/{name}/workflows")["workflows"]] == [True]
    for service in ("cgmes", "solution"):
        assert user_of(service) == "10001"
        assert reaches(service, "nmm:8080") and not reaches(service, "store:8081") and not reaches(service, "database:5432")

    study = f"{name}-a"
    test("New study with two times", begin(name, study), "DONE DONE cgmes-3.0 missing DONE")
    docker("stop", "powsybl")
    test("The same study again, without the PowSyBl module", begin(study), "DONE DONE cgmes-3.0 complete SKIPPED")
    docker("up", "--detach", "--wait", "powsybl")

    change = """PREFIX cim: <http://iec.ch/TC57/CIM100#> DELETE { GRAPH ?g { ?l cim:EnergyConsumer.p ?p } } INSERT { GRAPH ?g { ?l cim:EnergyConsumer.p ?n } }
        WHERE { { SELECT ?g ?l ?p { GRAPH ?g { ?l cim:EnergyConsumer.p ?p } } ORDER BY ?l LIMIT 1 } BIND (?p * 1.01 AS ?n) }"""
    call("POST", f"/{study}/update?scenarioTime=2030-01-01T00:15:00Z&mas={AUTHORITY}", change.encode(), "application/sparql-update")
    test("One load of one time changed", begin(study), "DONE DONE cgmes-3.0 missing DONE")

    docker("stop", "cgmes")
    run = wait(begin(study), lambda run: "does not answer" in (run["steps"][2].get("progress") or ""))
    docker("up", "--detach", "--wait", "cgmes")
    test("The module cgmes started again during its step", run, "DONE DONE cgmes-3.0 complete SKIPPED")

    call("PUT", f"/{study}/data?graph=cgmes:shapes:EQ600", (SHAPES % "1000").encode(), "text/turtle")
    test("The data has errors", begin(study), "DONE FAILED cgmes-3.0 complete SKIPPED", reason=RULES)

    graphs = {item["data"]["data"] for item in read(f"/{study}/models")}
    call("POST", f"/{study}/update", "; ".join(f"DROP GRAPH <{graph}>" for graph in sorted(graphs)).encode(), "application/sparql-update")
    test("A study without its grid", begin(study), "DONE FAILED other SKIPPED SKIPPED", reason=f"{RULES} {OTHER}")
    for dataset in read("/datasets"):
        if dataset.startswith(name):
            call("DELETE", f"/datasets/{dataset}")
    print("The supplied workflow operates correctly.")


if __name__ == "__main__":
    main()

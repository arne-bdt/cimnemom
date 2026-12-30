"""Freeze one of two stores with the same database, and stop the other one with KILL. Then examine the unsaved work and the saved data.

  export COMPOSE_FILE=compose.yaml:tests/containers/two-stores.yaml COMPOSE_PROJECT_NAME=two-stores
  docker compose up --build --wait store second-store
  python3 tests/containers/two-stores.py

Start the stores only for this test.
"""
# [utest->dsn~unsaved-contents~1]
# [utest->dsn~more-servers~2]

import json
import os
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request

FIRST, SECOND = (f"http://localhost:{os.environ.get(name, port)}" for name, port in (("FIRST_STORE_PORT", 8091), ("SECOND_STORE_PORT", 8092)))
OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}))
DATASET = f"stores-{int(time.time())}"
SIZE = 3000


def call(url, method="GET", body=None, kind="application/json", accept="application/json"):
    request = urllib.request.Request(url, data=body, method=method, headers={"Content-Type": kind, "Accept": accept})
    try:
        with OPENER.open(request, timeout=60) as answer:
            return answer.status, answer.read().decode()
    except urllib.error.HTTPError as error:
        return error.code, error.read().decode()


def expect(answer, *status):
    assert answer[0] in status, answer
    return answer[1]


def docker(*arguments):
    return subprocess.run(["docker", "compose", *arguments], check=True, capture_output=True, text=True, stdin=subprocess.DEVNULL).stdout.strip()


def sql(query):
    return docker("exec", "-T", "database", "psql", "-U", "cimnemom", "-Atc", query)


def branch(store):
    body = json.dumps({"from": "main", "temporary": True}).encode()
    return json.loads(expect(call(f"{store}/{DATASET}/version/branches", "POST", body), 200, 201))["name"]


def add(store, name, graph):
    """Add a new graph. Its values have nothing in common with the other graphs, also not with those of an earlier test. The store counts an equal content only one time."""
    lines = "".join(f'<urn:s{i}> <urn:p> "{DATASET} {graph} {i}" .\n' for i in range(SIZE))
    url = f"{store}/{DATASET}/data?branch={name}&graph=" + urllib.parse.quote(f"cgmes:model:SV:{graph}")
    expect(call(url, "PUT", lines.encode(), "application/n-triples"), 200, 201, 204)


def merge(store, name):
    expect(call(f"{store}/{DATASET}/version/merge", "POST", json.dumps({"into": "main", "from": name}).encode()), 200, 201)


def graphs(store, name):
    """The names of the graphs, each with all its statements."""
    query = "SELECT ?g (COUNT(?o) AS ?n) { GRAPH ?g { ?s ?p ?o } } GROUP BY ?g ORDER BY ?g"
    url = f"{store}/{DATASET}/sparql?branch={name}&query=" + urllib.parse.quote(query)
    rows = expect(call(url, accept="text/csv"), 200).split()[1:]
    assert all(row.endswith(f",{SIZE}") for row in rows), rows
    return [row.split(",")[0].rsplit(":", 1)[1] for row in rows]


def wait(text, condition, seconds=60):
    start = time.monotonic()
    while not condition():
        assert time.monotonic() - start < seconds, f"After {seconds} s, this is not true: {text}"
        time.sleep(0.5)
    print(f"{text}: after {time.monotonic() - start:.0f} s", flush=True)


def used(store):
    return float(next(line for line in expect(call(f"{store}/actuator/prometheus", accept="*/*"), 200).splitlines() if line.startswith("cimnemom_temporary_data_bytes")).split()[-1])


def unsaved():
    return int(sql("SELECT count(*) FROM store.unsaved_content"))


def without_use():
    """Contents that nobody needs use the disk for ever."""
    return int(sql("SELECT count(*) FROM store.content c WHERE NOT EXISTS (SELECT 1 FROM store.delta WHERE c.id IN (additions, deletions)) "
                   "AND NOT EXISTS (SELECT 1 FROM store.snapshot WHERE content = c.id) AND NOT EXISTS (SELECT 1 FROM store.unsaved_content WHERE content = c.id) "
                   "AND NOT EXISTS (SELECT 1 FROM store.content r WHERE r.base = c.id)"))


expect(call(f"{FIRST}/datasets/{DATASET}", "PUT", b""), 200, 201, 204)
saved = branch(FIRST)
add(FIRST, saved, "saved")
merge(FIRST, saved)
lost, kept = branch(FIRST), branch(SECOND)
add(FIRST, lost, "lost")
add(SECOND, kept, "kept")
time.sleep(15)
assert unsaved() == 2, "Two stores that operate must keep their unsaved work"

docker("pause", "store")
try:
    wait("The second store deleted the unsaved work of the frozen one", lambda: unsaved() == 1)
finally:
    docker("unpause", "store")
wait("The first store does not know the lost branch", lambda: call(f"{FIRST}/{DATASET}/sparql?branch={lost}&query=ASK%7B%7D")[0] == 404)
assert used(FIRST) == 0 and used(SECOND) > 0, (used(FIRST), used(SECOND))
assert graphs(FIRST, "main") == ["saved"], graphs(FIRST, "main")
assert graphs(SECOND, kept) == ["kept", "saved"], graphs(SECOND, kept)
# The first store can continue. The restart comes later, thus this work is lost again.
again = branch(FIRST)
add(FIRST, again, "again")
assert graphs(FIRST, again) == ["again", "saved"]
assert unsaved() == 2

docker("kill", "--signal", "KILL", "store")
wait("The second store deleted the unsaved work of the stopped one", lambda: unsaved() == 1)
assert graphs(SECOND, kept) == ["kept", "saved"]
merge(SECOND, kept)
assert graphs(SECOND, "main") == ["kept", "saved"]
assert (unsaved(), without_use(), used(SECOND)) == (0, 0, 0)
docker("up", "--detach", "--wait", "store")
assert graphs(FIRST, "main") == ["kept", "saved"]
print("The two stores keep the saved data and the work of the other one.")

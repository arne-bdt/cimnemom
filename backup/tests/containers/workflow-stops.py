"""Stop or freeze the containers of the system at random times while workflows operate. Then examine the runs and their data.

  export COMPOSE_FILE=compose.yaml:tests/containers/workflow-stops.yaml COMPOSE_PROJECT_NAME=workflow-stops
  docker compose up --build --wait
  python3 tests/containers/workflow-stops.py --seconds 60

Start the system without a login, and only for this test. The test prints its start value. The option --seed repeats its random numbers, but not the
exact times. For a long test, use for example --seconds 3600 --pause 25.
"""
# [utest->dsn~workflow-stops~1]
# [utest->dsn~workflow-checks~1]

import argparse
import collections
import json
import random
import subprocess
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

from modules import OPENER, URL, add_times, call, make_dataset, svedala

AUTHORITY = "http://svedala.sd/CGMES"
SERVICES = ["nmm", "store", "database", "powsybl", "cgmes", "solution"]
# The first and the last scenario time of a study
PERIODS = [(0, 1), (0, 3), (2, 7)]
SHAPES = """@prefix sh: <http://www.w3.org/ns/shacl#> . @prefix cim: <http://iec.ch/TC57/CIM100#> . @prefix : <http://example.org/> .
:Line a sh:NodeShape ; sh:targetClass cim:ACLineSegment ; sh:property :Name . :Name a sh:PropertyShape ; sh:path cim:IdentifiedObject.name ; sh:minCount 1 ."""
RULES = {"task": "service/VALIDATE", "parameters": {"ruleSet": "names"}}
WORKFLOW = {
    "format": 1, "name": "stops", "title": "Random stops", "appliesTo": "STUDY", "triggers": [{"type": "NEW_STUDY"}, {"type": "MANUAL"}],
    "steps": [
        {"id": "copy", "title": "Copy", "task": "service/COPY"},
        {"id": "rules", "title": "Rules", "after": [{"step": "copy"}], **RULES},
        {"id": "version", "title": "Version", "task": "cgmes/CHECK", "after": [{"step": "rules"}], "answers": [{"name": "cgmes-3.0", "title": "3.0"}, {"name": "other", "title": "Other"}]},
        {"id": "flow", "title": "Power flow", "task": "powsybl/POWER_FLOW", "after": [{"step": "version", "on": ["cgmes-3.0"]}], "resultAuthority": AUTHORITY},
        {"id": "solution", "title": "Solution", "task": "solution/CHECK", "after": [{"step": "flow"}], "answers": [{"name": "complete", "title": "Complete"}, {"name": "missing", "title": "Missing"}]},
        {"id": "results", "title": "Rules of the results", "after": [{"step": "solution", "on": ["complete"]}], **RULES}]}


def docker(*arguments, is_checked=True):
    answer = subprocess.run(["docker", *arguments], capture_output=True, text=True, stdin=subprocess.DEVNULL)
    if is_checked and answer.returncode:
        raise SystemExit(f"docker {' '.join(arguments)}: {answer.stderr}")
    return answer.stdout + (answer.stderr if arguments[0] == "logs" else "")


def sql(text):
    answer = docker("compose", "exec", "-T", "database", "psql", "-U", "cimnemom", "-v", "ON_ERROR_STOP=1", "-Atc", f"SELECT to_json(t) FROM ({text}) t")
    return [json.loads(line) for line in answer.splitlines()]


def ask(method, path, body=None, limit=300, content_type="application/json", accept="application/json"):
    """Send a request until there is an answer, as a careful program does it. The result is the status and the text."""
    end = time.monotonic() + limit
    while True:
        try:
            data = json.dumps(body).encode() if isinstance(body, dict) else body
            request = urllib.request.Request(URL + path, data, {"Content-Type": content_type, "Accept": accept}, method=method)
            with OPENER.open(request, timeout=60) as answer:
                return answer.status, answer.read().decode()
        except urllib.error.HTTPError as error:
            text = error.read().decode()
            if error.code < 500:
                return error.code, text
            problem = f"{error.code} {text}"
        except (OSError, urllib.error.URLError, ConnectionError) as error:
            problem = str(error)
        except Exception as error:  # An answer that ends in its middle
            problem = repr(error)
        if time.monotonic() > end:
            raise SystemExit(f"{method} {path}: no answer: {problem}")
        time.sleep(0.5)


def get(path):
    status, text = ask("GET", path)
    if status != 200:
        raise SystemExit(f"GET {path}: {status} {text}")
    return json.loads(text)


class Stops(threading.Thread):
    """
    Stops one container after the other. A stopped container starts again after a short time. A frozen container continues in the middle of its
    work, after its leases ended. Then its old attempts are still active, and they must not save data.
    """

    def __init__(self, numbers, seconds, pause):
        super().__init__(daemon=True)
        self.numbers, self.pause, self.end = numbers, pause, time.monotonic() + seconds
        self.containers = {name: docker("compose", "ps", "-q", name).strip() for name in SERVICES}
        self.count = collections.Counter()
        self.error = None

    def run(self):
        try:
            while time.monotonic() < self.end:
                time.sleep(self.numbers.uniform(0.5, self.pause))
                # The loss of the store during these two steps is the most difficult case.
                service = self.wait_for_step() if self.numbers.random() < 0.4 else self.numbers.choice(SERVICES)
                if self.numbers.random() < 0.3:
                    self.freeze(service)
                else:
                    docker("kill", "--signal", "KILL", self.containers[service])
                    time.sleep(self.numbers.choice([0, 0.5, 3]))
                    docker("start", self.containers[service])
                self.count[service] += 1
        except BaseException as error:
            self.error = error

    def freeze(self, service):
        self.count["frozen"] += 1
        docker("pause", self.containers[service])
        try:
            time.sleep(self.numbers.uniform(3, 14))
        finally:
            docker("unpause", self.containers[service])

    def wait_for_step(self):
        task = self.numbers.choice(["flow", "rules"])
        for _ in range(50):
            try:
                with OPENER.open(f"{URL}/runs?status=RUNNING&limit=50", timeout=2) as answer:
                    if any({"flow": "Power flow", "rules": "Rules"}[task] in run["current"] for run in json.load(answer)):
                        self.count[f"store during {task}"] += 1
                        break
            except Exception:
                pass
            time.sleep(0.1)
        return "store"


class Run:
    def __init__(self, source, times, period):
        self.period, self.dataset, self.is_canceled = period, f"stops-{uuid.uuid4()}", False
        self.times = times[period[0]:period[1] + 1]
        first, last = (times[index] for index in period)
        end = f"{last[:-3]}01Z"  # One second after the last time
        body = {"name": self.dataset, "start": first, "end": end, "workflow": "stops", "key": self.dataset}
        status, text = ask("POST", f"/{source}/studies", body)
        if status != 202:
            raise SystemExit(f"The start failed: {status} {text}")
        self.id = json.loads(text)["id"]

    def cancel(self):
        """The run can end at the same time. Then the status is 409."""
        self.is_canceled = True
        status, text = ask("POST", f"/runs/{self.id}/stop")
        if status not in (200, 409):
            raise SystemExit(f"The cancel failed: {status} {text}")

    def resume(self):
        status, text = ask("POST", f"/runs/{self.id}/continue")
        if status not in (202, 409):
            raise SystemExit(f"The run does not continue: {status} {text}")
        self.is_canceled = False

    def wait(self, limit=600):
        end = time.monotonic() + limit
        while time.monotonic() < end:
            run = get(f"/runs/{self.id}")
            if run["status"] not in ("QUEUED", "RUNNING"):
                return run
            time.sleep(0.5)
        raise SystemExit(f"The run did not end: {json.dumps(run)}")


def content(dataset, times):
    """The data without random identifiers: for each time, the number of triples for each property, and all voltages."""
    def rows(moment, query):
        status, text = ask("POST", f"/{dataset}/sparql?view=files&scenarioTime={moment}", query.encode(), content_type="application/sparql-query", accept="text/csv")
        if status != 200:
            raise SystemExit(f"The query failed: {status} {text}")
        return [line.split(",") for line in text.split()[1:]]
    voltage = "PREFIX cim: <http://iec.ch/TC57/CIM100#> SELECT ?v ?a { GRAPH ?g { ?s cim:SvVoltage.v ?v ; cim:SvVoltage.angle ?a } }"
    return [(sorted(tuple(row) for row in rows(moment, "SELECT ?p (COUNT(*) AS ?n) { GRAPH ?g { ?s ?p ?o } } GROUP BY ?p")),
             sorted((round(float(v), 3), round(float(a), 3)) for v, a in rows(moment, voltage))) for moment in times]


def history(dataset):
    """The commits of the study. There is none if a cancel was faster than the copy."""
    status, text = ask("GET", f"/{dataset}/version/history?branch=main")
    return json.loads(text) if status == 200 else []


def wait_for_close(limit=180):
    end = time.monotonic() + limit
    while sql("SELECT 1 FROM nmm.workflow_step WHERE closing > 0 LIMIT 1"):
        if time.monotonic() > end:
            return False
        time.sleep(1)
    return True


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--seconds", type=int, default=60, help="the duration of the stops")
    parser.add_argument("--pause", type=float, default=6, help="the longest time between two stops in seconds. With a longer one, more runs become complete.")
    parser.add_argument("--seed", type=int, default=random.randrange(1 << 31))
    parser.add_argument("--open", type=int, default=4, help="the number of open runs")
    options = parser.parse_args()
    print(f"Start value: {options.seed}", flush=True)
    numbers = random.Random(options.seed)
    source, contents = f"source-{uuid.uuid4()}", svedala()
    make_dataset(source, contents)
    times = add_times(source, contents, 8)
    call("POST", f"/{source}/data?graph={urllib.parse.quote('cgmes:shapes:Names')}", SHAPES.encode(), "text/turtle")
    call("PUT", f"/{source}/rule-sets", {"rules": [{"name": "names", "shapes": ["Names"]}]})
    call("PUT", f"/{source}/workflows/stops", WORKFLOW)

    expected = {}
    for period in PERIODS:
        run = Run(source, times, period)
        answer = run.wait()
        if answer["status"] != "DONE":
            raise SystemExit(f"A run without stops failed: {json.dumps(answer)}")
        expected[period] = content(run.dataset, run.times)
        if not all(voltages for _, voltages in expected[period]):
            raise SystemExit("A run without stops has no result.")
    print("The runs without stops are complete.", flush=True)

    stops = Stops(random.Random(numbers.random()), options.seconds, options.pause)
    runs, cancels = [], []
    stops.start()
    while stops.is_alive():
        is_open = {run["id"] for status in ("RUNNING", "QUEUED") for run in get(f"/runs?status={status}&limit=500")}
        while len(is_open) < options.open and stops.is_alive():
            run = Run(source, times, numbers.choice(PERIODS))
            runs.append(run)
            is_open.add(run.id)
            if numbers.random() < 0.2:
                cancels.append((time.monotonic() + numbers.uniform(0, 15), run, numbers.random() < 0.5))
        for item in [item for item in cancels if item[0] < time.monotonic()]:
            cancels.remove(item)
            item[1].cancel()
            if item[2]:
                item[1].resume()
        time.sleep(0.5)
    if stops.error:
        raise SystemExit(f"A stop failed: {stops.error}")
    print(f"{sum(stops.count[name] for name in SERVICES)} stops: {dict(stops.count)}. {len(runs)} runs. Now the test waits for the end of the runs.", flush=True)

    problems, repeated = [], 0
    last = {}
    for run in runs:
        answer = run.wait()
        # The limit of three interruptions is correct behavior. The test does not hide it, and it continues the run.
        while answer["status"] == "FAILED" and "Programs stopped during this step" in answer.get("reason", ""):
            repeated += 1
            run.resume()
            answer = run.wait()
        last[run.id] = answer
        if answer["status"] != "DONE" and not (run.is_canceled and answer["status"] == "STOPPED"):
            problems.append(f"The run has the status {answer['status']}: {json.dumps(answer)}")
    if not wait_for_close():
        problems.append("There are steps that the engine did not close.")
    before = {run.id: [commit["id"] for commit in history(run.dataset)] for run in runs}
    # An action of a stopped attempt could still arrive.
    time.sleep(10)
    for run in runs:
        problems += examine(run, get(f"/runs/{run.id}"), before[run.id], expected[run.period])
    problems += [f"{name}: {rows}" for name, rows in {
        "Open steps": sql("SELECT run, position FROM nmm.workflow_step WHERE status IN ('READY', 'RUNNING') OR closing > 0"),
        "Commits without a step": sql("SELECT o.name, o.commit FROM store.operation o LEFT JOIN nmm.workflow_step s ON s.result_commit = o.commit "
                                      "WHERE o.name LIKE 'workflow/%' AND o.commit IS NOT NULL AND s.run IS NULL"),
        "Open calculations": [item for item in get("/calculations") if item.get("status") not in ("DONE", "FAILED", "STOPPED")]}.items() if rows]
    if "deadlock detected" in docker("logs", stops.containers["database"]):
        problems.append("The database reports a deadlock.")
    statuses = collections.Counter(answer["status"] for answer in last.values())
    interruptions = sum(step["interruptions"] for answer in last.values() for step in answer["steps"])
    attempts = sum(step["attempt"] for answer in last.values() for step in answer["steps"])
    print(f"Result: {dict(statuses)}, {attempts} attempts, {interruptions} interruptions, {repeated} times \"stopped 3 times\".")
    if problems:
        raise SystemExit("\n".join(problems))
    print("All conditions apply.")


def examine(run, answer, before, expected):
    problems, name = [], f"run {run.id}"
    commits = history(run.dataset)
    if [commit["id"] for commit in commits] != before:
        problems.append(f"{name}: a commit came after the close of the steps.")
    for step in answer["steps"]:
        found = [commit["id"] for commit in commits if f"run {run.id}, step {step['id']}" in (commit.get("message") or "")]
        if found != ([step["commit"]] if "commit" in step else []):
            problems.append(f"{name}: the step {step['id']} has the commits {found}: {json.dumps(step)}")
        if answer["status"] == "DONE" and ("commit" in step) != (step["id"] in ("copy", "flow")):
            problems.append(f"{name}: the step {step['id']} has an unexpected result: {json.dumps(step)}")
        # A wrong answer of a check skips the steps after it.
        if answer["status"] == "DONE" and step["status"] != "DONE":
            problems.append(f"{name}: the step {step['id']} is not complete: {json.dumps(step)}")
    if commits and "temporary-" in json.dumps(get(f"/{run.dataset}/version/refs")):
        problems.append(f"{name}: a temporary branch stays.")
    if answer["status"] == "DONE":
        for moment, actual, wanted in zip(run.times, content(run.dataset, run.times), expected):
            if actual != wanted:
                different = sorted(set(actual[0]) ^ set(wanted[0]))[:10]
                problems.append(f"{name}: the data of {moment} is different: {different}, {len(actual[1])} of {len(wanted[1])} voltages")
    return problems


if __name__ == "__main__":
    main()

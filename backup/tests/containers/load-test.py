"""Test the system with many users at the same time and with a large dataset. Print the times and the memory as a table in Markdown.

Start the system without a login. Then:

  python3 tests/containers/load-test.py --grids 20 --hours 4 --users 30 --minutes 5

The dataset contains copies of the grid Svedala of the demo. Each copy has its own authority and its own identifiers. A user looks for objects, opens
them, and reads all substations. Each tenth step is a change in a temporary branch, and then the user saves it. Between two steps, a user waits for some
seconds. Use --dataset NAME to repeat the test with a dataset that this script made.

The test fails if a request has no correct answer, if a user ends before its time, if the users send less than --fewest-requests, or if the median time of
a step is longer than --longest-median.
"""

import argparse
import hashlib
import json
import random
import re
import statistics
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request

from modules import OPENER, URL, make_dataset, svedala

CIM = "http://iec.ch/TC57/CIM100#"
TYPES = ["Substation", "ACLineSegment", "PowerTransformer", "Breaker", "ConformLoad", "SynchronousMachine"]
IDENTIFIER = re.compile(rb"[0-9a-fA-F]{8}-?(?:[0-9a-fA-F]{4}-?){3}[0-9a-fA-F]{12}")
STARTED = re.compile(rb"<md:Model.scenarioTime>([^<]*)</md:Model.scenarioTime>")


def copies(grids, hours):
    """The common data and the boundaries one time, and the grid with new identifiers for each authority and hour."""
    source = svedala()
    is_grid = [b"http://svedala.sd/CGMES</md:Model.modelingAuthoritySet>" in content for _, content in source]
    for item, own in zip(source, is_grid):
        if not own:
            yield item
    models = [content for (_, content), own in zip(source, is_grid) if own]
    # The copies keep the references to common data and to boundaries.
    defined = {found.lower() for content in models for name in re.findall(rb'rdf:(?:ID|about)="[^"]*"', content) for found in IDENTIFIER.findall(name)}
    for grid in range(grids):
        for content in models:
            is_equipment = b"<cim:Substation " in content
            own = re.search(rb'FullModel rdf:about="urn:uuid:([^"]*)"', content)[1].lower()
            for hour in range(1 if is_equipment else hours):
                def new(match, hour=hour):
                    old = match[0].lower()
                    if old not in defined:
                        return match[0]
                    text = hashlib.md5(old.replace(b"-", b"") + f"{grid} {hour if old == own and not is_equipment else ''}".encode()).hexdigest()
                    return (f"{text[:8]}-{text[8:12]}-{text[12:16]}-{text[16:20]}-{text[20:]}" if b"-" in old else text).encode()
                changed = IDENTIFIER.sub(new, content).replace(b"http://svedala.sd/CGMES", authority(grid).encode())
                if not is_equipment:
                    changed = STARTED.sub(f"<md:Model.scenarioTime>2030-01-01T{hour:02}:30:00Z</md:Model.scenarioTime>".encode(), changed)
                    # Different loads for each hour
                    changed = re.sub(rb"(<cim:EnergyConsumer\.p>)([^<]*)", lambda match, hour=hour: match[1] + str(float(match[2]) * (1 + hour / 50)).encode(), changed)
                yield "grid", changed


def authority(grid):
    return f"http://grid{grid:02}.example/CGMES"


class User(threading.Thread):
    """A user of the web interface. The queries have the same form as the queries of its pages."""

    # Seconds before the first step, and between two steps
    START = 5
    PAUSE = (2, 6)
    # The part of the steps with a change
    CHANGES = 0.1

    def __init__(self, number, options, times, problems):
        super().__init__(daemon=True)
        self.random = random.Random(number)
        self.number, self.options, self.times, self.problems = number, options, times, problems
        self.end = 0
        self.is_complete = False

    def send(self, name, method, path, member, body=None, content_type="application/json", headers=None):
        """@param member each correct answer is a JSON object with this member
        @return the answer, or None after a problem"""
        data = json.dumps(body).encode() if isinstance(body, dict) else body
        request = urllib.request.Request(URL + f"/{self.options.dataset}" + path, data, {"Content-Type": content_type, "Accept": "application/json"} | (headers or {}), method=method)
        start = time.monotonic()
        try:
            with OPENER.open(request, timeout=120) as answer:
                content = answer.read()
            duration = time.monotonic() - start
            result = json.loads(content)
            if not isinstance(result, dict) or member not in result:
                self.problems.append(f"{name}: the answer has no member {member}: {content[:200]}")
                return None
            self.times.append((name, duration))
            return result
        # Also an incomplete answer, or an answer that is not JSON
        except Exception as error:
            text = f"{type(error).__name__}: {error}"
            if isinstance(error, urllib.error.HTTPError):
                with error:
                    text = error.read().decode(errors="replace")[:200]
            self.problems.append(f"{name}: {getattr(error, 'code', '')} {text}")
            return None

    def context(self, branch, mas):
        return urllib.parse.urlencode({"branch": branch, "mas": mas, "scenarioTime": self.hour})

    def query(self, name, text, branch, mas):
        answer = self.send(name, "POST", "/sparql?" + self.context(branch, mas), "results", text.encode(), "application/sparql-query", {"Accept": "application/sparql-results+json"})
        return [{key: value["value"] for key, value in row.items()} for row in answer["results"]["bindings"]] if answer else []

    def run(self):
        self.work()
        self.is_complete = True

    def work(self):
        """One step or more, until the end of the test"""
        time.sleep(self.random.uniform(0, self.START))
        while True:
            try:
                self.step()
            # An error must not end the user. Without its requests, the test is easier.
            except Exception as error:
                self.problems.append(f"The step of a user stopped: {type(error).__name__}: {error}")
            if time.monotonic() >= self.end:
                return
            time.sleep(self.random.uniform(*self.PAUSE))

    def step(self):
        mas = authority(self.random.randrange(self.options.grids))
        kind = self.random.choice(TYPES)
        self.hour = f"2030-01-01T{self.random.randrange(self.options.hours):02}:30:00Z"
        self.send("Open a page (context)", "GET", "/context?" + self.context("main", mas), "models")
        found = self.query("List of 50 objects", f"SELECT ?g ?s ?name {{ GRAPH ?g {{ ?s a <{CIM}{kind}> ; <{CIM}IdentifiedObject.name> ?name }} }} ORDER BY ?name LIMIT 50", "main", mas)
        if not found:
            self.problems.append("The list is empty")
            return
        item = self.random.choice(found)
        self.query("All facts of an object", f"SELECT ?graph ?property ?value WHERE {{ GRAPH ?graph {{ <{item['s']}> ?property ?value }} }}", "main", mas)
        self.query("All links to an object", f"SELECT DISTINCT ?property ?s WHERE {{ GRAPH ?g {{ ?s ?property <{item['s']}> }} }} LIMIT 100", "main", mas)
        chance = self.random.random()
        if chance < self.CHANGES:
            self.change(item, mas)
        elif chance < self.CHANGES + 0.15:
            self.query("Count the equipment of each substation", f"""SELECT ?name (COUNT(?e) AS ?n) {{ GRAPH ?g {{ ?e <{CIM}Equipment.EquipmentContainer>/<{CIM}Bay.VoltageLevel>?/<{CIM}VoltageLevel.Substation> ?s .
                ?s <{CIM}IdentifiedObject.name> ?name }} }} GROUP BY ?name ORDER BY ?name""", "main", mas)

    def change(self, item, mas):
        branch = self.send("Start to edit", "POST", "/version/branches", "name", {"from": "main", "temporary": True, "into": "main"})
        if not branch:
            return
        name = branch["name"]
        update = f"WITH <{item['g']}> DELETE {{ <{item['s']}> <{CIM}IdentifiedObject.description> ?old }} INSERT {{ <{item['s']}> <{CIM}IdentifiedObject.description> \"User {self.number}, {time.time()}\" }} WHERE {{ OPTIONAL {{ <{item['s']}> <{CIM}IdentifiedObject.description> ?old }} }}"
        self.send("Change a value", "POST", "/update?" + self.context(name, mas), "id", update.encode(), "application/sparql-update")
        self.send("Save", "POST", "/version/merge", "result", {"into": "main", "from": name})


def heap(service):
    """The memory of the old generation of Java in MiB. The name depends on the memory limit of the container."""
    text = subprocess.run(["docker", "compose", "exec", "-T", service, "wget", "-qO-", f"http://localhost:{dict(store=8081, nmm=8080)[service]}/actuator/prometheus"], capture_output=True, text=True, check=False).stdout
    found = re.search(r'^jvm_memory_used_bytes\{[^}]*id="(?:G1 Old Gen|Tenured Gen)"[^}]*\} (\S+)', text, re.M)
    return float(found[1]) / 2**20 if found else 0


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--dataset")
    parser.add_argument("--grids", type=int, default=20)
    parser.add_argument("--hours", type=int, default=4)
    parser.add_argument("--users", type=int, default=30)
    parser.add_argument("--minutes", type=float, default=5)
    parser.add_argument("--longest-median", type=float, default=1000, metavar="MILLISECONDS")
    # A user makes a step with 4 or more requests, and then a pause of 4 seconds on average. This gives approximately 65 requests in a minute.
    parser.add_argument("--fewest-requests", type=float, default=30, metavar="NUMBER", help="for each user and minute")
    options = parser.parse_args()
    if not options.dataset:
        options.dataset = f"load-{int(time.time())}"
        start = time.monotonic()
        make_dataset(options.dataset, copies(options.grids, options.hours))
        print(f"Import of the dataset {options.dataset}: {time.monotonic() - start:.0f} s")
    largest = {service: 0.0 for service in ("store", "nmm")}
    before = {service: heap(service) for service in largest}
    times, problems = [], []
    users = [User(number, options, times, problems) for number in range(options.users)]
    for user in users:
        user.end = time.monotonic() + options.minutes * 60
        user.start()
    while alive := [user for user in users if user.is_alive()]:
        for service in largest:
            largest[service] = max(largest[service], heap(service))
        alive[0].join(2)
    print(f"\n{options.users} users, {options.minutes:g} minutes, {options.grids} grids with {options.hours} hours: {len(times)} requests, {len(problems)} problems\n")
    print("| Step | Number | Median | 95 % are faster than | Slowest |\n|---|---|---|---|---|")
    for name in dict.fromkeys(name for name, _ in times):
        values = sorted(value for other, value in times if other == name)
        print(f"| {name} | {len(values)} | {statistics.median(values) * 1000:.0f} ms | {values[int(len(values) * 0.95)] * 1000:.0f} ms | {values[-1] * 1000:.0f} ms |")
    print("\n| Service | Old generation before | Largest during the test |\n|---|---|---|")
    for service, value in largest.items():
        print(f"| {service} | {before[service]:.0f} MiB | {value:.0f} MiB |")
    for problem in sorted(set(problems))[:10]:
        print("PROBLEM", problems.count(problem), problem)
    # The first step can start some seconds after the start of the test.
    fewest = options.users * max(0, options.minutes - User.START / 60) * options.fewest_requests
    causes = []
    if len(times) < max(1, fewest):
        causes.append(f"There were only {len(times)} correct answers. The minimum is {fewest:.0f}.")
    early = sum(not user.is_complete for user in users)
    if early:
        causes.append(f"{early} users ended before the end of the test.")
    slow = [name for name in {name for name, _ in times} if statistics.median(value for other, value in times if other == name) * 1000 > options.longest_median]
    if slow:
        causes.append(f"These steps have a median of more than {options.longest_median:g} ms: " + ", ".join(sorted(slow)))
    for cause in causes:
        print("PROBLEM", cause)
    if problems or causes:
        sys.exit("The test with many users failed.")


if __name__ == "__main__":
    main()

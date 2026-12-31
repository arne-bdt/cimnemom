#!/usr/bin/env python3
"""Test coverage for people, agents and CI. Python standard library only.

  run [PART..]    run the tests, measure their coverage, then do the same as "check"
  check [PART..]  show the coverage of the last run, and fail below the limits
  raise [PART..]  increase the limits to one percent below the last run, but never decrease them
  missing TEXT    print the lines without a test of all files that have TEXT in their path
  test MODULE..   run the tests of some Java modules only, for example "test core store". Their values are then in dist/MODULE/jacoco.exec
  join            make the Java report from the values of all modules, then do the same as "check java"

GitHub uses "test" in different jobs at the same time, and then "join". The result is the same as with "run java".
The parts are java, javascript, python and julia. Without a part, the commands use the first three.
The limits are in tools/coverage-limits.json. The reports are in dist/coverage/PART, also as HTML.
"""
import json
import math
import os
import re
import shutil
import subprocess
import sys
from collections import defaultdict
from pathlib import Path
from xml.parsers import expat

ROOT = Path(__file__).resolve().parent.parent
REPORTS = ROOT / "dist" / "coverage"
LIMITS = ROOT / "tools" / "coverage-limits.json"
USUAL = ["java", "javascript", "python"]
# In MB: the memory of one process with tests and its database, and the memory that stays free for other programs.
PROCESS_MEMORY = 1400
RESERVE = 4000
KINDS = ["lines", "branches"]
# JaCoCo writes this text if a class is not the one that the tests executed. It then ignores the values, and the result is too low.
OTHER_CLASSES = re.compile(r"do(?:es)? not match")

# Maven writes the measured values of each module into dist/MODULE/jacoco.exec, and adds to values that exist.
COMMANDS = {
    "java": [["mvn", "-B", "-q", "test", "-Pcoverage", "-Dtest.processes={processes}"]],
    "javascript": [["npm", "run", "test:coverage"]],
    "python": [
        [sys.executable, "-m", "coverage", "run", "--branch", "--source=tools,src/security,src/checks", "-m", "unittest", "discover", "tests"],
        [sys.executable, "-m", "coverage", "html", "--quiet", "--directory=dist/coverage/python"],
        [sys.executable, "-m", "coverage", "lcov", "--quiet", "-o", "dist/coverage/python/lcov.info"]],
    "julia": [["julia", "--project=src/sparlectra", "--threads=3,1", "--code-coverage=@src/sparlectra/src",
               "--code-coverage=dist/coverage/julia/lcov.info", "tests/sparlectra/runtests.jl"]],
}


class Problem(Exception):
    """A message for the user."""


def free_memory():
    """The memory in MB that programs can use now, or None on a system that does not tell it in this file."""
    try:
        found = re.search(r"^MemAvailable:\s+(\d+) kB", Path("/proc/meminfo").read_text(encoding="utf-8"), re.M)
    except OSError:
        return None
    return int(found.group(1)) // 1024 if found else None


def test_processes(processors=None, memory=None):
    """
    The number of processes for the Java tests. Many tests wait for a part of their time, thus a small computer can use one process for each
    processor. A larger one needs half of them, because the Java compiler and the tested services have their own threads. TEST_PROCESSES replaces this number.
    """
    if processors is None and os.environ.get("TEST_PROCESSES"):
        return int(os.environ["TEST_PROCESSES"])
    processors = processors or (len(os.sched_getaffinity(0)) if hasattr(os, "sched_getaffinity") else os.cpu_count() or 1)
    memory = memory or free_memory()
    wanted = processors if processors <= 4 else max(4, processors // 2)
    return max(1, min(wanted, (memory - RESERVE) // PROCESS_MEMORY)) if memory else wanted


class File:
    """For each line: the number of the covered and of all branches, and if a test executed the line."""

    def __init__(self):
        self.lines = {}
        self.branches = defaultdict(lambda: [0, 0])

    def counts(self):
        return {"lines": (sum(self.lines.values()), len(self.lines)),
                "branches": tuple(map(sum, zip((0, 0), *self.branches.values())))}


def read_jacoco(text):
    """The report of JaCoCo for more than one module: {path: File}."""
    files = {}
    group = package = current = None

    def start(name, values):
        nonlocal group, package, current
        if name == "group":
            group = values["name"].removeprefix("cimnemom-")
        elif name == "package":
            package = values["name"]
        elif name == "sourcefile":
            current = files.setdefault(f"src/{group}/java/{package}/{values['name']}", File())
        elif name == "line":
            number = int(values["nr"])
            current.lines[number] = int(values["ci"]) > 0
            if int(values["mb"]) + int(values["cb"]):
                current.branches[number] = [int(values["cb"]), int(values["mb"]) + int(values["cb"])]

    def entity(*_):
        raise Problem("The XML file contains an entity. This is not a report of JaCoCo.")

    parser = expat.ParserCreate()
    parser.StartElementHandler = start
    # The report names a DTD. The parser does not read it, and it permits no entities.
    parser.EntityDeclHandler = entity
    try:
        parser.Parse(text, True)
    except (expat.ExpatError, KeyError, ValueError, AttributeError) as error:
        raise Problem(f"The XML file is not a report of JaCoCo: {error}") from error
    return files


def path_of(name):
    """The path in the repository. In the image of the Sparlectra module, the program is in /app."""
    name = re.sub(r"^/app/", "src/sparlectra/", name.replace("\\", "/"))
    return name.removeprefix(ROOT.as_posix() + "/")


def read_lcov(text):
    """The format of LCOV from Vitest, coverage.py and Julia: {path: File}."""
    files = {}
    current = None
    for line in text.splitlines():
        kind, _, value = line.partition(":")
        cells = value.split(",")
        if kind == "SF":
            current = files.setdefault(path_of(value), File())
        elif kind == "DA":
            number = int(cells[0])
            current.lines[number] = current.lines.get(number, False) or int(cells[1]) > 0
        elif kind == "BRDA":
            counts = current.branches[int(cells[0])]
            counts[0] += cells[-1] not in ("-", "0")
            counts[1] += 1
    return files


def report_of(part):
    return REPORTS / part / ("jacoco.xml" if part == "java" else "lcov.info")


def read_part(part):
    file = report_of(part)
    if not file.is_file():
        raise Problem(f"The report {file.relative_to(ROOT).as_posix()} is absent. Use \"python tools/coverage_report.py run {part}\".")
    text = file.read_text(encoding="utf-8")
    return read_jacoco(text) if part == "java" else read_lcov(text)


def add(files):
    counts = [file.counts() for file in files]
    return {kind: tuple(map(sum, zip((0, 0), *(count[kind] for count in counts)))) for kind in KINDS}


def percent(count):
    """Two decimals, rounded down. Thus a value is never better than the real one."""
    covered, total = count
    return math.floor(covered * 10000 / total) / 100 if total else 100.0


def by_module(files, modules):
    """Each file belongs to the module with the longest path. {module: {path: File}}"""
    result = {module: {} for module in modules}
    for path, file in files.items():
        found = [module for module in modules if path.startswith(module + "/")]
        if not found:
            raise Problem(f"{path} belongs to no module in {LIMITS.relative_to(ROOT).as_posix()}.")
        result[max(found, key=len)][path] = file
    return result


def text_of(count):
    return f"{percent(count):.2f} % ({count[0]}/{count[1]})" if count[1] else "none"


def examine(part, files, limits):
    """The rows of the table for the modules and for their packages, and the errors."""
    modules, packages, errors = [], [], []
    for module, contents in by_module(files, limits).items():
        counts = add(contents.values())
        if not counts["lines"][1]:
            errors.append(f"{module}: the report for {part} contains no lines of this module")
            continue
        cells = []
        for kind in KINDS:
            limit = limits[module].get(kind)
            if limit is not None and percent(counts[kind]) < limit:
                errors.append(f"{module}: {percent(counts[kind])} % of the {kind} have a test. The limit is {limit} %")
            cells += [text_of(counts[kind]), "-" if limit is None else f"{limit} %"]
        modules.append([module, *cells])
        folders = defaultdict(list)
        for path, file in contents.items():
            folders[path.rpartition("/")[0]].append(file)
        packages += [[name.replace("/java/io/github/arnebdt/cimnemom", " "), *(text_of(add(folders[name])[kind]) for kind in KINDS)] for name in sorted(folders)]
    return modules, packages, errors


def table(head, rows):
    rows = [head, ["---"] + ["---:"] * (len(head) - 1), *rows]
    return "\n".join("| " + " | ".join(row) + " |" for row in rows)


def aligned(head, rows):
    widths = [max(len(row[i]) for row in [head, *rows]) for i in range(len(head))]
    return "\n".join("  ".join([row[0].ljust(widths[0]), *(cell.rjust(width) for cell, width in zip(row[1:], widths[1:]))]) for row in [head, *rows])


def read_limits():
    return json.loads(LIMITS.read_text(encoding="utf-8"))


def check(parts):
    limits = read_limits()
    modules, packages, errors = [], [], []
    for part in parts:
        try:
            results = examine(part, read_part(part), limits[part])
        except Problem as problem:
            results = [], [], [str(problem)]
        for collected, result in zip((modules, packages, errors), results):
            collected += result
    head, details = ["Module", "Lines", "Limit", "Branches", "Limit"], ["Package", "Lines", "Branches"]
    print(aligned(details, packages), aligned(head, modules), sep="\n\n")
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as file:
            file.write("\n\n".join(["## Test coverage", table(head, modules), *(f"- **{error}**" for error in errors),
                                    "<details><summary>Packages</summary>", table(details, packages), "</details>\n"]))
    for error in errors:
        print(f"ERROR {error}", file=sys.stderr)
    return 1 if errors else 0


def increase(parts):
    limits = read_limits()
    for part in parts:
        for module, contents in by_module(read_part(part), limits[part]).items():
            counts = add(contents.values())
            for kind in KINDS:
                if counts[kind][1]:
                    limits[part][module][kind] = max(limits[part][module].get(kind, 0), math.floor(percent(counts[kind])) - 1)
    rows = ",\n".join(f"  {json.dumps(part)}: {{\n" + ",\n".join(f"    {json.dumps(module)}: {json.dumps(limit)}" for module, limit in modules.items()) + "\n  }"
                      for part, modules in limits.items())
    LIMITS.write_text("{\n" + rows + "\n}\n", encoding="utf-8")
    return 0


def ranges(file):
    """The lines without a test, for example "3-5 9". Lines without code do not divide a range."""
    result, last = [], False
    for number in sorted(file.lines):
        if not file.lines[number]:
            result[-1:] = [(result[-1][0], number)] if last else [*result[-1:], (number, number)]
        last = not file.lines[number]
    return " ".join(str(a) if a == b else f"{a}-{b}" for a, b in result)


def missing(text):
    for part in COMMANDS:
        if report_of(part).is_file():
            for path, file in sorted(read_part(part).items()):
                if text in path:
                    partial = " ".join(str(n) for n, (covered, total) in sorted(file.branches.items()) if covered < total and file.lines.get(n))
                    print(f"{path}\n  lines without a test: {ranges(file) or 'none'}\n  lines with an absent branch: {partial or 'none'}")
    return 0


def run(parts):
    for part in parts:
        shutil.rmtree(REPORTS / part, ignore_errors=True)
        (REPORTS / part).mkdir(parents=True)
        if part == "java":
            for old in (ROOT / "dist").glob("*/jacoco.exec"):
                old.unlink()
        for command in COMMANDS[part]:
            command = [word.replace("{processes}", str(test_processes())) for word in command]
            environment = {**os.environ, "COVERAGE_FILE": str(REPORTS / "python" / ".coverage")}
            if start(command, env=environment).returncode:
                hint = ". Install it with \"python -m pip install --require-hashes -r tools/requirements.txt\"" if part == "python" and not has_coverage() else ""
                raise Problem(f"This command failed: {' '.join(command)}{hint}")
    return check(parts)


def start(command, **options):
    """Execute a program in the root folder."""
    return subprocess.run([shutil.which(command[0]) or command[0], *command[1:]], cwd=ROOT, **options)


def java_modules():
    return re.findall(r"<module>src/(\w+)</module>", (ROOT / "pom.xml").read_text(encoding="utf-8"))


def test(modules):
    """The tests of some Java modules. Maven also compiles the modules that they need, but without their tests."""
    known = java_modules()
    unknown = [module for module in modules if module not in known]
    if unknown:
        raise Problem(f"Unknown module: {', '.join(unknown)}. The modules are {', '.join(known)}.")
    for module in modules:
        (ROOT / "dist" / module / "jacoco.exec").unlink(missing_ok=True)
    command = ["mvn", "-B", "-q", "test", "-Pcoverage", "-pl", ",".join(f"src/{module}" for module in modules), "-am", f"-Dtest.processes={test_processes()}",
               *(f"-Dwithout.{module}=true" for module in known if module not in modules)]
    if start(command).returncode:
        raise Problem(f"This command failed: {' '.join(command)}")
    return 0


def join():
    """One report from the values of tests that different computers executed. The classes must be the same, thus Maven compiles them with the same version of Java."""
    absent = [module for module in java_modules() if not (ROOT / "dist" / module / "jacoco.exec").is_file()]
    if absent:
        raise Problem(f"There are no values of the tests of {', '.join(absent)}.")
    shutil.rmtree(REPORTS / "java", ignore_errors=True)
    # Without the option -q, because it hides the warnings.
    result = start(["mvn", "-B", "-ntp", "test", "-Pcoverage", "-Dmaven.test.skip=true"], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8")
    others = [line for line in result.stdout.splitlines() if OTHER_CLASSES.search(line)]
    if result.returncode or others:
        print("\n".join(others or result.stdout.splitlines()[-60:]), file=sys.stderr)
        raise Problem("The tests executed other classes. Use the same version of Java for all jobs." if others else "Maven cannot make the report.")
    return check(["java"])


def has_coverage():
    return subprocess.run([sys.executable, "-c", "import coverage"], cwd=ROOT, capture_output=True).returncode == 0


def main(arguments):
    command, *rest = arguments or [""]
    try:
        if command == "missing" and len(rest) == 1:
            return missing(rest[0])
        if command == "test" and rest:
            return test(rest)
        if command == "join" and not rest:
            return join()
        if command in ("run", "check", "raise") and set(rest) <= set(COMMANDS):
            return {"run": run, "check": check, "raise": increase}[command](rest or USUAL)
    except (Problem, FileNotFoundError) as problem:
        print(f"ERROR {problem}", file=sys.stderr)
        return 1
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

#!/usr/bin/env python3
"""The three stages of the tests, for people and agents. Python standard library only.

  quick [--since COMMIT] [--list] [TEXT..]
                          during the work: the tests of the changed files, in less than 2 minutes.
                          TEXT adds the Java test classes that have TEXT in their name.
  complete [PART..]       before each merge: all tests with the limits of the coverage, and all checks.
                          The parts are docs, python, lint, javascript, java, jena, book and spotbugs.
  heavy [PART..]          load, long random tests and very large grids. The parts are java (the usual one), containers and local.
  needs-heavy COMMIT      print the parts of the heavy stage that the changes since COMMIT need, or "no" (tools/heavy-paths.txt)
  names [DIRECTORY..]     compare the names in our files with the profiles, or with the RDFS files of a new version in these directories.
                          It prints each place that needs a change.
  times                   write the times of the test classes of the last complete run into tools/test-times.json

The documentation is in docs/arc42/08-concepts.md, chapter "Stages of the tests".
"""
import json
import os
import re
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ElementTree
from concurrent.futures import ThreadPoolExecutor
from fnmatch import fnmatchcase
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import coverage_report  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
LOGS = ROOT / "dist" / "stage"
TIMES = ROOT / "tools" / "test-times.json"
NAMES = ROOT / "dist" / "profile-names.txt"
HEAVY_PATHS = ROOT / "tools" / "heavy-paths.txt"
# The parts that GitHub can execute. Each one is a job of the workflow "heavy".
HEAVY_PARTS = ("java", "containers")
LOCAL = ROOT / "resources" / "heavy-tests.txt"
JAVA = re.compile(r"(src|tests)/(converter|core|store|nmm|powsybl)/")
TAG = re.compile(r"\[(?:impl|utest)->(dsn~[\w.-]+~\d+)\]")
WORD = re.compile(r"\w+")
# The Java tests of the quick stage get this time in seconds. Maven, the compiler and the start of the processes need the rest of the 2 minutes.
QUICK_SECONDS = int(os.environ.get("QUICK_SECONDS", "45"))
START_SECONDS = 8
UNKNOWN_SECONDS = 5
# The long form of the random tests. The complete stage executes the same tests with their short form.
# The query 23,756 shows a known error of Jena. docs/review.md contains the question about it. After the correction, use 150,000 queries.
LONG_FORM = {"seconds": 600, "situations": 600, "situations.threads": 4, "workflows": 1_000_000, "queries": 23_000}


class Problem(Exception):
    """A message for the user."""


def run(command, log=None, environment=None):
    """Execute a program in the root folder. With a log, nothing appears in the console. @return its exit code"""
    command = [shutil.which(command[0]) or command[0], *command[1:]]
    environment = {**os.environ, **(environment or {})}
    if log is None:
        return subprocess.run(command, cwd=ROOT, env=environment, stdin=subprocess.DEVNULL).returncode
    with open(log, "a", encoding="utf-8") as file:
        return subprocess.run(command, cwd=ROOT, env=environment, stdin=subprocess.DEVNULL, stdout=file, stderr=subprocess.STDOUT).returncode


def git(*arguments):
    result = subprocess.run(["git", *arguments], cwd=ROOT, capture_output=True, text=True, encoding="utf-8")
    if result.returncode:
        raise Problem(result.stderr.strip())
    return result.stdout


def changed_files(since=None):
    """The files that are different from a commit, together with the files that Git does not know. A deleted file is also a change."""
    names = git("diff", "--name-only", "--no-renames", "-z", since or "HEAD").split("\0")
    return sorted({*names, *git("ls-files", "--others", "--exclude-standard", "-z").split("\0")} - {""})


# Selection of the Java tests


class TestFile:
    """One Java file in tests/MODULE/java. It is a test class, or a part that test classes use."""

    def __init__(self, path, text):
        self.path = path
        self.module = path.split("/")[1]
        self.name = path.partition("/java/")[2].removesuffix(".java").replace("/", ".")
        self.simple = self.name.rpartition(".")[2]
        self.is_test = self.simple.endswith("Test")
        self.text = text
        self.words = frozenset(WORD.findall(text))
        self.items = frozenset(TAG.findall(text))


def test_files():
    return [TestFile(path.relative_to(ROOT).as_posix(), path.read_text(encoding="utf-8")) for path in sorted((ROOT / "tests").glob("*/java/**/*.java"))]


def users_of(file, files):
    """The test classes that get their content from a file: the class itself, its subclasses, and all users of a part."""
    found, open_files = {}, [file]
    while open_files:
        current = open_files.pop()
        if current.name in found:
            continue
        found[current.name] = current
        extends = re.compile(rf"\bextends\s+{current.simple}\b")
        open_files += [other for other in files if other is not current and (extends.search(other.text) if current.is_test else current.simple in other.words)]
    return [item for item in found.values() if item.is_test]


def select(changed, files, read):
    """
    The Java test classes for the changed files: {class: (rank, reason)}. The rank 0 is a changed test, or the test
    with the name of the changed class. 1 is a test that uses the changed file, 2 a test of the same design item, and 3 another test of the module.

    @param read gives the text of a file, or an empty text if it does not exist
    """
    result = {}

    def add(items, rank, reason):
        for item in items:
            if rank < result.get(item.name, (9,))[0]:
                result[item.name] = (rank, reason)

    by_path = {file.path: file for file in files}
    for path in changed:
        if path.endswith("pom.xml"):
            # Maven compiles all modules. Only the complete stage can examine a new version of a library.
            continue
        if path in by_path:
            add(users_of(by_path[path], files), 0, path)
        elif JAVA.match(path) or path.startswith("src/demo/"):
            named = [user for file in files if uses(file, path) for user in users_of(file, files)] if path.endswith(".java") else users_of_data(path, files)
            add([user for user in named if user.simple == path.rpartition("/")[2].removesuffix(".java") + "Test"], 0, path)
            add(named, 1, path)
            items = set(TAG.findall(read(path)))
            same = [user for file in files if file.items & items for user in users_of(file, files)]
            add(same, 2, path)
            module = path.split("/")[1]
            if not named and not same:
                add([file for file in files if file.is_test and file.module == module], 3, path)
    return result


def uses(file, path):
    """If a file of the tests names a Java class. A class of a different package needs an import. Thus two classes with the same short name do not disturb."""
    package, _, name = path.partition("/java/")[2].removesuffix(".java").replace("/", ".").rpartition(".")
    return name in file.words and (file.name.rpartition(".")[0] == package or f"{package}.{name}" in file.text)


def users_of_data(path, files):
    """The tests that name a file with data, or the nearest folder that a test names."""
    parts = path.split("/")
    for text in [parts[-1], *("/".join(parts[:end]) for end in range(len(parts) - 1, 1, -1))]:
        found = [user for file in files if f"{text}\"" in file.text or f"{text}/" in file.text for user in users_of(file, files)]
        if found:
            return found
    return []


def duration(names, times, processes, modules):
    """Maven tests one module after the other. In a module, the longest class or the sum of all classes limits the time."""
    seconds = {}
    for name in names:
        seconds.setdefault(modules[name], []).append(times.get(name, UNKNOWN_SECONDS))
    return sum(START_SECONDS + max(sum(values) / processes, max(values)) for values in seconds.values())


def fit(selected, times, processes, limit, modules):
    """
    Divide the classes into the ones that the time permits and the others. The tests with the rank 0 always belong to the first group. The most direct tests come
    first, and then the quickest ones.
    """
    chosen, late = [], []
    for name in sorted(selected, key=lambda name: (selected[name][0], times.get(name, UNKNOWN_SECONDS), name)):
        if selected[name][0] == 0 or duration([*chosen, name], times, processes, modules) <= limit:
            chosen.append(name)
        else:
            late.append(name)
    return chosen, late


def read_times():
    return json.loads(TIMES.read_text(encoding="utf-8")) if TIMES.is_file() else {}


def write_times():
    """
    Only classes with a time that is important for the selection. Other work on the computer makes each class slower, thus the smaller time stays. Delete the
    file first if a class became slower because of its new tests.
    """
    known, times = read_times(), {}
    for report in (ROOT / "dist").glob("*/surefire-reports/TEST-*.xml"):
        root = ElementTree.parse(report).getroot()
        seconds = float(root.get("time").replace(",", ""))
        if seconds >= UNKNOWN_SECONDS:
            times[root.get("name")] = min(round(seconds), known.get(root.get("name"), round(seconds)))
    if not times:
        raise Problem("There is no report of a test run. Use \"python tools/stage.py complete java\" first.")
    TIMES.write_text(json.dumps(dict(sorted(times.items())), indent=2) + "\n", encoding="utf-8")
    return 0


# Execution


def execute(*lanes):
    """
    Execute the lanes at the same time, and the parts of a lane one after the other. An error does not stop the other parts.

    @param lanes {name of a part: function that gets the file for the log and returns an exit code}
    @return the names of the parts with an error
    """
    failed = []

    def measure(name, action):
        start = time.monotonic()
        try:
            code = action(LOGS / f"{name}.log")
        except (Problem, coverage_report.Problem, OSError) as problem:
            with open(LOGS / f"{name}.log", "a", encoding="utf-8") as log:
                log.write(f"ERROR {problem}\n")
            code = 1
        print(f"{'FAILED' if code else 'passed'}  {name:<11} {time.monotonic() - start:5.0f} s", flush=True)
        if code:
            failed.append(name)

    lanes = [lane for lane in lanes if lane]
    with ThreadPoolExecutor(max(1, len(lanes))) as threads:
        for future in [threads.submit(lambda lane: [measure(*part) for part in lane.items()], lane) for lane in lanes]:
            future.result()
    for name in failed:
        print(f"\n--- {name}: {(LOGS / f'{name}.log').relative_to(ROOT).as_posix()}\n" + errors_of((LOGS / f"{name}.log").read_text(encoding="utf-8", errors="replace")))
    return failed


def errors_of(text, most=60):
    """The important lines of a log. The services write many lines, thus Maven's own errors come first."""
    lines = text.splitlines()
    important = [line for line in lines if line.startswith("[ERROR]") and len(line) > 8 and "re-run Maven" not in line and "[Help 1]" not in line]
    return "\n".join((important or lines[-most:])[:most])


def sequence(*commands):
    def action(log):
        for command in commands:
            code = command(log) if callable(command) else run(command, log)
            if code:
                return code
        return 0
    return action


PYTHON_TESTS = [sys.executable, "-m", "unittest", "discover", "tests"]
DOCS = [sys.executable, "tools/docs.py", "check"]
LINT = ["npm", "run", "lint"]


def quick(arguments):
    begin = time.monotonic()
    since = None
    if "--since" in arguments:
        place = arguments.index("--since")
        since = arguments[place + 1] if place + 1 < len(arguments) else None
        if since is None:
            raise Problem("Write a commit after --since.")
        del arguments[place:place + 2]
    is_list = "--list" in arguments
    texts = [text for text in arguments if text != "--list"]
    changed = changed_files(since)
    if not changed and not texts:
        since = "HEAD~1"
        changed = changed_files(since)
    print(f"{len(changed)} changed files since {since or 'the last commit'}")

    files = test_files()
    selected = select(changed, files, lambda path: (ROOT / path).read_text(encoding="utf-8", errors="replace") if (ROOT / path).is_file() else "")
    selected.update({file.name: (0, text) for text in texts for file in files if file.is_test and text in file.name})
    times, processes = read_times(), coverage_report.test_processes()
    modules = {file.name: file.module for file in files}
    chosen, late = fit(selected, times, processes, QUICK_SECONDS, modules)

    parts, absent = {}, []

    def has(pattern):
        return any(re.search(pattern, path) for path in changed)

    if chosen or has(r"^(src|tests)/\w+/java/|pom\.xml$"):
        names = ",".join(chosen)
        # Without a test, Maven only compiles all modules.
        parts["java"] = sequence(["mvn", "-B", "-q", "test", f"-Dtest={names}", "-Dsurefire.failIfNoSpecifiedTests=false", f"-Dtest.processes={min(processes, max(1, len(chosen)))}"]
                                 if chosen else ["mvn", "-B", "-q", "test-compile"])
    if has(r"\.(js|svelte|vue)$|^src/(ui|book)/|^tests/(ui|book)/|package(-lock)?\.json$"):
        parts["javascript"] = sequence(["npm", "test"])
        parts["lint"] = sequence(LINT)
    if has(r"^src/ui/.*\.(svelte|css|js)$"):
        if (ROOT / "src/ui/node_modules").is_dir():
            parts["ui"] = sequence(["npm", "--prefix", "src/ui", "run", "build", "--", "--outDir", str(LOGS / "ui")])
        else:
            absent.append("the build of the web interface, because src/ui/node_modules is absent (npm --prefix src/ui ci)")
    if has(r"\.py$|^tools/|^config/"):
        parts["python"] = sequence(PYTHON_TESTS)
    if has(r"^docs/|\.md$"):
        parts["docs"] = sequence(DOCS)

    for name in chosen:
        print(f"  {name.rpartition('.')[2]:<32} {times.get(name, UNKNOWN_SECONDS):4} s  {('test of', 'uses', 'same item as', 'module of')[selected[name][0]]} {selected[name][1]}")
    print(f"Java: {len(chosen)} test classes, estimated {duration(chosen, times, processes, modules):.0f} s with {processes} processes" if chosen else "Java: no test class")
    failed = [] if is_list else execute(*({name: action} for name, action in parts.items()))

    print("\nNOT executed:")
    if late:
        print(f"- {len(late)} test classes of the changed files, because their time is too long for this stage: "
              + ", ".join(f"{name.rpartition('.')[2]} ({times.get(name, UNKNOWN_SECONDS)} s)" for name in late))
    print(f"- {sum(file.is_test for file in files) - len(chosen) - len(late)} other Java test classes")
    for text in [*absent, *(f"the part {name}, because no file of it changed" for name in ("javascript", "python", "docs") if name not in parts),
                 "the browser tests, the tests of the containers and the limits of the coverage"]:
        print(f"- {text}")
    if not any(name.endswith(".ProfileNamesTest") for name in chosen):
        print("- the comparison of the names with the profiles: python tools/stage.py names")
    print(f"\n{'FAILED: ' + ', '.join(failed) if failed else 'Passed'} in {time.monotonic() - begin:.0f} s. Before a merge: python tools/stage.py complete")
    return 1 if failed else 0


def coverage_part(part):
    return [sys.executable, "tools/coverage_report.py", "run", part]


def complete(arguments):
    has_coverage = coverage_report.has_coverage()
    parts = {
        "docs": sequence(DOCS),
        "python": sequence(coverage_part("python") if has_coverage else PYTHON_TESTS),
        "lint": sequence(LINT),
        "javascript": sequence(coverage_part("javascript")),
        "java": sequence(coverage_part("java")),
        "jena": sequence(["npm", "run", "test:jena"]),
        "book": sequence(["npm", "run", "book:build"], ["npm", "run", "test:browser"]),
        "spotbugs": sequence(["mvn", "-B", "-q", "compile", "spotbugs:check"]),
    }
    names = arguments or list(parts)
    unknown = [name for name in names if name not in parts]
    if unknown:
        raise Problem(f"Unknown part: {', '.join(unknown)}. The parts are {', '.join(parts)}.")
    start = time.monotonic()
    # The parts jena and spotbugs use the results of the Java part. The tests in the browsers contain time limits, thus they do not operate beside the Java tests.
    slow = {name: parts[name] for name in ("java", "jena", "spotbugs", "book") if name in names}
    failed = execute(slow, {name: action for name, action in parts.items() if name in names and name not in slow})
    if "python" in names and not has_coverage:
        print("The coverage of the Python programs is not measured. Install it with \"python -m pip install --require-hashes -r tools/requirements.txt\".")
    print(f"\n{'FAILED: ' + ', '.join(failed) if failed else 'Passed'} in {time.monotonic() - start:.0f} s."
          "\nNOT executed: the tests of the containers, the web interface in a browser, CodeQL and Sparlectra. GitHub executes them for each push.")
    return 1 if failed else 0


# Heavy stage


def heavy_paths():
    """@return {pattern: (parts, reason)}"""
    result = {}
    for line in HEAVY_PATHS.read_text(encoding="utf-8").splitlines():
        words = line.split("#")[0].split(None, 2)
        if words:
            if len(words) < 3 or not set(words[1].split(",")) <= set(HEAVY_PARTS):
                raise Problem(f"This line of {HEAVY_PATHS.name} needs a pattern, the parts ({', '.join(HEAVY_PARTS)}) and a reason: {line}")
            result[words[0]] = (words[1].split(","), words[2].strip())
    return result


def reasons(changed, patterns):
    return [(path, pattern) for path in changed for pattern in patterns if fnmatchcase(path, pattern)]


def needs_heavy(since):
    """The exit code is 0 in both cases. Thus a workflow can tell an error from the answer "no"."""
    patterns = heavy_paths()
    necessary = set()
    for path, pattern in reasons(changed_files(since), patterns):
        parts, reason = patterns[pattern]
        necessary.update(parts)
        print(f"{path}: {', '.join(parts)}: {reason}", file=sys.stderr)
    print(" ".join(part for part in HEAVY_PARTS if part in necessary) or "no")
    return 0


def long_tests(log):
    """One command for each module. Thus an error in one module does not stop the tests of the others."""
    modules = {}
    for file in test_files():
        if re.search(r'@Tag\("(long|heavy)"\)', file.text):
            modules.setdefault(file.module, []).append(file.name)
    codes = [run(["mvn", "-B", "-q", "test", "-Pheavy", f"-Dtest={','.join(names)}", "-Dsurefire.failIfNoSpecifiedTests=false",
                  # Long tests need the full optimization of Java.
                  "-Dtest.options=", f"-Dtest.processes={min(coverage_report.test_processes(), len(names))}", *(f"-D{name}={value}" for name, value in LONG_FORM.items())], log)
             for names in modules.values()]
    return max(codes, default=0)


def heavy(arguments):
    def local(log):
        if not LOCAL.is_file():
            raise Problem(f"{LOCAL.relative_to(ROOT).as_posix()} is absent. Each of its lines is a command with private data.")
        commands = [line for line in LOCAL.read_text(encoding="utf-8").splitlines() if line.strip() and not line.startswith("#")]
        return sequence(*(line.split() for line in commands))(log)

    parts = {
        "java": long_tests,
        # The system must operate. The guide for operators tells how to start it.
        "containers": sequence([sys.executable, "tests/containers/load-test.py", "--grids", "20", "--hours", "4", "--users", "30", "--minutes", "5"],
                               [sys.executable, "tests/containers/measure-modules.py", "--modules", "powsybl"]),
        "local": local,
    }
    names = arguments or ["java"]
    if not set(names) <= set(parts):
        raise Problem(f"The parts are {', '.join(parts)}.")
    failed = []
    # One after the other, because these tests measure times.
    for name in names:
        failed += execute({name: parts[name]})
        print((LOGS / f"{name}.log").read_text(encoding="utf-8", errors="replace")[-6000:] if name != "java" else "")
    return 1 if failed else 0


# Names of the profiles


def names(directories):
    """The test is a part of the complete stage. This command shows the whole list of the places."""
    for directory in directories:
        if not any(Path(directory).rglob("*.rdf")):
            raise Problem(f"This directory contains no file with the ending .rdf: {directory}")
    NAMES.unlink(missing_ok=True)
    code = run(["mvn", "-B", "-q", "test", "-Dtest=ProfileNamesTest#theProfilesContainEachName", "-Dsurefire.failIfNoSpecifiedTests=false", "-Dtest.processes=1",
                f"-Dnames.profiles={os.pathsep.join(str(Path(directory).resolve()) for directory in directories)}"], LOGS / "names.log")
    if not NAMES.is_file():
        # The test did not start, or it cannot read the profiles.
        print(errors_of((LOGS / "names.log").read_text(encoding="utf-8", errors="replace")))
        return 1
    print(NAMES.read_text(encoding="utf-8"), end="")
    return 1 if code else 0


def main(arguments):
    command, *rest = arguments or [""]
    try:
        if command in ("quick", "complete", "heavy", "names"):
            shutil.rmtree(LOGS, ignore_errors=True)
            LOGS.mkdir(parents=True)
            return {"quick": quick, "complete": complete, "heavy": heavy, "names": names}[command](rest)
        if command == "needs-heavy" and len(rest) == 1:
            return needs_heavy(rest[0])
        if command == "times" and not rest:
            return write_times()
    except (Problem, FileNotFoundError) as problem:
        print(f"ERROR {problem}", file=sys.stderr)
        return 1
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

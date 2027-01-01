"""
Tests for the files in .github/workflows. A test that no workflow starts protects nothing, and nobody sees this.

The Python standard library cannot read YAML. Thus the functions below use the indentation of these files: 2 spaces for a job, 4 for its settings, and 6 for a step.
"""
import json
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def active(text):
    """The text without the lines that are only a comment"""
    return "".join(line for line in text.splitlines(keepends=True) if not line.lstrip().startswith("#"))


FILES = {path.name: active(path.read_text(encoding="utf-8")) for path in sorted((ROOT / ".github" / "workflows").glob("*.yml"))}
PROGRAM = active((ROOT / "tools" / "stage.py").read_text(encoding="utf-8"))

# The commands with tests, limits or checks, and where they must be. The command of a new test also belongs here.
COMMANDS = {
    "book.yml": {
        "javascript": ["npm run test:coverage", "npm run book:build", "npm run test:browser", "python3 tools/coverage_report.py check javascript"],
        "java": ["python3 tools/coverage_report.py test ${{ matrix.modules }}", "npm run test:jena"],
        "java-coverage": ["python3 tools/coverage_report.py join"],
    },
    "containers.yml": {
        "system": ["sh tests/containers/power-flow-test.sh", "python3 tests/containers/basic-study.py", "python3 tests/containers/module-tutorial.py", "sh tests/containers/backup-test.sh"],
        "interface": ['npm run test:ui -- --project "${{ matrix.project }}"'],
        "login": ["sh tests/containers/smoke-test.sh", "npm run test:ui -- login", "sh tests/containers/backup-test.sh"],
        "tls-and-demo": ["sh tests/containers/tls-test.sh", "sh tests/containers/demo-test.sh"],
        "workflow-stops": ["python3 tests/containers/workflow-stops.py --seconds 60"],
        "two-stores": ["python3 tests/containers/two-stores.py"],
        "sparlectra": ["/tests/runtests.jl", "python3 tests/containers/compare-modules.py", "python3 tools/coverage_report.py check julia"],
    },
    "docs.yml": {"check": ["python tools/docs.py check", "python tools/coverage_report.py run python"]},
    "heavy.yml": {"java": ["python3 tools/stage.py heavy java"], "containers": ["python3 tools/stage.py heavy containers"]},
    "security.yml": {"parts": ["sh src/security/sbom.sh", "sh src/security/vulnerabilities.sh"]},
    "static-analysis.yml": {"eslint": ["npm run lint"], "spotbugs": ["mvn -B -ntp test-compile spotbugs:check"], "codeql": ['test ! -s "$RUNNER_TEMP/results.txt"']},
}
# A job or a step with a test can have only these conditions.
CONDITIONS = {
    None,
    "${{ !cancelled() }}",
    "contains(matrix.modules, 'core')",
    "contains(needs.decide.outputs.necessary, 'java')",
    "contains(needs.decide.outputs.necessary, 'containers')",
    "github.event_name == 'push' || github.event.pull_request.head.repo.fork",
}
# All other jobs can only read the repository.
RIGHTS = {
    ("heavy.yml", "decide"): ["contents: read", "actions: read"],
    ("pages.yml", "enabled"): ["pages: read"],
    ("pages.yml", "deploy"): ["pages: write", "id-token: write"],
}


def setting(name, text, spaces):
    """The value of a setting with exactly this indentation, or None"""
    found = re.search(rf"^ {{{spaces}}}{name}: *(.*)$", text, re.M)
    return found and found.group(1)


def jobs(text):
    """{name of a job: its lines}"""
    parts = re.split(r"^  ([\w-]+):[^\n]*\n", text.partition("\njobs:\n")[2], flags=re.M)
    return dict(zip(parts[1::2], parts[2::2]))


def steps(job):
    """The steps of a job. The first line of a step gets the same indentation as the others."""
    return [f"        {part}" for part in re.split(r"^      - ", job.partition("\n    steps:\n")[2], flags=re.M)[1:]]


def commands(step):
    """The commands of a step without comments at the end of a line"""
    text = re.search(r"^        run: *(.*\n(?: {10}.*\n|\n)*)", step if step.endswith("\n") else step + "\n", re.M)
    return [re.sub(r"\s#.*", "", line).strip() for line in text.group(1).splitlines()] if text else []


def finds(required, line):
    """If a line starts exactly this command, and an error of the command stops the job"""
    return re.search(rf"(?:^|&& | ){re.escape(required)}$", line) is not None and not re.search(r"\|\||;|^echo |^:|^true|^false", line)


class WorkflowsTest(unittest.TestCase):

    def test_each_java_module_belongs_to_one_part(self):
        found = re.search(r"^ +modules: \[(.*)\]$", FILES["book.yml"], re.M).group(1)
        modules = re.findall(r"<module>src/(\w+)</module>", (ROOT / "pom.xml").read_text(encoding="utf-8"))
        self.assertEqual(sorted(modules), sorted(re.findall(r"\w+", found)))

    def test_each_module_can_leave_out_its_tests(self):
        for module in re.findall(r"<module>src/(\w+)</module>", (ROOT / "pom.xml").read_text(encoding="utf-8")):
            self.assertIn(f"<maven.test.skip>${{without.{module}}}</maven.test.skip>", (ROOT / "src" / module / "pom.xml").read_text(encoding="utf-8"))
            self.assertIn(f"<without.{module}>false</without.{module}>", (ROOT / "pom.xml").read_text(encoding="utf-8"))

    def test_each_browser_of_the_web_interface_has_a_job(self):
        browsers = re.search(r"projects: \[([^\]]*)\]", (ROOT / "tests/ui/playwright.config.js").read_text(encoding="utf-8")).group(1)
        self.assertEqual(sorted(re.findall(r"'([^']+)'", browsers)), sorted(re.findall(r"\{project: ([^,]+),", FILES["containers.yml"])))

    def test_each_program_for_the_containers_operates_somewhere(self):
        required = " ".join(command for places in COMMANDS.values() for items in places.values() for command in items)
        for path in (ROOT / "tests" / "containers").glob("*.*"):
            # The other tests import the file modules.py. The YAML files are settings for the tests.
            if path.suffix in (".sh", ".py") and path.name != "modules.py":
                self.assertTrue(f"tests/containers/{path.name}" in required or f'"tests/containers/{path.name}"' in PROGRAM, f"No workflow starts {path.name}. Add it to COMMANDS.")

    def test_each_command_operates_in_its_job(self):
        for name, places in COMMANDS.items():
            self.assertIn(name, FILES)
            found = jobs(FILES[name])
            for place, required in places.items():
                self.assertIn(place, found, name)
                self.assertIn(setting("if", found[place], 4), CONDITIONS, f"{name}, {place}")
                for command in required:
                    fitting = [step for step in steps(found[place]) if any(finds(command, line) for line in commands(step))]
                    self.assertEqual(1, len(fitting), f"{name}, {place}: {command}")
                    self.assertIn(setting("if", fitting[0], 8), CONDITIONS, f"{name}, {place}: {command}")

    def test_an_error_stops_each_workflow(self):
        for name, text in FILES.items():
            self.assertNotIn("continue-on-error", text, name)
            self.assertNotRegex(text, r"(?m)^[ -]*if: *(\$\{\{ *)?false", name)

    def test_the_complete_stage_starts_for_each_push(self):
        for name in COMMANDS:
            if name != "heavy.yml":
                # A line with more spaces after "push:" is a filter for branches or files.
                self.assertRegex(FILES[name], r"(?m)^on:\n  push:\n(?! {4})", name)

    def test_the_heavy_stage_starts_each_night_and_for_each_branch(self):
        start = FILES["heavy.yml"].partition("\non:\n")[2].partition("\npermissions:")[0]
        self.assertRegex(start, r"(?m)^  push:\n    branches-ignore: \[main\]\n(?! {4})")
        self.assertRegex(start, r'(?m)^  schedule:\n    - cron: "\d+ \d+ \* \* \*"$')
        self.assertRegex(start, r"(?m)^  workflow_dispatch:$")
        decide = jobs(FILES["heavy.yml"])["decide"]
        self.assertIsNone(setting("if", decide, 4))
        self.assertIn('necessary=$(python3 tools/stage.py needs-heavy "$base")', decide)
        for part in ("java", "containers"):
            self.assertEqual(f"contains(needs.decide.outputs.necessary, '{part}')", setting("if", jobs(FILES["heavy.yml"])[part], 4))

    def test_the_npm_scripts_with_tests(self):
        scripts = json.loads((ROOT / "package.json").read_text(encoding="utf-8"))["scripts"]
        text = "\n".join(FILES.values())
        for name in scripts:
            if name.startswith("test:"):
                self.assertRegex(text, rf"npm run {name}(?![\w:-])")

    def test_each_action_has_a_fixed_commit_and_its_version(self):
        for name, text in FILES.items():
            for line in re.findall(r"^.*\buses:.*$", text, re.M):
                self.assertRegex(line, r"uses: [\w./-]+@[0-9a-f]{40} # v\d+\.\d+\.\d+$", name)

    def test_the_rights_are_minimal(self):
        for name, text in FILES.items():
            self.assertRegex(text, r"(?m)^permissions:\n  contents: read\n(?! )", name)
            self.assertEqual(1, len(re.findall(r"^permissions:", text, re.M)), name)
            for place, job in jobs(text).items():
                found = re.search(r"^ {4}permissions:(.*)\n((?: {6}.*\n)*)", job, re.M)
                rights = [found.group(1).strip(), *(line.strip() for line in found.group(2).splitlines())] if found else []
                self.assertEqual(["", *RIGHTS[name, place]] if (name, place) in RIGHTS else [], rights, f"{name}, {place}")


if __name__ == "__main__":
    unittest.main()

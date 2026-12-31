"""Tests for tools/coverage_report.py. They start no other program."""
import contextlib
import importlib.util
import io
import json
import os
import tempfile
import unittest
from pathlib import Path
from unittest import mock

SCRIPT = Path(__file__).resolve().parent.parent / "tools" / "coverage_report.py"
spec = importlib.util.spec_from_file_location("coverage_report", SCRIPT)
tool = importlib.util.module_from_spec(spec)
spec.loader.exec_module(tool)

DOCTYPE = '<!DOCTYPE report PUBLIC "-//JACOCO//DTD Report 1.1//EN" "report.dtd">'
JACOCO = f"""<?xml version="1.0" encoding="UTF-8"?>{DOCTYPE}
<report name="all"><group name="cimnemom-core"><package name="demo/web"><class name="demo/web/A"><method name="a" line="3"/></class>
<sourcefile name="A.java"><line nr="3" mi="0" ci="2" mb="1" cb="3"/><line nr="4" mi="1" ci="1" mb="0" cb="0"/><line nr="7" mi="4" ci="0" mb="2" cb="0"/></sourcefile>
</package></group></report>"""
LCOV = """TN:
SF:src/ui/lib/a.js
DA:1,1
DA:2,0
BRDA:1,0,0,1
BRDA:1,0,1,0
BRDA:2,1,0,-
end_of_record
SF:src/ui/lib/deep/b.js
DA:1,5
end_of_record
"""


class ProcessesTest(unittest.TestCase):

    def test_the_number_of_processes_agrees_with_the_processors_and_the_memory(self):
        # Two processors, the runners of GitHub with 4 processors and 16 GB, and larger computers.
        for processors, memory, expected in ((2, 32_000, 2), (4, 14_500, 4), (12, 20_000, 6), (32, 64_000, 16), (12, 8_300, 3), (12, 2_000, 1)):
            self.assertEqual(expected, tool.test_processes(processors, memory), (processors, memory))
        with mock.patch.dict(tool.os.environ, {"TEST_PROCESSES": "7"}):
            self.assertEqual(7, tool.test_processes())
        with mock.patch.dict(tool.os.environ, {"TEST_PROCESSES": ""}), mock.patch.object(tool, "free_memory", return_value=None):
            self.assertGreaterEqual(tool.test_processes(), 1)

    def test_the_free_memory(self):
        with mock.patch.object(tool.Path, "read_text", return_value="MemTotal: 9 kB\nMemAvailable:   2048000 kB\n"):
            self.assertEqual(2000, tool.free_memory())
        with mock.patch.object(tool.Path, "read_text", side_effect=FileNotFoundError):
            self.assertIsNone(tool.free_memory())


class CoverageReportTest(unittest.TestCase):
    """Each test uses a small project in a temporary folder."""

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name).resolve()
        for change in (mock.patch.multiple(tool, ROOT=self.root, REPORTS=self.root / "dist" / "coverage", LIMITS=self.root / "limits.json"),
                       mock.patch.dict(os.environ, {"GITHUB_STEP_SUMMARY": str(self.root / "summary.md")})):
            change.start()
            self.addCleanup(change.stop)

    def write(self, name, text):
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def limits(self, **parts):
        self.write("limits.json", json.dumps(parts))

    def call(self, *arguments):
        out, error = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(error):
            code = tool.main(list(arguments))
        return code, out.getvalue(), error.getvalue()

    def test_reads_the_lines_and_branches_of_jacoco(self):
        files = tool.read_jacoco(JACOCO)
        self.assertEqual(["src/core/java/demo/web/A.java"], list(files))
        self.assertEqual({"lines": (2, 3), "branches": (3, 6)}, files["src/core/java/demo/web/A.java"].counts())

    def test_rejects_entities_and_other_xml(self):
        for text in ('<!DOCTYPE report [<!ENTITY a "text">]><report>&a;</report>',
                     '<!DOCTYPE report [<!ENTITY a SYSTEM "file:///etc/passwd">]><report>&a;</report>',
                     '<!DOCTYPE report [<!ENTITY % a SYSTEM "file:///etc/passwd"> %a;]><report/>'):
            with self.assertRaisesRegex(tool.Problem, "entity"):
                tool.read_jacoco(text)
        for text in ("<report>", '<report><line nr="1" ci="1" mb="0" cb="0"/></report>', '<report><group/></report>'):
            with self.assertRaisesRegex(tool.Problem, "not a report"):
                tool.read_jacoco(text)

    def test_reads_lcov(self):
        files = tool.read_lcov(LCOV)
        self.assertEqual({"lines": (1, 2), "branches": (1, 3)}, files["src/ui/lib/a.js"].counts())
        self.assertEqual({"lines": (1, 1), "branches": (0, 0)}, files["src/ui/lib/deep/b.js"].counts())

    def test_changes_the_paths_of_other_computers(self):
        self.assertEqual("src/sparlectra/src/grid.jl", tool.path_of("/app/src/grid.jl"))
        self.assertEqual("tools/docs.py", tool.path_of(f"{self.root.as_posix()}/tools/docs.py"))
        self.assertEqual("src/ui/a.js", tool.path_of("src\\ui\\a.js"))

    def test_never_rounds_up(self):
        self.assertEqual(99.99, tool.percent((99999, 100000)))
        self.assertEqual(100.0, tool.percent((0, 0)))

    def test_accepts_values_at_the_limit_and_writes_the_summary(self):
        self.write("dist/coverage/javascript/lcov.info", LCOV)
        self.limits(javascript={"src/ui/lib": {"lines": 66.66, "branches": 33}})
        code, out, error = self.call("check", "javascript")
        self.assertEqual((0, ""), (code, error))
        self.assertIn("66.66 % (2/3)", out)
        summary = (self.root / "summary.md").read_text(encoding="utf-8")
        self.assertIn("| src/ui/lib | 66.66 % (2/3) | 66.66 % | 33.33 % (1/3) | 33 % |", summary)
        self.assertIn("| src/ui/lib/deep | 100.00 % (1/1) | none |", summary)

    def test_fails_below_a_limit(self):
        self.write("dist/coverage/java/jacoco.xml", JACOCO)
        self.limits(java={"src/core": {"lines": 67, "branches": 51}})
        code, _, error = self.call("check", "java")
        self.assertEqual(1, code)
        self.assertIn("src/core: 66.66 % of the lines have a test. The limit is 67 %", error)
        self.assertIn("src/core: 50.0 % of the branches have a test. The limit is 51 %", error)
        self.assertIn("The limit is 67 %", (self.root / "summary.md").read_text(encoding="utf-8"))

    def test_fails_without_a_report_or_without_a_module(self):
        self.limits(java={"src/core": {}, "src/store": {}}, javascript={"src/book": {}}, python={"tools": {}})
        self.write("dist/coverage/java/jacoco.xml", JACOCO)
        self.write("dist/coverage/javascript/lcov.info", LCOV)
        code, _, error = self.call("check")
        self.assertEqual(1, code)
        self.assertIn("src/store: the report for java contains no lines", error)
        self.assertIn("src/ui/lib/a.js belongs to no module", error)
        self.assertIn("dist/coverage/python/lcov.info is absent", error)

    def test_uses_the_module_with_the_longest_path(self):
        files = tool.by_module(tool.read_lcov(LCOV), {"src/ui/lib": {}, "src/ui/lib/deep": {}, "src/ui": {}})
        self.assertEqual({"src/ui/lib": ["src/ui/lib/a.js"], "src/ui/lib/deep": ["src/ui/lib/deep/b.js"], "src/ui": []}, {name: list(found) for name, found in files.items()})

    def test_increases_the_limits_but_never_decreases_them(self):
        self.write("dist/coverage/javascript/lcov.info", LCOV)
        self.limits(java={"src/core": {"lines": 5}}, javascript={"src/ui/lib": {"lines": 10, "branches": 90}})
        self.assertEqual(0, self.call("raise", "javascript")[0])
        self.assertEqual({"java": {"src/core": {"lines": 5}}, "javascript": {"src/ui/lib": {"lines": 65, "branches": 90}}},
                         json.loads((self.root / "limits.json").read_text(encoding="utf-8")))

    def test_prints_the_lines_without_a_test(self):
        file = tool.File()
        file.lines = {1: False, 2: True, 4: False, 6: False, 9: False, 10: True, 12: False}
        self.assertEqual("1 4-9 12", tool.ranges(file))
        self.write("dist/coverage/java/jacoco.xml", JACOCO)
        self.assertEqual("src/core/java/demo/web/A.java\n  lines without a test: 7\n  lines with an absent branch: 3\n", self.call("missing", "web/A")[1])

    def test_runs_the_tests_without_old_values(self):
        self.limits(java={"src/core": {}})
        self.write("dist/core/jacoco.exec", "old")
        self.write("dist/coverage/java/old.html", "old")

        def maven(command, **options):
            self.assertIn("-Pcoverage", command)
            self.assertFalse((self.root / "dist/core/jacoco.exec").exists() or (self.root / "dist/coverage/java/old.html").exists())
            self.write("dist/coverage/java/jacoco.xml", JACOCO)
            return mock.Mock(returncode=0)
        with mock.patch.object(tool.subprocess, "run", side_effect=maven):
            self.assertEqual(0, self.call("run", "java")[0])

    def test_reports_failed_tests_and_an_absent_program(self):
        with mock.patch.object(tool.subprocess, "run", return_value=mock.Mock(returncode=1)):
            code, _, error = self.call("run", "python")
            self.assertEqual(1, code)
            self.assertIn("--require-hashes", error)
        with mock.patch.object(tool.subprocess, "run", side_effect=FileNotFoundError("julia")):
            self.assertEqual(1, self.call("run", "julia")[0])

    def test_runs_the_tests_of_some_modules(self):
        self.write("pom.xml", "<module>src/core</module><module>src/store</module><module>src/nmm</module>")
        self.write("dist/core/jacoco.exec", "other part")
        self.write("dist/store/jacoco.exec", "old")
        with mock.patch.object(tool.subprocess, "run", return_value=mock.Mock(returncode=0)) as run:
            self.assertEqual(0, self.call("test", "store", "nmm")[0])
        command = run.call_args.args[0]
        self.assertEqual("src/store,src/nmm", command[command.index("-pl") + 1])
        self.assertEqual(["-Dwithout.core=true"], [word for word in command if "without" in word])
        self.assertTrue((self.root / "dist/core/jacoco.exec").exists())
        self.assertFalse((self.root / "dist/store/jacoco.exec").exists())
        with mock.patch.object(tool.subprocess, "run", return_value=mock.Mock(returncode=1)):
            self.assertIn("This command failed", self.call("test", "nmm")[2])
        self.assertIn("Unknown module: cobol", self.call("test", "cobol")[2])

    def test_joins_the_values_of_all_modules(self):
        self.write("pom.xml", "<module>src/core</module><module>src/store</module>")
        self.limits(java={"src/core": {"lines": 50}})
        self.write("dist/core/jacoco.exec", "values")
        self.assertIn("no values of the tests of store", self.call("join")[2])
        self.write("dist/store/jacoco.exec", "values")

        def maven(code, text):
            def run(command, **options):
                self.assertFalse((self.root / "dist/coverage/java/jacoco.xml").exists())
                self.write("dist/coverage/java/jacoco.xml", JACOCO)
                return mock.Mock(returncode=code, stdout=text)
            return mock.patch.object(tool.subprocess, "run", side_effect=run)
        with maven(0, "[INFO] BUILD SUCCESS"):
            self.assertEqual(0, self.call("join")[0])
        with maven(0, "[WARNING] Classes in bundle 'core' do not match with execution data. For report generation the same class files must be used as at runtime."):
            code, _, error = self.call("join")
        self.assertEqual(1, code)
        self.assertIn("bundle 'core'", error)
        self.assertIn("same version of Java", error)
        with maven(1, "[ERROR] no report"):
            self.assertIn("Maven cannot make the report", self.call("join")[2])

    def test_shows_the_help_after_an_incorrect_command(self):
        for arguments in ((), ("check", "cobol"), ("missing",), ("test",), ("join", "java"), ("other",)):
            code, _, error = self.call(*arguments)
            self.assertEqual(2, code)
            self.assertIn("missing TEXT", error)


if __name__ == "__main__":
    unittest.main()

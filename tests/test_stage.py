"""Tests for tools/stage.py. They start no other program."""
import contextlib
import importlib.util
import io
import tempfile
import unittest
from pathlib import Path
from unittest import mock

SCRIPT = Path(__file__).resolve().parent.parent / "tools" / "stage.py"
spec = importlib.util.spec_from_file_location("stage", SCRIPT)
tool = importlib.util.module_from_spec(spec)
spec.loader.exec_module(tool)

# tools/docs.py also scans this folder. Build the tags from parts, or they are real trace tags.
TESTED = "// [utest" + "->dsn~demo~1]\n"
MADE = "// [impl" + "->dsn~demo~1]\n"


def java(name, text="", module="nmm"):
    return tool.TestFile(f"tests/{module}/java/a/{name}.java", text)


FILES = [
    java("PartBase", "abstract class PartBase { Proxy proxy; }"),
    java("Proxy", "class Proxy { }"),
    java("OneTest", "class OneTest extends PartBase { }"),
    java("TwoTest", "class TwoTest { Reader reader; }"),
    java("ItemTest", TESTED + "class ItemTest { }"),
    java("DataTest", 'class DataTest { Path path = Path.of("tests/nmm/resources/files", "a"); }'),
    java("CoreTest", "class CoreTest { }", "core"),
    java("MoreCoreTest", "class MoreCoreTest extends CoreTest { }", "core"),
]


def long_tests():
    root = SCRIPT.parent.parent
    return [path.relative_to(root).as_posix() for path in (root / "tests").glob("*/java/**/*.java") if '@Tag("long")' in path.read_text(encoding="utf-8") or '@Tag("heavy")' in path.read_text(encoding="utf-8")]


class SelectionTest(unittest.TestCase):

    def select(self, *changed, text=""):
        return {name.removeprefix("a."): rank for name, (rank, _) in tool.select(changed, FILES, lambda path: text).items()}

    def test_a_changed_test_and_its_subclasses(self):
        self.assertEqual({"CoreTest": 0, "MoreCoreTest": 0}, self.select("tests/core/java/a/CoreTest.java"))

    def test_the_users_of_a_part_also_through_a_base_class(self):
        self.assertEqual({"OneTest": 0}, self.select("tests/nmm/java/a/Proxy.java"))

    def test_the_names_and_the_items_of_a_program(self):
        self.assertEqual({"TwoTest": 1, "ItemTest": 2}, self.select("src/nmm/java/a/Reader.java", text=MADE))

    def test_the_own_test_of_a_class_always_starts(self):
        files = [java("ReaderTest", "class ReaderTest { Reader reader; }"), java("OtherTest", "class OtherTest { Reader reader; }")]
        self.assertEqual({"a.ReaderTest": 0, "a.OtherTest": 1}, {name: rank for name, (rank, _) in tool.select(["src/nmm/java/a/Reader.java"], files, lambda path: "").items()})

    def test_without_a_relation_all_tests_of_the_module(self):
        self.assertEqual({"CoreTest": 3, "MoreCoreTest": 3}, self.select("src/core/java/a/Unknown.java"))
        self.assertEqual({"CoreTest": 3, "MoreCoreTest": 3}, self.select("src/core/resources/db/V1__first.sql"))

    def test_the_nearest_folder_with_data(self):
        self.assertEqual({"DataTest": 1}, self.select("tests/nmm/resources/files/deep/b.xml"))

    def test_other_files_select_nothing(self):
        self.assertEqual({}, self.select("docs/a.md", "src/ui/lib/Reader.js", "src/nmm/pom.xml", "pom.xml"))

    def test_a_class_with_the_same_name_in_a_different_package(self):
        files = [java("OtherTest", "class OtherTest { Reader reader; }"), java("ImportTest", "import b.Reader; class ImportTest { Reader reader; }")]
        self.assertEqual({"a.ImportTest"}, set(tool.select(["src/nmm/java/b/Reader.java"], files, lambda path: "")))

    def test_the_time_limit(self):
        selected = {"changed": (0, ""), "long": (1, ""), "short": (1, ""), "item": (2, "")}
        times = {"changed": 90, "long": 80, "short": 10, "item": 20}
        one = dict.fromkeys(selected, "nmm")
        # The changed test alone needs more than the limit, but the stage must execute it.
        self.assertEqual((["changed"], ["short", "long", "item"]), tool.fit(selected, times, 2, 40, one))
        self.assertEqual((["changed", "short", "long", "item"], []), tool.fit(selected, times, 4, 120, one))
        del selected["changed"]
        self.assertEqual((["short", "item"], ["long"]), tool.fit(selected, times, 1, 60, one))
        # Maven does not test two modules at the same time.
        self.assertEqual(20 + 10 + 2 * tool.START_SECONDS, tool.duration(["short", "item"], times, 4, one | {"item": "core"}))
        self.assertEqual(0, tool.duration([], times, 1, one))


class ProgramTest(unittest.TestCase):

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name).resolve()
        patch = mock.patch.multiple(tool, ROOT=self.root, LOGS=self.root / "dist/stage", TIMES=self.root / "times.json", HEAVY_PATHS=self.root / "paths.txt", LOCAL=self.root / "local.txt")
        patch.start()
        self.addCleanup(patch.stop)

    def main(self, *arguments):
        out = io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
            code = tool.main(list(arguments))
        return code, out.getvalue()

    def write(self, name, text):
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def test_the_heavy_stage_is_necessary(self):
        self.write("paths.txt", "# text\n\nsrc/*/log/*   java  the log\nsrc/*  containers  each request\npom.xml  java,containers  the libraries\n")
        with mock.patch.object(tool, "changed_files", return_value=["src/a/b/log/C.java", "docs/pom.xml"]):
            self.assertEqual((0, "src/a/b/log/C.java: java: the log\nsrc/a/b/log/C.java: containers: each request\njava containers\n"), self.main("needs-heavy", "main"))
        with mock.patch.object(tool, "changed_files", return_value=["src/a/B.java"]):
            self.assertEqual((0, "src/a/B.java: containers: each request\ncontainers\n"), self.main("needs-heavy", "main"))
        with mock.patch.object(tool, "changed_files", return_value=["docs/a.md"]):
            self.assertEqual((0, "no\n"), self.main("needs-heavy", "main"))

    def test_an_incorrect_line_of_the_list(self):
        for line in ("src/a", "src/a java", "src/a browser the reason"):
            self.write("paths.txt", line)
            code, text = self.main("needs-heavy", "main")
            self.assertEqual(1, code)
            self.assertIn(line, text)

    def test_each_pattern_of_the_project_has_a_file_and_a_reason(self):
        with mock.patch.object(tool, "HEAVY_PATHS", SCRIPT.parent / "heavy-paths.txt"):
            patterns = tool.heavy_paths()
        root = SCRIPT.parent.parent
        folders = ("src/nmm", "src/store", "src/core", "src/powsybl", "src/database", "src/demo", "tests/nmm", "tests/store", "tests/containers", "tools", ".github")
        names = [path.relative_to(root).as_posix() for folder in folders for path in (root / folder).rglob("*")] + [path.name for path in root.iterdir()]
        for pattern in patterns:
            self.assertTrue(tool.reasons(names, [pattern]), f"No file agrees with {pattern}")

    def test_the_files_that_the_heavy_tests_protect(self):
        with mock.patch.object(tool, "HEAVY_PATHS", SCRIPT.parent / "heavy-paths.txt"):
            patterns = tool.heavy_paths()

        def parts(path):
            return sorted({part for _, pattern in tool.reasons([path], patterns) for part in patterns[pattern][0]})
        package = "java/io/github/arnebdt/cimnemom"
        for path in (f"src/store/{package}/store/VersionStore.java", f"src/core/{package}/web/Slots.java", f"src/core/{package}/version/GraphTasks.java", "compose.yaml", "Dockerfile",
                     f"src/powsybl/{package}/powsybl/NmmNetworks.java", f"src/nmm/{package}/nmm/context/Contexts.java", "src/store/resources/store.properties"):
            self.assertEqual(["containers"], parts(path), path)
        self.assertEqual(["java"], parts(f"tests/nmm/{package}/nmm/workflow/EngineTestBase.java"))
        self.assertEqual(["containers", "java"], parts("src/powsybl/pom.xml"))
        self.assertEqual(["containers", "java"], parts(f"src/nmm/{package}/nmm/workflow/Runs.java"))
        for path in ("docs/review.md", "src/ui/App.svelte", "src/book/index.md", f"tests/nmm/{package}/nmm/ExportTest.java", "src/converter/java/A.java"):
            self.assertEqual([], parts(path), path)
        # Also each new long random test
        for path in long_tests():
            self.assertIn("java", parts(path), path)

    def test_the_times_come_from_the_reports(self):
        self.assertEqual(1, self.main("times")[0])
        for name, seconds in ("a.Long", "1,012.6"), ("a.Short", "0.5"):
            self.write(f"dist/nmm/surefire-reports/TEST-{name}.xml", f'<testsuite name="{name}" time="{seconds}"/>')
        self.assertEqual(0, self.main("times")[0])
        self.assertEqual({"a.Long": 1013}, tool.read_times())
        # The computer had more other work this time.
        self.write("dist/nmm/surefire-reports/TEST-a.Long.xml", '<testsuite name="a.Long" time="2000"/>')
        self.assertEqual(0, self.main("times")[0])
        self.assertEqual({"a.Long": 1013}, tool.read_times())

    def quick(self, changed, *arguments, codes=0):
        commands = []

        def run(command, log=None, environment=None):
            commands.append(" ".join(command[1:]))
            log.write_text("many lines\n[ERROR] The test a failed.\n[ERROR] \n", encoding="utf-8")
            return codes

        with mock.patch.object(tool, "changed_files", return_value=changed), mock.patch.object(tool, "run", run), mock.patch.object(tool.coverage_report, "test_processes", return_value=3):
            code, text = self.main("quick", *arguments)
        return code, text, sorted(commands)

    def test_the_quick_stage_tells_what_it_did_not_execute(self):
        self.write("tests/nmm/java/a/ReaderTest.java", "class ReaderTest { Reader reader; }")
        self.write("tests/nmm/java/a/LongTest.java", "class LongTest { Reader reader; }")
        self.write("tests/nmm/java/a/OtherTest.java", "class OtherTest { }")
        self.write("times.json", '{"a.LongTest": 200}')
        code, text, commands = self.quick(["src/nmm/java/a/Reader.java"])
        self.assertEqual(0, code)
        self.assertEqual(["-B -q test -Dtest=a.ReaderTest -Dsurefire.failIfNoSpecifiedTests=false -Dtest.processes=1"], commands)
        self.assertIn("LongTest (200 s)", text)
        self.assertIn("- 1 other Java test classes", text)
        self.assertIn("the part javascript, because no file of it changed", text)
        # A name selects a class also if no file changed.
        self.assertIn("-B -q test -Dtest=a.LongTest -Dsurefire.failIfNoSpecifiedTests=false -Dtest.processes=1", self.quick([], "Long")[2])
        self.assertEqual([], self.quick(["src/nmm/java/a/Reader.java"], "--list")[2])

    def test_each_kind_of_file_has_its_part(self):
        self.write("src/ui/node_modules/a", "")
        code, text, commands = self.quick(["src/ui/App.svelte", "docs/a.md", "tools/a.py", "src/nmm/pom.xml"], codes=1)
        self.assertEqual(1, code)
        self.assertEqual(["--prefix src/ui run build -- --outDir " + str(self.root / "dist/stage/ui"), "-B -q test-compile", "-m unittest discover tests", "run lint", "test", "tools/docs.py check"], commands)
        self.assertIn("The test a failed.", text)
        self.assertNotIn("many lines", text)

    def test_incorrect_arguments(self):
        self.assertEqual(2, self.main()[0])
        self.assertEqual(2, self.main("needs-heavy")[0])
        self.assertIn("Unknown part: x", self.main("complete", "x")[1])
        self.assertIn("The parts are", self.main("heavy", "x")[1])
        self.assertIn("Write a commit", self.main("quick", "--since")[1])

    def test_the_parts_that_need_the_java_tests_come_after_them(self):
        commands = []
        with mock.patch.object(tool, "run", lambda command, log: commands.append(" ".join(command[1:])) or 0), mock.patch.object(tool.coverage_report, "has_coverage", return_value=False):
            code, text = self.main("complete", "jena", "java", "python")
        self.assertEqual(0, code)
        java_tests, jena = (next(i for i, command in enumerate(commands) if text in command) for text in ("coverage_report.py run java", "run test:jena"))
        self.assertLess(java_tests, jena)
        self.assertIn("The coverage of the Python programs is not measured", text)

    def test_the_heavy_stage_continues_after_an_error(self):
        self.write("tests/nmm/java/a/OneTest.java", '@Tag("long") class OneTest { }')
        self.write("tests/store/java/a/TwoTest.java", '@Tag("heavy") class TwoTest { }')
        self.write("tests/store/java/a/OtherTest.java", "class OtherTest { }")
        commands = []
        with mock.patch.object(tool, "run", lambda command, log: commands.append(command) or log.write_text("[ERROR] It failed.", encoding="utf-8") and int("a.OneTest" in command[5])):
            code, text = self.main("heavy")
        self.assertEqual((1, ["-Dtest=a.OneTest", "-Dtest=a.TwoTest"]), (code, [command[5] for command in commands]))
        self.assertIn("It failed.", text)

    def test_the_names_of_a_new_version(self):
        self.write("new/a.rdf", "")
        self.write("empty/a.txt", "")
        self.write("names.txt", "an old list")
        commands = []

        def run(command, log):
            commands.append(command[-1])
            log.write_text("[ERROR] The test did not start.", encoding="utf-8")
            if commands[1:]:
                self.write("names.txt", "a.rq:1: cim:Swich\n")
            return 1
        with mock.patch.object(tool, "run", run), mock.patch.object(tool, "NAMES", self.root / "names.txt"):
            code, text = self.main("names")
            self.assertEqual((1, "-Dnames.profiles="), (code, commands[0]))
            self.assertIn("The test did not start.", text)
            self.assertNotIn("an old list", text)
            code, text = self.main("names", str(self.root / "new"))
            self.assertEqual((1, f"-Dnames.profiles={(self.root / 'new').resolve()}"), (code, commands[1]))
            self.assertIn("a.rq:1: cim:Swich", text)
            self.assertIn("no file with the ending .rdf", self.main("names", str(self.root / "empty"))[1])
        self.assertEqual(2, len(commands))

    def test_private_tests(self):
        self.assertIn("local.txt is absent", self.main("heavy", "local")[1])
        commands = []
        self.write("local.txt", "# text\npython3 a.py --grid b.zip\n")
        with mock.patch.object(tool, "run", lambda command, log: commands.append(command) or log.write_text("120 s", encoding="utf-8") and 0):
            code, text = self.main("heavy", "local")
        self.assertEqual((0, [["python3", "a.py", "--grid", "b.zip"]]), (code, commands))
        self.assertIn("120 s", text)


if __name__ == "__main__":
    unittest.main()

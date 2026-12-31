"""Tests for tools/docs.py. They do not need Java or a network connection."""
import contextlib
import hashlib
import importlib.util
import io
import json
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest import mock

SCRIPT = Path(__file__).resolve().parent.parent / "tools" / "docs.py"
spec = importlib.util.spec_from_file_location("docs_tool", SCRIPT)
docs = importlib.util.module_from_spec(spec)
spec.loader.exec_module(docs)

# The tool also scans this folder. Build the tag from parts, or it is a real trace tag.
TAG = "# [impl" + "->dsn~demo~1]\n"

GLOSSARY = """# Glossary

| Term | Meaning | Do not use |
|---|---|---|
| server | A program | backend |
"""


def item(status):
    return f"# Design\n\n### Demo\n`dsn~demo~1`\n\nStatus: {status}\n\nText.\n"


class DocsToolTest(unittest.TestCase):
    """Each test uses a small project in a temporary folder."""

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name).resolve()
        patch = mock.patch.multiple(
            docs, ROOT=self.root, DOCS=self.root / "docs", CACHE=self.root / ".cache",
            DIAGRAMS=self.root / "docs" / "generated" / "diagrams.md")
        patch.start()
        self.addCleanup(patch.stop)
        self.write("AGENTS.md", "# Rules\n")
        self.write("docs/glossary.md", GLOSSARY)
        self.write("docs/arc42/09-decisions.md", "# Decisions\n")

    def write(self, name, text):
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")
        return path

    def run_main(self, *arguments, stdin=""):
        """Return the exit code, the output and the errors of a command."""
        out, err = (io.TextIOWrapper(io.BytesIO(), encoding="utf-8", newline="") for _ in range(2))
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err), mock.patch.object(docs.sys, "stdin", io.StringIO(stdin)):
            code = docs.main(list(arguments))
        for stream in (out, err):
            stream.flush()
        return code, out.buffer.getvalue().decode(), err.buffer.getvalue().decode()

    def assert_one_error(self, errors, text):
        self.assertEqual(len(errors), 1, errors)
        self.assertIn(text, errors[0])

    def test_correct_project_has_no_errors(self):
        self.write("docs/design/demo.md", item("approved"))
        self.write("src/demo.py", TAG)
        self.assertEqual(docs.check_refs(), [])

    def test_code_for_item_that_is_not_approved(self):
        self.write("docs/design/demo.md", item("proposed"))
        self.write("src/demo.py", TAG)
        self.assert_one_error(docs.check_refs(), "src/demo.py:1: dsn~demo~1 is not approved")

    def test_item_with_unknown_status(self):
        self.write("docs/design/demo.md", item("finished"))
        self.assert_one_error(docs.check_refs(), "must have 'Status: proposed'")

    def test_duplicate_id(self):
        self.write("docs/design/a.md", item("proposed"))
        self.write("docs/design/b.md", item("proposed"))
        self.assert_one_error(docs.check_refs(), "duplicate ID dsn~demo~1")

    def test_unknown_id(self):
        self.write("docs/arc42/10-quality.md", "See `req~missing~1`.\n")
        self.assert_one_error(docs.check_refs(), "10-quality.md:1: unknown ID req~missing~1")

    def test_broken_link(self):
        self.write("README.md", "# Title\n\n[text](missing.md) and [web](https://example.org)\n")
        self.assert_one_error(docs.check_refs(), "README.md:3: broken link missing.md")

    def test_adr_index(self):
        self.write("docs/adr/0001-demo.md", "# 1. Demo\n\n## Status\n\nProposed\n")
        self.assert_one_error(docs.check_refs(), "no row for 0001-demo.md")
        row = "| [0001](../adr/0001-demo.md) | {} | Demo |\n"
        self.write("docs/arc42/09-decisions.md", row.format("Accepted"))
        self.assert_one_error(docs.check_refs(), "the status of 0001-demo.md is not the same")
        self.write("docs/arc42/09-decisions.md", row.format("Proposed"))
        self.assertEqual(docs.check_refs(), [])

    def test_forbidden_term(self):
        path = self.write("README.md", "# Title\n\nThe backend starts.\n\n`backend`\n")
        self.assertIn("README.md:3: use 'server', not 'backend'", docs.check_ste([path]))
        self.write("README.md", "# Title\n\nThe server starts.\n\n`backend`\n")
        self.assertEqual(docs.check_ste([path]), [])

    def test_blank_code_keeps_line_numbers(self):
        text = "a\n```text\ncode\n```\nb `code` c\n"
        result = docs.blank_code(text)
        self.assertNotIn("code", result)
        self.assertEqual(len(result), len(text))
        self.assertEqual(result.count("\n"), text.count("\n"))

    def test_long_agents_file(self):
        self.write("AGENTS.md", "x\n" * 201)
        self.assert_one_error(docs.check_refs(), "201 lines. The maximum is 200")

    def test_contraction(self):
        path = self.write("README.md", "# Title\n\nThis doesn't start.\n")
        self.assertIn("README.md:3: do not use the contraction 'doesn't'", docs.check_ste([path]))

    def test_defective_linter_is_an_error(self):
        path = self.write("README.md", "# Title\n")
        with mock.patch.object(docs, "STE_LINT", self.write("lint.py", "raise SystemExit('broken')")):
            self.assert_one_error(docs.check_ste([path]), "the linter failed: broken")

    def tools(self, content, digest=None):
        """A server for one tool. It is a file, thus the test needs no network."""
        source = self.write("server/tool.jar", content)
        digest = digest or hashlib.sha256(content.encode()).hexdigest()
        return mock.patch.object(docs, "TOOLS", {"tool.jar": (source.as_uri(), digest)})

    def test_setup_downloads_a_tool_one_time(self):
        with self.tools("new"):
            self.assertIn("download", self.run_main("setup")[1])
            self.assertEqual((self.root / ".cache/tool.jar").read_text(), "new")
            self.assertEqual(self.run_main("setup")[:2], (0, "tool.jar: ready\nOK\n"))

    def test_setup_replaces_an_old_version(self):
        self.write(".cache/tool.jar", "old")
        with self.tools("new"):
            self.assertEqual(self.run_main("setup")[0], 0)
        self.assertEqual((self.root / ".cache/tool.jar").read_text(), "new")

    def test_setup_does_not_keep_a_file_with_a_wrong_checksum(self):
        self.write(".cache/tool.jar", "old")
        with self.tools("changed by an attacker", "0" * 64):
            code, output, _ = self.run_main("setup")
        self.assertEqual(code, 1)
        self.assertIn("the checksum is wrong", output)
        self.assertEqual([p.read_text() for p in (self.root / ".cache").iterdir()], ["old"])

    def test_missing_tool_or_missing_java(self):
        with self.assertRaisesRegex(SystemExit, "Run: python tools/docs.py setup"):
            docs.java("tool.jar")
        self.write(".cache/tool.jar", "")
        with mock.patch.object(docs.shutil, "which", return_value=None), self.assertRaisesRegex(SystemExit, "Java is missing"):
            docs.java("tool.jar")

    def test_output_of_a_java_tool_is_plain_text(self):
        self.write(".cache/tool.jar", "")
        run = subprocess.CompletedProcess([], 3, "\x1b[31mnot ok\x1b[0m\n", "Picked up JAVA_TOOL_OPTIONS: -Dx\nlast line\n")
        with mock.patch.object(docs.shutil, "which", return_value="java"), mock.patch.object(docs.subprocess, "run", return_value=run):
            self.assertEqual(docs.java("tool.jar", "trace"), (3, "not ok\nlast line"))

    def test_trace_reads_only_present_folders_and_also_julia(self):
        self.write("docs/design/demo.md", item("approved"))
        self.write("src/power/flow.jl", TAG)
        self.write("src/ui/node_modules/other.jl", TAG)

        def java(tool, *arguments):
            *_, first, second, copies = arguments
            self.assertEqual((first, second), ("docs/design", "src"))
            self.assertEqual([p.read_text() for p in Path(copies).glob("*.py")], [TAG])
            return result
        with mock.patch.object(docs, "java", java):
            result = (0, "ok")
            self.assertEqual(docs.check_trace(), [])
            result = (1, "not ok - 1 defect")
            self.assertEqual(docs.check_trace(), ["trace:\nnot ok - 1 defect"])

    def structurizr(self, diagram="graph TD  \n", valid=0):
        """The program Structurizr, which writes one diagram."""
        def java(tool, command, *arguments):
            if command == "validate":
                return valid, "The model is wrong." if valid else ""
            if diagram:
                Path(arguments[-1], "structurizr-Context.mmd").write_text(diagram, encoding="utf-8")
            return 0, "nothing to export"
        return mock.patch.object(docs, "java", java)

    def test_diagrams_are_current_only_after_an_update(self):
        with self.structurizr():
            self.assert_one_error(docs.check_c4(), "diagrams.md is out of date")
            self.assertEqual(self.run_main("c4")[0], 0)
            self.assertEqual(docs.check_c4(), [])
            self.assertIn("## Context\n\n```mermaid\ngraph TD\n```\n", docs.DIAGRAMS.read_text())
        with self.structurizr("graph LR\n"):
            self.assert_one_error(docs.check_c4(), "diagrams.md is out of date")

    def test_wrong_model_does_not_change_the_diagrams(self):
        docs.DIAGRAMS.parent.mkdir(parents=True)
        docs.DIAGRAMS.write_text("good")
        for problem, text in ((self.structurizr(valid=1), "The model is wrong."), (self.structurizr(diagram=""), "the export failed")):
            with problem:
                code, output, _ = self.run_main("c4")
            self.assertEqual((code, text in output), (1, True), output)
            self.assertEqual(docs.DIAGRAMS.read_text(), "good")

    def test_show_prints_the_item_and_its_references(self):
        self.write("docs/design/demo.md", item("approved"))
        self.write("docs/arc42/10-quality.md", "See `dsn~demo~1`.\nNot `dsn~demo~12`.\n")
        self.write("src/demo.py", TAG)
        code, output, _ = self.run_main("show", "dsn~demo~1")
        self.assertEqual(code, 0)
        self.assertIn("docs/design/demo.md:4\n", output)
        self.assertIn("Status: approved", output)
        self.assertEqual(output.split("References:\n")[1].split("\n")[:2], ["docs/arc42/10-quality.md:1: See `dsn~demo~1`.", f"src/demo.py:1: {TAG.strip()}"])
        self.assertNotIn("10-quality.md:2", output)
        code, output, _ = self.run_main("show", "DEMO")
        self.assertEqual((code, output), (1, "unknown ID DEMO. Similar: dsn~demo~1\n"))

    def test_hook_tells_claude_only_the_errors_of_documents(self):
        self.write("README.md", "# Title\n\nThe backend starts.\n")
        self.write("src/demo.py", "# The backend starts.\n")

        def hook(name):
            code, _, errors = self.run_main("hook", stdin=json.dumps({"cwd": str(self.root), "tool_input": {"file_path": name}}))
            return code, errors
        code, errors = hook("README.md")
        self.assertEqual(code, 2)
        self.assertIn("README.md:3: use 'server', not 'backend'", errors)
        self.assertEqual(hook("src/demo.py"), (0, ""))
        self.assertEqual(self.run_main("hook", stdin="{}")[0], 0)
        self.write("README.md", "# Title\n\nThe server starts.\n")
        self.assertEqual(hook("README.md"), (0, ""))

    def test_each_workaround_has_a_comment_a_row_and_a_test(self):
        self.assertEqual(docs.check_workarounds(), [])
        mark = "// JENA-" + "WORKAROUND "
        self.write("src/A.java", mark + "one\n" + mark + "two\n")
        self.write("docs/jena-workarounds.md", "| Name | Error |\n|---|---|\n| `one` | x |\n| `three` | y |\n")
        self.write("tests/JenaErrorsTest.java", '"one", "three-b"')
        self.assertEqual(docs.check_workarounds(), [
            "src/A.java:2: the workaround two is not in the table of docs/jena-workarounds.md",
            "docs/jena-workarounds.md: no code has the comment '" + mark[3:] + "three'",
            "docs/jena-workarounds.md: no JenaErrorsTest contains three"])

    def test_a_comment_for_a_workaround_needs_the_correct_form(self):
        self.write("docs/jena-workarounds.md", "| `one` | x |\n")
        self.write("tests/JenaErrorsTest.java", '"one"')
        mark = "// JENA-" + "WORKAROUND"
        self.write("src/A.java", f"{mark} one\n")
        self.assertEqual(docs.check_workarounds(), [])
        for form in (": one", "", " (one)", " One", " one, two"):
            with self.subTest(form):
                self.write("src/B.java", f"\n{mark}{form}\nclass B {{ }}\n")
                errors = docs.check_workarounds()
                self.assertEqual(len(errors), 1)
                self.assertTrue(errors[0].startswith("src/B.java:2: write only the name"), errors)

    def test_check_runs_all_checks_also_after_an_error(self):
        self.write("README.md", "# Title\n\n[text](missing.md)\n")
        with self.structurizr(), mock.patch.object(docs, "check_trace", return_value=["trace:\nnot ok"]):
            code, output, _ = self.run_main("check")
        self.assertEqual(code, 1)
        self.assertEqual(output.splitlines()[:4], ["ste: passed", "refs: failed", "trace: failed", "c4: failed"])
        for text in ("README.md:3: broken link missing.md", "not ok", "out of date"):
            self.assertIn(text, output)

    def test_unknown_command_is_an_error(self):
        self.assertEqual([self.run_main(*arguments)[0] for arguments in ([], ["help"], ["chekc"], ["show"])], [0, 0, 2, 2])


if __name__ == "__main__":
    unittest.main()

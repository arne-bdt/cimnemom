"""Tests for tools/docs.py. They do not need Java or a network connection."""
import importlib.util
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
            docs, ROOT=self.root, DOCS=self.root / "docs",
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


if __name__ == "__main__":
    unittest.main()

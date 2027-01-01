"""Tests for docs.py"""
import importlib.util
import io
import json
import tempfile
import unittest
from contextlib import redirect_stderr
from pathlib import Path
from unittest import mock

spec = importlib.util.spec_from_file_location("docs", Path(__file__).with_name("docs.py"))
docs = importlib.util.module_from_spec(spec)
spec.loader.exec_module(docs)


class DocsTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name).resolve()
        patch = mock.patch.object(docs, "ROOT", self.root)
        patch.start()
        self.addCleanup(patch.stop)
        self.write("AGENTS.md", "# Rules\n")

    def write(self, name, text):
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")
        return path

    def test_documents_are_not_the_backup_and_not_the_book(self):
        for name in ("backup/README.md", "backup/docs/a.md", "book/index.md", "components/x/README.md", "components/x/node_modules/a.md", "docs/a/b.md"):
            self.write(name, "")
        self.assertEqual([docs.rel(path) for path in docs.documents()], ["AGENTS.md", "backup/README.md", "components/x/README.md", "docs/a/b.md"])

    def test_links_need_their_file_and_their_heading(self):
        self.write("docs/a.md", "# One `two`, (three)\n\n## One\n\n## One\n\n```\n# No heading\n[x](no.md)\n```\n[a](#one-two-three) [b](#one-1) [c](../AGENTS.md#rules) [d](https://x.org/no) [e](../docs)\n")
        self.assertEqual(docs.check_links(), [])
        self.write("docs/b.md", "[a](no.md)\n[b](a.md#no-heading)\n[c](#two)\n")
        self.assertEqual(docs.check_links(), ["docs/b.md:1: broken link no.md", "docs/b.md:2: broken link a.md#no-heading", "docs/b.md:3: broken link #two"])

    def test_agents_file_stays_short(self):
        self.write("AGENTS.md", "line\n" * 81)
        self.assertEqual(docs.check_links(), ["AGENTS.md: 81 lines. The maximum is 80."])

    def test_language(self):
        path = self.write("docs/a.md", "The server starts; it doesn't wait.\n\n`a; don't`\n")
        errors = docs.check_ste([path])
        self.assertTrue(any("doesn't" in error for error in errors), errors)
        self.assertTrue(any(";" in error for error in errors), errors)
        self.assertTrue(all(error.startswith("docs/a.md:1: ") for error in errors), errors)

    def test_hook_reports_only_documents(self):
        def run(name):
            with mock.patch.object(docs.sys, "stdin", io.StringIO(json.dumps({"cwd": str(self.root), "tool_input": {"file_path": name}}))), redirect_stderr(io.StringIO()):
                return docs.hook()
        self.write("docs/a.md", "It doesn't wait.\n")
        self.write("other.md", "It doesn't wait.\n")
        self.assertEqual([run("docs/a.md"), run("other.md"), run("AGENTS.md")], [2, 0, 0])


if __name__ == "__main__":
    unittest.main()

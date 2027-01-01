"""Tests for budget.py"""
import json
import tempfile
import unittest
from pathlib import Path

import budget


class BudgetTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        for name, text in {"a/one.txt": "x\n\nx\n", "a/two.txt": "x\n", "a/target/made.txt": "x\n"}.items():
            (self.root / name).parent.mkdir(parents=True, exist_ok=True)
            (self.root / name).write_text(text, encoding="utf-8")

    def measure(self, **rule):
        return list(budget.measure(self.root, {"Lines": {"files": "a/**/*.txt", "count": r"^.*\S", "most": 2, **rule}}))

    def test_sum_of_all_files_without_the_output_of_the_build(self):
        self.assertEqual(self.measure(), [("Lines", 3, 2)])

    def test_each_file(self):
        self.assertEqual(self.measure(each=True), [("Lines, a/one.txt", 2, 2), ("Lines, a/two.txt", 1, 2)])

    def test_the_rule_for_types_finds_each_kind(self):
        rule = json.loads((budget.ROOT / "tools/budget.json").read_text(encoding="utf-8"))["Public types of the interface for components"]
        (self.root / "core/api/src/main/java").mkdir(parents=True)
        (self.root / "core/api/src/main/java/A.java").write_text(
            "/** The interface of a class */\npublic sealed interface A {\n    record B(int c) implements A {}\n}\npublic final class C {\n}\n", encoding="utf-8")
        self.assertEqual(list(budget.measure(self.root, {"Types": rule})), [("Types", 3, 25)])


if __name__ == "__main__":
    unittest.main()

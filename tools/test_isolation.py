"""Tests for isolation.py"""
import tempfile
import unittest
from pathlib import Path

import isolation


class IsolationTest(unittest.TestCase):
    def test_finds_only_the_fixed_forms(self):
        text = "map.get(x)\n// components/map\nuser(\"component:map\")\nimport io.github.arnebdt.cimnemom.map.Any;\nstart('map/draw')\ncomponents/mapping \"maps/draw\"\n"
        self.assertEqual(isolation.traces("map", "core/A.java", text),
                         ["core/A.java:2: components/map", "core/A.java:3: component:map", "core/A.java:4: cimnemom.map", "core/A.java:5: 'map/draw'"])

    def test_permits_only_the_line_of_the_module_in_the_main_pom(self):
        self.assertEqual(isolation.traces("map", "pom.xml", "<module>components/map</module>"), [])
        self.assertEqual(isolation.traces("map", "pom.xml", "<file>components/map/x</file>"), ["pom.xml:1: components/map"])

    def test_examines_also_other_components_but_not_its_own_folder(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            files = ["components/a/x.txt", "components/b/x.txt"]
            for name in files:
                (root / name).parent.mkdir(parents=True)
                (root / name).write_text("component:a", encoding="utf-8")
            self.assertEqual(isolation.check_traces(root, files), ["components/b/x.txt:1: component:a"])

    def test_copy_contains_only_the_selected_components(self):
        with tempfile.TemporaryDirectory() as one, tempfile.TemporaryDirectory() as two:
            root, target = Path(one), Path(two)
            files = ["pom.xml", "components/a/x.txt", "components/b/x.txt"]
            for name in files:
                (root / name).parent.mkdir(parents=True, exist_ok=True)
                (root / name).write_text("", encoding="utf-8")
            (root / "pom.xml").write_text("<modules>\n  <module>components/a</module>\n  <module>components/b</module>\n</modules>", encoding="utf-8")
            isolation.copy(root, files, target, ["b"])
            self.assertEqual((target / "pom.xml").read_text(encoding="utf-8"), "<modules>\n  <module>components/b</module>\n</modules>")
            self.assertEqual(sorted(path.name for path in (target / "components").iterdir()), ["b"])

    def test_selections_have_no_duplicate(self):
        self.assertEqual(isolation.selections([]), [[]])
        self.assertEqual(isolation.selections(["a"]), [[], ["a"]])
        self.assertEqual(isolation.selections(["a", "b"]), [[], ["a"], ["b"], ["a", "b"]])

    def test_the_shares_contain_each_build_one_time(self):
        builds = isolation.selections(["a", "b", "c"])
        self.assertEqual(sorted(sum((isolation.share(builds, f"{number}/4") for number in range(1, 5)), [])), sorted(builds))
        self.assertEqual(isolation.share(builds, "1/1"), builds)
        with self.assertRaises(ValueError):
            isolation.share(builds, "5/4")


if __name__ == "__main__":
    unittest.main()

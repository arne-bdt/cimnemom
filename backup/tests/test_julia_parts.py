"""Tests for src/security/julia.py. The database is a function here, thus they do not need a network connection."""
import contextlib
import datetime
import importlib.util
import io
import json
import tempfile
import unittest
from pathlib import Path
from unittest import mock

SCRIPT = Path(__file__).resolve().parent.parent / "src" / "security" / "julia.py"
spec = importlib.util.spec_from_file_location("julia_parts", SCRIPT)
julia = importlib.util.module_from_spec(spec)
spec.loader.exec_module(julia)

MANIFEST = """julia_version = "1.12.0"
[[deps.Dates]]
uuid = "u-dates"
[[deps.HTTP]]
uuid = "u-http"
version = "1.10.9"
[[deps.OpenSSL_jll]]
uuid = "u-ssl"
version = "3.0.1+2"
[[deps.LibGit2_jll]]
uuid = "u-git"
version = "1.9.0+0"
"""
FAMOUS = ("HTTP", "1.10.0")


class JuliaPartsTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        for name, text in (("sparlectra/Manifest.toml", MANIFEST), ("security/vulnerabilities.toml", "")):
            (self.root / name).parent.mkdir()
            (self.root / name).write_text(text)
        patch = mock.patch.object(julia, "MODULE", self.root / "sparlectra")
        patch.start()
        self.addCleanup(patch.stop)

    def accept(self, name, until, ecosystem="Julia"):
        with (self.root / "security/vulnerabilities.toml").open("a") as file:
            file.write(f'[[PackageOverrides]]\nname = "{name}"\necosystem = "{ecosystem}"\neffectiveUntil = {until}\n')

    def check(self, *vulnerable, answer=None):
        """Run the check with a database that knows these versions. Return the text that stops the script, or None."""
        asked = []

        def database(request, timeout):
            queries = json.loads(request.data)["queries"]
            asked.extend((query["package"]["name"], query["version"]) for query in queries)
            results = [{"vulns": [{"id": f"X-{query['package']['name']}"}]} if (query["package"]["name"], query["version"]) in vulnerable else {} for query in queries]
            return io.BytesIO(json.dumps(answer or {"results": results}).encode())
        self.output = io.StringIO()
        with mock.patch.object(julia.urllib.request, "urlopen", database), contextlib.redirect_stdout(self.output):
            try:
                julia.check()
            except SystemExit as stop:
                return stop.code
            finally:
                self.asked = asked
        return None

    def test_no_known_vulnerability(self):
        self.assertIsNone(self.check(FAMOUS))
        # The image does not contain the deleted library, and a library without a version is a part of Julia.
        self.assertEqual(self.asked, [FAMOUS, ("HTTP", "1.10.9"), ("OpenSSL_jll", "3.0.1+2")])
        self.assertIn("2 libraries, 0 known vulnerabilities", self.output.getvalue())

    def test_a_vulnerability_stops_the_script(self):
        self.assertEqual(self.check(FAMOUS, ("OpenSSL_jll", "3.0.1+2")), "OpenSSL_jll 3.0.1+2: https://osv.dev/X-OpenSSL_jll")

    def test_an_empty_database_is_not_a_good_result(self):
        self.assertIn("did not find a known vulnerability", self.check())

    def test_an_answer_with_too_few_results_is_an_error(self):
        with self.assertRaises(ValueError):
            self.check(answer={"results": [{"vulns": [{"id": "X"}]}]})

    def test_an_exception_ends_at_its_date(self):
        ssl, today = ("OpenSSL_jll", "3.0.1+2"), datetime.date.today()
        self.accept("OpenSSL_jll", today + datetime.timedelta(days=1))
        self.assertIsNone(self.check(FAMOUS, ssl))
        self.assertIn("0 known vulnerabilities, and 1 more with an exception", self.output.getvalue())
        (self.root / "security/vulnerabilities.toml").write_text("")
        self.accept("OpenSSL_jll", today)
        self.assertIn("X-OpenSSL_jll", self.check(FAMOUS, ssl))

    def test_an_exception_is_only_for_its_library_and_ecosystem(self):
        until = datetime.date.today() + datetime.timedelta(days=9)
        self.accept("OpenSSL_jll", until, "npm")
        self.accept("HTTP", until)
        self.assertIn("X-OpenSSL_jll", self.check(FAMOUS, ("OpenSSL_jll", "3.0.1+2"), ("HTTP", "1.10.9")))
        self.assertNotIn("X-HTTP", self.check(FAMOUS, ("OpenSSL_jll", "3.0.1+2"), ("HTTP", "1.10.9")))

    def test_the_parts_list_contains_julia_and_its_libraries(self):
        julia.write(self.root / "parts.json")
        parts = json.loads((self.root / "parts.json").read_text())
        self.assertEqual((parts["bomFormat"], parts["specVersion"]), ("CycloneDX", "1.6"))
        self.assertEqual([part.get("purl", part.get("cpe")) for part in parts["components"]], [
            "cpe:2.3:a:julialang:julia:1.12.0:*:*:*:*:*:*:*", "pkg:julia/HTTP@1.10.9?uuid=u-http", "pkg:julia/OpenSSL_jll@3.0.1%2B2?uuid=u-ssl"])


if __name__ == "__main__":
    unittest.main()

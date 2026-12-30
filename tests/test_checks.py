"""Tests of the Python module for the checks of a workflow. A small server replaces the NMM service."""
# [utest->dsn~example-modules~1]
import importlib.util
import io
import json
import threading
import unittest
from contextlib import redirect_stderr
from http.client import HTTPConnection
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from unittest.mock import patch
from urllib.error import HTTPError
from urllib.request import ProxyHandler, Request, build_opener

FILE = Path(__file__).resolve().parent.parent / "src" / "checks" / "cgmes.py"
SPEC = importlib.util.spec_from_file_location("cgmes", FILE)
cgmes = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(cgmes)

NEW = "http://iec.ch/TC57/ns/CIM/CoreEquipment-EU/3.0"
OLD = "http://entsoe.eu/CIM/EquipmentCore/3/1"
TASK = {"dataset": "My study", "commit": "c1", "authorities": ["http://a"], "scenarioTimes": [], "parameters": {}, "key": "secret"}
DIRECT = build_opener(ProxyHandler({}))


class Service(BaseHTTPRequestHandler):
    """It keeps the last request, and it gives the prepared answer."""
    status, body, last = 200, b"", None

    def do_POST(self):
        Service.last = (self.path, dict(self.headers), self.rfile.read(int(self.headers["Content-Length"])).decode())
        self.send_response(self.status)
        self.end_headers()
        self.wfile.write(self.body)

    def log_message(self, *args):
        """The tests need no log."""


class Cgmes(unittest.TestCase):

    @classmethod
    def setUpClass(cls):
        cls.servers = [ThreadingHTTPServer(("127.0.0.1", 0), handler) for handler in (Service, cgmes.Handler)]
        for server in cls.servers:
            threading.Thread(target=server.serve_forever, daemon=True).start()
        cls.port = cls.servers[1].server_port
        cls.log = patch.object(cgmes.Handler, "log_message")
        cls.log.start()

    @classmethod
    def tearDownClass(cls):
        cls.log.stop()
        for server in cls.servers:
            server.shutdown()
            server.server_close()

    def setUp(self):
        for change in (patch.object(cgmes, "NMM", f"http://127.0.0.1:{self.servers[0].server_port}"), patch.object(cgmes, "urlopen", DIRECT.open)):
            change.start()
            self.addCleanup(change.stop)
        self.answer()

    def answer(self, *profiles, status=200, body=None):
        rows = [{"profile": {"type": "uri", "value": profile}} for profile in profiles]
        Service.status, Service.body = status, body if body is not None else json.dumps({"results": {"bindings": rows}}).encode()

    def ask(self, task=TASK, path="/checks"):
        """The status and the answer of the module."""
        data = None if task is None else json.dumps(task).encode()
        try:
            with DIRECT.open(Request(f"http://127.0.0.1:{self.port}{path}", data)) as response:
                return response.status, json.load(response)
        except HTTPError as error:
            with error:
                return error.code, json.load(error)

    def test_versions(self):
        for profiles, name, number in (([NEW], "cgmes-3.0", "1"), ([OLD, OLD + "x"], "cgmes-2.4.15", "2"), ([NEW, OLD], "other", "2"), (["http://example.org/A"], "other", "0"),
                                       ([], "other", "0"), ([NEW, "http://example.org/A"], "cgmes-3.0", "1")):
            with self.subTest(profiles):
                self.answer(*profiles)
                status, answer = self.ask()
                self.assertEqual((200, name), (status, answer["answer"]))
                self.assertEqual([{"name": "Profiles of CGMES", "value": number, "unit": None}], answer["values"])

    def test_the_query_uses_the_protocol(self):
        self.answer(NEW)
        self.ask()
        path, headers, query = Service.last
        self.assertEqual("/My%20study/sparql?commit=c1", path)
        self.assertEqual(("application/sparql-query", "application/sparql-results+json", "secret"), (headers["Content-Type"], headers["Accept"], headers["Cimnemom-Calculation"]))
        self.assertIn("SELECT DISTINCT ?profile", query)

    def test_only_one_time_needs_the_view_with_all_headers(self):
        """Data that somebody changed has no exchanged header. With one time, the usual query then finds nothing."""
        self.answer(NEW)
        for times, expected in ((["2030-01-01T00:30:00Z"], "commit=c1&view=files&scenarioTime=2030-01-01T00%3A30%3A00Z"), (["a", "b"], "commit=c1"), ([], "commit=c1")):
            with self.subTest(times):
                self.ask(TASK | {"scenarioTimes": times})
                self.assertEqual("/My%20study/sparql?" + expected, Service.last[0])

    def test_an_error_in_the_module(self):
        """The engine gets a reason, and the log of the container shows the line."""
        log = io.StringIO()
        with patch.object(cgmes, "check", lambda task: [][0]), redirect_stderr(log):
            self.assertEqual((500, {"detail": "The module has an error: IndexError: list index out of range"}), self.ask())
        self.assertIn("test_checks.py", log.getvalue())
        with patch.object(cgmes, "check", lambda task: task["other"]), redirect_stderr(log):
            self.assertEqual((500, {"detail": "The module has an error: KeyError: 'other'"}), self.ask())

    def test_a_person_needs_no_key(self):
        self.answer(NEW)
        self.assertEqual(200, self.ask({"dataset": "s", "commit": "c1"})[0])
        self.assertNotIn("Cimnemom-Calculation", Service.last[1])

    def test_errors_of_the_service(self):
        self.answer(status=429, body=b'{"detail": "Too many queries."}')
        self.assertEqual((429, {"detail": "Too many queries."}), self.ask())
        for body in (b"", b"<html>", b"[]", b"{}"):
            self.answer(status=502, body=body)
            self.assertEqual((502, {"detail": "The query failed with the status 502."}), self.ask())

    def test_the_service_does_not_answer(self):
        with patch.object(cgmes, "NMM", "http://127.0.0.1:1"):
            status, answer = self.ask()
        self.assertEqual(503, status)
        self.assertIn("does not answer", answer["detail"])

    def test_incorrect_requests(self):
        self.assertEqual(400, self.ask({"dataset": "s"})[0])
        for task in ([], 5, "x", {"commit": "c1"}):
            self.assertEqual(400, self.ask(task)[0])
        self.assertEqual(404, self.ask(path="/runs")[0])
        self.assertEqual(404, self.ask(None, "/other")[0])
        connection = HTTPConnection("127.0.0.1", self.port)
        self.addCleanup(connection.close)
        connection.request("POST", "/checks", headers={"Content-Length": str(cgmes.LARGEST_REQUEST + 1)})
        self.assertEqual(413, connection.getresponse().status)

    def test_description(self):
        self.assertEqual((200, {"title": "Version of CGMES", "version": "1", "functions": ["CHECK"], "parameters": []}), self.ask(None, "/description"))


if __name__ == "__main__":
    unittest.main()

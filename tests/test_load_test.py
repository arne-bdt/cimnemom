"""Tests for tests/containers/load-test.py with a small server that gives correct or incorrect answers."""
import contextlib
import importlib.util
import io
import json
import sys
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from unittest import mock

FOLDER = Path(__file__).resolve().parent / "containers"
sys.path.insert(0, str(FOLDER))
spec = importlib.util.spec_from_file_location("load_test", FOLDER / "load-test.py")
tool = importlib.util.module_from_spec(spec)
spec.loader.exec_module(tool)

ROWS = [{"g": {"value": "urn:g"}, "s": {"value": "urn:s"}, "name": {"value": "a"}}]
CORRECT = {
    "context": {"commit": "c", "models": []},
    "sparql": {"results": {"bindings": ROWS}},
    "branches": {"type": "branch", "name": "edit"},
    "update": {"id": "c"},
    "merge": {"result": "merged", "commit": None},
}


class LoadTest(unittest.TestCase):

    def operate(self, answers=(), *arguments):
        """@return the exit message or None, and the output"""
        contents = {name: json.dumps(value).encode() for name, value in CORRECT.items()} | dict(answers)

        class Handler(BaseHTTPRequestHandler):
            def do_POST(self):
                self.rfile.read(int(self.headers.get("Content-Length", 0)))
                content = contents[self.path.split("?")[0].rpartition("/")[2]]
                self.send_response(200 if content else 500)
                self.send_header("Content-Length", str(len(content)))
                self.end_headers()
                self.wfile.write(content)

            do_GET = do_POST

            def log_message(self, *_):
                pass

        server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        threading.Thread(target=server.serve_forever, args=(0.01,), daemon=True).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        output = io.StringIO()
        command = ["load-test.py", "--dataset", "x", "--users", "3", "--minutes", "0", *arguments]
        with mock.patch.object(tool, "URL", f"http://127.0.0.1:{server.server_port}"), mock.patch.object(tool, "heap", return_value=0.0), \
                mock.patch.object(tool.User, "CHANGES", 1), mock.patch.object(tool.User, "START", 0), \
                mock.patch.object(sys, "argv", command), contextlib.redirect_stdout(output):
            try:
                tool.main()
            except SystemExit as end:
                return end.code, output.getvalue()
        return None, output.getvalue()

    def test_correct_answers(self):
        code, text = self.operate()
        self.assertIsNone(code, text)
        self.assertIn(", 0 problems", text)
        self.assertIn("| Save |", text)

    def test_each_kind_of_incorrect_answer(self):
        for name in CORRECT:
            for content in (b'{"error": "incorrect answer with status 200"}', b"<html>", b"[]", b""):
                with self.subTest(name=name, content=content):
                    code, text = self.operate({name: content})
                    self.assertEqual("The test with many users failed.", code, text)
                    self.assertIn("PROBLEM", text)

    def test_an_error_in_the_program_of_a_user(self):
        with mock.patch.object(tool.User, "step", side_effect=KeyError("results")):
            code, text = self.operate()
        self.assertEqual("The test with many users failed.", code)
        self.assertIn("KeyError: 'results'", text)

    def test_a_user_that_ends_too_early(self):
        with mock.patch.object(tool.User, "work", side_effect=[None, SystemExit, None]):
            code, text = self.operate()
        self.assertEqual("The test with many users failed.", code)
        self.assertIn("ended before", text)

    def test_too_few_requests(self):
        code, text = self.operate((), "--minutes", "0.0001", "--fewest-requests", "1000000")
        self.assertEqual("The test with many users failed.", code)
        self.assertIn("The minimum is", text)

    def test_a_slow_step(self):
        code, text = self.operate((), "--longest-median", "0")
        self.assertEqual("The test with many users failed.", code)
        self.assertIn("a median of more than 0 ms", text)


if __name__ == "__main__":
    unittest.main()

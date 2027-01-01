"""Tests for tools/demo_data.py. The files of ENTSO-E are not necessary: all data here is invented."""
import contextlib
import importlib.util
import io
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest import mock

TOOLS = Path(__file__).resolve().parent.parent / "tools"


def load(name):
    spec = importlib.util.spec_from_file_location(name, TOOLS / f"{name}.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


demo = load("demo_data")


class SampleDataTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)

    def write(self, name, text):
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")
        return path

    def test_archives_of_the_demo_contain_the_grids_with_their_borders(self):
        instance = "source/ReliCapGrid/Instance"
        for name in ("commonData/Grid/cimxml/Grid_CommonData_CGM-CD.xml", "Svedala/Grid/cimxml/S_EQ.xml", "Belgovia/Grid/cimxml/B_EQ.xml", "Espheim/Grid/cimxml/E_EQ.xml", "boundaryData/Grid/cimxml/Boundary_Border-Svedala-Belgovia.xml",
                     "boundaryData/Grid/cimxml/Boundary_Border-Svedala-Espheim.xml", "boundaryData/Grid/cimxml/Boundary_Border-Espheim-Other.xml"):
            self.write(f"{instance}/{name}", name)
        (self.root / "src/demo").mkdir(parents=True)
        files = [self.root / f"src/demo/{name}.zip" for name in ("common", "grids")]
        contents = []
        with mock.patch.object(demo, "ROOT", self.root), mock.patch.object(demo.sys, "argv", ["demo_data.py", str(self.root / "source")]), contextlib.redirect_stdout(io.StringIO()):
            for _ in range(2):
                demo.main()
                contents.append([file.read_bytes() for file in files])
        # The same source always gives the same archives.
        self.assertEqual(contents[0], contents[1])
        # Two patterns find the border between the two grids. The archive contains it one time.
        self.assertEqual([zipfile.ZipFile(file).namelist() for file in files], [["Grid_CommonData_CGM-CD.xml"], ["B_EQ.xml", "S_EQ.xml", "Boundary_Border-Svedala-Belgovia.xml", "Boundary_Border-Svedala-Espheim.xml"]])


if __name__ == "__main__":
    unittest.main()

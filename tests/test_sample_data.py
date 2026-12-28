"""Tests for tools/book_data.py and tools/demo_data.py. The files of ENTSO-E are not necessary: all data here is invented."""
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


book, demo = load("book_data"), load("demo_data")
CIM, XSD, RDF = book.CIM, book.XSD, book.RDF
VOCABULARY = f"""<rdf:RDF xml:base="http://iec.ch/TC57/CIM100" xmlns:rdf="{RDF}" xmlns:rdfs="{book.RDFS}" xmlns:cims="{book.CIMS}">
<rdf:Description rdf:about="#Line.r"><rdfs:label xml:lang="en"> r </rdfs:label><cims:dataType rdf:resource="#Resistance"/></rdf:Description>
<rdf:Description rdf:about="#Resistance.value"><cims:dataType rdf:resource="#Float"/></rdf:Description>
<rdf:Description rdf:about="#Switch.open"><cims:dataType rdf:resource="#Boolean"/><rdfs:comment rdf:datatype="{XSD}string">text</rdfs:comment></rdf:Description>
</rdf:RDF>"""
MODEL = f"""<rdf:RDF xmlns:rdf="{RDF}" xmlns:cim="{CIM}" xmlns:md="{book.MD}">
<md:FullModel rdf:about="urn:uuid:m"><md:Model.version>3</md:Model.version></md:FullModel>
<cim:Line rdf:ID="_a"><cim:Line.r>1.5</cim:Line.r><cim:IdentifiedObject.name>L "1"</cim:IdentifiedObject.name><cim:Line.Region rdf:resource="#_b"/></cim:Line>
<cim:Switch rdf:about="#_c"><cim:Switch.open>true</cim:Switch.open></cim:Switch>
</rdf:RDF>"""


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

    def test_model_in_trig_has_the_datatypes_of_the_vocabulary(self):
        for name in book.VOCABULARIES.values():
            self.write(f"CGMES/RDFS/x_{name}-AP-Voc-RDFS2020.rdf", VOCABULARY)
        vocabulary = book.Vocabulary(self.root)
        self.assertEqual([vocabulary.datatype(CIM + name) for name in ("Line.r", "Switch.open", "Line.unknown")], [XSD + "float", XSD + "boolean", None])
        label, comment = (next(value for _, p, value in vocabulary.triples["EQ"] if p == book.RDFS + name) for name in ("label", "comment"))
        self.assertEqual((label, comment), (("literal", "r", None, "en"), ("literal", "text", None, None)))
        header, content = book.read_model(self.write("model.xml", MODEL), vocabulary)
        self.assertEqual(book.write_graph("cgmes:header:EQ", header), "cgmes:header:EQ {\nuuid:m a md:FullModel ;\n  md:Model.version 3 .\n}\n")
        # "rdf:ID" and "rdf:about" are the same object.
        self.assertEqual(book.write_graph("cgmes:model:EQ", content), 'cgmes:model:EQ {\nuuid:a a cim:Line ;\n  cim:Line.r "1.5"^^xsd:float ;\n  cim:IdentifiedObject.name "L \\"1\\"" ;\n'
                         "  cim:Line.Region uuid:b .\nuuid:c a cim:Switch ;\n  cim:Switch.open true .\n}\n")

    def test_terms_are_correct_turtle(self):
        def literal(text, datatype=None, language=None):
            return book.term(("literal", text, datatype, language))
        self.assertEqual([literal("a\\b\n\t"), literal("Größe", language="de"), literal("maybe", XSD + "boolean"), literal("-1", XSD + "integer")],
                         ['"a\\\\b\\n\\t"', '"Größe"@de', '"maybe"^^xsd:boolean', '"-1"^^xsd:integer'])
        self.assertEqual([book.term(("iri", value)) for value in (CIM + "Line", CIM, CIM + "a/b", CIM + "end.", "http://other")],
                         ["cim:Line", f"<{CIM}>", f"<{CIM}a/b>", f"<{CIM}end.>", "<http://other>"])

    def test_substation_contains_all_its_levels_but_no_other_object(self):
        def link(subject, prop, value):
            return subject, CIM + prop, ("iri", value)

        def named(subject, kind, name):
            return [(subject, RDF + "type", ("iri", CIM + kind)), (subject, CIM + "IdentifiedObject.name", ("literal", name, None, None))]
        a, b, level, breaker, terminal, line = (f"urn:uuid:{name}" for name in ("a", "b", "level", "breaker", "terminal", "line"))
        equipment = [*named(a, "Substation", "A"), *named(b, "Substation", "B"), *named(level, "VoltageLevel", "110"), *named(breaker, "Breaker", "B1"), *named(terminal, "Terminal", "T1"), *named(line, "Line", "L1"),
                     link(level, "VoltageLevel.Substation", a), link(breaker, "Equipment.EquipmentContainer", level), link(terminal, "Terminal.ConductingEquipment", breaker), link(terminal, "Terminal.Other", line)]
        station = book.Substation("A", equipment)
        self.assertEqual(station.members, {a, level, breaker, terminal})
        self.assertEqual(station.names["Breaker", "B1"], breaker)
        self.assertNotIn(link(terminal, "Terminal.Other", line), station.equipment)
        self.assertIn(link(terminal, "Terminal.ConductingEquipment", breaker), station.equipment)

    def test_change_replaces_or_deletes_exactly_one_value(self):
        triples = [("s", CIM + "Load.p", ("literal", "1", XSD + "float", None)), ("s", CIM + "Load.q", ("literal", "2", XSD + "float", None))]
        self.assertEqual(book.change(triples, ("s", "Load.p", "9"), ("s", "Load.q", None)), [("s", CIM + "Load.p", ("literal", "9", XSD + "float", None))])
        self.assertEqual(triples[0][2][1], "1")
        # A new version of the source without this value must not go into the book without a message.
        with self.assertRaises(ValueError):
            book.change(triples, ("other", "Load.p", "9"))

    def test_file_names_its_source_and_omits_empty_graphs(self):
        with mock.patch.object(book, "OUTPUT", self.root), contextlib.redirect_stdout(io.StringIO()):
            book.write("demo", ["Source: x"], [("cgmes:a", [("urn:uuid:s", RDF + "type", ("iri", CIM + "Line"))]), ("cgmes:b", [])])
        text = (self.root / "demo.trig.txt").read_text(encoding="utf-8")
        self.assertTrue(text.startswith("# Source: x\n@prefix cgmes: <cgmes:> .\n"))
        self.assertTrue(text.endswith("\ncgmes:a {\nuuid:s a cim:Line .\n}\n"))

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

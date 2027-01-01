#!/usr/bin/env python3
"""Make the sample data of the book from the ReliCapGrid and the CGMES vocabularies of ENTSO-E.

Usage: python book/tools/book_data.py [DIRECTORY]

DIRECTORY contains clones of https://github.com/entsoe/ReliCapGrid and https://github.com/entsoe/CGMES-AP.
The default is resources/external_repositories. The script only changes book/public/data.

svedala, belgovia, jotunheim, storfors, schema and profiles contain the original statements. The other files show problems.
They contain one substation of Svedala with the changes in this script. ENTSO-E did not make these changes.
"""

import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
from urllib.parse import urljoin

ROOT = Path(__file__).resolve().parents[2]
OUTPUT = ROOT / "book/public/data"

CIM = "http://iec.ch/TC57/CIM100#"
MD = "http://iec.ch/TC57/61970-552/ModelDescription/1#"
RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#"
RDFS = "http://www.w3.org/2000/01/rdf-schema#"
XSD = "http://www.w3.org/2001/XMLSchema#"
CIMS = "http://iec.ch/TC57/1999/rdf-schema-extensions-19990926#"
XML_BASE = "{http://www.w3.org/XML/1998/namespace}base"
XML_LANG = "{http://www.w3.org/XML/1998/namespace}lang"
PREFIXES = {
    "cgmes": "cgmes:",
    "cim": CIM,
    "cims": CIMS,
    "dcat": "http://www.w3.org/ns/dcat#",
    "dcterms": "http://purl.org/dc/terms/",
    "eu": "http://iec.ch/TC57/CIM100-European#",
    "md": MD,
    "nc": "https://cim4.eu/ns/nc#",
    "owl": "http://www.w3.org/2002/07/owl#",
    "prov": "http://www.w3.org/ns/prov#",
    "rdf": RDF,
    "rdfs": RDFS,
    "uml": "http://iec.ch/TC57/NonStandard/UML#",
    "uuid": "urn:uuid:",
    "xsd": XSD,
}
PRIMITIVES = {name: XSD + name[0].lower() + name[1:] for name in ("Boolean", "Date", "DateTime", "Decimal", "Float", "Integer")}
PRIMITIVES["MonthDay"] = XSD + "gMonthDay"
HEADER_TYPES = {
    MD + "Model.created": XSD + "dateTime",
    MD + "Model.scenarioTime": XSD + "dateTime",
    MD + "Model.version": XSD + "integer",
    MD + "Model.profile": XSD + "anyURI",
    MD + "Model.modelingAuthoritySet": XSD + "anyURI",
    PREFIXES["dcat"] + "startDate": XSD + "dateTime",
    PREFIXES["prov"] + "generatedAtTime": XSD + "dateTime",
}
VOCABULARIES = {
    "EQ": "Equipment", "EQBD": "EquipmentBoundary", "SSH": "SteadyStateHypothesis", "TP": "Topology", "SV": "StateVariables",
    "OP": "Operation", "SC": "ShortCircuit",
}
PROFILES = [*VOCABULARIES, "DL", "GL", "DY", "FH"]
HEADERS = {f"{{{MD}}}FullModel", f"{{{PREFIXES['dcat']}}}Dataset"}


def tag(element):
    return element.tag[1:].replace("}", "")


def iri(text, base):
    return ("iri", urljoin(base, text))


def model_iri(text):
    """`#_x` and `_x` in CIMXML are the same object: `urn:uuid:x`."""
    text = text.removeprefix("#")
    return ("iri", "urn:uuid:" + text[1:] if text.startswith("_") else text)


def term(value):
    kind = value[0]
    if kind == "iri":
        for name, start in PREFIXES.items():
            local = value[1].removeprefix(start)
            if value[1].startswith(start) and local and all(c.isalnum() or c in "-_.:" for c in local) and local[-1] not in ".":
                return f"{name}:{local}"
        return f"<{value[1]}>"
    text, datatype, language = value[1:]
    if (datatype == XSD + "boolean" and text in ("true", "false")) or (datatype == XSD + "integer" and text.isdigit()):
        return text
    text = text.replace("\\", "\\\\").replace('"', '\\"').replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")
    return f'"{text}"' + (f"@{language}" if language else f"^^{term(('iri', datatype))}" if datatype else "")


def write_graph(name, triples):
    """One subject after the other, in the sequence of the source file."""
    subjects = {}
    for subject, predicate, value in triples:
        values = subjects.setdefault(subject, {}).setdefault(predicate, [])
        if value not in values:
            values.append(value)
    lines = [f"{name} {{"]
    for subject, properties in subjects.items():
        types = properties.pop(RDF + "type", [])
        parts = ["a " + ", ".join(map(term, types))] if types else []
        parts += [f"{term(('iri', p))} {', '.join(map(term, values))}" for p, values in properties.items()]
        lines.append(f"{term(('iri', subject))} " + " ;\n  ".join(parts) + " .")
    return "\n".join([*lines, "}\n"])


class Vocabulary:
    def __init__(self, directory):
        self.triples, self.datatypes = {}, {}
        for short, name in VOCABULARIES.items():
            [file] = (directory / "CGMES/RDFS").glob(f"*_{name}-AP-Voc-RDFS2020.rdf")
            self.triples[short] = list(self.read(file))
            for subject, predicate, value in self.triples[short]:
                if predicate == CIMS + "dataType":
                    self.datatypes[subject] = value[1]

    @staticmethod
    def read(file):
        root = ET.parse(file).getroot()
        base = root.get(XML_BASE)
        for resource in root:
            subject = iri(resource.get(f"{{{RDF}}}about"), base)[1]
            for child in resource:
                reference = child.get(f"{{{RDF}}}resource")
                datatype = child.get(f"{{{RDF}}}datatype")
                if datatype == XSD + "string":
                    datatype = None
                value = iri(reference, base) if reference else ("literal", (child.text or "").strip(), datatype, child.get(XML_LANG))
                yield subject, tag(child), value

    def datatype(self, prop):
        """A CIM datatype such as Voltage has a property `value` with a primitive type."""
        if prop in HEADER_TYPES:
            return HEADER_TYPES[prop]
        kind = self.datatypes.get(prop)
        kind = self.datatypes.get(f"{kind}.value", kind)
        return PRIMITIVES.get((kind or "").removeprefix(CIM))


def read_model(file, vocabulary):
    """Return the triples of the header and the triples of the content."""
    header, content = [], []
    for resource in ET.parse(file).getroot():
        subject = model_iri(resource.get(f"{{{RDF}}}about") or resource.get(f"{{{RDF}}}ID"))[1]
        triples = header if resource.tag in HEADERS else content
        triples.append((subject, RDF + "type", ("iri", tag(resource))))
        for child in resource:
            reference, prop = child.get(f"{{{RDF}}}resource"), tag(child)
            value = model_iri(reference) if reference else ("literal", child.text or "", vocabulary.datatype(prop), child.get(XML_LANG))
            triples.append((subject, prop, value))
    return header, content


def write(name, notice, graphs):
    """The files end with `.txt`, because GitHub Pages compresses only well-known types of text."""
    prefixes = "".join(f"@prefix {short}: <{start}> .\n" for short, start in PREFIXES.items())
    text = "".join(f"# {line}\n" for line in notice) + prefixes + "\n" + "\n".join(write_graph(g, t) for g, t in graphs if t)
    (OUTPUT / f"{name}.trig.txt").write_text(text, encoding="utf-8", newline="\n")
    print(f"{name}: {len(text) // 1000} kB, {sum(len(t) for _, t in graphs)} triples")


def commit(directory):
    return subprocess.run(["git", "-C", directory, "rev-parse", "HEAD"], check=True, capture_output=True, text=True).stdout.strip()


class Substation:
    """All statements about one substation and its equipment. References to other objects are not included."""

    CONTAINERS = [CIM + name for name in (
        "VoltageLevel.Substation", "Equipment.EquipmentContainer", "ConnectivityNode.ConnectivityNodeContainer",
        "Terminal.ConductingEquipment", "PowerTransformerEnd.PowerTransformer")]

    def __init__(self, name, equipment):
        names = [(s, p, v) for s, p, v in equipment if p == CIM + "IdentifiedObject.name"]
        self.members = {s for s, _, v in names if v[1] == name}
        while more := {s for s, p, v in equipment if p in self.CONTAINERS and v[1] in self.members} - self.members:
            self.members |= more
        types = {s: v[1].removeprefix(CIM) for s, p, v in equipment if p == RDF + "type"}
        self.names = {(types[s], v[1]): s for s, _, v in names if s in self.members}
        self.equipment = self.select(equipment)

    def select(self, triples):
        inside = [t for t in triples if t[0] in self.members]
        return [(s, p, v) for s, p, v in inside if v[0] != "iri" or not v[1].startswith("urn:uuid:") or v[1] in self.members]


def change(triples, *changes):
    """Replace the value of a property. The value None deletes the statement."""
    result = list(triples)
    for subject, prop, value in changes:
        [index] = [i for i, (s, p, _) in enumerate(result) if (s, p) == (subject, CIM + prop)]
        new = value if isinstance(value, tuple) else ("literal", value, result[index][2][2], None)
        result[index:index + 1] = [] if value is None else [(subject, CIM + prop, new)]
    return result


def write_problems(notice, equipment, state, voltages):
    storfors = Substation("STORFORS AT131", equipment)
    write("storfors", [*notice, "This file contains only the substation Storfors. The statements are original."], [
        ("cgmes:model:EQ", storfors.equipment), ("cgmes:model:SSH", storfors.select(state))])

    station = Substation("HAMMARVATTNET ST3", equipment)
    state, names = station.select(state), station.names

    def side(owner, link, counter, number):
        """The terminal or the transformer end with this number."""
        parts = {s for s, p, v in station.equipment if p == CIM + link and v[1] == names[owner]}
        [part] = [s for s, p, v in station.equipment if s in parts and p == CIM + counter and v[1] == str(number)]
        return part

    def terminal(owner, number):
        return side(owner, "Terminal.ConductingEquipment", "ACDCTerminal.sequenceNumber", number)

    def winding(number):
        return side(("PowerTransformer", "ST3_T1"), "PowerTransformerEnd.PowerTransformer", "TransformerEnd.endNumber", number)

    def notice_for(problem):
        return [*notice, "This file contains only the substation Hammarvattnet. The book changed it to show a problem:", problem]

    normal = "Switch.normalOpen"
    write("broken", notice_for("wrong and missing values, a lost terminal, a lost node and exchanged voltages."), [("cgmes:model:EQ", change(
        [t for t in station.equipment if t[0] != terminal(("Breaker", "FS50-ST3_L2-S"), 2)],
        (names["Breaker", "FS10-ST3_LAST-S"], normal, None),
        (names["Breaker", "FS50-ST3_L1-S"], normal, ("literal", "closed", None, None)),
        (terminal(("ConformLoad", "ST3_T1_LAST"), 1), "Terminal.ConnectivityNode", ("iri", "urn:uuid:00000000-0000-4000-8000-000000000000")),
        (winding(1), "PowerTransformerEnd.ratedU", "10"),
        (winding(2), "PowerTransformerEnd.ratedU", "50"),
    ))])

    def plan(line, power):
        return change(state, (names["Breaker", f"FS50-ST3_{line}-S"], "Switch.open", "true"),
                      (names["ConformLoad", "ST3_T1_LAST"], "EnergyConsumer.p", "0.9"), (names["SynchronousMachine", "HAMMARVATTNET_G1"], "RotatingMachine.p", power))
    write("plans", notice_for("Ada and Ben changed the same state. The two persons are invented."), [
        ("cgmes:model:EQ", station.equipment), ("cgmes:model:SSH", state),
        ("cgmes:model:SSH:Ada", plan("L1", "-2.5")), ("cgmes:model:SSH:Ben", plan("L2", "-3.5")),
    ])

    def from_file(triples, file):
        def local(text):
            return text.replace("urn:uuid:", f"file:///models/{file}#_")
        return [(local(s), p, ("iri", local(v[1])) if v[0] == "iri" else v) for s, p, v in triples]
    write("no-base", notice_for("a general RDF tool read the files without a base address."), [
        ("cgmes:model:EQ", from_file(station.equipment, "Svedala_EQ.xml")),
        ("cgmes:model:SSH", from_file(state, "Svedala_SSH.xml")),
    ])
    write("no-types", [*notice, "The book deleted all datatypes to show a problem: a general RDF tool read the file."], [
        ("cgmes:common:EQ", [(s, p, v if v[0] == "iri" else (*v[:2], None, None)) for s, p, v in voltages])])


def main():
    source = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "resources/external_repositories"
    vocabulary = Vocabulary(source / "CGMES-AP")
    grids = source / "ReliCapGrid/Instance"

    def model(suffix, path):
        [file] = grids.glob(path)
        header, content = read_model(file, vocabulary)
        return {f"cgmes:header:{suffix}": header, f"cgmes:model:{suffix}": content}

    def shared(kind, suffix, path):
        # The profile alone does not tell that a file is a boundary or common data. Thus they have their own names.
        [file] = grids.glob(path)
        header, content = read_model(file, vocabulary)
        return {f"cgmes:{kind}-header:{suffix}": header, f"cgmes:{kind}:{suffix}": content}

    def union(files):
        """All boundaries together are one graph, as in cimnemom. Thus a query does not depend on the names of the borders."""
        merged = {}
        for file in files:
            for name, triples in file.items():
                merged[name] = list(dict.fromkeys([*merged.get(name, []), *triples]))
        return merged

    notice = [
        "ReliCapGrid, (c) ENTSO-E, https://github.com/entsoe/ReliCapGrid, licence CC BY-SA 4.0. See LICENSE.txt.",
        f"Source: commit {commit(source / 'ReliCapGrid')}. book/tools/book_data.py changed the format from CIMXML to TriG.",
    ]
    profiles = ("EQ", "SSH", "TP", "SV")
    svedala = {
        **{name: graph for p in profiles for name, graph in model(p, f"Svedala/Grid/cimxml/*_{p}_1.xml").items()},
        **shared("common", "EQ", "commonData/Grid/cimxml/*.xml"),
        **union(shared("boundary", "EQ", f"boundaryData/Grid/cimxml/*Svedala-{other}.xml") for other in ("Belgovia", "Espheim")),
    }
    write("svedala", notice, svedala.items())
    write("belgovia", notice, [graph for p in profiles for graph in model(f"{p}:Belgovia", f"Belgovia/Grid/cimxml/*_{p}_1.xml").items()])

    update = model("SSH:Jotunheim", "Jotunheim/ChangeSet/cimxml/*2D_Svedala_SSH_2.xml")
    old, new = set(svedala["cgmes:model:SSH"]), set(update["cgmes:model:SSH:Jotunheim"])
    write("jotunheim", [*notice, "The graphs with the differences are calculated from the two versions of the state."], [
        *update.items(),
        ("cgmes:reverse:SSH", sorted(old - new)),
        ("cgmes:forward:SSH", sorted(new - old)),
    ])
    write_problems(notice, svedala["cgmes:model:EQ"], svedala["cgmes:model:SSH"], [
        t for t in svedala["cgmes:common:EQ"] if (t[0], RDF + "type", ("iri", CIM + "BaseVoltage")) in svedala["cgmes:common:EQ"]])
    notice = [
        "ENTSO-E Application Profiles Library, https://github.com/entsoe/CGMES-AP, licence Apache 2.0. See LICENSE.txt.",
        f"Source: commit {commit(source / 'CGMES-AP')}. book/tools/book_data.py changed the format from RDF/XML to TriG.",
    ]
    write("schema", notice, [(f"cgmes:schema:{short}", triples) for short, triples in vocabulary.triples.items()])
    write("profiles", notice, [(f"cgmes:profile:{short}", list(Vocabulary.read(source / f"CGMES-AP/CGMES/PROF/CGMES-{short}-PROF.rdf"))) for short in PROFILES])


if __name__ == "__main__":
    main()

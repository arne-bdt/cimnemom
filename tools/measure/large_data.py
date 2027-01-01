#!/usr/bin/env python3
"""Make the large data of the measurement from RealGrid of ENTSO-E in CGMES 3.0. Python standard library only.

  python tools/measure/large_data.py SOURCE TARGET KIND [GRIDS]

SOURCE is the folder with RealGrid_EQ.xml, RealGrid_SSH.xml and RealGrid_TP.xml. TARGET gets one ZIP for each grid. Never publish them.
Each grid has the same content with its own identifiers. EQ is one file, and SSH and TP have 24 hours. KIND tells how the hours are different:

  usual    the last hour is complete, and 23 difference models start from it. 16,000 values of SSH and 130 connections of TP are different
  full     the same hours, but each one is complete
  growing  as usual, but a fifth of these values changes from hour to hour. Thus the difference from the last hour becomes larger
  fifth    as usual, but a fifth of all values of SSH is different in each hour
  all      as usual, but all values of SSH are different in each hour
  eq10     one file EQ with the content of ten grids
"""
import random
import re
import sys
import uuid
import zipfile
from multiprocessing import Pool
from pathlib import Path

LAST = 23
PROFILES = {"EQ": "CoreEquipment-EU", "SSH": "SteadyStateHypothesis-EU", "TP": "Topology-EU"}
POWER = {"EnergyConsumer.p", "EnergyConsumer.q", "RotatingMachine.p", "RotatingMachine.q", "StaticVarCompensator.q"}
STATES = {"Equipment.inService", "ACDCTerminal.connected"}
UUID = re.compile(r"[0-9a-f]{2}(?=[0-9a-f]{6}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})")
OBJECT = re.compile(r'\s*<cim:\w+ rdf:(?:about|ID)="#?_([^"]+)"')
PROPERTY = re.compile(r'\s*<cim:([\w.]+)(?:>([^<]*)</| rdf:resource="#_([^"]+)")')


def identifier(name):
    return str(uuid.uuid5(uuid.NAMESPACE_OID, name))


def copy(text, number):
    """The same grid with other identifiers"""
    names = {f"{i:02x}": f"{i ^ number:02x}" for i in range(256)}
    return UUID.sub(lambda found: names[found[0]], text).replace("//grid00.", f"//grid{number:02}.")


def facts(text):
    """Each statement as (object, property, value, is a reference)"""
    subject = None
    for line in text.splitlines():
        if found := OBJECT.match(line):
            subject = found[1]
        elif found := PROPERTY.match(line):
            yield subject, found[1], found[2] if found[3] is None else found[3], found[3] is not None


def other_number(value, chance):
    digits = len(value.split(".")[1]) if "." in value and "e" not in value.lower() else 3
    number = float(value)
    return f"{number * (1 + (chance.random() - .5) * .2) if number else chance.random():.{max(1, min(digits, 6))}f}"


def other_state(value):
    return "false" if value == "true" else "true"


def changes(kind, hour, ssh, tp):
    """The statements of the last hour and the ones of this hour: two lists of pairs"""
    chance = random.Random(1000 * hour + 7)
    of_ssh = []
    for fact in ssh:
        subject, name, value, is_reference = fact
        other = value
        if is_reference:
            continue
        if kind in ("fifth", "all"):
            if chance.random() < (.2 if kind == "fifth" else 1):
                if value in ("true", "false"):
                    other = other_state(value)
                else:
                    other = other_number(value, chance) if "." in value or name in POWER else str(int(value) + 1)
        elif name in POWER:
            if kind != "growing" or chance.random() < 1 - .8 ** (LAST - hour):
                other = other_number(value, chance)
        elif name in STATES and chance.random() < .005:
            other = other_state(value)
        elif name == "TapChanger.step" and chance.random() < .1:
            other = str(int(value) + chance.choice((-1, 1)))
        if other != value:
            of_ssh.append((fact, (subject, name, other, False)))
    nodes = [fact[0] for fact in tp if fact[1] == "TopologicalNode.BaseVoltage"]
    of_tp = []
    for fact in tp:
        if fact[1] == "Terminal.TopologicalNode" and chance.random() < .005:
            other = chance.choice(nodes)
            if other != fact[2]:
                of_tp.append((fact, (fact[0], fact[1], other, True)))
    return of_ssh, of_tp


def header(model, profile, hour, depends_on, supersedes=None):
    lines = ["<md:Model.created>2026-01-14T18:00:00Z</md:Model.created>", f"<md:Model.scenarioTime>2026-01-15T{hour:02}:30:00Z</md:Model.scenarioTime>",
             "<md:Model.modelingAuthoritySet>http://grid00.example/CGMES</md:Model.modelingAuthoritySet>",
             f"<md:Model.profile>http://iec.ch/TC57/ns/CIM/{PROFILES[profile]}/3.0</md:Model.profile>", "<md:Model.version>001</md:Model.version>"]
    lines += [f'<md:Model.DependentOn rdf:resource="urn:uuid:{depends_on}" />'] if depends_on else []
    lines += [f'<md:Model.Supersedes rdf:resource="urn:uuid:{supersedes}" />'] if supersedes else []
    return f' rdf:about="urn:uuid:{model}">\n' + "".join(f"    {line}\n" for line in lines)


def full(text, pairs, head):
    """A complete file: the text of the last hour with the changed values"""
    values = {fact[:2]: other[2] for fact, other in pairs}
    start, end = text.index("<md:FullModel"), text.index("</md:FullModel>")
    result = [text[:start], "<md:FullModel", head, "  "]
    if not values:
        return "".join(result) + text[end:]
    subject = None
    for line in text[end:].splitlines(True):
        if found := OBJECT.match(line):
            subject = found[1]
        elif (found := PROPERTY.match(line)) and (subject, found[1]) in values:
            other = values[subject, found[1]]
            line = re.sub(r">[^<]*<", f">{other}<", line, count=1) if found[3] is None else line.replace(found[3], other)
        result.append(line)
    return "".join(result)


def statements(facts_):
    return "".join(f'      <rdf:Description rdf:about="#_{subject}">\n        '
                   + (f'<cim:{name} rdf:resource="#_{value}" />' if is_reference else f"<cim:{name}>{value}</cim:{name}>")
                   + "\n      </rdf:Description>\n" for subject, name, value, is_reference in facts_)


def difference(pairs, head):
    return ('<?xml version="1.0" encoding="utf-8"?>\n<rdf:RDF xmlns:cim="http://iec.ch/TC57/CIM100#" xmlns:md="http://iec.ch/TC57/61970-552/ModelDescription/1#"'
            ' xmlns:dm="http://iec.ch/TC57/61970-552/DifferenceModel/1#" xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"'
            f' xmlns:eu="http://iec.ch/TC57/CIM100-European#">\n  <dm:DifferenceModel{head}'
            f'    <dm:reverseDifferences rdf:parseType="Statements">\n{statements(old for old, _ in pairs)}    </dm:reverseDifferences>\n'
            f'    <dm:forwardDifferences rdf:parseType="Statements">\n{statements(new for _, new in pairs)}    </dm:forwardDifferences>\n'
            '  </dm:DifferenceModel>\n</rdf:RDF>\n')


def first_grid(source, kind):
    """All files of one grid: the name and the text"""
    last = {profile: (source / f"RealGrid_{profile}.xml").read_text(encoding="utf-8") for profile in PROFILES}
    eq = identifier("EQ")
    yield "EQ.xml", full(last["EQ"], [], header(eq, "EQ", 0, None))
    ssh, tp = list(facts(last["SSH"])), list(facts(last["TP"]))
    for hour in range(LAST, -1, -1):
        depends_on = eq
        for profile, pairs in zip(("SSH", "TP"), changes(kind, hour, ssh, tp) if hour < LAST else ([], [])):
            model = identifier(f"{profile} {hour}")
            is_complete = kind == "full" or hour == LAST
            head = header(model, profile, hour, depends_on, None if is_complete else identifier(f"{profile} {LAST}"))
            yield f"{profile}_{hour:02}.xml", full(last[profile], pairs, head) if is_complete else difference(pairs, head)
            depends_on = model


def write(path, files):
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED, compresslevel=4) as target:
        for name, text in files:
            target.writestr(name, text)
        return f"{path.name}: {sum(file.file_size for file in target.infolist()) / 1e6:.0f} MB of CIMXML"


def large_eq(text):
    """Ten grids in one file. The ZIP contains only this file"""
    start, end = text.index("</md:FullModel>") + len("</md:FullModel>"), text.rindex("</rdf:RDF>")
    return text[:start] + "".join(copy(text[start:end], number) for number in range(10)) + text[end:]


def write_copy(task):
    first, target, number = task
    with zipfile.ZipFile(first) as source:
        return write(target / f"grid{number:02}.zip", ((name, copy(source.read(name).decode(), number)) for name in source.namelist()))


def main(source, target, kind, grids="35"):
    target = Path(target)
    target.mkdir(parents=True, exist_ok=True)
    if kind == "eq10":
        print(write(target / "eq10.zip", [("EQ.xml", large_eq(next(first_grid(Path(source), kind))[1]))]))
        return
    first = target / "grid00.zip"
    print(write(first, first_grid(Path(source), kind)), flush=True)
    with Pool(6) as pool:
        for line in pool.imap(write_copy, [(first, target, number) for number in range(1, int(grids))]):
            print(line, flush=True)


if __name__ == "__main__":
    if len(sys.argv) < 4:
        sys.exit(__doc__)
    main(*sys.argv[1:])

#!/usr/bin/env python3
"""Documentation tool for people, agents and CI. Python standard library only.

  setup         download OpenFastTrace and Structurizr (pinned, with checksum)
  check         run all checks (use this before each commit)
  ste [FILE..]  check Simplified Technical English and glossary terms
  refs          check IDs, links, approval status, ADR index and file sizes
  trace         check that each approved item has design, code and tests
  c4            validate the C4 model and write docs/generated/diagrams.md
  workarounds   compare the workarounds for errors of Jena with their table and their tests
  show ID       print one item and each place that refers to it
  hook          Claude Code hook: check the file that Claude changed
"""
import hashlib
import json
import re
import shutil
import subprocess
import sys
import tempfile
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CACHE = ROOT / "tools" / ".cache"
DOCS = ROOT / "docs"
MODEL = DOCS / "architecture" / "workspace.dsl"
DIAGRAMS = DOCS / "generated" / "diagrams.md"
STE_LINT = ROOT.parent / ".claude/skills/asd-ste100/scripts/ste-lint.py"
MAX_AGENTS_LINES = 200

# Change these lists when the project uses other folders.
SPEC_DIRS = ["docs/requirements", "docs/design"]
CODE_DIRS = ["src", "tests"]

TOOLS = {
    "openfasttrace.jar": (
        "https://repo1.maven.org/maven2/org/itsallcode/openfasttrace/openfasttrace/"
        "4.12.1/openfasttrace-4.12.1.jar",
        "c2fada67389e8af202d60c78bf007c8134d3b96a735705d05f52b56993eec529"),
    "structurizr.war": (
        "https://download.structurizr.com/structurizr-2026.10.26.war",
        "495443517dc2186087c32c2eb6d762a9a265c8deabe509b072d49bea8d3049a4"),
}

ITEM_ID = r"[a-z]+~[A-Za-z][\w.-]*~\d+"
DEFINITION = re.compile(rf"^`({ITEM_ID})`\s*$", re.M)
MENTION = re.compile(rf"(?<![\w~])({ITEM_ID})(?![\w~])")
CODE_TAG = re.compile(rf"\[\s*[a-z]+[^\]\s]*\s*->\s*({ITEM_ID})[^\]]*\]")
LINK = re.compile(r"\[[^\]]*\]\(([^)\s]+)\)")
WORKAROUND = re.compile(r"JENA-WORKAROUND(?:[ \t]+([a-z][a-z-]*)[ \t\r]*$)?", re.M)
CONTRACTION = re.compile(r"\b\w+(?:n't|'re|'ve|'ll)\b|\b(?:it|that|there)'s\b", re.I)


def rel(path):
    return path.relative_to(ROOT).as_posix()


def read(path):
    return path.read_text(encoding="utf-8")


def line_of(text, pos):
    return text.count("\n", 0, pos) + 1


def blank_code(text):
    """Replace code with spaces. Line numbers do not change."""
    def blank(match):
        return re.sub(r"[^\n]", " ", match.group())
    text = re.sub(r"\A---\n.*?\n---\n", blank, text, flags=re.S)
    text = re.sub(r"^```.*?^```[^\n]*$", blank, text, flags=re.S | re.M)
    return re.sub(r"`[^`\n]*`", blank, text)


def prose_files():
    """The Markdown files that must obey the language rules."""
    files = [ROOT / "AGENTS.md", ROOT / "README.md", *(ROOT / ".claude/rules").glob("*.md")]
    files += [p for p in (ROOT / ".claude/skills").glob("*/SKILL.md")
              if p.parent.name != "asd-ste100"]
    files += [p for p in DOCS.rglob("*.md") if DIAGRAMS.parent not in p.parents]
    return sorted(p for p in files if p.exists())


def code_files():
    for folder in CODE_DIRS:
        for path in sorted((ROOT / folder).rglob("*")):
            if path.is_file() and not {"__pycache__", "node_modules"} & set(path.parts):
                try:
                    yield path, read(path)
                except UnicodeDecodeError:
                    pass


def forbidden_terms():
    """Read the 'Do not use' column of the tables in the glossary."""
    terms = {}
    for line in read(DOCS / "glossary.md").splitlines():
        cells = [c.strip() for c in line.strip().strip("|").split("|")]
        if len(cells) != 3 or cells[2] in ("Do not use", "") or set(cells[2]) <= set("-: "):
            continue
        for term in cells[2].split(","):
            terms[term.strip().strip("`").lower()] = cells[0]
    return terms


def check_ste(files=None):
    # The glossary lists incorrect words on purpose.
    files = [p for p in files or prose_files() if p.name != "glossary.md"]
    if not files:
        return []
    errors = []
    run = subprocess.run(
        [sys.executable, "-X", "utf8", str(STE_LINT), "--json", *map(str, files)],
        capture_output=True, text=True, encoding="utf-8")
    try:
        found = json.loads(run.stdout)["violations"]
    except (ValueError, KeyError):
        return [f"ste: the linter failed: {run.stderr.strip()}"]
    for v in found:
        if v["level"] == "advisory-free":
            errors.append(f"{rel(Path(v['file']))}:{v['line']}: {v['message']} ({v['match']})")
    terms = forbidden_terms()
    pattern = re.compile(
        r"(?<![\w-])(" + "|".join(sorted(map(re.escape, terms), key=len, reverse=True))
        + r")(?![\w-])", re.I) if terms else None
    for path in files:
        text = blank_code(read(path))
        for m in pattern.finditer(text) if pattern else ():
            errors.append(f"{rel(path)}:{line_of(text, m.start())}: "
                          f"use '{terms[m.group().lower()]}', not '{m.group()}'")
        for m in CONTRACTION.finditer(text):
            errors.append(f"{rel(path)}:{line_of(text, m.start())}: "
                          f"do not use the contraction '{m.group()}'")
    return errors


def items():
    """Return {id: (path, line, status, text)} for all specification items."""
    found, errors = {}, []
    for folder in SPEC_DIRS:
        for path in sorted((ROOT / folder).rglob("*.md")):
            text = read(path)
            marks = list(DEFINITION.finditer(text))
            for i, m in enumerate(marks):
                end = marks[i + 1].start() if i + 1 < len(marks) else len(text)
                body = text[m.start():end]
                if i + 1 < len(marks):  # remove the heading of the next item
                    body = re.sub(r"\n#+ [^\n]*\s*\Z", "\n", body)
                status = re.search(r"^Status:\s*(\w+)", body, re.M)
                if m[1] in found:
                    errors.append(f"{rel(path)}:{line_of(text, m.start())}: duplicate ID {m[1]}")
                found[m[1]] = (path, line_of(text, m.start()),
                               status[1] if status else "none", body.strip())
    return found, errors


def check_refs():
    found, errors = items()
    for item, (path, line, status, _) in found.items():
        if status not in ("draft", "proposed", "approved"):
            errors.append(f"{rel(path)}:{line}: {item} must have 'Status: proposed' or 'Status: approved'")
    for path in prose_files():
        text = read(path)
        plain = re.sub(r"^```.*?^```", lambda m: re.sub(r"[^\n]", " ", m.group()),
                       text, flags=re.S | re.M)
        if DOCS in path.parents:
            for m in MENTION.finditer(plain):
                if m[1] not in found:
                    errors.append(f"{rel(path)}:{line_of(plain, m.start())}: unknown ID {m[1]}")
        for m in LINK.finditer(blank_code(text)):
            target = m[1].split("#")[0]
            if target and "://" not in target and not target.startswith("mailto:") \
                    and not (path.parent / target).exists():
                errors.append(f"{rel(path)}:{line_of(text, m.start())}: broken link {m[1]}")
    for path, text in code_files():
        for m in CODE_TAG.finditer(text):
            if m[1] in found and found[m[1]][2] != "approved":
                errors.append(f"{rel(path)}:{line_of(text, m.start())}: "
                              f"{m[1]} is not approved. Do not implement it.")
    index = read(DOCS / "arc42/09-decisions.md")
    for path in sorted((DOCS / "adr").glob("[0-9]*.md")):
        row = next((r for r in index.splitlines() if f"/{path.name})" in r), None)
        status = re.search(r"^## Status\s+(\w+)", read(path), re.M)
        if row is None:
            errors.append(f"docs/arc42/09-decisions.md: no row for {path.name}")
        elif not status or f"| {status[1]} |" not in row:
            errors.append(f"docs/arc42/09-decisions.md: the status of {path.name} is not the same")
    size = len(read(ROOT / "AGENTS.md").splitlines())
    if size > MAX_AGENTS_LINES:
        errors.append(f"AGENTS.md: {size} lines. The maximum is {MAX_AGENTS_LINES}.")
    return errors


def check_workarounds():
    """Each workaround for an error of Jena needs a comment in the code, a row in the table and a test that shows the error."""
    table = DOCS / "jena-workarounds.md"
    rows = re.findall(r"^\| `([\w-]+)` \|", read(table), re.M) if table.exists() else []
    marked, tested, errors = {}, "", []
    for path, text in code_files():
        if ROOT / "src" in path.parents:
            for m in WORKAROUND.finditer(text):
                place = f"{rel(path)}:{line_of(text, m.start())}"
                if m[1]:
                    marked.setdefault(m[1], place)
                else:
                    errors.append(f"{place}: write only the name of the workaround after 'JENA-WORKAROUND', for example 'JENA-WORKAROUND filter-join'")
        elif path.name == "JenaErrorsTest.java":
            tested += text
    errors += [f"{place}: the workaround {name} is not in the table of {rel(table)}" for name, place in marked.items() if name not in rows]
    for name in rows:
        if name not in marked:
            errors.append(f"{rel(table)}: no code has the comment 'JENA-WORKAROUND {name}'")
        if not re.search(rf"(?<![\w-]){name}(?![\w-])", tested):
            errors.append(f"{rel(table)}: no JenaErrorsTest contains {name}")
    return errors


def java(tool, *args):
    jar = CACHE / tool
    if not jar.exists():
        sys.exit(f"{tool} is missing. Run: python tools/docs.py setup")
    if not shutil.which("java"):
        sys.exit("Java is missing. Install Java 21 or later.")
    run = subprocess.run(["java", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8", "-jar", str(jar), *args], cwd=ROOT,
                         capture_output=True, text=True, encoding="utf-8", errors="replace")
    output = re.sub(r"\x1b\[[\d;]*m", "", run.stdout + run.stderr)
    lines = [s for s in output.splitlines() if not s.startswith("Picked up ")]
    return run.returncode, "\n".join(lines).strip()


def check_trace():
    folders = [d for d in SPEC_DIRS + CODE_DIRS if (ROOT / d).exists()]
    with tempfile.TemporaryDirectory() as tmp:
        # OpenFastTrace does not read Julia files. Python has the same comments, thus a copy with a different name is sufficient.
        for number, path in enumerate(path for d in CODE_DIRS for path in (ROOT / d).rglob("*.jl") if "node_modules" not in path.parts):
            shutil.copy(path, Path(tmp) / f"{number}.py")
        code, output = java("openfasttrace.jar", "trace", "-w", "approved", "-v", "failure_details", *folders, tmp)
    return ["trace:\n" + output] if code else []


def render_diagrams():
    code, output = java("structurizr.war", "validate", "-workspace", str(MODEL))
    if code:
        return None, ["c4: " + output[-1500:]]
    with tempfile.TemporaryDirectory() as tmp:
        code, output = java("structurizr.war", "export", "-workspace", str(MODEL),
                   "-format", "mermaid", "-output", tmp)
        parts = ["# Diagrams\n\nGenerated from `docs/architecture/workspace.dsl`. "
                 "Do not edit this file.\nTo update it, run `python tools/docs.py c4`.\n"]
        for path in sorted(Path(tmp).rglob("*.mmd")):
            name = path.stem.removeprefix("structurizr-")
            body = "\n".join(s.rstrip() for s in read(path).splitlines()).strip()
            parts.append(f"## {name}\n\n```mermaid\n{body}\n```\n")
    if code or len(parts) == 1:
        return None, ["c4: the export failed: " + output[-1500:]]
    return "\n".join(parts), []


def check_c4():
    text, errors = render_diagrams()
    if not errors and (not DIAGRAMS.exists() or read(DIAGRAMS) != text):
        errors = ["c4: diagrams.md is out of date. Run: python tools/docs.py c4"]
    return errors


def write_c4():
    text, errors = render_diagrams()
    if not errors:
        DIAGRAMS.parent.mkdir(exist_ok=True)
        DIAGRAMS.write_text(text, encoding="utf-8", newline="\n")
    return errors


def setup():
    CACHE.mkdir(exist_ok=True)
    for name, (url, digest) in TOOLS.items():
        target = CACHE / name
        if target.exists() and hashlib.sha256(target.read_bytes()).hexdigest() == digest:
            print(f"{name}: ready")
            continue
        print(f"{name}: download from {url}")
        part = target.with_suffix(".part")
        with urllib.request.urlopen(url) as src, open(part, "wb") as dst:
            shutil.copyfileobj(src, dst)
        if hashlib.sha256(part.read_bytes()).hexdigest() != digest:
            part.unlink()
            return [f"{name}: the checksum is wrong. The file was deleted."]
        part.replace(target)
    return []


def show(item):
    found, _ = items()
    if item not in found:
        near = [i for i in found if item.lower() in i.lower()]
        return [f"unknown ID {item}. Similar: {', '.join(near) or 'none'}"]
    path, line, _, body = found[item]
    print(f"{rel(path)}:{line}\n{body}\n\nReferences:")
    texts = [(p, read(p)) for p in prose_files()] + list(code_files())
    for p, text in texts:
        for number, content in enumerate(text.splitlines(), 1):
            if item in MENTION.findall(content) and (p, number) != (path, line):
                print(f"{rel(p)}:{number}: {content.strip()}")
    return []


def hook():
    """Exit code 2 sends the errors to Claude."""
    data = json.load(sys.stdin)
    name = (data.get("tool_input") or {}).get("file_path")
    if not name:
        return 0
    path = (Path(data.get("cwd") or ROOT) / name).resolve()
    if path not in [p.resolve() for p in prose_files()]:
        return 0
    errors = check_ste([ROOT / path.relative_to(ROOT)])
    if errors:
        print("Correct these language errors:\n" + "\n".join(errors), file=sys.stderr)
        return 2
    return 0


def main(argv):
    for stream in (sys.stdout, sys.stderr):
        stream.reconfigure(encoding="utf-8", errors="replace")
    command, args = (argv or ["help"])[0], argv[1:]
    if command == "hook":
        return hook()
    checks = {"ste": check_ste, "refs": check_refs, "trace": check_trace, "c4": check_c4,
              "workarounds": check_workarounds}
    if command == "check":
        errors = []
        for name, function in checks.items():
            result = function()
            print(f"{name}: {'failed' if result else 'passed'}")
            errors += result
    elif command == "setup":
        errors = setup()
    elif command == "show" and args:
        errors = show(args[0])
    elif command == "ste":
        errors = check_ste([Path(a).resolve() for a in args])
    elif command == "c4":
        errors = write_c4()
    elif command in checks:
        errors = checks[command]()
    else:
        print(__doc__)
        return 0 if command == "help" else 2
    print("\n".join(errors) if errors else "OK" if command != "show" else "")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

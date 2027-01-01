#!/usr/bin/env python3
"""Check the documents. Python standard library only.

  check         check the language and the links of all documents (use this before each commit)
  ste [FILE..]  check only the language: Simplified Technical English
  hook          Claude Code hook: check the file that Claude changed

The pages of the book have their own rules and tests. The folder backup is not a part of this check, except its README.md.
"""
import json
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
STE_LINT = ROOT / ".claude/skills/asd-ste100/scripts/ste-lint.py"
MAX_AGENTS_LINES = 80
LINK = re.compile(r"\[[^\]]*\]\(([^)\s]+)\)")
CONTRACTION = re.compile(r"\b\w+(?:n't|'re|'ve|'ll)\b|\b(?:it|that|there)'s\b", re.I)


def rel(path):
    return path.relative_to(ROOT).as_posix()


def line_of(text, pos):
    return text.count("\n", 0, pos) + 1


def blank_code(text):
    """Replace code with spaces. Line numbers do not change."""
    def blank(match):
        return re.sub(r"[^\n]", " ", match.group())
    text = re.sub(r"\A---\n.*?\n---\n", blank, text, flags=re.S)
    text = re.sub(r"^```.*?^```[^\n]*$", blank, text, flags=re.S | re.M)
    return re.sub(r"`[^`\n]*`", blank, text)


def documents():
    files = [ROOT / name for name in ("AGENTS.md", "README.md", "backup/README.md", "lib/README.md")]
    files += (ROOT / "docs").rglob("*.md")
    files += (path for path in (ROOT / "components").rglob("*.md") if not {"node_modules", "target"} & set(path.parts))
    files += (path for path in (ROOT / ".claude/skills").glob("*/SKILL.md") if path.parent.name != "asd-ste100")
    return sorted(path for path in files if path.exists())


def check_ste(files=None):
    files = files or documents()
    run = subprocess.run([sys.executable, "-X", "utf8", str(STE_LINT), "--json", *map(str, files)], capture_output=True, text=True, encoding="utf-8")
    try:
        found = json.loads(run.stdout)["violations"]
    except (ValueError, KeyError):
        return [f"The language check failed: {run.stderr.strip()}"]
    errors = [f"{rel(Path(v['file']))}:{v['line']}: {v['message']} ({v['match']})" for v in found if v["level"] == "advisory-free"]
    for path in files:
        text = blank_code(path.read_text(encoding="utf-8"))
        errors += [f"{rel(path)}:{line_of(text, m.start())}: do not use the contraction '{m.group()}'" for m in CONTRACTION.finditer(text)]
    return errors


def anchors(path):
    """The anchors of the headings, as GitHub makes them"""
    text = re.sub(r"^```.*?^```[^\n]*$", "", path.read_text(encoding="utf-8"), flags=re.S | re.M)
    found, count = set(), {}
    for title in re.findall(r"^#{1,6} +(.+?) *#*$", text, re.M):
        title = re.sub(r"\[([^\]]*)\]\([^)]*\)", r"\1", title)
        name = re.sub(r"[^\w\- ]", "", title.lower()).replace(" ", "-")
        number = count.get(name, 0)
        count[name] = number + 1
        found.add(f"{name}-{number}" if number else name)
    return found


def check_links():
    errors = []
    for path in documents():
        text = blank_code(path.read_text(encoding="utf-8"))
        for m in LINK.finditer(text):
            name, _, anchor = m[1].partition("#")
            if "://" in name or name.startswith("mailto:"):
                continue
            target = path.parent / name if name else path
            if not target.exists() or (anchor and target.suffix == ".md" and anchor not in anchors(target)):
                errors.append(f"{rel(path)}:{line_of(text, m.start())}: broken link {m[1]}")
    size = len((ROOT / "AGENTS.md").read_text(encoding="utf-8").splitlines())
    if size > MAX_AGENTS_LINES:
        errors.append(f"AGENTS.md: {size} lines. The maximum is {MAX_AGENTS_LINES}.")
    return errors


def hook():
    """Exit code 2 sends the errors to Claude."""
    data = json.load(sys.stdin)
    name = (data.get("tool_input") or {}).get("file_path")
    path = (Path(data.get("cwd") or ROOT) / name).resolve() if name else None
    if path not in documents():
        return 0
    errors = check_ste([path])
    if errors:
        print("Correct these language errors:\n" + "\n".join(errors), file=sys.stderr)
    return 2 if errors else 0


def main(argv):
    for stream in (sys.stdout, sys.stderr):
        stream.reconfigure(encoding="utf-8", errors="replace")
    command, arguments = (argv or ["help"])[0], argv[1:]
    if command == "hook":
        return hook()
    if command == "check":
        errors = check_ste() + check_links()
    elif command == "ste":
        errors = check_ste([Path(name).resolve() for name in arguments])
    else:
        print(__doc__)
        return 0 if command == "help" else 2
    print("\n".join(errors) or "OK")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

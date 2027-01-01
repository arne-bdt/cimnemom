#!/usr/bin/env python3
"""Prove that each component is optional. Python standard library only.

  python tools/isolation.py [--share=1/4] [OPTION..]   the other options go to Maven, for example: -o

With a share, it does only some of the builds. Thus computers can do them at the same time, and nobody must write the names of the components.

1. Nothing outside of a component contains its address, its user, its package or the name of its jobs.
2. The repository builds and passes its tests without a component, with each single component, and with all of them.

Each build uses a copy of the files that Git knows, in a temporary folder. The book has its own workflow.
"""
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
NOT_CHECKED = ("backup/", "book/", ".claude/")


def tracked(root):
    """All files that Git knows or that are new, without the first system"""
    out = subprocess.run(["git", "ls-files", "-z", "--cached", "--others", "--exclude-standard"], cwd=root, capture_output=True, check=True).stdout
    return sorted({name for name in out.decode().split("\0") if name and not name.startswith("backup/") and (root / name).is_file()})


def components(files):
    return sorted({name.split("/")[1] for name in files if re.match(r"components/[^/]+/", name)})


def traces(component, name, text):
    """The places where a file outside of a component depends on this component"""
    word = re.escape(component) + r"(?![\w-])"
    if name == "pom.xml":
        text = text.replace(f"<module>components/{component}</module>", "")
    forms = (rf"components/{word}", rf"component:{word}", rf"cimnemom[./]{word}", rf"[\"']{word}/[\w-]+[\"']")
    return [f"{name}:{text.count(chr(10), 0, found.start()) + 1}: {found.group()}" for form in forms for found in re.finditer(form, text)]


def check_traces(root, files):
    found = []
    for name in files:
        if name.startswith(NOT_CHECKED):
            continue
        try:
            text = (root / name).read_text(encoding="utf-8")
        except UnicodeDecodeError:
            continue  # A picture or a library
        for component in components(files):
            if not name.startswith(f"components/{component}/"):
                found += traces(component, name, text)
    return found


def copy(root, files, target, kept):
    """Copy the repository with only these components."""
    absent = set(components(files)) - set(kept)
    for name in files:
        if name.startswith("components/") and name.split("/")[1] in absent:
            continue
        (target / name).parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(root / name, target / name)
    pom = target / "pom.xml"
    text = pom.read_text(encoding="utf-8")
    for component in absent:
        text = re.sub(rf"\n\s*<module>components/{re.escape(component)}</module>", "", text)
    pom.write_text(text, encoding="utf-8")
    # Some documents have a link to the first system. Only the check of the links needs it.
    (target / "backup").symlink_to(root / "backup", target_is_directory=True)


def selections(names):
    """Without a component, with each single one, and with all of them"""
    found = [[], *([name] for name in names), list(names)]
    return [kept for i, kept in enumerate(found) if kept not in found[:i]]


def share(all_builds, text):
    """The builds of one computer. "2/4" is the second one of four."""
    number, count = map(int, text.split("/"))
    if not 1 <= number <= count:
        raise ValueError(f"There is no share {text}")
    return all_builds[number - 1::count]


def main(arguments):
    shares = [text.removeprefix("--share=") for text in arguments if text.startswith("--share=")]
    options = [text for text in arguments if not text.startswith("--share=")]
    files = tracked(ROOT)
    found = check_traces(ROOT, files)
    if found:
        print("The core or a different component knows a component:\n" + "\n".join(found))
        return 1
    for kept in share(selections(components(files)), shares[-1] if shares else "1/1"):
        print(f"== With {', '.join(kept) or 'no component'}", flush=True)
        with tempfile.TemporaryDirectory(prefix="isolation-") as folder:
            copy(ROOT, files, Path(folder), kept)
            for command in ([sys.executable, "tools/docs.py", "check"], ["mvn", "-B", "-q", *options, "package", "-pl", "!book/jena"]):
                if subprocess.run(command, cwd=folder, stdin=subprocess.DEVNULL).returncode:
                    print(f"{' '.join(command)} failed")
                    return 1
    print("OK")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

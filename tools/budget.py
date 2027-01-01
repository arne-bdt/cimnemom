#!/usr/bin/env python3
"""Stop the build if the system becomes too large. Python standard library only.

  python tools/budget.py

tools/budget.json contains the maximum values. Only the project owner increases one, in its own commit with the reason.
Each value counts the matches of a regular expression in all its files, or in each single file ("each").
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
NOT_OURS = {"node_modules", "target", "dist"}


def measure(root, budget):
    """Yield the name, the present value and the maximum value of each line of the budget."""
    for name, rule in budget.items():
        files = sorted(path for path in root.glob(rule["files"]) if path.is_file() and not NOT_OURS & set(path.relative_to(root).parts))
        values = [(path, len(re.findall(rule["count"], path.read_text(encoding="utf-8"), re.M | re.I))) for path in files]
        if rule.get("each"):
            yield from ((f"{name}, {path.relative_to(root).as_posix()}", value, rule["most"]) for path, value in values)
        else:
            yield name, sum(value for _, value in values), rule["most"]


def main():
    budget = json.loads((ROOT / "tools/budget.json").read_text(encoding="utf-8"))
    too_large = False
    for name, value, most in measure(ROOT, budget):
        too_large |= value > most
        print(f"{value:7} of {most:6}  {name}{'   TOO LARGE' if value > most else ''}")
    return 1 if too_large else 0


if __name__ == "__main__":
    sys.exit(main())

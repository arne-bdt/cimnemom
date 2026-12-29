"""Each setting of a service must be on the page for the administrator."""
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
RECORD = re.compile(r'@ConfigurationProperties\("([\w.-]+)"\)(.*?)\) (?:implements [\w, ]+ )?\{', re.S)
NESTED = re.compile(r"record (\w+)\((.*?)\) (?:implements [\w, ]+ )?\{", re.S)


def kebab(name):
    return re.sub("([A-Z])", r"-\1", name).lower()


def components(text):
    """The types and names of the components of a record."""
    text = re.sub(r"@\w+(\([^)]*\))?\s*", "", text)
    return re.findall(r"([\w.]+(?:<[^>]*>)?)\s+(\w+)\s*(?:,|$)", text)


# [utest->dsn~settings~2]
class ServerSettings(unittest.TestCase):

    def test_page_contains_each_setting(self):
        sources = {path: path.read_text(encoding="utf-8") for path in ROOT.glob("src/*/java/**/*.java")}
        nested = {f"{path.stem}.{m[1]}": m[2] for path, text in sources.items() for m in NESTED.finditer(text)}
        nested |= {name.split(".")[1]: value for name, value in list(nested.items())}
        names = set()

        def add(prefix, text):
            for kind, name in components(text):
                if kind in nested:
                    add(f"{prefix}.{kebab(name)}", nested[kind])
                else:
                    names.add(f"{prefix}.{kebab(name)}" + (".NAME" if kind.startswith("Map<") else ""))
        for text in sources.values():
            for match in RECORD.finditer(text):
                add(match[1], match[2].split("(", 1)[1])
        names |= {"sparlectra." + name for name in re.findall(r'(?:number|setting)\("([\w-]+)"', (ROOT / "src/sparlectra/src/CimnemomSparlectra.jl").read_text(encoding="utf-8"))}
        # The build of the program writes this value.
        names.remove("powsybl.version")
        self.assertGreater(len(names), 50)
        rows = {match[1] for match in re.finditer(r"^\| `([^`]+)` \|", (ROOT / "docs/server-settings.md").read_text(encoding="utf-8"), re.M)}
        missing = {name for name in names if name not in rows and re.sub(r"^\w+\.database\.", "*.database.", name) not in rows}
        self.assertEqual(set(), missing)


if __name__ == "__main__":
    unittest.main()

"""Do each command of the tutorial for modules, in the same sequence as a reader. It deletes the files of the reader at its end.

  docker compose up --build --detach --wait
  python3 tests/containers/module-tutorial.py

The system must have no login, no dataset "grid" and no dataset "tomorrow". The test ends with the usual containers.
"""
# [utest->dsn~example-modules~1]
import json
import os
import re
import subprocess
import time

from modules import ROOT, URL, call, make_dataset, svedala

TUTORIAL = (ROOT / "docs/module-tutorial.md").read_text(encoding="utf-8")
BLOCK = re.compile(r"^```(\w+)\n(.*?)^```$", re.M | re.S)
COMPOSE = os.environ.get("COMPOSE_FILE", "compose.yaml")


def shell(text):
    """Do the commands of one or more blocks in one shell, as a reader does it in one window."""
    text = text.replace("http://localhost:8080", URL).replace("docker compose -f compose.yaml", "docker compose " + " ".join(f"-f {name}" for name in COMPOSE.split(":")))
    result = subprocess.run(["bash", "-ec", text], cwd=ROOT, env={**os.environ, "NMM_URL": URL}, capture_output=True, text=True, stdin=subprocess.DEVNULL, timeout=600)
    assert result.returncode == 0, f"{text}\n{result.stdout}\n{result.stderr}"
    return result.stdout


def main():
    blocks = BLOCK.findall(TUTORIAL)
    commands = [text for kind, text in blocks if kind == "sh"]
    question, compose = [next(text for kind, text in blocks if kind == name) for name in ("python", "yaml")]
    expected, definition = [json.loads(text) for kind, text in blocks if kind == "json"]
    assert len(commands) == 8, "The tutorial has other commands now. Examine the sequence in this test."
    names = ["loads.py", "compose.loads.yaml", "loads.json"]
    files = [ROOT / name for name in names]
    assert not any(file.exists() for file in files), "The files of the tutorial exist."
    # The end of the test deletes these datasets. Thus nobody can have them before.
    existing = json.load(call("GET", "/datasets"))
    assert not {"grid", "tomorrow"} & set(existing), "The datasets of the tutorial exist."
    try:
        make_dataset("grid", svedala())
        output = shell("\n".join(commands[:5]))
        assert expected["answer"] in output and expected["text"] in output and '"functions": ["CHECK"]' in output, output
        shell(commands[5])
        module = files[0].read_text(encoding="utf-8")
        start, end = module.index("DESCRIPTION = "), module.index("# The other lines are the same for each module")
        files[0].write_text(module[:start] + question + "\n\n" + module[end:], encoding="utf-8")
        files[1].write_text(compose, encoding="utf-8")
        files[2].write_text(json.dumps(definition), encoding="utf-8")
        shell(commands[6])
        output, run = shell(commands[7]).strip(), {}
        # Each of the two requests writes one JSON object. The second one is the run.
        while output:
            run, end = json.JSONDecoder().raw_decode(output)
            output = output[end:].strip()
        for _ in range(300):
            run = json.load(call("GET", f"/runs/{run['id']}"))
            if run["status"] not in ("QUEUED", "RUNNING"):
                break
            time.sleep(1)
        text = json.dumps(run, indent=1)
        assert run["status"] == "DONE", text
        negative = run["steps"][0]["result"]["answer"] == "negative"
        assert run["steps"][1]["status"] == ("SKIPPED" if negative else "DONE"), text
        assert run.get("reason") == ("Sign of the loads: Some loads are negative." if negative else None), text
        print(f"The commands of the tutorial operate correctly. The answer was: {run['steps'][0]['statusName']}. {run['steps'][0]['result']['text']}")
    finally:
        subprocess.run(["docker", "compose", "up", "--detach", "--wait", "--remove-orphans"], cwd=ROOT, check=True, capture_output=True, stdin=subprocess.DEVNULL)
        for file in files:
            file.unlink(missing_ok=True)
        for dataset in ("tomorrow", "grid"):
            subprocess.run(["curl", "-s", "-o", "/dev/null", "-X", "DELETE", f"{URL}/datasets/{dataset}"], check=False)


if __name__ == "__main__":
    main()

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
import zipfile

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


def wait(run):
    """The end of a run, which must be successful."""
    for _ in range(300):
        run = json.load(call("GET", f"/runs/{run['id']}"))
        if run["status"] not in ("QUEUED", "RUNNING"):
            break
        time.sleep(1)
    text = json.dumps(run, indent=1)
    assert run["status"] == "DONE", text
    return run, text


def change_steps(file, commands, after):
    """Exchange and delete a step of the supplied workflow."""
    shell(commands[0])
    definition = json.loads(file.read_text(encoding="utf-8"))
    steps = {step["id"]: step for step in definition["steps"]}
    steps.pop("rules")
    steps["cgmes"] |= after
    assert steps["powerflow"]["task"] == "powsybl/POWER_FLOW"
    file.write_text(json.dumps(definition | {"steps": list(steps.values())}), encoding="utf-8")
    shell(commands[1])
    study = {"name": "reduced", "start": "2022-06-16T00:00:00Z", "end": "2022-06-18T00:00:00Z", "operating": {"study": "tomorrow"},
             "workflow": "basic-study", "inputs": {"authority": "http://svedala.sd/CGMES"}}
    run, text = wait(json.load(call("POST", "/grid/studies", json.dumps(study).encode(), "application/json")))
    assert [step["id"] for step in run["steps"]] == ["copy", "cgmes", "solution", "powerflow"] and not run.get("reason"), text
    print("The workflow without a validation operates correctly.")


def main():
    blocks = BLOCK.findall(TUTORIAL)
    commands = [text for kind, text in blocks if kind == "sh"]
    question, compose = [next(text for kind, text in blocks if kind == name) for name in ("python", "yaml")]
    expected, definition, after = [json.loads(text if text.startswith("{") else "{" + text + "}") for kind, text in blocks if kind == "json"]
    assert len(commands) == 11, "The tutorial has other commands now. Examine the sequence in this test."
    names = ["loads.py", "compose.loads.yaml", "loads.json", "basic-study.json", "models.zip"]
    files = [ROOT / name for name in names]
    assert not any(file.exists() for file in files), "The files of the tutorial exist."
    # The end of the test deletes these datasets. Thus nobody can have them before.
    existing = json.load(call("GET", "/datasets"))
    assert not {"grid", "tomorrow", "reduced"} & set(existing), "The datasets of the tutorial exist."
    try:
        contents = svedala()
        # SSH is the only operating data, and master data cannot contain it.
        make_dataset("grid", [(kind, content) for kind, content in contents if b"SteadyStateHypothesis" not in content[:5000]], "MASTER_DATA")
        # The common data has an archive of its own, and the master data already contains it.
        with zipfile.ZipFile(files[4], "w", zipfile.ZIP_DEFLATED) as archive:
            for number, (kind, content) in enumerate(contents):
                if kind == "grid":
                    archive.writestr(f"{number}.xml", content)
        output = shell("\n".join(commands[:5]))
        assert expected["answer"] in output and expected["text"] in output and '"functions": ["CHECK"]' in output, output
        shell(commands[5])
        module = files[0].read_text(encoding="utf-8")
        start, end = module.index("DESCRIPTION = "), module.index("# The other lines are the same for each module")
        files[0].write_text(module[:start] + question + "\n\n" + module[end:], encoding="utf-8")
        files[1].write_text(compose, encoding="utf-8")
        files[2].write_text(json.dumps(definition), encoding="utf-8")
        output = shell(commands[6])
        assert "loads have a negative active power." in output, output
        shell(commands[7])
        output, run = shell(commands[8]).strip(), {}
        # Each of the two requests writes one JSON object. The second one is the run.
        while output:
            run, end = json.JSONDecoder().raw_decode(output)
            output = output[end:].strip()
        run, text = wait(run)
        negative = run["steps"][0]["result"]["answer"] == "negative"
        assert run["steps"][1]["status"] == ("SKIPPED" if negative else "DONE"), text
        assert run.get("reason") == ("Sign of the loads: Some loads are negative." if negative else None), text
        print(f"The commands of the tutorial operate correctly. The answer was: {run['steps'][0]['statusName']}. {run['steps'][0]['result']['text']}")
        change_steps(files[3], commands[9:], after)
    finally:
        subprocess.run(["docker", "compose", "up", "--detach", "--wait", "--remove-orphans"], cwd=ROOT, check=True, capture_output=True, stdin=subprocess.DEVNULL)
        for file in files:
            file.unlink(missing_ok=True)
        for dataset in ("reduced", "tomorrow", "grid"):
            subprocess.run(["curl", "-s", "-o", "/dev/null", "-X", "DELETE", f"{URL}/datasets/{dataset}"], check=False)


if __name__ == "__main__":
    main()

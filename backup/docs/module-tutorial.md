# Tutorial: Your Own Module for a Workflow

A workflow can ask your own program a question about the data, and then select its next steps with the answer. The program needs only HTTP, JSON and SPARQL. In this tutorial, you make a module that finds loads with a negative active power, and you add it to a workflow. The test [`module-tutorial.py`](../tests/containers/module-tutorial.py) does all of these commands with the grids of the demo.

## Before you start

You need a system without a login, and this repository. The [README](first-system.md#start-cimnemom) tells how to start the system. It must contain a dataset `grid` with the master data: the schemas, the decisions about the profiles and a grid without loads. The [guide for clients](client-guide.md#first-steps) tells how to load them. The archive `models.zip` contains the files of your grid, also the loads and the generation (SSH). You also need Python 3 and `curl` on the same computer. The commands are for a Linux shell. On Windows, use WSL, for example.

Master data has no loads for an hour. Thus make a study, and import the files into it. Use your own period:

```sh
curl -fsS -H "Content-Type: application/json" -d '{"name":"tomorrow","start":"2022-06-16T00:00:00Z","end":"2022-06-18T00:00:00Z"}' http://localhost:8080/grid/studies
curl -fsS -H "Content-Type: application/zip" --data-binary @models.zip http://localhost:8080/tomorrow/cimxml
```

## Try a supplied module

The file [`src/checks/cgmes.py`](../src/checks/cgmes.py) is one of the two [supplied modules](design/supplied-workflows.md#modules-with-one-query). It tells which version of CGMES a study contains. Start it on your computer:

```sh
python3 src/checks/cgmes.py &
```

Each module describes itself:

```sh
curl -fsS --retry 5 --retry-connrefused http://localhost:8084/description
```

Now ask the question. The NMM service sends the same request during a workflow. It needs the identifier of a commit:

```sh
commit=$(curl -fsS http://localhost:8080/tomorrow/version/branches/main | python3 -c 'import json, sys; print(json.load(sys.stdin)["commit"])')
curl -fsS -d "{\"dataset\":\"tomorrow\",\"commit\":\"$commit\"}" http://localhost:8084/checks
```

The answer contains the member `answer` with a short name. The members `text` and `values` are for persons:

```json
{"answer": "cgmes-3.0", "text": "The study contains CGMES 3.0.", "values": [{"name": "Profiles of CGMES", "value": "5", "unit": null}]}
```

Stop the module:

```sh
kill %1
```

## Write your module

Copy the file:

```sh
cp src/checks/cgmes.py loads.py
```

Replace the lines from `DESCRIPTION` up to the comment "The other lines are the same for each module" with your own question:

```python
DESCRIPTION = {"title": "Sign of the loads", "version": "1", "functions": ["CHECK"], "parameters": []}

QUERY = """
PREFIX cim: <http://iec.ch/TC57/CIM100#>
SELECT DISTINCT ?load WHERE {
  GRAPH ?graph { ?load cim:EnergyConsumer.p ?p }
  FILTER (?p < 0)
}"""


def check(task):
    loads = query(task, QUERY)
    return {"answer": "negative" if loads else "positive", "text": f"{len(loads)} loads have a negative active power.", "values": []}
```

Try it before you add it to the system. Start it, and ask the question:

```sh
python3 loads.py &
commit=$(curl -fsS http://localhost:8080/tomorrow/version/branches/main | python3 -c 'import json, sys; print(json.load(sys.stdin)["commit"])')
curl -sS --retry 5 --retry-connrefused -d "{\"dataset\":\"tomorrow\",\"commit\":\"$commit\"}" http://localhost:8084/checks
kill %1
```

If your lines contain an error, the answer names it, and the window with the program shows the line. In a container, `docker compose logs loads` shows it.

This is the complete work. The function `query` sends the query with the SPARQL 1.1 Protocol. The query sees only the commit of the study, and with a login only the data that the workflow can read.

For a query about one scenario time, add the parameter `scenarioTime` to `query`. The request contains all times of the study in the member `scenarioTimes`. The file [`src/checks/solution.mjs`](../src/checks/solution.mjs) does this with JavaScript.

A step of a workflow can send parameters. Describe them in the list `parameters` of `DESCRIPTION`, for example `{"name": "limit", "title": "Lowest power (MW)", "type": "NUMBER", "initial": "0"}`. The step then has the member `"parameters": {"limit": -5}`. Your function reads the value with `task["parameters"].get("limit", "0")`. All values are texts. Before you write a value into a query, change it into a number with `float`.

## Add the module to the system

A module operates in a container next to the others. Your file needs no image of its own, because it can use the one of the supplied module. Write this file `compose.loads.yaml`:

```yaml
services:
  nmm:
    environment: {NMM_MODULES_LOADS: "http://loads:8084"}
  loads:
    extends: {file: compose.yaml, service: cgmes}
    volumes: ["./loads.py:/app/cgmes.py:ro"]
```

The name after `NMM_MODULES_` is the name of the module in a workflow. The environment variables in `compose.yaml` configure the address of the NMM service. Start the new configuration:

```sh
docker compose -f compose.yaml -f compose.loads.yaml up --detach --wait
```

## Use it in a workflow

This definition asks the question. If the answer is `positive`, the workflow calculates a power flow. If not, it ends with a remark. Write it into the file `loads.json`:

```json
{
  "format": 1, "name": "loads", "title": "Power flow for correct loads", "appliesTo": "STUDY",
  "triggers": [{"type": "MANUAL"}],
  "inputs": [{"name": "authority", "title": "Authority of the result", "type": "TEXT"}],
  "steps": [
    {"id": "sign", "title": "Sign of the loads", "task": "loads/CHECK",
     "answers": [
       {"name": "positive", "title": "All loads are positive"},
       {"name": "negative", "title": "Some loads are negative", "remark": true}
     ]},
    {"id": "flow", "title": "Power flow", "task": "powsybl/POWER_FLOW",
     "after": [{"step": "sign", "on": ["positive"]}],
     "resultAuthority": {"input": "authority"}}
  ]
}
```

Save it in the study, and start it. Write the authority of your grid into the input:

```sh
curl -fsS -X PUT -H "Content-Type: application/json" --data-binary @loads.json http://localhost:8080/tomorrow/workflows/loads
curl -fsS -H "Content-Type: application/json" -d '{"workflow":"loads","inputs":{"authority":"http://svedala.sd/CGMES"}}' http://localhost:8080/tomorrow/runs
```

The page "Workflows" of the web interface does the same. There, "New workflow" makes the definition with a form and a diagram. Add a check, select your module, and enter the two short names of its answers. They must be exactly the names that the module gives, because a run fails after a different one. The page of the run shows the title of the answer, and why it did not need a step.

## Exchange or delete a step

A workflow is only a list of steps. Thus you can change the [supplied workflow](design/supplied-workflows.md#basic-study) without a program. In the web interface, open it on the page "Workflows" and select "Edit". Select a different task for the step "Power flow", or delete the step "Rules of the profiles". With the files, first copy the definition:

```sh
cp src/nmm/resources/workflows/basic-study.json basic-study.json
```

- **A different program for the power flow:** in the step `powerflow`, replace `powsybl/POWER_FLOW` by `sparlectra/POWER_FLOW`. The other steps stay the same. This program needs one more container. The [operator guide](operator-guide.md) and the file `compose.sparlectra.yaml` tell how to start it.
- **No validation:** delete the complete step `rules`. The step `cgmes` then follows the copy, thus replace its member `after`:

```json
"after": [{"step": "copy"}]
```

Save the definition in the dataset with the master data. The button "Add files" of the page "Workflows" does the same:

```sh
curl -fsS -X PUT -H "Content-Type: application/json" --data-binary @basic-study.json http://localhost:8080/grid/workflows/basic-study
```

If a step names a module or a step that does not exist, the service saves nothing and names each problem. The page has the action "Delete" for your definition. After it, the dataset shows the supplied workflow again.

You can also add your step to the [supplied workflow](../src/nmm/resources/workflows/basic-study.json). Copy the file, add the step, and save the file in the dataset with the master data. A definition with the same name has priority over the supplied one.

## Rules for each module

- The [design](design/workflows.md#checks-with-a-module) contains all rules for the answers and for errors. If the module cannot answer, it sends a status from 400 with the member `detail`. The status 503 tells that a repetition can help.
- Send the answer as JSON. The service does not examine the header `Content-Type`. The size of an answer has a [limit](server-settings.md#calculations-in-the-nmm-service).
- A check only reads. A module that calculates and stores a result needs the [complete interface](design/power-flow.md#interface-of-a-module).
- The service can ask the same question again. Thus a module must not keep anything between two requests.
- Send the member `key` in the header `Cimnemom-Calculation`. With a login, the module has no access without it. The function `query` does this.

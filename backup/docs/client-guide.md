# Guide for Clients

This guide shows how to use the HTTP interfaces of cimnemom. The [web interface](design/web-interface.md) uses the same interfaces.

## First steps

These examples use the dataset `grid` with the master data, and the dataset `study` with the data for the times. In PowerShell, write `curl.exe`.

First, get the RDFS files of your profiles. ENTSO-E publishes them for [CGMES 3.0](https://github.com/entsoe/CGMES-AP) and for the [network codes](https://github.com/entsoe/NC-AP). For CGMES 3.0, put the files from `CGMES/RDFS` with the ending `RDFS2020.rdf` into the archive `schemas.zip`. For the network codes, use the files from `NCP/RDFS`.

```text
curl -X PUT "http://localhost:8080/datasets/grid?type=MASTER_DATA"
curl -X POST -H "Content-Type: application/zip" --data-binary @schemas.zip http://localhost:8080/grid/schemas
curl -X PATCH -H "Content-Type: application/json" --data-binary @choices.json http://localhost:8080/grid/profile-choices
curl -X POST -H "Content-Type: application/zip" -H "SPARQL-VC-Author: Ada" --data-binary @models.zip "http://localhost:8080/grid/cimxml?omit=only-in-studies"
curl -H "Accept: text/csv" --data-urlencode "query=SELECT ?class (COUNT(*) AS ?n) { GRAPH <cgmes:model:EQ> { ?s a ?class } } GROUP BY ?class" http://localhost:8080/grid/sparql
curl http://localhost:8080/grid/version/history
```

The parameter `type` is mandatory. [Master data](design/studies.md#selection-of-a-type) has no times, and it can have projects. You decide [which profiles it contains](design/studies.md#choices-for-the-profiles), and what one file of a profile applies to in a study. Without a decision, the server refuses the files of a profile. You can decide on the page "Datasets", or send a file. The file `choices.json` is for example:

```json
{"profiles": {"EQ": {"inMasterData": true, "appliesTo": "whole-study"}, "SSH": {"inMasterData": false, "appliesTo": "hourly"}}}
```

The [decisions of the demo](../src/demo/profile-choices.json) contain all profiles of CGMES 3.0. With `omit=only-in-studies`, the import leaves out the files that are not for the master data, here SSH.

A study is a new dataset with a copy of the master data for a period. It can contain models with times, and only a study can have a power flow. Send the complete archive to it:

```sh
curl -H "Content-Type: application/json" -d '{"name":"study","start":"2022-06-16T22:00:00Z","end":"2022-06-17T22:00:00Z"}' http://localhost:8080/grid/studies
curl -X POST -H "Content-Type: application/zip" --data-binary @models.zip http://localhost:8080/study/cimxml
```

In the two datasets, the equipment is in the graph `cgmes:model:EQ`, its header in `cgmes:header:EQ` and the schema in `cgmes:schema:EQ`. EQ is the keyword in the RDFS file. The other profiles have the same form, for example `cgmes:model:SSH`.

A dataset can contain many grids, and a study also many hours. The query stays the same, and the parameters of the address select its [context](design/contexts.md):

| Parameter | Meaning |
|---|---|
| `mas=http://belgovia.bo/CGMES` | The authority. You can repeat it. Without it, the context contains all authorities. |
| `scenarioTime=2022-06-16T23:30:00Z` | The scenario time, only in a study. It is mandatory if the data has more than one. |
| `start=SV` | The newest SV and exactly the inputs that it used. Without `start`, the newest EQ and SSH apply. |
| `version=1` or `model=...` | The exchanged models with this version or this identifier |

If one file of a profile applies to [one hour](design/studies.md#time-slots), a request for 10:15 also finds the data for 10:00. The time zone tells when a day starts. A new study gets a copy of these decisions. `PATCH` changes only the values that you send:

```sh
curl -X PATCH -H "Content-Type: application/json" -d '{"timeZone":"Europe/Brussels","profiles":{"SSH":{"appliesTo":"hourly"}}}' http://localhost:8080/grid/profile-choices
```

The start page `http://localhost:8080/` is the web interface. On the page "Datasets", you can make a dataset and add schemas. On the page "Import and export", you can import and export models. There, you can also load the names of the objects in other systems. The other pages show the models, their objects, their versions and their dependencies. With "Edit", you change objects in a copy of a branch. "Save" makes one commit with all of your changes. With "Cut for a move", you [move objects](design/web-interface-moves.md) to a different authority, a boundary or the common data. On the page "Review", you propose the changes of a branch, and a different person approves or rejects them. On the page "Validation", you add SHACL files and see which objects violate them. The page "Diagrams" shows diagrams and a map if the data contains the profiles DL and GL. On the page "Studies", you make and compare studies. The page "Context" shows how the server selected the data, and the address for SPARQL with the same parameters.

The server follows the dependencies between the models. `/{dataset}/context` shows which data it selected, which data it left out, and why. The same parameters apply to updates, validations and exports.

For a boundary and for common data, the scenario time selects the version, and not the header of a model. If a header names a different or an unknown version, the report has an entry in `notes`. This is no error. If a model uses an object that the selected version does not contain, the report names it in `missingObjects`. This includes a model that reaches the boundary only through other models, for example a TP. Then a quality gate does not pass, and a power flow stops. All other references are exact. The [design](design/contexts.md#versions-of-boundaries-and-common-data) contains all cases.

A change makes a new commit. Only an export makes a new model identifier and a new version. If nothing changed, the export contains the same models again.

All boundaries are in `cgmes:boundary:EQ`, and their headers are in `cgmes:boundary-header:EQ`. Common data, for example the base voltages of all grids, is in `cgmes:common:EQ` and `cgmes:common-header:EQ`. If a file has the header `dcat:Dataset`, its keyword tells this purpose. With the older header, the profile can be Core Equipment, the same as for a grid. Then import the file with the parameter `kind=boundary` or `kind=common`. If the older header contains no authority, give it with the parameter `mas`. To change one of two or more boundaries, use the name of its stored graph. The path `/grid/models` lists these names.

| Path | Function |
|---|---|
| `/datasets` | List the datasets. Make a dataset with `PUT /datasets/{name}?type=MASTER_DATA` or `?type=STUDY`. |
| `/{dataset}/sparql` | SPARQL queries. With `view=files`, each model is [one graph with its header](design/power-flow.md#one-graph-for-each-model) |
| `/{dataset}/update` | SPARQL updates |
| `/{dataset}/data` | Read and write graphs (Graph Store Protocol) |
| `/{dataset}/cimxml` | Import and export CIMXML files and ZIP archives. New data [overrides](design/model-exchange.md#commits-of-an-import) the changes of users. The parameter `shapes` validates an import. The parameters `scenarioTime` and `until` together export all times of a period from a study. An import can also have the format [Jelly](design/power-flow.md#models-in-jelly) |
| `/{dataset}/context` | The report about a context |
| `/{dataset}/context/data` | All graphs of a context as a file for [other RDF databases](#use-the-data-in-a-different-database) |
| `/{dataset}/vocabulary-check` | Find names in a query that are not in the schemas |
| `/{dataset}/profile-choices` | Read and change the [choices for the profiles](design/studies.md#choices-for-the-profiles) and the time zone of the dataset |
| `/{dataset}/studies` | Make a study. `GET /{dataset}/study` shows the origin of a study, and `GET /{dataset}/study/missing` the [data that a calculation needs](design/studies.md#missing-data-for-a-calculation). |
| `/{dataset}/study/cimxml` | Export all models of a study. With `difference=true`, only the first time has full models. The parameter `from` selects the [start of the differences](design/studies.md#archive-of-a-study): `previous` or `first` |
| `/{dataset}/models` | List all working data with its exchanged models |
| `/{dataset}/context/differences` | [Compare](design/contexts.md#differences-between-two-contexts) two contexts |
| `/{dataset}/context/copy` | Copy the inputs of a context to a different scenario time |
| `/{dataset}/names/{system}` | Load, read and delete the [names of objects in a different system](design/external-names.md) as a CSV file |
| `/{dataset}/cimxml/log` | List the imports and exports |
| `/{dataset}/schemas` | List the schemas of a version, or add RDFS files |
| `/{dataset}/shacl` | Validate with SHACL |
| `/{dataset}/profiles`, `/{dataset}/rule-sets`, `/{dataset}/validations` | Add SHACL files, select rules, and start a validation in the background ([validation](design/validation.md)) |
| `/{dataset}/gates` | See which [quality gates](design/validation.md#interface-for-quality-gates) a version passes |
| `/modules`, `/calculations`, `/{dataset}/calculations` | List the modules and your calculations. Start a power flow, examine outages (N-1) or the free capacity, read the result, or stop the calculation ([power flow](design/power-flow.md#http-interface-for-calculations)) |
| `/session`, `/settings`, `/{dataset}/permissions` | The user, the [settings](design/settings.md) and the [permissions](design/login.md) |
| `/{dataset}/change-sets` | Propose, comment, approve and reject the changes of a branch ([reviews](design/reviews.md)) |
| `/{dataset}/moves` | Move objects or a substation to a different authority, a boundary or the common data ([example](#move-objects-to-a-different-authority)) |
| `/{dataset}/projects` | Plan changes for a date, find their conflicts, and get the grid of the future ([projects](design/projects.md)) |
| `/delivery-archives` | Keep the original files of other systems ([archive](#send-files-to-a-delivery-archive)) |
| `/{dataset}/version/...` | Branches, tags, commits, history, merge and revert |

To read an old version, add `?commit=`, `?tag=`, `?branch=` or `?asOf=` to a request. The [design](design/versions.md) contains the details.

To edit data in many steps, make a [temporary branch](design/versions.md#temporary-branches). It disappears if the store stops. A merge saves all steps as one commit, or it changes nothing if there is a conflict:

```sh
curl -H "Content-Type: application/json" -d '{"from":"main","temporary":true}' http://localhost:8080/grid/version/branches
curl -H "Content-Type: application/json" -d '{"into":"main","from":"temporary-..."}' http://localhost:8080/grid/version/merge
```

With the member `into`, the server also remembers the branch into which you will save. `/{dataset}/version/edits` then lists [your own edits](design/versions.md#edits-of-a-user).

To delete the last steps of a temporary branch, name the first step that must disappear. The header `If-Match` contains the newest commit of the branch:

```sh
curl -X DELETE -H 'If-Match: "NEWEST"' http://localhost:8080/grid/version/branches/temporary-.../commits/STEP
```

A saved commit stays in the history, but you can [revert](design/versions.md#revert-in-the-nmm-service) it with a new commit. With `trial=true`, the answer contains only the changes as RDF Patch:

```sh
curl -H "Content-Type: application/json" -d '{"branch":"main","commit":"COMMIT"}' "http://localhost:8080/grid/version/revert?trial=true"
```

If later commits changed the same data, the answer has the status 409 and a list of the conflicts. Send each conflict again in the member `choices`, together with a decision. The member `"keep":"NOW"` keeps the present data, and `"keep":"BEFORE"` brings back the data from before the commit.

You decide which branches are in the memory of the server. To unload data deletes nothing:

```sh
curl -X POST http://localhost:8080/datasets/study/unload
curl -X POST "http://localhost:8080/datasets/study/load?branch=main"
```

`curl -X DELETE http://localhost:8080/datasets/study` deletes the dataset permanently from the database.

To use the examples of the book with your models, press **Use my endpoint** in the book and enter `http://localhost:8080/grid/sparql`.

## Send values with a query

Do not put values from a user into the text of a query. Send them as parameters. The name is `$` and the variable, and the value is one RDF term:

```text
curl http://localhost:8080/grid/sparql --data-urlencode 'query=SELECT ?name { GRAPH ?g { $object <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?name } }' --data-urlencode '$object=<urn:uuid:f1769b90-9aeb-11e5-91da-b8763fd99c5f>'
```

For many values, write an empty block `VALUES` and repeat the parameter:

```text
curl http://localhost:8080/grid/sparql --data-urlencode 'query=SELECT ?s ?name { VALUES ?name { } GRAPH ?g { ?s <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?name } }' --data-urlencode '$name="North"' --data-urlencode '$name="South"'
```

A value cannot change the structure of the query. The [design](design/sparql-access.md#parameters-for-queries-and-updates) contains the rules.

## Know the limits of a request

The server protects itself against requests that need too much. Each answer has a `code` and a text with the cause:

| Status and code | Cause | What to do |
|---|---|---|
| 503 `timeout` | A query, an update or a validation needed too much time | Select less data, or make the pattern more exact |
| 503 `memory` | The free memory of the server was too small for the work | Sort, group or join fewer rows, and make fewer long texts. Do not repeat the same request immediately |
| 503 `busy` | You have too many queries, updates and validations at the same time | Try again later, with fewer requests at the same time |
| 503 `busy` for an import | The server does too many imports, your connection is [too slow](design/operation.md#places-for-imports), or a different client changed the branch while you sent a large graph | Send the data again. For a large graph, use the header `If-Match` |
| 429 `too_many` | You have too many [open validations](design/validation.md#open-validations-of-a-user), calculations or imports | Wait for the end of one |
| 413 `too_large` | The request is larger than a limit, for example of the [examination of a query](design/validation.md#vocabulary-of-a-query) | Divide the request |
| 413 `too_large` for an import | The archive has [too many files](design/operation.md#files-of-an-archive) or the content of a file is above a [limit](design/operation.md#limits-for-the-content-of-a-file). The time for all files together also has a limit | Read the text. It names the setting. Examine the program that made the file |
| 400 `wrong_profile` | The profile is not permitted in this [master data](design/master-data.md#rule-for-each-change), or nobody decided about it. For an import, `inMasterData` in `profiles` tells the difference | Use a study, send the files again with `omit=only-in-studies`, or ask an administrator to decide |
| 400 `invalid` | For example, a function makes a [very long text](design/sparql-access.md#limits-for-the-functions-of-a-query) or reads a very long number, or a prefix makes [very long names](design/operation.md#growth-of-names) | Read the text. It names the setting |

If an update gets one of these answers, it changed nothing. The server sends the first part of a large result before the end of the calculation. If it then ends the query, it breaks the connection.

## Import into master data

A dataset with the type master data keeps no times. The newest file for each authority and profile replaces the data. If a file is not the newest version, the answer names it in the list `notNewest`. To use it as the newest one, send it again with its identifier:

```sh
curl -X POST -H "Content-Type: application/zip" --data-binary @models.zip "http://localhost:8080/grid/cimxml?newest=urn:uuid:MODEL"
```

Master data applies immediately. If the scenario time of a file is in the future, the answer names the file in the list `later`. With `later=reject`, the server changes nothing and answers with the status 409 and the code `later_time`. You can then import the file into the branch of a project.

Master data contains only the profiles that an administrator permitted. If an import also contains other profiles, the server changes nothing and answers with the status 400 and the code `wrong_profile`. With `omit=only-in-studies`, it imports the permitted files. The answer and the exchange log name the other files in `omitted` and `detail`. You can also send each file in its own request. A request without a permitted file then saves nothing and has the status 200. The server never leaves out a file of a profile without a decision.

A study accepts data outside of its period. The answer then names these files in `outside`. The list `undecided` names the profiles without a decision. Their data applies exactly to its time.

The master data can contain a profile that has times in a study. Its data is then the [substitute](design/studies.md#values-from-the-master-data) for the times without data of their own. `/{dataset}/context` and `/{dataset}/study/missing` name it.

An export has the time of the last change as its scenario time. The same data gives the same file each time. For a grid, you can give a different time with `scenarioTime`. It selects no data:

```bash
curl -OJ "http://localhost:8080/grid/cimxml?scenarioTime=2027-01-01T00:00:00Z"
```

A merge of a project into its parent combines the changes of the two sides. After the code `merge_conflict`, get the newest data of the parent into the project with `POST /grid/projects/ID/update`, and decide there. The [design](design/master-data.md#sequence-of-the-versions-in-master-data) contains the rules.

## Import in the background

An import usually answers after the database contains the data. With `save=background`, the answer comes when all users can read the data. The status is then 202, and the header `Location` contains an address. This address tells if the data is saved:

```sh
curl -i -X POST -H "Content-Type: application/zip" --data-binary @models.zip "http://localhost:8080/grid/cimxml?save=background"
curl "http://localhost:8080/grid/version/commits/COMMIT/saving?wait=60"
```

Keep the files until the state is `SAVED`. With `FAILED`, the data does not exist any more. Then send the files again. Some imports also give the status 201 with this parameter. The [design](design/model-exchange.md#save-an-import-in-the-background) contains the rules.

You can send several archives at the same time. If an archive can need the data of a different one, tell the sequence. Give each import a new UUID with the parameter `request`, and name the import before it with `after`:

```sh
curl -X POST -H "Content-Type: application/zip" --data-binary @monday.zip "http://localhost:8080/grid/cimxml?request=0b0f6f0e-3c1e-4d53-9a51-0c6a8f0b7a01" &
curl -X POST -H "Content-Type: application/zip" --data-binary @tuesday.zip "http://localhost:8080/grid/cimxml?request=0b0f6f0e-3c1e-4d53-9a51-0c6a8f0b7a02&after=0b0f6f0e-3c1e-4d53-9a51-0c6a8f0b7a01"
```

The result is the same as for one archive after the other. If an import fails, the next one gets the status 409 with the code `import_before`. Then send the two files again with new UUIDs. If the service restarts, it forgets the UUIDs. The [design](design/model-exchange.md#sequence-of-several-imports) contains the rules.

## Get a message after a change

A client can subscribe to a context. It then gets the names of the graphs that changed:

```text
curl -N "http://localhost:8080/grid/context/events?mas=http://example.org/north"
```

The parameter `scenarioTime` selects one time. Without it, the messages follow the newest time. For all working data of a branch, use `/grid/models/events`.

In a browser, use `new EventSource(address)`. The [design](design/contexts.md#messages-about-changes) explains the messages.

## Move objects to a different authority

First ask for the preview. This request selects one substation with all its parts:

```sh
curl -i -H "Content-Type: application/json" -d @move.json "http://localhost:8080/grid/moves/preview?branch=main"
```

The file `move.json` contains the two places and the objects:

```json
{
  "from": { "kind": "grid", "mas": "http://example.org/north" },
  "to": { "kind": "grid", "mas": "http://example.org/south" },
  "objects": [{ "object": "urn:uuid:0b0f6f0e-3c1e-4d53-9a51-0c6a8f0b7a01" }],
  "answers": []
}
```

The preview shows the objects, the problems and the questions about links across the new border. Add one answer for each question, and use the `id` of the question. The answer `USE` alone replaces only objects that surely are the same. For the others, add `object` and `use`. Then ask for the preview again, until `isPossible` is `true`:

```json
{ "question": "TO_STAYING EQ http://iec.ch/TC57/CIM100#SubGeographicalRegion http://iec.ch/TC57/CIM100#Substation.Region", "answer": "OPEN" }
```

If a line crosses the new border, the answer `BORDER` makes a boundary point. The member `boundaries` of the preview lists the boundaries and the options. Without `boundary`, the usual one applies. The member `borderPoints` then shows each new object with its values:

```json
{ "question": "FROM_STAYING EQ http://iec.ch/TC57/CIM100#ACLineSegment http://iec.ch/TC57/CIM100#Terminal.ConnectivityNode", "answer": "BORDER", "option": "line" }
```

The answer `COPY` gives the target a copy, for example of a type of a limit. For each old boundary point that is now inside the target, the question `OLD_BORDER` needs the answer `REMOVE` or `KEEP`. With `KEEP`, a power flow of the complete grid can count the power of the injections two times. The member `notes` of an object tells what you must examine after `REMOVE`.

Then send the same file to `/grid/moves`. The header `If-Match` must contain the commit from the preview:

```sh
curl -H "Content-Type: application/json" -H 'If-Match: "COMMIT"' -d @move.json "http://localhost:8080/grid/moves?branch=main"
```

The status 412 tells that the data changed after the preview. To find the links that the move left open, send the objects to `/grid/moves/links`. This is also possible later:

```sh
curl -H "Content-Type: application/json" -d '{"objects": ["urn:uuid:0b0f6f0e-3c1e-4d53-9a51-0c6a8f0b7a01"]}' "http://localhost:8080/grid/moves/links?branch=main"
```

To undo the move, [revert](design/versions.md) its commit. The [design](design/moves.md#interface-for-moves) contains all members and answers.

A later import with the old border brings the objects back to the old authority. Thus tell the source system about the new border first.

## Start a workflow

A [workflow](design/workflows.md) does some steps in sequence, for example a copy, a validation and a power flow. Each dataset shows the supplied workflow [`basic-study`](design/supplied-workflows.md#basic-study). An administrator can save more definitions in the dataset, or make them in the [editor](design/web-interface-workflows.md#editor-for-workflows) of the web interface. To examine a definition without a save, send it to `POST /grid/workflows/NAME/examination`. The answer contains the list `problems`. Each problem names its step and the incorrect value. The repository contains [two examples](../src/ui/examples). This request makes a study and starts the workflow of its source:

```sh
curl -H "Content-Type: application/json" -d '{"name":"tomorrow","start":"2026-01-01T00:00:00Z","end":"2026-01-02T00:00:00Z","workflow":"basic-study","inputs":{"authority":"http://example.org/north"},"key":"tomorrow-1"}' http://localhost:8080/grid/studies
```

With a login, a run has only the [permissions of its workflow](design/workflows.md#rights-of-a-run), and not yours. If the workflow has no permission or no approval, the answer has the status 403 and tells what is missing. `GET /grid/workflows` shows this before the start.

The answer has the status 202, and it contains the `id` of the run. If you get no answer, send the same request again: with the same `key`, there is only one run. Then ask for the run until its status is `DONE`, `FAILED` or `STOPPED`:

```sh
curl "http://localhost:8080/runs/ID?after=0"
```

With `after`, the answer waits until the history has an entry with a larger number, but not longer than the server permits. The default is 20 seconds. After you corrected the data, `POST /runs/ID/continue` starts the failed step again. The [interface](design/workflows.md#interface-for-workflows) lists all requests.

To react to the status of all runs, use one subscription. It also contains the runs of studies that do not exist yet:

```sh
curl -N "http://localhost:8080/runs/events"
```

```text
id:42
event:status
data: {"position":42,"run":"0d4b1f5e-3f0c-4b57-9c38-5d1b8c0f7a10","workflow":"basic-study","dataset":"tomorrow","branch":"main","step":"powerflow","type":"STEP_DONE","statusName":"Power flow calculated","commit":"0196f0c2-7d1b-7c3a-8f43-2b9f3a1c5d77","at":"2026-01-01T04:12:09Z"}
```

Keep the last `id`. After an interruption, `/runs/events?since=42` continues without a gap. The [design](design/workflows.md#messages-about-all-runs) explains the messages.

If a run with the status `DONE` has the member `reason`, it has [remarks](design/workflows.md#success-with-remarks). For example, the data had errors, but the next steps operated. The member `skipped` of a step tells why the workflow did not need it. If a step [asks a question](design/workflows.md#checks-with-a-module), `statusName` is the title of the answer, and `result.answer` is its name for programs. A [program of your own](module-tutorial.md) can answer such a question. The size of its answer has a [limit](server-settings.md#calculations-in-the-nmm-service).

A workflow can also ask your own program. The [tutorial](module-tutorial.md) makes such a module with one SPARQL query.

## Send files to a delivery archive

An [archive](design/delivery-archive.md) keeps grid models of other authorities without a change of a byte. It changes no dataset. The page "Deliveries" of the web interface has the same functions as these requests. An administrator makes the archive one time. This one needs EQ, SSH and TP for a complete set:

```sh
curl -X PUT -H "Content-Type: application/json" -d '{"profiles":["EQ","SSH","TP"],"longestSet":"PT1H"}' http://localhost:8080/delivery-archives/day-ahead
```

A small import needs one request. The answer tells the result for each file:

```sh
curl -X POST -H "Content-Type: application/zip" --data-binary @models.zip "http://localhost:8080/delivery-archives/day-ahead/runs?process=1D"
```

For a large import, start it first, send several ZIP archives at the same time, and then end it. The end makes the [sets](design/delivery-archive.md#sets-of-an-import). With the number of your files, the service examines that all of them arrived:

```sh
curl -X POST http://localhost:8080/delivery-archives/day-ahead/runs
curl -X POST -H "Content-Type: application/zip" --data-binary @north.zip http://localhost:8080/delivery-archives/day-ahead/runs/RUN/files &
curl -X POST -H "Content-Type: application/zip" --data-binary @south.zip http://localhost:8080/delivery-archives/day-ahead/runs/RUN/files &
wait
curl -X POST "http://localhost:8080/delivery-archives/day-ahead/runs/RUN/end?files=96"
```

After an error of the connection, send the same request again. A file that the archive has gets the result `KNOWN`. An import without its end has no sets. One user can send only [some archives at the same time](server-settings.md#delivery-archives), and the others wait.

Look at the member `otherTimes` of the answer. If it is not empty, some sets use a model of a different time, and no header tells that it belongs to them. If a TP names its SSH in its header, the service never combines it with an SSH of a different time. This is correct if a profile has a larger distance between its times. Otherwise a file is missing in your import. The results `UNREADABLE` and `DAMAGED` show files that you must send again in a new import.

These requests show the states of a week, the sets of one hour, and one original file:

```sh
curl "http://localhost:8080/delivery-archives/day-ahead/overview?from=2026-01-05T00:00:00Z&to=2026-01-12T00:00:00Z"
curl "http://localhost:8080/delivery-archives/day-ahead/sets?from=2026-01-05T10:00:00Z&to=2026-01-05T11:00:00Z"
curl -O -J http://localhost:8080/delivery-archives/day-ahead/models/MODEL/file
```

The member `imports` of a set tells who sent it and when. The answers also tell what you can do: `canSend` in the list of the archives, and `canDelete` in a single import.

In the overview, the member `marks` shows this with a `T`. An `S` shows that a file names an older version of a different file, for example a TP the SSH before its correction. An `L` shows a period that is only an assumption, for example because one import of a sequence is absent. A `V` shows that a file of the set also exists with different content. Also look at the member `newerImports`: it names imports with files whose authority or time is not known. The design explains the [marks](design/delivery-archive.md#marks-for-assumptions). The design explains the [characters of the overview](design/delivery-archive.md#overview-of-a-period), and contains the list of [all requests](design/delivery-archive.md#http-interface-of-the-archives).

## Export internal data

The operator can select [internal profiles](design/login.md#internal-profiles), for example `TSM`. An export then does not contain their data. The header of the answer names them:

```text
curl -OJ -D - http://localhost:8080/grid/cimxml
Cimnemom-Left-Out-Internal: TSM
```

If the receiver can have this data, select the profile with the parameter `internal`. You can repeat the parameter:

```text
curl -OJ "http://localhost:8080/grid/cimxml?internal=TSM"
```

This applies also to `/study/cimxml` and to `/context/data`. `GET /session` returns the internal profiles in `internalProfiles`. A calculation module never gets this data.

## Use the data in a different database

On the page "Import and export", select the format JSON-LD or Jelly and export the context. With `curl`:

```text
curl -OJ "http://localhost:8080/grid/context/data?format=jsonld&scenarioTime=2026-01-01T00:30:00Z"
```

You can upload the file `grid.jsonld.gz` to Apache Jena Fuseki without a change. For large grids, use `format=jelly`. Fuseki reads a full JSON-LD file into its memory, and 2 GB were not sufficient for a grid with 1.4 million statements. The same grid in Jelly needed 18 seconds. For Jelly, Fuseki needs the [Jelly plugin](https://w3id.org/jelly/jelly-jvm/).

Each profile is one named graph, for example `cgmes:model:EQ`. Thus a query needs `GRAPH`, `FROM` or a database that shows all named graphs as the default graph.

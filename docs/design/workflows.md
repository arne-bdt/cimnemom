# Design: Workflows

The requirements are in [workflows.md](../requirements/workflows.md). The decision is in [ADR 32](../adr/0032-operate-workflows-with-an-own-engine.md). The pages are in [web-interface-workflows.md](web-interface-workflows.md).

This is the first step, WF1, of the [concept for workflows](../studies/workflows-and-modules.md#steps).

### Definitions of Workflows
`dsn~workflow-definitions~4`

Status: approved

The graph `cgmes:workflows` of a dataset contains the definitions. Each one is one JSON text, thus a merge never mixes two versions of a workflow. Next to the text, the graph contains a random version identifier. Each change of the text gets a new one, also after a deletion. The [approval](#approval-of-definitions) needs it. The service always reads the definitions from the branch `main`. It adds the [supplied workflows](supplied-workflows.md#workflows-from-files), which are not in the dataset. A new study gets a copy of the graph.

```json
{
  "format": 1,
  "name": "prepare-study",
  "title": "Prepare a study for the power flow",
  "appliesTo": "STUDY",
  "triggers": [{"type": "MANUAL"}, {"type": "NEW_STUDY"}],
  "inputs": [{"name": "tolerance", "title": "Tolerance", "type": "NUMBER", "default": 0.001}],
  "timeLimit": "PT3H",
  "steps": [
    {"id": "copy", "title": "Copy the master data", "task": "service/COPY",
     "status": {"done": "The study has its data"}},
    {"id": "rules", "title": "Rules for the power flow", "task": "service/VALIDATE",
     "after": [{"step": "copy"}], "parameters": {"ruleSet": "ready-for-power-flow"}},
    {"id": "powerflow", "title": "Power flow", "task": "powsybl/POWER_FLOW",
     "after": [{"step": "rules"}], "parameters": {"tolerance": {"input": "tolerance"}},
     "require": "ALL", "attempts": 2, "pause": "PT1M", "timeLimit": "PT1H",
     "status": {"done": "Power flow calculated", "failed": "Power flow failed"}}
  ],
  "end": {"done": "Study complete", "failed": "Study not complete"}
}
```

| Member | Rule | Default |
|---|---|---|
| `inputs` | The type is `TEXT`, `NUMBER`, `BOOLEAN` or `AUTHORITIES` | None |
| `after` | The steps before this one. The member `on` contains `done`, `failed`, names of [answers](#checks-with-a-module), or some of them. One of them must agree. All conditions must apply. If not, the step is skipped. | The start of the run. `on` is `done`. |
| `parameters` | A constant, or `{"input": "NAME"}` | None |
| `authorities`, `resultAuthority` | The authorities of the data, and the one of the result. They have the same form as a parameter. | All authorities. The result needs a value if there is more than one. |
| `answers` | Only for a [check](#checks-with-a-module), and mandatory there: the possible answers | None |
| `require` | Only for a calculation: `ALL` or `ONE` tells how many scenario times need a result | `ALL` |
| `attempts`, `pause` | The number of attempts, and a maximum of 24 hours | 1 attempt, 10 seconds |
| `timeLimit` | The time limit for a step and for a run | 1 hour for a step, 24 hours for a run |
| `status`, `end` | Names for persons, for the success and for the failure. The member `end` can also contain `remarks`, the name for a [success with remarks](#success-with-remarks). | None. Without `remarks`, `done` applies. |

The task `service/COPY` and the trigger `NEW_STUDY` belong together: a definition has both or none.

The service examines a definition when a person saves it. It reports all problems together, each one with its step. The settings `nmm.engine.max-…` and `nmm.engine.longest-time` limit [the size of a definition](../server-settings.md#engine-of-the-workflows): its text, steps, inputs, attempts and times, and also the number of problems in one answer. The message tells the setting. It rejects unknown members, thus a script or an address cannot be in a definition. A module must be in the configuration, but it does not need to answer at this moment. The module examines the names of its parameters when the step starts.

These rules do not apply again when the engine reads the definition of a run. The database keeps the exact text.

A text in a definition is never code. The service only replaces a parameter that consists completely of `{"input": "NAME"}`.

Covers:
- `req~workflow-definition~3`

Needs: impl, utest

### Examination of a Draft
`dsn~workflow-examination~1`

Status: approved

An [editor](web-interface-workflows.md#editor-for-workflows) needs the problems of a definition before the save, and the facts about the tasks. The service supplies both, thus the rules have only one location. The two requests need the right "Configure" and change nothing.

| Request | Answer |
|---|---|
| `POST /{dataset}/workflows/{name}/examination` | The body is a definition. The answer has the status 200 and the list `problems`, with the same entries as the answer to a save. An empty list means that the definition is correct. Each entry has the `step`, the `member` and the `text`. The `member` is the place of the value in the step, for example `timeLimit` or `answers/0/name`. If the problem concerns no step, it is the place in the definition. The two can be `null`. A body that is not a JSON object gets the status 400. |
| `GET /{dataset}/workflows/options` | `tasks` contains each task with its `types` of datasets, and with the `members` of a step that not all tasks use. The word `MODULE` replaces the name of a module. `attempts`, `pause`, `timeLimit` and `runTimeLimit` are the usual values. `answers` contains the answers of each check in the [supplied workflows](supplied-workflows.md#workflows-from-files), with the task as the name. |

The examination of a definition uses the same table of tasks. The names of the modules and their functions come from [`GET /modules`](power-flow.md#interface-of-a-module).

The examination does not need the newest version of the dataset. Thus only the save can find a change by a different person: with the header `If-Match`, it saves nothing if the branch has a newer commit.

Covers:
- `req~ui-workflow-editor~1`
- `req~workflow-definition~3`

Needs: impl, utest

### Types of Datasets for Workflows
`dsn~workflow-types~2`

Status: approved

The member `appliesTo` is `MASTER_DATA` or `STUDY`. Each task tells the types in which it can operate:

| Task | Master data | Study |
|---|---|---|
| `service/VALIDATE` | Yes | Yes |
| `service/COPY` | No | Yes, only as the first step |
| `MODULE/POWER_FLOW`, `MODULE/OUTAGES`, `MODULE/CAPACITY`, `MODULE/CHECK` | No | Yes |

A definition with a task of the wrong type is an error when somebody saves it. The message for a calculation names a study as the solution.

Only the class `DatasetType` knows the type of a dataset. At this time, a dataset with the graph `cgmes:study` is a study, and all others are master data. A later change can read a stored type there, without a change of the engine.

The trigger `NEW_STUDY` is an error in a definition for master data. Master data has only the trigger `MANUAL`. The concept tells the [reasons and the next steps](../studies/workflows-and-modules.md#sequence-of-wf6).

Covers:
- `req~workflow-types~1`

Needs: impl, utest

### Start of a Run
`dsn~workflow-start~2`

Status: approved

| Start | Behavior |
|---|---|
| `MANUAL` | `POST /{dataset}/runs` names the workflow, the branch and the inputs. In master data, the branch can be the one of a project. |
| `NEW_STUDY` | `POST /{dataset}/studies` with the member `workflow` starts a run and returns the status 202. The definition comes from the source, and its first step is `COPY`. The other members of the request are the values for the copy. The service first examines them as without a workflow, and it also rejects a name that is in use. The run keeps the commit of the source. |

A study gets a copy of the definitions. Thus a user can also start a workflow with the step `COPY` in a study that exists. This step is then immediately `DONE`, because the data is there.

Without the member `workflow`, the request makes a study as before. Thus present clients get the same answer. The page can [select a workflow](web-interface-workflows.md#workflow-on-the-page-for-studies). The service never starts a workflow that the request does not name.

The run and its first status are in one transaction with the answer. Thus a stop of the service loses no start. A request can contain the member `key` with a text of the client. The same person, dataset and key give the same run again.

Only one run at a time has the status `RUNNING` for each branch. An index of the database makes sure of this. A different run waits as `QUEUED`. A user can edit the branch during a run. A conflict with such a change is a failure of the step.

Covers:
- `req~workflow-start~1`

Needs: impl, utest

### Runs and Their States
`dsn~workflow-runs~2`

Status: approved

The engine keeps its state only in PostgreSQL. With the database address `memory:`, workflows are not available, and a start has the status 503.

| Table | One row for each | Important columns |
|---|---|---|
| `workflow_run` | Run | Dataset, branch, copy of the definition, inputs, person, status, time limit |
| `workflow_step` | Step of a run | Status, attempt, round, token and end of the lease, input commit, result commit, result, error |
| `workflow_event` | Entry of the [history](#history-of-runs) | Number, run, step, type, text, time |

```mermaid
stateDiagram-v2
  [*] --> WAITING
  WAITING --> READY: all steps before it are complete
  WAITING --> SKIPPED: its condition does not apply
  READY --> RUNNING: a server takes it
  RUNNING --> READY: next attempt
  RUNNING --> DONE
  RUNNING --> FAILED
  READY --> STOPPED: cancel or end of the run
  RUNNING --> STOPPED: cancel or end of the run
  WAITING --> STOPPED: cancel or end of the run
```

A run has the status `QUEUED`, `RUNNING`, `DONE`, `FAILED` or `STOPPED`. If a step fails and no other step has a condition for this failure, the run fails. The engine then stops all open steps. The run also fails at its end if the service skipped all steps with such a condition.

The class `Progress` decides what follows after each change. It has no database, no clock and no thread. Thus a test can examine many random workflows quickly.

These rules prevent errors with more than one thread or server:

1. Each change of a run first locks its row in `workflow_run`. Thus two parallel steps cannot miss each other.
2. A transaction with the lock of a run can wait for its branch only if the run operates. A transaction with the lock of a branch waits only for a run that is `QUEUED`. "Continue" never waits for its run: it tries again in a new transaction, and gives the status 409 after the time in `nmm.engine.lock-wait`.
3. A transaction that changes or renews more than one step locks them in their sequence. The selection locks the run and the step together, and it never waits for a lock.
4. Only the database supplies the time.
5. Each transaction writes the status and the entries of the history together.
6. The database ends a transaction of the engine that does nothing for the time in `nmm.engine.transaction-timeout`. Thus a frozen server cannot keep a lock.
7. A definition that this version of the service cannot read ends only its own run, with the status `FAILED`. All other runs continue.

Covers:
- `req~workflow-recovery~1`
- `req~workflow-start~1`

Needs: impl, utest

### Leases and Interruptions
`dsn~workflow-leases~2`

Status: approved

Each server looks for `READY` steps regularly ([`nmm.engine.interval`](../server-settings.md#engine-of-the-workflows)), and immediately after its own changes. It selects them with `SKIP LOCKED`, and gives each attempt a new random token and a lease of 30 seconds (`nmm.workflow-lease`). It renews the lease each 7 seconds. The token permits the report of the result. After a new attempt, the old token has no effect.

| End of an attempt | Effect |
|---|---|
| Success, or a result that is a failure | The step is `DONE` or `FAILED` |
| Technical failure, or time limit of the step | It counts as an attempt. The next one starts after the pause. |
| No sign of life until the end of the lease | It counts as an interruption. The step starts again immediately, and it fails after the number of interruptions in `nmm.engine.interruptions`. |
| A module lost the calculation, or a module or a validation [did not get its data](#tasks) | It also counts as an interruption. The next attempt starts after the time in `nmm.engine.interruption-pause`. |
| The store gives an error with the status 500 | It also counts as an interruption. For example, the store cannot read a dataset immediately after a stop of the database. |
| The database or the store does not answer the engine | It does not count. The step starts again after a pause. The first pause is 1 second, and each one is two times as long as the one before, up to `nmm.engine.longest-pause`. This continues until its run reaches the time limit. |
| Planned stop of the service | The server gives the step back, and it does not count |

After an interruption of the database, or after a new time in its clock, all leases are too old at the same moment. Thus each server first renews its own leases, and waits for one lease before it ends the leases of others. A server never ends the lease of a step that it does itself.

While the database does not answer, no server can take a step. Thus the work continues, and the server waits before it saves the identifiers, the numbers or the result. Then it asks the database if the token still applies. A long calculation does not start again because of such an interruption. If the database rejects the result itself, the step fails. It does not try again.

The setting `nmm.workflow-threads` limits the steps of one server at the same time. The steps of one person can use a maximum of half of them. Thus one person with many runs does not stop the runs of all others. If a step waits longer than 5 seconds, its row shows "The server does the steps of other runs now". Without a login, this limit does not apply.

Covers:
- `req~workflow-recovery~1`
- `req~workflow-limits~1`

Needs: impl, utest

### Sequence of a Step
`dsn~workflow-step-sequence~2`

Status: approved

Each task that changes data does these actions:

1. Open the [operation](versions.md#named-operations) of the step for this attempt. If its commit exists, go to action 7.
2. Delete the temporary branch and stop the calculations of the attempt before this one. The row of the step contains their identifiers.
3. Read the newest commit of the branch, and store it as the input of the step. Each attempt does this again. Thus a step uses the correction of a user after "Continue". Only the copy always uses the commit of the source from the start of the run.
4. Wait until the input commit is [permanent](#wait-for-permanent-data).
5. Do the work in a new temporary branch. Before the first call of a module, store the identifiers in the row.
6. Merge the branch with the operation. The store rejects the merge if there is a newer attempt.
7. Do the actions of the NMM service that follow a commit, for example the entries in the register. Each of them can occur two times without a different result. The changes of the tables are in one transaction that locks the row of the step and examines the token. Thus an old attempt cannot change them late. This also applies to the tables that the copy empties before it fills the new dataset.
8. Report the result with the token.

After action 6, only the operation tells if there is a commit. If the merge gets no answer, the same attempt opens the operation again. Without a commit, it sends the merge again, because its temporary branch still contains the result. It tries again until the time limit of the step. Thus a long import on the same dataset delays the step, but the calculation does not start again. If the temporary branch does not exist now, the store stopped, and the step starts again.

A merge without a change is successful. The step then has no commit.

The name of an operation is `workflow/RUN/STEP/ROUND`. The round changes only if a person does a complete step again. Without the round, the engine would find the old commit and do nothing.

A conflict in the merge is a result that is a failure. The commit has the person who started the run as its author. Its message contains the workflow, the run, the step, and a different person who continued the run.

The engine never merges into the branch of master data. The tasks for master data change no data.

Covers:
- `req~workflow-data~1`
- `req~workflow-recovery~1`

Needs: impl, utest

### Wait for Permanent Data
`dsn~workflow-saved~2`

Status: approved

A step must not depend on a commit that can disappear. Thus the engine asks the class `SavedCommits` before the work of each step. The answer is one of these values:

| Answer | Reaction |
|---|---|
| `SAVED` | The step continues |
| `WAITING` | The step waits. Its page shows "The server saves the data". |
| `LOST` | The step starts again and reads the newest commit. This does not count as an attempt. |

The class uses the [state of the save](versions.md#save-in-the-background). Only an import in the background can give `WAITING`. The answer `LOST` also applies to a commit that does not exist.

Covers:
- `req~workflow-data~1`

Needs: impl, utest

### Tasks
`dsn~workflow-tasks~3`

Status: approved

| Task | Work | How it finds its complete work |
|---|---|---|
| `service/COPY` | The [copy of the data](studies.md#copy-of-the-data) into a new dataset | The operation in the new dataset. If the dataset exists without this operation, the name is in use, and the step fails. |
| `service/VALIDATE` | A [validation](validation.md) of the input commit with one rule set, for all authorities and times of the step | The complete reports about the same commit and the same rules. The task waits for a validation that operates in this server and starts no second one. |
| `MODULE/POWER_FLOW` | A [calculation](power-flow.md#calculations-in-the-nmm-service) of all scenario times, and a merge of its results | The operation in the study |
| `MODULE/OUTAGES`, `MODULE/CAPACITY` | A calculation without a branch | None. A new attempt calculates again. |
| `MODULE/CHECK` | [One question](#checks-with-a-module) to a module | None. A new attempt asks again. |

- **Scenario times:** a calculation has one run for each different set of inputs in the period of the study. Thus each time at which an input of the [context](contexts.md#resolution-of-a-context) changes is a scenario time. This includes the start and the end of a [version of a boundary or of common data](contexts.md#versions-of-boundaries-and-common-data) that the context uses. Results do not add a time. A time at which only the equipment or a boundary applies, for example in a gap of the hourly data, has no run. If the files of an hour have their time in the middle of the hour, the run has this time. For example, an hourly SSH and a quarter-hourly schedule give four times in each hour, and each run uses the SSH that applies. A study with one time has one run. The setting `nmm.calculations.max-times` limits the times. With its default, a month with quarter hours (2976) is possible.
- **Validation:** the step is successful if no result has the severity that [stops an action](validation.md#rule-sets), or a higher one. The step fails if data that a quality gate needs is missing, or if no set of shapes applies to the data. Without this rule, a validation that examined nothing would look like a success. A report with an error is never a complete report, because the reason can be a stop of the store or of the database. It counts as an [interruption](#leases-and-interruptions).
- **Modules:** a step uses the same class as a calculation of a user. It needs all scenario times with a result, or one of them with `"require": "ONE"`. If this condition does not apply, the engine saves nothing.
- **Module without an answer:** the step waits for a maximum of 5 minutes, for example during a restart of the module. Then it has a technical failure.
- **Failure of a module:** the text of the module does not tell its reason. Thus the engine looks for signs of a stop. All other failures of a module are results. These signs make the failure an interruption:
  - The module does not know the calculation now.
  - The temporary branch disappeared.
  - The service answered a request of this calculation with a status of 500 or higher.
- **Result:** the row contains only numbers, for example the number of violations, of the times and the highest loading. The complete report about outages or the capacity stays in memory, as for each [calculation](power-flow.md#calculations-in-the-nmm-service).
- **Limits:** the calculations of a run do not count for the limit of the user. But the person who started the run [can see them](power-flow.md#interface-for-calculations) in the list of the calculations.

A module cannot have the name `service` or `person`, because these names belong to the engine. The service does not start with such a name.

Covers:
- `req~workflow-tasks~1`
- `req~workflow-data~1`

Needs: impl, utest

### Checks with a Module
`dsn~workflow-checks~1`

Status: approved

The task `MODULE/CHECK` asks a module one question. The definition contains the possible answers:

```json
{"id": "solution", "title": "Is there a power flow result?", "task": "solution/CHECK",
 "answers": [
   {"name": "complete", "title": "Each scenario time has a result"},
   {"name": "missing", "title": "Results are missing or old", "remark": true}
 ]}
```

| Member of an answer | Rule |
|---|---|
| `name` | A small letter first. Then small letters, digits, points and hyphens can follow. The maximum is 40 characters. It is different from `done` and `failed`, and each name occurs one time. |
| `title` | The text that persons see as the status of the step |
| `remark` | With `true`, the answer is a [remark](#success-with-remarks). The default is `false`. |

A step after the check names the answers that it needs, for example `"after": [{"step": "solution", "on": ["missing"]}]`. The word `done` applies to each answer. An unknown name in `on` is an error when a person saves the definition. If no step needs the answer, the steps after the check are skipped, and the run continues to its end.

The step can have the members `authorities` and `parameters`, but not `resultAuthority`, `require` and `status`. It does these actions:

1. It reads the newest commit of the branch, and finds the [scenario times](#tasks) of the study. Their number can be zero.
2. It makes a [key](power-flow.md#keys-for-calculations) that can only read this commit.
3. It sends one request to the module, with the header `Content-Length`. A small server cannot read a body without this header. The [interface of a module](power-flow.md#interface-of-a-module) contains an example.
4. It ends the key, and stores the answer, the text and the values in the result of the step.

| Reply of the module | Effect |
|---|---|
| An answer that is in the definition | The step is `DONE`. The history shows the title of the answer. |
| A different answer | The step is `FAILED`. The text names this answer and the permitted ones. |
| Status 400 to 499 | The step is `FAILED` with the text of the module. The status 429 is an exception, see the next line. |
| Status 429 | The service has too many requests of this person now. The step asks again, as without a connection. |
| Status 500 or higher | If the service itself gave such a status to this key, it is an [interruption](#leases-and-interruptions). Otherwise it is a technical failure. |
| No connection | The step tries again, but not longer than `nmm.calculations.workflow-wait`. Then it is a technical failure. |
| No reply before the end of `nmm.calculations.check-timeout` | A technical failure |
| A reply that is larger than `nmm.calculations.max-check-answer` | The step is `FAILED`. The text names the setting. Thus an error in one module cannot fill the memory or the database. |

The service reads the reply as JSON, and it does not examine the header `Content-Type`. A small server often sends no type or a different one.

A check is not a calculation. Thus it is not in the lists of the calculations, and `POST /{dataset}/calculations` rejects the function `CHECK`. The form for a calculation does not show a module that has only this function.

We compared three interfaces for a check:

| Interface | Advantage | Disadvantage |
|---|---|---|
| The interface of a calculation, with start, status and stop | It exists | The module needs a memory, threads and a status that waits. The service must combine the answers of all scenario times. |
| **One request with its answer** | A module is one function. A stop of the module loses nothing, because the step asks again. | One connection stays open during the check |
| The module asks for its tasks ([concept](../studies/workflows-and-modules.md#modules)) | The module needs no address | Accounts, a queue and a page for modules do not exist yet |

The request and the answer contain nothing about the connection. Thus the third interface can use the same content later.

We also compared the forms of the answers in a definition. A separate member next to `on` needs a rule for two members that disagree. If "no" were a failure of the step, a check could have only two answers. The history would also show a normal case as an error.

Covers:
- `req~workflow-checks~1`

Needs: impl, utest

### Success with Remarks
`dsn~workflow-remarks~1`

Status: approved

A run with the status `DONE` has remarks in these two cases:

- A step is `FAILED`, and a different step handled this failure.
- The answer of a check has the mark `remark`.

The member `reason` of the run then contains the title and the name of the status of each such step, in their sequence. For example: "Rules of the profiles: The data has errors, or the validation is not complete." If the engine itself ended the step, its text follows, for example that the time limit ended. The other texts come only from the definition. Thus all users who see the run can read them. A text of a module, of a validation or of the store is only in the step. Without a remark, `reason` stays empty.

If the definition has no name for the failure of a step, the word "failed" replaces it.

The history shows the name `end.remarks` in the place of `end.done`. There is no new status. Thus the filters, the present clients, and the runs in the database stay valid.

Covers:
- `req~workflow-remarks~1`

Needs: impl, utest

### Cancel and Continue
`dsn~workflow-cancel~2`

Status: approved

**Cancel.** One transaction sets the run and all open steps to `STOPPED`. The answer does not wait for anything else. Then the engine closes the steps. A cancel after the end of the run has no effect.

**Close a step.** An old attempt can still operate, for example in a server that was frozen. This is possible after a cancel, a time limit, or the end of the lease. Thus the engine closes each step that ended as `FAILED` or `STOPPED` and had an attempt. It does these actions in the background:

1. It interrupts its own work for the step. A different server finds the end when it renews its leases.
2. It opens the operation with a higher attempt. After this, no data can arrive. If the commit came first, the row of the step shows it.
3. If there is such a commit, it does the actions that follow it, with the permissions of the workflow. Thus a study is complete also after a late cancel. If this is not possible, the history tells it.
4. It ends the key, deletes the temporary branch, and stops the calculations in the module.

Actions 3 and 4 have their own threads. Thus a store or a module without an answer has no effect on other steps.

Until action 2 is complete, no step starts on this branch. This also applies to the next run. Without this rule, an old result could arrive during a different step. The page shows the reason for the wait. If the server stops, a different one or the next start repeats these actions.

**Continue.** This is possible for a run with the status `FAILED` or `STOPPED`, if no other run operates on the branch. Steps that are `DONE` stay. All others start from `WAITING`, with new counters for their failures and with the newest data. A failure with a step that handled it also stays. With the member `from`, the named step and all steps after it get a new round. This is also possible after a run with the status `DONE`, and there also for a step that failed. A step with the task `COPY` cannot get a new round, because its dataset exists.

A run continues with its own copy of the definition. To use a newer definition, the user starts a new run. With a login, the definition of the run must still have its [approval](#approval-of-definitions).

Covers:
- `req~workflow-cancel~1`
- `req~workflow-continue~1`

Needs: impl, utest

### Rights of a Run
`dsn~workflow-rights~3`

Status: approved

A workflow is a user of its own. Its [permissions](login.md#permissions) have the subject `workflow:NAME`. It has no role and no group. Thus a new workflow can read and change nothing. It has the rights "Read" and "Edit", and never "Approve". Thus a workflow cannot change a protected branch.

The person who starts the run is only the author of its commits. Thus the rule for the [approval of own changes](login.md#approval-of-own-changes) also applies to changes that a person makes with a workflow. "Continue" by a different person does not change the author. In the [security log](security-log.md), the requests of a module name the workflow and this person.

| Action | Right |
|---|---|
| Read the definitions | "Read" |
| Change a definition | "Configure" |
| Give permissions to a workflow, and approve its definition | "Grant" |
| Start or continue a run | "Edit" |
| Cancel a run | "Edit" for the person who started or continued it, and "Configure" for all runs of the dataset |

There is no special permission to start a workflow. The right "Edit" is sufficient, because the person gets no data and no power from the start. If a workflow saves results, the person must also have the permission to change some data of the dataset. Without this rule, a reader could occupy the branch with long calculations. For the first examination of a new study, the service uses the permissions of the person. The copy itself has those of the workflow.

At the start and at "Continue", the service examines these permissions of the workflow. A step without them does not start:

| Step | Necessary permissions of the workflow |
|---|---|
| With authorities | Read data of each authority |
| With a module | Read the profiles EQ and SSH. A check sees only the data that the workflow can read. |
| `MODULE/POWER_FLOW` | Create, change and delete the data of the solution profile (`nmm.solution-profile`) for the authority of the result. For grids with connectivity nodes, this also applies to the other result profiles. The page tells this, but the start does not need it. |

The service examines the table of the permissions again for each step and for each commit. The store applies them to each view and each commit. Thus a changed permission applies immediately. A study uses the entries of its [source](login.md#permissions-for-datasets).

The graph `cgmes:workflows` has the same [rule for graphs](login.md#permissions-for-graphs) as the other settings. Thus a SPARQL update cannot avoid the right "Configure".

A module gets a [key](power-flow.md#keys-for-calculations) as for a calculation, and no rights of its own.

**Without a login**, each workflow has all rights and needs no approval. If a person started the run without a login, and the service now has a login, the run fails.

**Update of an existing system:** no workflow has permissions after the update. Runs that ended stay. With a login, an open run fails at its next attempt. The page then shows the text "This run started before the workflow had its own permissions. Start a new run." The complete steps and their data stay, and nobody can continue the run. Without a login, open runs continue.

Covers:
- `req~workflow-rights~2`

Needs: impl, utest

### Approval of Definitions
`dsn~workflow-approval~2`

Status: approved

An approval contains the dataset, the name of the workflow and a hash. The hash is the SHA-256 of the name, the version identifier and the text of the definition. Thus an approval ends with each change. A workflow with a new name, or with the name of a deleted one, has no approval. If a user saves the same text again, the version identifier and the approval stay. If a user cancels a change or a deletion with "Undo", the old text gets a new version identifier. Thus it also needs a new approval.

The approvals are a part of the [versions of the permissions](login.md#versions-of-the-permissions). Thus the history shows who gave them. These rules apply:

- The administrator sends the hash of the definition that the page showed. If somebody changed the definition after this, the answer has the status 412.
- An approval needs at least one entry for the workflow in this dataset. Thus the administrator sees what the definition can use.
- A dataset has one approval for each workflow. The next one replaces it. An open run with the old definition then fails at its next step with a clear text.
- For a [supplied workflow](supplied-workflows.md#workflows-from-files), the hash contains an empty version identifier. Thus the approval ends if the file changes, and also if a user saves an own definition with this name.
- If somebody deletes a dataset, its approvals end. A new dataset with the same name needs new ones. Otherwise a supplied workflow, whose hash is the same in each dataset, would have an approval for data that no administrator saw.
- An approval for the master data also applies to the same definition in its studies.
- If a workflow loses its last entry, its approvals end. "Restore" of an old version of the permissions does not bring them back.

Covers:
- `req~workflow-approval~1`

Needs: impl, utest

### Visible Details of a Run
`dsn~workflow-details~2`

Status: approved

A user sees a run if this user can see its dataset. Before the copy, the source decides. The workflow can read more than the person who started it. Thus this person has no exception, except for the own inputs:

| Detail | Visible to |
|---|---|
| Inputs, and the values for the study | The person who started the run, and users who can read all data. "Continue" by a different person does not change this. |
| Texts of a module, of a validation and of the store | Users who can read all data. These texts can name equipment and authorities. All others see one general text. |
| Texts of the engine, for example about a time limit | All users of the run. In all texts, the service replaces the names of hidden data, as in its [error messages](login.md#permissions-in-all-interfaces). |
| Title of the answer of a check, the remarks, and why a step was skipped | All users of the run. They come from the definition. |
| Numbers of a result | Users who can read all data |
| Authorities and parameters of a calculation | The same users as for the inputs. Each reader of the dataset sees the messages of the commits, thus these messages do not contain the values. |
| Progress of a step, with its numbers | Users who can read all data, except for the texts of the engine. All others see only the status, because this is not a problem. |
| Identifiers of the calculation | The person who started the run, if this person can read all data |
| Reports and entries about imports | Each user who can read their data. The author is "workflow NAME, started by PERSON". Thus the rule that an author always sees the own report does not apply. |

A validation step examines only the data that the workflow can read. If there is more data, its result contains the member `limited`, and the page tells it.

At the start, a person can enter only authorities whose data this person can read. An authority that the person cannot read gives the same answer as an authority that does not exist.

A client also gets the permissions of a workflow. A user without the right "Grant" sees only the entries for data that this user can read, and the member `hasMore` tells if there are others.

Covers:
- `req~workflow-details~1`

Needs: impl, utest

### Interface for Workflows
`dsn~workflow-interface~5`

Status: approved

| Request | Right | Function |
|---|---|---|
| `GET /{dataset}/workflows` | Read | All definitions of the branch `main`. With a login, the member `access` contains the hash of the definition, its approval, the permissions and the missing permissions. The member `isSupplied` tells if the definition is a [supplied one](supplied-workflows.md#workflows-from-files). The list `problems` tells why it cannot start with the present configuration. |
| `PUT /{dataset}/workflows/{name}` | Configure | Save one definition. The answer to an incorrect one has the status 400 and the list `problems`. |
| `DELETE /{dataset}/workflows/{name}` | Configure | Delete the definition. Its runs stay. For a supplied workflow, the answer has the status 409. |
| `PUT /{dataset}/workflows/{name}/approval` | Grant | [Approve](#approval-of-definitions) the definition with the hash in the member `definition` |
| `POST /{dataset}/runs` | Edit | [Start a run](#start-of-a-run) with the members `workflow`, `branch`, `inputs` and `key` |
| `GET /runs` | Read | The runs of all visible datasets, from new to old. The parameters `dataset`, `branch`, `status` and `limit` select them. An answer never contains more runs than `nmm.engine.max-runs`. |
| `GET /runs/{id}?after=NUMBER` | Read | One run with its steps and its history. With `after`, the answer waits until there is a newer entry in the history, but not longer than `nmm.engine.status-wait`. |
| `GET /runs/events` | Read | [Messages](#messages-about-all-runs) about the status of all visible runs |
| `POST /runs/{id}/stop` | Edit or Configure | [Cancel](#cancel-and-continue) |
| `POST /runs/{id}/continue` | Edit | Continue, with the optional member `from` |

The requests for an editor are in [Examination of a Draft](#examination-of-a-draft).

A step of a run contains its `conditions`, from the copy of the definition in this run. Each one has the step before it, `on` with `done` or `failed`, and the titles of the answers. For a check, `answers` contains the titles of all possible answers. During a validation or a calculation, `count` tells how much is complete, for example `{"done":14,"total":24}`. The service updates it approximately each second. The [rules for the progress](#visible-details-of-a-run) apply to it.

The member `skipped` of a step tells the first condition that did not apply. For example: "Is there a power flow result? Each scenario time has a result." The text uses only titles and names from the definition.

The address of a run does not contain the dataset, because the dataset does not exist before the copy. Thus no dataset can have the name `runs`.

A user can have 20 open runs (`nmm.max-workflow-runs`). The next start or "Continue" gets the status 429. An action that does not agree with the status of the run gets the status 409. The service deletes a run 90 days after its end (`nmm.workflow-retention`). If somebody deletes a dataset, the service first cancels its open runs. After the deletion, it deletes all runs that are closed. A step on a deleted branch fails.

If the task `COPY` ends after it made the dataset, an empty dataset stays. "Continue" uses it again. The person of the run can also delete it. The store must first prove that this run made the present dataset, and the dataset must have no data.

Covers:
- `req~workflow-definition~3`
- `req~workflow-start~1`
- `req~workflow-limits~1`
- `req~workflow-rights~2`
- `req~workflow-approval~1`

Needs: impl, utest

### History of Runs
`dsn~workflow-history~1`

Status: approved

Each entry has a number that increases. A client reads the entries of one run after a number that it knows. It cannot miss one: each transaction that writes an entry first locks the run. Thus the entries of one run arrive in the sequence of their numbers.

This does not apply to the entries of different runs. A transaction can get a small number and end late. The [messages about all runs](#messages-about-all-runs) solve this with a second number. A long transaction of a different function, for example an import, has no effect on the readers of a run.

The entries contain the status names of the definition, failed attempts with their reasons, and the persons. They contain no data of the grid. The page of a run uses them now.

Covers:
- `req~workflow-history~1`

Needs: impl, utest

### Messages about All Runs
`dsn~workflow-events~1`

Status: approved

`GET /runs/events` starts a subscription with Server-Sent Events, as the [messages about changes](contexts.md#messages-about-changes) do:

| Message | Data | Meaning |
|---|---|---|
| `start` | `{"position":41}` | The subscription started after this position |
| `status` | `{"position":42,"run":"…","workflow":"basic-study","dataset":"tomorrow","branch":"main","step":"powerflow","type":"STEP_DONE","statusName":"Power flow calculated","commit":"…","at":"…"}` | One entry of the [history](#history-of-runs). An entry about the run has no `step`. Only `STEP_DONE` can have a `commit`. A step that a user stopped can also have a commit, but only the history of its run names it. |

A message contains no text of a module, no input and no person. The receiver reads more with `GET /runs/{id}` and its own rights.

**Interruption:** each message has its position as its identifier. A browser sends the last one automatically. A different client uses the parameter `since`, and `since=0` gives all entries that the service still has. Without a position, only new entries arrive. If the position is larger than the newest one, for example after the restore of a backup, the subscription starts at the newest one.

**Sequence:** the number of an entry is not sufficient, because a transaction can get a small number and end late. Thus each entry gets a second number, the position, after its transaction ended. One transaction after the other gives the positions, also if there is more than one server. A client that knows a position thus knows all entries before it. The entries of one run keep their sequence. No run waits for this. The service gives the positions only at the start of a subscription and while there is one, each `nmm.event-interval`.

**Rights:** a client gets a message only if its user can see the run, with the [same rule](#visible-details-of-a-run) as for the page of the run. The service examines this again for each message. If the service deleted a run, its messages do not arrive any more.

**Limits:** the end of a subscription, the empty comments and the largest number of clients are the same as for the messages about changes. All types of subscriptions count together. The setting `nmm.events.batch` limits the entries of one search in the database. The service keeps no entries after it sent them. Thus a client that reads old entries needs no more memory than the others. A client that does not read its messages does not stop the other clients, also at the end of its subscription.

A client also gets the empty comments while only runs that its user cannot see have new entries.

Without PostgreSQL there are no runs, and the answer has the status 503.

Covers:
- `req~workflow-events~1`

Needs: impl, utest

### Random Stops
`dsn~workflow-stops~1`

Status: approved

Two programs examine the [conditions](../adr/0032-operate-workflows-with-an-own-engine.md#conditions) of the decision:

| Program | Content | Duration |
|---|---|---|
| Unit test | Two engines on one PostgreSQL. The test ends their connections, freezes them, and stops their steps at random points. It also cancels and continues runs. | Approximately 10 seconds. The property `-Dseconds` selects a longer time. |
| `tests/containers/workflow-stops.py` | The complete system. It stops the container of the NMM service, of the store, of the database or of a module with the signal `KILL`, at random times. It also freezes a container for 3 to 14 seconds, which is longer than the lease. Then an old attempt awakes. | One minute of stops in each CI run, or a period that a person selects |

Each program shows its start value for the random numbers, thus a person can repeat it. After the stops, these conditions must apply:

- Each run ends without help, and with the expected status.
- Each complete step that changed data has exactly one commit, and each commit of an operation belongs to a step.
- After a cancel, no commit arrives after the engine closed the step.
- The data is equal to the data of a run without stops.
- Each [module for checks](#checks-with-a-module) gives the same answer as in a run without stops.
- No temporary branch, open calculation, open lease or step that is not closed stays.
- The database reports no deadlock.

A step fails after its third interruption. If the stops are near to each other, this is correct behavior. The program counts these cases separately and continues the run.

These are the results of the long tests with containers. All conditions applied:

| Date | Start value | Duration | Longest pause between two stops | Stops | Runs | Continued runs |
|---|---|---|---|---|---|---|
| 2026-12-28 | 20261228 | 20 minutes | 6 seconds | 176, none with a frozen container | 16 | 6 |
| 2026-12-28 | 77 | 8 minutes | 25 seconds | 30, none with a frozen container | 22 | 12 |
| 2026-12-29 | 20261229 | 20 minutes | 12 seconds | 107, and 36 of them froze a container | 42 | 18 |

The unit test also operated two times for 15 minutes on 2026-12-29, with the start values 4711 and 90210. It made 4913 runs and 2278 stops, and all conditions applied.

Covers:
- `req~workflow-recovery~1`
- `req~workflow-data~1`

Needs: utest

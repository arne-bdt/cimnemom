# Concept: Workflows and External Modules

Date: 2026-12-28

This document describes how cimnemom can do work in a sequence automatically, in master data and in scenarios. "Scenario" is the old name of a [study](../glossary.md) in this document. It also describes how an organization connects its own programs. An agent wrote it. It is not a specification. The specification of the first step is in [Workflows](../design/workflows.md).

- **Facts** about the present state name a file.
- **Decisions of the project owner** are only in the [next table](#decisions-of-the-project-owner).
- All other content is a **proposal**. The [open questions](#open-questions) need an answer of the project owner.

## Summary of the proposal

1. A workflow is a list of steps without loops. Steps can operate in parallel. A dataset contains its workflows, thus they have versions and a scenario gets a copy.
2. An own engine in the NMM service keeps each run in PostgreSQL. It has few functions, but it is [difficult code](#comparison). We do not add a BPMN engine or a rule engine.
3. Each step writes into its own temporary branch. After a success, one merge puts the result into the target. After a failure, nothing of this step stays.
4. The present modules stay as they are. New modules ask the service for their tasks. Thus they need no server and no open port.
5. The parameter form of a calculation also applies to a step of a workflow.
6. A diagram and an equal list show each workflow and each run.
7. A quality gate is a rule set with its own severities. A step can examine it, and the page of a scenario shows which gates it passes.

## Decisions of the project owner

These decisions are of 2026-12-28:

| Topic | Decision |
|---|---|
| Use | Workflows operate in master data and in scenarios (later named studies) |
| Engine | We continue with our own engine, after the [comparison](#comparison) |
| Power flow | Only in scenarios. Master data has no times and no power flow |
| Period | A scenario has a period of any length, from one time to a week. Each profile has its own times. The 24 hours in this document are only an example |
| First example | A scenario passes a sequence of named statuses. Each status is an event |
| Configuration | Users configure workflows as diagrams in the web interface |
| Operation | An overview shows the workflows in progress, and a user can cancel them. A diagram shows the progress |
| Modules | They are easy to register, get rights, and are usable in workflows. They can get users of their own with their own rights |
| Parameters | The parameter forms of the calculation modules also operate in workflows and for other modules |
| Integration | A TSO or a DSO can use its own modules, with good documents and little work |
| Severities of rules | An administrator can change the severity of a single rule in the web interface, for example for "ready for power flow". This is a permission of its own. At first, only the administrator has it |
| Quality gates | A user sees which gate the data passes at each step. This function comes before the notebooks |
| Limits | 1 MB for a query is too small for modules. A limit for each role is a possible solution |
| Time series | Values from files come first |
| Mapping of time series | The profile TSM is not internal. Other services can use it |

## Present state

| Fact | Source |
|---|---|
| The configuration contains the name and the address of each module. There is no registration at runtime | `src/nmm/java/io/github/arnebdt/cimnemom/nmm/calculation/ModuleClient.java` |
| A module describes itself, and the page makes the form from this description | [Interface of a module](../design/power-flow.md#interface-of-a-module) |
| The functions are a fixed list: `POWER_FLOW`, `OUTAGES`, `CAPACITY` | `ModuleClient.java` |
| A module gets a key. It can read one commit and write into one temporary branch, with the permissions of the user | [Keys](../design/power-flow.md#keys-for-calculations), `src/nmm/java/io/github/arnebdt/cimnemom/nmm/access/CalculationKeys.java` |
| WF1 is complete: definitions, engine, tasks, interface and pages | [Service](../design/workflows.md), [pages](../design/web-interface-workflows.md) |
| Calculations and keys are only in memory. A restart deletes them | [Calculations](../design/power-flow.md#calculations-in-the-nmm-service) |
| A calculation of many times has the status `DONE` if one time has a result | `Calculations.java` |
| Temporary branches are in the memory of one store. They disappear after a restart, or after 24 hours without use | [Temporary branches](../design/versions.md#temporary-branches) |
| A rule set has one lowest severity for all of its shapes. It can disable a shape, but not change its severity | [Rule sets](../design/validation.md#rule-sets) |
| A query can have 1 MB, and an update 64 MB. The service examines this before the login, thus the limits are equal for all users | [Limits](../design/operation.md#limits-for-requests) |
| The subscriptions for messages belong to one dataset | `src/nmm/java/io/github/arnebdt/cimnemom/nmm/web/ContextEvents.java` |
| Validations are in PostgreSQL and continue after a restart | `src/nmm/java/io/github/arnebdt/cimnemom/nmm/validation/Validations.java` |
| A program can log in with a token of the login server | [Login](../design/login.md#login-with-openid-connect) |
| Only one `store` and one `nmm` can be active | [Deployment](../arc42/07-deployment.md#one-active-container) |

There is no time control, no sequence of tasks, and no free status of a scenario.

## The first example as a workflow

| Status of the example | Step that sets it | What exists |
|---|---|---|
| – | `copy`: make the scenario | [Copy of the data](../design/studies.md#copy-of-the-data). It contains only the hours that exist in the source |
| "Master data imported" | `hours`: make SSH for each of the 24 hours from the incomplete SSH | Nothing. It is step TS10 of the [time series](time-series.md#steps) |
| "Schedules imported" | `schedules`: import a group of time series | Only the [concept](time-series.md). The first source is a file |
| "Outage planning imported" | `outages`: a module of the TSO writes SSH values | Nothing. This is the first task for the new interface |
| "Topology generated" | `topology`: make TP from EQ and SSH | Nothing separate. The PowSyBl module calculates TP during a power flow |
| "SHACL for power flow successful" or "… failed" | `rules`: examine a [quality gate](#quality-gates) | [Rule sets](../design/validation.md#rule-sets), without own severities |
| "Power flow calculated" or "Power flow failed" | `powerflow`: a calculation module | Two modules |
| "Scenario initialization complete" or "… failed" | The end of the run | Nothing |

```mermaid
flowchart LR
  copy[Copy master data] --> hours[Make the hours] --> schedules[Import schedules] --> outages[Import outages] --> topology[Generate TP] --> rules{Validate rules}
  rules -- success --> powerflow[Power flow] -- success --> complete([Initialization complete])
  rules -- failure --> failed([Initialization failed])
  powerflow -- failure --> failed
```

**Make the hours.** The task `HOURS` takes one SSH of each authority in the source as the template. By default, this is the newest one that applies at the start of the period. The user can select a different one. By the [rules for master data](master-data-and-scenarios.md#rules-of-the-project-owner), such a source has no SSH. The template then comes from a [different origin](master-data-and-scenarios.md#object-registry-and-mapping-of-time-series). The task writes a copy for each time slot of the period, with its own scenario time and information, in one commit. The links to EQ and to the other inputs stay the same. It never replaces an hour that exists. The service counts the hours in UTC, thus a local day can have 23 or 25.

There are two ways to connect the tasks:

| Way | Advantage | Disadvantage |
|---|---|---|
| Each system listens for a status and sets the next one | The systems are independent | Nobody knows the complete sequence. Thus no diagram, no cancel and no time limit are possible |
| **One workflow starts each step and publishes each status (recommended)** | One place shows and controls everything | The workflow must know all steps |

## An example for master data

A planner finished a project and wants to submit it:

```mermaid
flowchart LR
  start([Project submitted]) --> rules[Rules for the equipment] & links[Rules for the references]
  rules -- success --> review[Make a change set]
  links -- success --> review
  review --> person{A model manager decides}
  person -- approved --> merged([In the master data])
  person -- rejected --> back([Back to the planner])
```

- The two rule sets operate at the same time. After a failure, nobody must review the project.
- The engine never merges into official data. The person who approves the [change set](../design/reviews.md) does this.
- The first version (WF1) does only the rules, and a person starts it. The change set, the decision and the automatic start are in [WF6](#sequence-of-wf6).

Two rules of the project owner make master data different from a scenario. It has no times, thus a step has no list of hours. It has no power flow, thus such a step is an error when somebody saves the definition.

## The definition of a workflow

### Parts of a definition

| Part | Rule |
|---|---|
| Type | The type of the datasets in which it operates: master data or scenario |
| Trigger | Manual (also through HTTP), a new scenario, a submitted project, a new commit, or a time with a time zone |
| Input | A value that the user selects at the start, for example the period. It has a name, a type and a default. A step refers to it |
| Step | It has an identifier, a title, a task, parameters, a time limit and the names of its two statuses |
| Task | A function of the service or of a module |
| Sequence | A step names the steps before it, and if it needs their success or their failure |
| Parallel steps | Two steps after the same step start together. A step with more than one step before it waits for all of them |
| Repetition | A number of attempts and a pause. It applies only to technical failures, for example no answer. A power flow without a solution is a result |
| Time limit | For each step, and for the complete run |

A step whose path does not apply is skipped. The success or the failure of a quality gate selects the path, thus no other condition is necessary at first. Loops are not possible. A workflow has a maximum of 50 steps (assumption).

The functions of the service are: copy, hours, import of series, validation, SPARQL update, and a proposal for a [review](../design/reviews.md). The study about the [archive](delivery-archive.md#workflow-steps-and-external-modules) adds more.

**Inputs of a run.** The page "New scenario" and the button "Start" show the inputs with the same form as the parameters of a module. The run stores the values. For a scheduled start, each input needs a default, for example "tomorrow".

A failure without a path stops the run. The status for an incomplete result is a choice of the step: `"require": "ALL"` or `"require": "ONE"` tells how many scenario times must have a result.

### Technical status and free name

The service needs fixed statuses for its decisions: `WAITING`, `RUNNING`, `DONE`, `FAILED`, `SKIPPED`, `STOPPED`. The free names, for example "Schedules imported", are texts for persons and for events. The run shows the name of the last completed step. If steps operate in parallel, the page shows all of their names.

A step can also be complete with warnings. For example, it reports references that have no target.

### Location and versions

| Option | Advantage | Disadvantage |
|---|---|---|
| A table in the database of the NMM service | A change makes no commit | Needs its own versions, copies into scenarios, and permissions |
| **A graph in the dataset, for example `cgmes:workflows` (recommended)** | Versions, branches, history and backup exist. Rule sets use the same method | A change of a workflow is a commit in the dataset |

Each definition is one JSON text in this graph. SPARQL cannot query single steps. But a merge can never mix two versions of one workflow, because the text is one value.

A run keeps a copy of its definition. Thus a later change has no effect on a run in progress. The scenario must get a copy of the graph. This is a change of the present copy. For a new scenario, the engine reads the definition from the source, because the first step makes the scenario.

A **template** is a definition in the master data that applies to new scenarios. The user selects it on the page "Scenarios". The product supplies one example. "One workflow for each scenario" then means: a scenario can contain many definitions, but only one run changes a branch at a time. A second run waits.

### A complete example

```json
{
  "format": 1,
  "name": "scenario-initialization",
  "title": "Prepare a scenario for the power flow",
  "appliesTo": "SCENARIO",
  "triggers": [{"type": "NEW_SCENARIO"}, {"type": "MANUAL"}],
  "inputs": [
    {"name": "period", "title": "Period", "type": "PERIOD", "default": "TOMORROW"},
    {"name": "authorities", "title": "Authorities", "type": "AUTHORITIES", "default": "ALL"}
  ],
  "timeLimit": "PT3H",
  "steps": [
    {"id": "copy", "title": "Copy master data", "task": "service/COPY",
     "parameters": {"period": {"input": "period"}, "authorities": {"input": "authorities"}}},
    {"id": "hours", "title": "Make the hours", "task": "service/HOURS",
     "after": [{"step": "copy"}],
     "parameters": {"profile": "SSH", "period": {"input": "period"}},
     "status": {"done": "Master data imported"}},
    {"id": "schedules", "title": "Import schedules", "task": "service/SERIES_IMPORT",
     "after": [{"step": "hours"}],
     "parameters": {"group": "forecast", "selection": "LATEST"},
     "attempts": 3, "pause": "PT1M", "timeLimit": "PT20M",
     "status": {"done": "Schedules imported"}},
    {"id": "outages", "title": "Import outages", "task": "outage-planning/IMPORT_OUTAGES",
     "after": [{"step": "schedules"}],
     "parameters": {"plan": "APPROVED"},
     "attempts": 3, "pause": "PT1M", "timeLimit": "PT20M",
     "status": {"done": "Outage planning imported"}},
    {"id": "topology", "title": "Generate TP", "task": "topology/GENERATE_TP",
     "after": [{"step": "outages"}],
     "status": {"done": "Topology generated"}},
    {"id": "rules", "title": "Rules for the power flow", "task": "service/VALIDATE",
     "after": [{"step": "topology"}],
     "parameters": {"ruleSet": "ready-for-power-flow"},
     "status": {"done": "SHACL for power flow successful", "failed": "SHACL for power flow failed"}},
    {"id": "powerflow", "title": "Power flow", "task": "powsybl/POWER_FLOW",
     "after": [{"step": "rules"}],
     "parameters": {}, "require": "ALL", "timeLimit": "PT1H",
     "status": {"done": "Power flow calculated", "failed": "Power flow failed"}}
  ],
  "end": {"done": "Scenario initialization complete", "failed": "Scenario initialization failed"}
}
```

The modules `outage-planning` and `topology` do not exist. In the first version, a user leaves out the steps whose tasks do not exist.

## How a step writes data

1. The engine opens the [operation](../design/versions.md#named-operations) of the step in the store. If an earlier attempt already made the commit, the step is complete.
2. If not, it reads the newest commit of the target. This commit is the input of the step. Then the engine makes a temporary branch and a key, as for a calculation today.
3. The task writes its result into the temporary branch.
4. The engine merges the branch into the target with one commit. The store examines at this moment that no newer attempt exists. The message contains the run and the step.
5. The engine waits until the store saved the commit permanently. Then it stores the new status and sends the event.

| Alternative | Why we do not recommend it |
|---|---|
| Each task writes directly into the target | Users see incomplete results, and a failure leaves half of them |
| One temporary branch for the complete run | It disappears after a restart. Users see nothing before the end |

The recommended way has two disadvantages. Users see a scenario between two steps, and complete steps stay after a failure. Thus the page shows a notice during a run.

**Return after a failure.** The page offers "Undo the commits of this run". It is a [revert](../design/versions.md#three-way-merge) of only these commits, and not of the work of other users. A preview first shows the changes. If a user changed one of the values later, it is a conflict, and the present [choices](../design/versions.md#choices-for-a-revert) apply. The right "Edit" is necessary, and the permissions for all data of the revert.

**Tasks without a branch.** Some tasks only read, for example a validation. Others change a different system or the [delivery archive](delivery-archive.md). They get no temporary branch and make no commit. After a cancel, their complete work stays. A repetition must find it and continue.

| Case | Reaction |
|---|---|
| A task fails half way | The engine deletes its temporary branch. The target does not change |
| A user or a parallel step changed the same value | The merge has a conflict, and the step fails. The user can continue from this step |
| A user changes other values during the run | The merge combines the changes. The next step reads them |
| The target is protected, for example `main` of official master data | The engine never merges into it. The workflow uses a separate branch, and its last step makes a change set for a review |
| The target needs a migration to new profile versions | The step waits. The rules are in the document about [migration](schema-migration.md#activation-during-work) |

Each step reads the newest commit at its start. A parallel step can make a commit before or after this moment. Thus parallel steps must not need the results of each other.

## Restart, repetition and cancel

The design contains the [states of a run](../design/workflows.md#runs-and-their-states), the [leases](../design/workflows.md#leases-and-interruptions), the [cancel and the continuation](../design/workflows.md#cancel-and-continue). These rules also apply to all later steps of this study:

- **Restart.** Complete steps stay complete. An open step starts again from its beginning. This is the cost of the simple solution, for example for a long optimization.
- **No double commit.** The store knows the [name of each operation](../design/versions.md#named-operations). It accepts one commit for this name, and only from the newest attempt.
- **No double effect in other systems.** A task contains a value that is the same for each attempt of a step. A module that changes a different system uses it to find a repetition.
- **Triggers.** After a stop of the service, missed times start only one run. A commit of a workflow does not start the same workflow.
- **More than one server.** Each server can do each step. A step belongs to one server for a limited period. Temporary branches are in one store, thus this server also does the merge.

## Quality gates

Some published rules are too strict for some purposes. A grid can be ready for a power flow and not for a short-circuit calculation. A quality gate answers one such question. The design is in [quality gates](../design/validation.md#quality-gates) and [own severities](../design/validation.md#own-severities), and its right is in [right for the rules](../design/login.md#right-for-the-rules).

**Alternative:** a changed copy of each SHACL file. This needs no new function. But each new publication then needs a new copy, and nobody sees the difference.

A step with the task `service/VALIDATE` examines one gate. For two gates, a workflow has two steps. Thus the example can also show "ready for short circuit" without a stop of the run.

## The engine

### Is a rule engine the right tool?

No, not for the sequence. The project owner does not need the rule engine ZEN. A rule engine such as [Drools](https://docs.drools.org/latest/drools-docs/drools/introduction/index.html) draws conclusions from facts and rules. It answers "which rules apply to this data?". A workflow engine answers "what is the next step, and what occurs after a restart?". It needs a permanent state, timers, repetition and cancel.

cimnemom already has a tool for rules about data: SHACL. A step that examines a quality gate, with one path for success and one for failure, is sufficient for the examples. SHACL is an open standard that the users already need.

### Comparison

We tested prototypes on 2026-12-28 with Java 25, Spring Boot 4.2.1 and PostgreSQL 18. Each one did the first example with simulated steps and an external worker in Python. Other work used the computer, thus all times are approximate.

| Product | License | Additional containers | Stop with `kill -9` | Cancel | Definitions of users |
|---|---|---|---|---|---|
| **Own engine (selected)** | Part of cimnemom | 0 | Continues | Stops the step and the worker | Safe, only data |
| [Operaton](https://github.com/operaton/operaton/releases) 2.2.3 | Apache 2.0 | 0 | Continues | Stops the step and the worker | Safe only if the service makes the BPMN |
| [DBOS](https://github.com/dbos-inc/dbos-transact-java) 1.4.0 | MIT | 0 | Continues, but only on the same server | A step in progress runs to its end | Safe with our own interpreter |
| [Flowable](https://github.com/flowable/flowable-engine/releases) 8.0.0 | Apache 2.0 | 0 | Continues only after a change of the settings | The worker learns it at its end | As Operaton |
| [Temporal](https://github.com/temporalio/temporal) 1.33.0 | MIT | 1 | Continues, also on a different server | Stops the step and the worker | Safe with our own interpreter |
| [Conductor](https://github.com/conductor-oss/conductor) 3.34.12 | Apache 2.0 | 1 | Continues | Stops the step and the worker | Not safe with the default settings: a script operated as `root` |

We then tested the best three again with the same memory limit, the same stops and the same search for complete work:

| Test | Own engine | Operaton | DBOS |
|---|---|---|---|
| 12 stops at random times | Complete | Complete | Complete |
| Service and database stop together | Complete | Complete | Complete |
| Three stops during one step | Run fails | Complete | Complete |
| A step that always stops the service | Run fails after 3 | No end after 8 | No end after 8, limit 100 |
| One of two servers disappears | Complete | Complete | Waits for this server |
| Memory after three runs | 254 MB | 504 to 535 MB | 256 to 274 MB |
| 840 values, 20 at the same time (8 s of work) | 13 to 15 s | 27 to 29 s | 22 to 27 s |

**Result.** The engines are almost equal after a stop. No engine makes a commit exactly one time: without a search for the run and the step, all three saved the data two times. The store must also reject a late merge of an old attempt.

**Operaton is the best existing product.** It has timers, tasks for persons and history. It is suitable only if all steps are external tasks. Its disadvantages are:

- Its interface permits [programs on the server](https://docs.operaton.org/docs/documentation/user-guide/security/) in a definition. Thus users can never upload BPMN.
- BPMN has no maximum for parallel work. The service must make parallel lanes.
- Its [list of environments](https://docs.operaton.org/docs/documentation/introduction/supported-environments/) contains PostgreSQL 14 to 16. A new version of Spring Boot can need a wait for Operaton.

**Why an own engine?** Each product leaves the same work to us: format, editor, temporary branch, key, permission, merge, events and accounts of modules. An existing engine replaces approximately 1200 lines of our code. But it adds a second model, tables and updates. The prototype already operates with two servers and contains a decision of a person.

**The disadvantage.** These 1200 lines are difficult. The prototype had 14 errors, and tests found 8 of them. No community helps us with rare errors. Thus the [conditions of ADR 32](../adr/0032-operate-workflows-with-an-own-engine.md#conditions) apply.

**When we change the decision.** We select Operaton if users need workflows in workflows, compensation, tasks for persons with deputies, or the exchange of BPMN models. We also change if the random test continues to find errors. The condition about definitions and modules keeps this change small. Temporal is better for many servers and steps of many hours.

**Not tested:** operation for many days, updates of an engine, backup during a run, and real merges in the store.

Camunda 8 needs a [commercial license](https://docs.camunda.io/docs/self-managed/components/orchestration-cluster/core-settings/configuration/licensing/). Restate does not keep its [state](https://docs.restate.dev/server/overview) in PostgreSQL. [CIB seven](https://github.com/cibseven/cibseven/releases) is similar to Operaton.

The [decision](../adr/0032-operate-workflows-with-an-own-engine.md) of the project owner is for the own engine.

### BPMN or an own format

BPMN 2.0 is an open standard with many tools, but an imported model could contain functions that the service does not support. Thus we recommend the small format and publish a [JSON Schema](https://json-schema.org/specification) for it. An export to BPMN is possible later, because each part has an equal symbol.

## The web interface

### Diagram library

The decision is in [ADR 34](../adr/0034-draw-workflows-with-svelte-flow.md): [Svelte Flow](https://www.npmjs.com/package/@xyflow/svelte) 2.1.0 (MIT). It needs Svelte 5.25 or later, and we use 5.63. Our own Carbon components can be the nodes. There are two alternatives:

- [bpmn-js](https://github.com/bpmn-io/bpmn-js) draws only BPMN and does not use Svelte. Its [license](https://github.com/bpmn-io/bpmn-js/blob/main/LICENSE) does not permit users to hide the watermark.
- An own SVG is sufficient for the progress, but an editor is much work.

Svelte Flow shows a small link to its project. Its [source](https://github.com/xyflow/xyflow/blob/main/packages/svelte/src/lib/container/SvelteFlow/types.ts) permits users to hide it only with a subscription. We keep the link.

The keyboard can [select and move nodes](https://svelteflow.dev/whats-new/2025-05-14), and texts for screen readers are configurable. We found no statement that a user can make each connection with the keyboard. Thus the diagram alone is not sufficient.

### Pages

| Page | Content |
|---|---|
| Workflows of a dataset | The definitions, "Start", and "Edit" for administrators |
| Editor | The diagram and next to it the form of the selected step |
| Your workflows | All runs that the user can see, with status, duration, progress and "Cancel". It extends the idea of the page "Your calculations" |
| One run | The diagram with the status of each step. A step opens its report, its commit or its calculation |

**The list is equal to the diagram.** Each page has a table of the steps. A user selects the steps before a step from a list. All functions operate there, also without a mouse. Colors always have a text or a symbol.

The service does not store positions. The page calculates the layout from the sequence. Thus a moved box makes no commit, and an uploaded definition also gets a good diagram.

## Modules

### From a calculation to a task

The present interface already contains almost everything: a description, a start, a status with waiting, a stop, a key and a result branch. The proposal adds a second version beside it.

| Part | Version 1 (today) | Version 2 (proposal) |
|---|---|---|
| Function | Three fixed names | Free names with a title, the profiles that it reads and writes, and its result type |
| Connection | The service calls the module | The module asks for tasks |
| Result | Lists for power flows | The same lists, and also general values, messages and tables |
| Failure | A text | A text and the type: `TECHNICAL` or `RESULT` |

**PowSyBl and Sparlectra do not change.** An adapter in the service shows each version 1 function as a task. Three facts from the code are important:

- The PowSyBl module rejects unknown members of a request (`src/powsybl/resources/powsybl.properties`). Thus version 1 requests must stay exactly the same.
- The service knows the functions as a Java `enum`. It must become a text before a module can have a free function name.
- `Calculations.java` contains the branch, the key, the waiting and the stop. We move this part into a class that calculations and workflows use together.

A version 1 failure does not tell its type. Thus the engine uses [signs that it sees itself](../design/workflows.md#tasks), for example an error that the service gave to the module.

### Who calls whom?

| Option | Advantage | Disadvantage |
|---|---|---|
| The service calls the module (today) | Quick start. Two modules use it | The module must be a server. The operator must open the network and configure an address. An address from a user could lead to internal systems |
| **The module asks for its tasks (recommended for new modules)** | A script with an HTTP client is sufficient. It operates behind a firewall, and registration needs no address | We maintain two ways. A waiting module keeps one request open |

| Request | Function |
|---|---|
| `PUT /modules/{name}/description` | The module describes itself at its start |
| `POST /modules/{name}/tasks/next` | Get the next task. The answer waits for 20 seconds at most, and is then 204 |
| `POST {address of the task}/status` | Report the status, the progress and the result. The answer tells if the module must stop |

**More than one server.** The open tasks are in the common database. Thus each server can give out each task, and a module needs only one address for its connection. But the temporary branch is on one [scenario server](size-and-scenario-servers.md). Each task thus contains the **address** for all of its other requests. With one server, it is the usual address. With several servers, it is a path of the proxy for this server. A module must always use it, already in the first release of version 2. Otherwise, each module needs a change later.

The requests for data stay the same as today: the context, SPARQL queries, and the import in CIMXML or Jelly. We add one: a SPARQL update in the temporary branch of the task. A module that changes 20 switches then sends only 20 values. A difference model is not suitable here, because it is an error after [other changes](../design/model-exchange.md#import-of-a-difference-model) of the data.

The report is also the sign of life. If it is missing for some minutes, the step has a technical failure. The page of the modules shows the last contact.

### Registration, identity and rights

1. An administrator adds the name of the module on a page and selects its functions and datasets.
2. The administrator makes a client in the login server. Keycloak supports [service accounts](https://www.keycloak.org/docs/latest/server_admin/index.html) for programs.
3. The administrator gives the module [permissions](../design/login.md#permissions) for authorities and profiles. The subject is new: `module:outage-planning`, next to `user:` and `group:`.
4. The module logs in and describes itself. The administrator confirms this description: the functions, the profiles that each function reads and writes, and a link to its page.

The service stores the confirmed description. An addition to it has no effect until a new confirmation. A link must use HTTPS and a host that the administrator entered.

The configuration file stays for version 1 modules. They need no account, because the service calls them. But they also get permissions, for example `module:powsybl`.

**Whose rights apply?**

| Work | Rights | Reason |
|---|---|---|
| Single calculation | The user, as today | – |
| Step with a module | The module | It operates also at night, and a module can get rights of its own. The history shows the module and the person |
| Step with a function of the service, started by a person | This person | A free SPARQL update could otherwise change all data |
| The same step, started by a time or a commit | The subject `workflow:NAME`. An administrator gives it permissions, and it has none at first | Nobody is logged in, and the roles of a person are only in the login server |

The project owner decided later that a workflow always gets [its own user](#own-user-of-a-workflow). This replaces "This person" in the third row.

The rights of a module have a disadvantage: a user can start a change that the user cannot make alone. These rules make it smaller:

- The right "Configure" is necessary to save a workflow, and "Edit" to start it. A model administrator does not have "Edit". To test a workflow, this person needs a [second role](../design/login.md#rights-of-the-roles), as for each other change of data today.
- A workflow with the trigger time or commit, and with a step that changes data, also needs an approval. The person needs the right "Approve" and permissions for the profiles that the workflow names. The rule for [own changes](../design/login.md#approval-of-own-changes) applies. Each change of the definition needs a new approval. A [migration package](schema-migration.md#trial-and-approval) uses the same rule.
- A SPARQL update names the profiles that it changes. The store rejects all other changes.
- The **key for each task stays**. The account only gets tasks. The key permits the inputs of one task and one temporary branch, and it ends with the task.
- The key permits changes only in the confirmed profiles of the function, and only if the module has the permission for them. Today, the key does not limit the profiles.
- A module reads the mapping TSM only if its confirmed function names this profile.

The graph with the workflows gets the same rule as the rule sets. All users of the dataset can read it, and only "Configure" can change it. This needs an entry in the fixed lists of `Grants.java` and `Studies.java`.

Without a login, all requests have all rights. Thus version 2 modules then operate only on the same computer.

**Size of a request.** Before the login, the service cannot know the role. Thus a fixed maximum applies first, for example 64 MB as for an update today. After the login, the limit of the role or of the module applies. An administrator can change it. The default stays 1 MB for users, and we propose 16 MB for modules (assumption).

### Parameters and own pages of a module

Today, the module supplies a list of parameters with types, groups and permitted values. The page makes a form with `src/ui/parts/Parameters.svelte`. The definition of a workflow keeps only the changed values, as the setting of a user does. The editor uses the same form.

We keep this list and add the types time, authority, profile and object. Thus one form is sufficient for calculations and workflows, and the two present modules do not change. The disadvantage is an own format. JSON Schema is better known, but it needs additional rules for groups and experts, and a second method beside the present one.

If a form is not sufficient, the description can contain a **link** to a page of the module. It opens in a new window and gets no token. An `iframe` can follow if there is a real need. It then needs a separate origin, the attribute `sandbox` and a list of permitted addresses.

### Events for other systems

| Method | Recommendation |
|---|---|
| Server-Sent Events | First. One subscription `GET /runs/events` contains all runs that the client can read. Thus a system also finds a scenario whose name it does not know |
| Webhook | Second. The body uses [CloudEvents 1.0.2](https://github.com/cloudevents/spec), and the signature uses [Standard Webhooks](https://github.com/standard-webhooks/standard-webhooks/blob/main/spec/standard-webhooks.md). Only an operator permits addresses, in the configuration. The service follows no redirects |
| Message broker | Not a part of the product. A small module can send the events to the broker of an organization |

A status event contains the dataset, the run, the step, the status name and the commit. It contains no grid data. The receiver reads the data with its own rights.

The service writes the event into the database together with the status, after the commit of the step. Each event has a number. After an interruption, a client continues with the last number, as in the present messages. With several servers, each server reads the same table. Thus a client gets each event one time. A client gets only the events of datasets that it can read.

### Outline of the tutorial

1. Start the demo and make an account for the module.
2. Describe one function with one parameter.
3. Get a task and print it.
4. Read the switches of the context with a SPARQL query.
5. Write the changed SSH values with a SPARQL update.
6. Report the progress and obey a stop.
7. Use the module in a workflow and see its status in the diagram.
8. Run the test kit.

This is the structure of the complete program. `send_update` and `report` use the address in the task. Only `read_plan` and `make_update` contain the work of the engineer. The other functions are short HTTP requests:

```python
call("PUT", "/modules/outage-planning/description", DESCRIPTION)
while True:
    task = call("POST", "/modules/outage-planning/tasks/next")
    if task is None:
        continue
    try:
        update = make_update(read_plan(task["parameters"]))
        send_update(task, update)
        report(task, "DONE", values=[{"name": "Outages", "value": "12"}])
    except ConnectionError as error:
        report(task, "FAILED", kind="TECHNICAL", message=str(error))
```

A module needs only HTTP, SPARQL and RDF. It needs no library of cimnemom.

### Test kit for modules

The kit is a container that plays the role of the service with a small constant grid. It can use parts of `tests/containers/modules.py`, which contains the functions for the present module tests. It examines these points:

- The description agrees with its JSON Schema.
- The module writes only declared profiles, and only into the given branch.
- The same task two times has the same result.
- The module stops in a limited time after a cancel.
- An ended key, missing data and a wrong parameter give a clear error.
- Unknown members in a request have no effect. This lets the interface grow.

## The second example: redispatch

```mermaid
flowchart LR
  select[Selected hours and authorities] --> build[Build the scenario]
  build --> master[Import master data with a target]
  build --> dl[Generate DL]
  build --> series[Import schedules] --> flow[Power flow]
  master --> join[Redispatch optimization]
  flow --> join
  dl --> done([Complete])
  join --> done
```

The user marks the cells in the [overview of the archive](delivery-archive.md#overview) and selects "New scenario". The selection becomes the inputs of the run:

```json
{
  "inputs": [
    {"name": "source", "title": "Master data", "type": "COMMIT"},
    {"name": "deliveries", "title": "Hours and authorities", "type": "DELIVERIES"}
  ],
  "steps": [
    {"id": "build", "title": "Build the scenario", "task": "service/BUILD_FROM_ARCHIVE",
     "parameters": {"deliveries": {"input": "deliveries"}},
     "status": {"done": "Grids imported"}},
    {"id": "master", "title": "Import master data", "task": "service/IMPORT_MASTER_DATA",
     "after": [{"step": "build"}],
     "parameters": {"source": {"input": "source"}},
     "status": {"done": "Master data imported"}}
  ]
}
```

- **Parallel steps** and the waiting are necessary here. The diagram assumes that the optimization does not need the DL profile.
- The hourly import from the exchange platform is **not** a workflow. Its connector has its own schedule, and the archive shows its [delivery runs](delivery-archive.md#import-from-the-exchange-platform). A workflow would add nothing, because the import makes no commit and has only one step.
- References without a target are warnings in the report of the step `master`.
- The generation of DL and the optimization are modules.
- One step for each of the 35 authorities is too much for a diagram. A step can later have the member `forEach` with authorities or times. The page then shows "31 of 35". A week with quarter hours has 672 values.

## Steps

Each step is a release. The size is a rough estimate: S, M or L. Each step first needs approved requirements. The step QG comes first, as the project owner decided.

| Step | Content | After it, the user can | Size | Needs |
|---|---|---|---|---|
| QG | Quality gates with own severities, their right, and their results on the page of a scenario | See for which purpose the data is ready | M | – |
| WF1 | Engine with runs in PostgreSQL. Inputs, rights, and the definition as a JSON file. Triggers: manual, and new scenario. Tasks: copy, validation, and the present modules. List of runs with cancel and continue. Master data: validation, started by a person | Get a new scenario with a complete validation and power flow, without more work. Examine a project with several rule sets in one action | L | QG |
| Basic workflow | A supplied workflow for each study, steps that depend on the answer of a small module, and a [tutorial](../module-tutorial.md). [Complete](../design/supplied-workflows.md) | See the basic functions without a preparation, and exchange a step | S | WF1 |
| WF2 | Diagram of a definition and of a run. Subscription for the events of all runs. Complete: [diagram](../design/web-interface-workflows.md#diagram-of-the-steps), [messages](../design/workflows.md#messages-about-all-runs) | See the progress, and let other systems react | M | WF1 |
| WF3 | Tasks: hours, import of series, SPARQL update | Get a scenario of 24 hours with schedules | S | WF1, TS6 and TS10 of the [time series](time-series.md#steps) |
| WF4 | Version 2 of the module interface, accounts, page for modules, limits for each role and module, tutorial, test kit | Connect an own system, for example for outages. Complete the first example, except for TP | L | WF1 |
| WF5 | Editor with a diagram and a list. Parameter forms. Each workflow can be the start of a new one. [Complete](../design/web-interface-workflows.md#editor-for-workflows) | Configure workflows without a file | M | WF2 |
| WF6 | Four [parts](#sequence-of-wf6): proposal for a review with a decision, and triggers for submitted projects, commits and times | Automate the work in the master data | M | WF1 |
| WF7 | Webhooks | Connect systems that cannot keep a connection open | S | WF2 |
| WF8 | `forEach` | Follow the work for 35 authorities | S | WF2 |

### Sequence of WF6

In WF1, master data has only the manual trigger. There are three reasons:

- The [validation](../design/validation.md#queue-of-validations) already examines each commit without a workflow. The [rules for projects](../design/projects.md#rules-for-the-future-grids) already examine the open projects. Thus an automatic start adds little before a workflow can also propose a change.
- An automatic start has no person who selected it. The rights for this case are the most difficult part of WF6.
- WF1 must first show that the engine is reliable.

The project owner agreed to this sequence. Each part adds only one new problem:

| Part | Content | New problem | Needs |
|---|---|---|---|
| WF6a | Task "make a change set", and a step in which a person decides | A run waits for days | WF1 |
| WF6b | Trigger: a person submits a project or a change set | The rights of the [workflow](#own-user-of-a-workflow) | WF6a |
| WF6c | Trigger: a new commit, only for tasks that change no data | Many commits in a short time, and a commit of the workflow itself | WF6b |
| WF6d | Triggers: a time, and a project near its target date. Tasks that change data, with an [approval](#registration-identity-and-rights) of the definition | Nobody is logged in | WF6c |

WF6a and WF6b come directly after WF2, because the project owner needs workflows in the master data. WF6c and WF6d can wait for a user who needs them.

The limit for a role can also come before WF4, because it does not need the engine. We do not plan SPARQL conditions, or a workflow that starts a different one, until a user needs them.

### Own user of a workflow

The project owner decided this on 2026-12-29: a workflow gets its own user and its own permissions. It does not inherit the permissions of the person who starts it.

This is complete. The design tells the [rights of a run](../design/workflows.md#rights-of-a-run) and the [approval of a definition](../design/workflows.md#approval-of-definitions).

## Dependencies on other subjects

| Subject | Dependency |
|---|---|
| Time series | The first source is a file that a user uploads. The provider for a database can follow. This changes the sequence of the steps in the [study](time-series.md#steps) |
| Mapping TSM | The study recommends the setting for internal profiles. This recommendation does not apply now, because the project owner wants TSM to be available |
| Topology | The task "Generate TP" needs a function that does not exist |
| Changes of schemas | A migration does not use the engine, but its [module steps](schema-migration.md#three-types-of-steps) use the same task interface |
| Many scenario servers | See [More than one server](size-and-scenario-servers.md#effects-on-other-subjects) |
| Received grid models | The [archive](delivery-archive.md) defines the tasks of the second example |

## Risks and assumptions

- The results of 24 hours can be large. Nobody measured the memory for the temporary branches of parallel steps.

## Open questions

| Question | Recommendation |
|---|---|
| Which rights apply in a step with a module: those of the module or those of the person who starts it? | Those of the module, with a key for each task and the confirmed profiles |
| Can users edit a scenario during its initialization? | Yes, with a notice. A lock can also stop useful work |
| Who can cancel the runs of other users? See also Q28 in the [list of questions](../review.md#questions) | The person who started the run, and each person with the right "Configure" |
| Is a program that asks for its tasks possible in your network, and in which language would you write the first module? | Yes, start with the planned outages in Python |

These points are only defaults:

- Complete steps stay after a failure.
- A power flow needs a solution for all hours.
- No person confirms a step in the middle, until WF6a.
- There is no exchange of BPMN files.

## Proposed terms for the glossary

The project owner accepted the six words that WF1 needs. They are in the [glossary](../glossary.md). One word is still a proposal:

| Term | Meaning |
|---|---|
| template | A workflow in the master data for new scenarios (WF5) |

The present design uses the word "run" also for the calculation of one scenario time. Thus the glossary contains "workflow run" in full. A text about workflows can use "run" alone.

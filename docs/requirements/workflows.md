# Requirements: Workflows

The reasons and the later steps are in the concept for [workflows](../studies/workflows-and-modules.md). The [glossary](../glossary.md) contains the words of this capability.

### Definition of a Workflow
`req~workflow-definition~3`

Status: approved

A workflow must be a list of steps. The administrator must be able to [limit](operation.md#each-limit-has-a-setting) their number. Each step must have one task. A step can name the steps before it, and tell if it needs their success, their failure, or one answer of a [check](#checks-in-a-workflow). Steps without a connection must be able to operate at the same time.

A definition must contain only data. The server must reject a definition with a loop, an unknown task, or an unknown member. The answer must name each problem and its step.

A dataset must contain its definitions with their versions. A study must get a copy of them. A change of a definition must have no effect on a run that exists.

Covers:
- `feat~workflows~1`

Needs: dsn

### Workflows for Master Data and Studies
`req~workflow-types~1`

Status: approved

A definition must tell if it is for master data or for studies. The server must reject the start in a dataset of the other type.

A power flow is only possible in a study. If a definition for master data contains a calculation, the server must reject the definition when a person saves it.

Rationale: Master data contains no times and no operating data.

Covers:
- `feat~workflows~1`

Needs: dsn

### Start of a Workflow
`req~workflow-start~1`

Status: approved

A user must be able to start a workflow and enter its inputs. A user who makes a study must be able to select a workflow that makes the study and then continues.

If a client sends the same start again, the server must make only one run. Only one run at a time can operate on a branch. The other runs of this branch must wait in the sequence of their starts.

Covers:
- `feat~workflows~1`

Needs: dsn

### Tasks of a Workflow
`req~workflow-tasks~1`

Status: approved

These tasks must be available:

- make a study with a copy of the data
- examine the data with a rule set (validation)
- calculate with a module: a power flow, outages, or the free capacity

A result with violations is a failure of the step. A power flow without a solution is also a failure. A step can tell if all scenario times need a result, or only one of them.

The tasks must operate with a period of any length, from one scenario time to a week with quarter hours. Each profile can have its own times, and some data can have no time.

Covers:
- `feat~workflows~1`
- `feat~power-flow~1`
- `feat~validation~1`

Needs: dsn

### Checks in a Workflow
`req~workflow-checks~1`

Status: approved

A step must be able to ask a module one question about the data of a study. The definition must contain the possible answers with a title for each one. The next steps must be able to depend on the answer. Each of these answers is a success of the step.

If a module gives a different answer, the step must fail. A check must not change data. All users who see the run must see the title of the answer.

A module for checks must need only HTTP, JSON and SPARQL. It must not need to store anything between two requests.

Covers:
- `feat~workflows~1`

Needs: dsn

### Success with Remarks
`req~workflow-remarks~1`

Status: approved

If a step failed and a different step handled the failure, a successful run must tell this as a remark. A definition must also be able to mark an answer of a check as a remark. The list of the runs and the page of the run must show the remarks. They must be different from a success without remarks and from a failure.

Rationale: Without this, a study with errors in its data looks the same as a study without errors.

Covers:
- `feat~workflows~1`
- `feat~web-interface~1`

Needs: dsn

### Data of a Step
`req~workflow-data~1`

Status: approved

A step that changes data must save all of its changes in one commit, or nothing. This must also apply after a stop of the service, the store, the database or a module at each moment. The commit must name the workflow, the run, the step and the person.

After a cancel or a time limit, a commit that is in progress can still arrive. The run must then show it. Before the server excludes this, no other step can start on the branch. After this, the server must save no data of the old attempt.

Covers:
- `feat~workflows~1`
- `feat~versions~1`

Needs: dsn

### Continue after a Stop
`req~workflow-recovery~1`

Status: approved

After a stop of the service, the store, the database or a module, each open run must continue without help. Complete steps must stay complete.

If an attempt ends three times because a program stopped, the step must fail. This also applies if a module or a validation did not get its data. While the database or the store does not answer, the step must wait, and this must not count. A planned restart must also not count.

Covers:
- `feat~workflows~1`

Needs: dsn

### Repetition and Time Limits
`req~workflow-limits~1`

Status: approved

A step must be able to have a number of attempts and a pause between them. They must apply only to technical failures. A result that is a failure must not start a new attempt.

Each step and each run must have a time limit. The number of the open runs of one user must have a limit. One user must not use all steps of a server. The server must delete old runs after a period that the operator selects.

Covers:
- `feat~workflows~1`

Needs: dsn

### Cancel a Run
`req~workflow-cancel~1`

Status: approved

The person who started or continued a run and each user with the right "Configure" must be able to cancel it. The status must change immediately, also if a module does not answer. The server must stop the calculations of the run. The data of complete steps must stay.

Covers:
- `feat~workflows~1`

Needs: dsn

### Continue a Run
`req~workflow-continue~1`

Status: approved

A user must be able to continue a run that failed or that somebody canceled. The server must then do only the steps that are not complete. These steps must use the newest data. The user must also be able to select a complete step. The server then does this step and all steps after it again.

Rationale: The usual reason for a failure is an error in the data. A person corrects it and does not want to make the study again.

Covers:
- `feat~workflows~1`

Needs: dsn

### Rights of a Workflow
`req~workflow-rights~2`

Status: approved

Each workflow must have its own permissions for authorities and profiles. A new workflow must have none. Only a user with the right "Grant" can change them.

Each step must have only the permissions of its workflow. This includes the reading, the validation, the commits, the temporary branches and the calls of modules. The permissions of the person who started or continued the run must have no effect on the steps. A change of the permissions must apply from the next step.

Only a user with the right "Configure" can change a definition. Only a user with the right "Edit" can start a run. If the workflow saves results of a power flow, the user must also have a permission to change data of the dataset.

A person must not be able to approve the own changes with a workflow.

Rationale: A workflow is a process of the system. It can need data that the person who starts it must not see.

Covers:
- `feat~workflows~1`
- `feat~permissions~1`

Needs: dsn

### Approval of a Definition
`req~workflow-approval~1`

Status: approved

With a login, a workflow must run only after a user with the right "Grant" approved its definition. Each change of the definition must need a new approval. A workflow with a new name, and a workflow that somebody deleted and made again, must not get an old approval.

Rationale: Without this rule, a person who can change definitions could use all permissions of a workflow.

Covers:
- `feat~workflows~1`
- `feat~permissions~1`

Needs: dsn

### Details of a Run
`req~workflow-details~1`

Status: approved

A user must see only the runs of datasets that this user can see. A person must not get data through a workflow that this person cannot read. This applies to results, errors, reports, calculations and lists, and also to the person who started the run.

The inputs must be visible only to the person who entered them and to users who can read all data.

Covers:
- `feat~workflows~1`
- `feat~permissions~1`

Needs: dsn

### Messages about All Runs
`req~workflow-events~1`

Status: approved

A client must be able to subscribe to the status of all runs and their steps in one request. It must get the runs of all datasets that its user can see, also those that start later. It must never get a message about a run that its user cannot see.

A client must get each message one time. After an interruption, it must be able to continue without a gap. A message must contain no data of the grid.

Rationale: Other programs can react to a status. They do not know the names of the studies before.

Covers:
- `feat~workflows~1`

Needs: dsn

### History of a Run
`req~workflow-history~1`

Status: approved

The server must record each change of the status of a run and of its steps, with its time. This must include failed attempts, and the person who started, canceled or continued the run. A definition must be able to give a name to the success and to the failure of a step. An example is "The study has its data".

A client must be able to read the entries after an entry that it knows, and must not miss one.

Covers:
- `feat~workflows~1`

Needs: dsn

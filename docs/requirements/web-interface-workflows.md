# Requirements: Pages for Workflows

The general requirements are in [web-interface.md](web-interface.md). The requirements for the workflows are in [workflows.md](workflows.md).

### Workflows in the Browser
`req~ui-workflows~1`

Status: approved

The web interface must show the workflows of a dataset with their steps. A user must see only the workflows for the type of the dataset: master data or study. An administrator must also be able to see the others. A user must be able to start a workflow in a form with its inputs. An administrator must be able to add, replace, save as a file and delete a definition. If a definition has errors, the page must show each one with its step.

Covers:
- `feat~web-interface~1`
- `feat~workflows~1`

Needs: dsn

### Permissions of a Workflow in the Browser
`req~ui-workflow-rights~1`

Status: approved

The page of a workflow must show its permissions, and tell if its definition has an approval. Before a start, it must tell in clear words what is missing for each step. A user with the right "Grant" must be able to approve the definition there.

Covers:
- `feat~web-interface~1`
- `feat~workflows~1`

Needs: dsn

### Runs in the Browser
`req~ui-workflow-runs~1`

Status: approved

The web interface must show all runs that the user can see, in all datasets. The list must show the status, the current step, the progress, the start and the duration. The user must be able to cancel and continue a run there.

The page of a run must show a table with all steps. For each step, it must show the status, the duration, the attempts and the reason of a failure. It must link to the commit, the report or the calculation of the step.

All functions must operate with the keyboard. A color must never be the only sign of a status.

Covers:
- `feat~web-interface~1`
- `feat~workflows~1`

Needs: dsn

### Diagram of a Workflow
`req~ui-workflow-diagram~1`

Status: approved

The page of a workflow and the page of a run must show the steps in a diagram, from left to right. The diagram must show the conditions between the steps. The same definition must always give the same picture.

In a run, each step must show its status as a symbol, a text and a color. A step that operates must show how much is complete, for example "14 of 24 times". The diagram must show the way that the run took, with the answers of the checks. A user must be able to open the result of a step from its box.

The status must change while the user looks at the diagram, and the picture must not move. A workflow with the largest permitted number of steps must stay usable, also on a small screen. The table of the steps must contain the same information. All functions must operate with the keyboard.

Rationale: A user sees more quickly in a picture where the run is, and why it went there.

Covers:
- `feat~web-interface~1`
- `feat~workflows~1`

Needs: dsn

### Editor for Workflows
`req~ui-workflow-editor~1`

Status: approved

An administrator must be able to make, copy and change a workflow in the web interface without knowledge of JSON. This also applies to a supplied workflow. The editor must show the steps as a diagram from top to bottom, as a list, and as the JSON text. All three must show the same draft. A form must show the values of one step, and only those that its task uses.

A user must be able to add a step at the end, after a step, and between two steps. The user must be able to connect steps and to undo each change. The editor must offer all tasks of the service and of the modules.

The editor must show each problem before the save, at its step and in a list. The rules must be those of the service. A part of a definition that the editor does not know must stay unchanged.

An error in the text or a change by a different person must not destroy the draft. Before the user leaves the page with changes, the application must ask.

All functions must operate with only the keyboard and with a screen reader, also on a small screen.

Rationale: A grid engineer knows the steps of the work, but not the format of the file.

Covers:
- `feat~web-interface~1`
- `feat~workflows~1`

Needs: dsn

### Workflow for a New Study
`req~ui-study-workflow~2`

Status: approved

The page for a new study must let the user select a workflow. If the choice is clear and this workflow can start, the page must select it before the user does. While a run changes a study, the pages of this study must show a notice with a link to the run.

Rationale: A user must know that the data of the study is not complete.

Covers:
- `feat~web-interface~1`
- `feat~workflows~1`

Needs: dsn

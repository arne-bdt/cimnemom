# Design: Pages for Workflows

The requirements are in [web-interface-workflows.md](../requirements/web-interface-workflows.md). The service is in [workflows.md](workflows.md).

### Page for Workflows
`dsn~ui-workflows~3`

Status: approved

The menu entry "Workflows" has two pages: "Workflows of the dataset" and "All runs".

The first page lists the workflows for the type of the dataset, with their steps. Thus a user of master data sees no workflow for a study, and the opposite. The page of a workflow shows its steps in a [diagram](#diagram-of-the-steps) and in a table. The column "After" names the steps before each step, and the answers of a [check](workflows.md#checks-with-a-module) with their titles. The column "Settings" also names the answers after which the workflow ends. "Start" is a form with the inputs. If the dataset has more than one branch, the user also selects the branch. For an input that is the authority of a result, the page offers the authorities of the data.

If the service gives no answer to a start, a second try uses the same `key`. Thus there is only one run.

A user with the right "Configure" can add or replace definitions from JSON files, save them as files, and delete them. Before the page replaces a definition, it asks. If the service rejects a file, the page shows all problems in a table with the step and the text. The page also offers the two [examples](../../src/ui/examples). Only this user also sees a list of the workflows for the other type, because a new study gets them from the master data. They have no start there, and a text tells the reason.

A [supplied workflow](supplied-workflows.md#workflows-from-files) has the mark "Supplied". It has no button "Delete". "Replace" saves an own definition in the dataset. After its deletion, the supplied one shows again. If the configuration does not permit a start, the page shows the problems in the place of the start form.

An editor [follows later](../studies/workflows-and-modules.md#steps).

Covers:
- `req~ui-workflows~1`

Needs: impl, utest

### Permissions on the Page of a Workflow
`dsn~ui-workflow-rights~1`

Status: approved

With a login, the page of a workflow has the section "Permissions of the workflow". It shows what the service sends in the member [`access`](workflows.md#interface-for-workflows):

- The table of the permissions. If the user cannot read some of the data, a text tells that there are more.
- The table of the missing permissions, with the step and a text. The column "Necessary" distinguishes the permissions that only some grids need.
- The state of the approval. A user with the right "Grant" has the button "Approve this definition", and a link to the page [Permissions](web-interface.md#permissions-page). The link fills in the workflow and the dataset.

If a necessary permission or the approval is missing, the page shows the reason in the place of the start form. The form for a new study then shows the reason, and it cannot start. Before the page replaces a definition with an approval, it tells that the new version needs a new one.

Covers:
- `req~ui-workflow-rights~1`

Needs: impl, utest

### Pages for Runs
`dsn~ui-workflow-runs~4`

Status: approved

"All runs" shows one row for each run: workflow, status with its reason, number of complete steps, dataset, branch, start, duration and person. For an open run, the reason is the present step, or the branch for which the run waits. On its own page, a run that waits also has a link to the run before it, if the user can see that one. Filters select the dataset and the status. If there can be more runs than the service sends, the page tells this and names the setting `nmm.engine.max-runs`. The own open runs come first, then the other open runs. "Cancel" asks for a confirmation that names the run.

The page of a run shows its status, its person, a [diagram](#diagram-of-the-steps) and the table of the steps. Each status has a symbol and a text. If a step fails, but a step after it operates because of this, the text is "failed, but the run continues" with a warning symbol. While a step operates, the row shows how much is complete. A [success with remarks](workflows.md#success-with-remarks) has the text "Successful, with remarks", a warning symbol, and the remarks as its reason. For a check, the row shows the title of the answer, and tells if no step follows this answer. The column "After" shows the conditions, as on the page of the workflow. For a step that was not necessary, it shows the reason. If a step waits, the row shows the text of the service or the time of the next attempt. The links go to the commit, to the reports of the examined commit, or to the calculation. If the calculation is not in memory now, the row tells this and shows only the numbers.

After a failure or a cancel, "Continue" starts the open steps. A complete step also has "Do again", except for the copy. This is also possible after a successful run. The page first shows the steps that then start again. It also tells that the inputs stay the same. If the run failed and its data exists, a link opens the start form of the same workflow with the old inputs. Thus a user can correct an incorrect input without a new study.

The page asks for the run each 2 seconds until it does not change, and only while the window is visible. It does not use the long request of the service, because the progress of a step makes no entry in the history. If the service does not answer, the page keeps the last state, tells its time, and tries again. All texts that come and go with the status, for example the reason of a failure, are below the diagram. Above it, each value keeps its space, and the buttons for a cancel and for "Continue" have the same place. Thus the diagram does not move when the run ends. A live region tells each new status to a screen reader.

Covers:
- `req~ui-workflow-runs~1`

Needs: impl, utest

### Diagram of the Steps
`dsn~ui-workflow-diagram~1`

Status: approved

The [library for the drawing](../adr/0034-draw-workflows-with-svelte-flow.md) is Svelte Flow. Only the part `WorkflowSteps.svelte` knows it, and the browser loads it only for this diagram. Before this, the page already reserves the space, thus nothing below the diagram moves. If the library does not load, a text refers to the table.

**Content:** each step is a box with its title and its task. In a run, the box also shows a symbol for the status and a short text. The text is the name of the status, the answer, the number of violations or the progress. During a pause between two attempts, it is the time of the next attempt. An arrow shows a condition, with its answers as a label. If other steps follow a check, but none follows one of its answers, a box "End" below the check shows this answer.

| Arrow | Meaning |
|---|---|
| Blue line | The run went this way. The label tells what occurred: the answer that the run got, or "after a failure". After a success without an answer, there is no label. |
| Dashed line | The run did not go this way |
| Gray line | A definition, without a run |

**Positions:** the page calculates them and stores none. The column of a step is the longest way from the start. In each column, the sequence with few crossings applies, and then each step moves near its neighbors. A condition over more than one column gets a free place in each column between, thus no arrow crosses a box. The label of an arrow is in the first space after its step. If two labels overlap, they move apart along their arrows. A graph with very many conditions gets fewer turns of the calculation, thus the page stays quick also for the largest permitted definition. Only the steps and their conditions have an effect on this. Thus the picture is the same for the definition and for each status of a run.

**Size:** if the complete diagram is readable, the page shows all of it. If not, the page shows it in its usual size. It then starts at the present step, at the failure, or at the step where a user stopped the run. In all other cases, it starts at the first step. After this, only the user moves the diagram. The buttons "Show the complete diagram", "Smaller" and "Larger" are above it. The browser scrolls the diagram as each other part of the page, thus touch and wheel operate as usual. A long title gets dots, and the table contains all of it.

**Boxes:** each box is one link. It opens the most detailed result: the reports, the calculation or the commit. Without a result, it goes to the row of the step in the table. The box stays the same element while its status changes, thus it keeps the focus. The key "Tab" goes from left to right, and the diagram follows. A screen reader gets the title, the task, the status and the target of each box. It does not get the arrows and their labels, because the column "After" of the table contains them.

Covers:
- `req~ui-workflow-diagram~1`

Needs: impl, utest

### Workflow on the Page for Studies
`dsn~ui-study-workflow~2`

Status: approved

The form for a new study contains the field "After the copy". Its values are "Nothing" and the workflows of the source with the trigger `NEW_STUDY`. The page selects one of them with these rules:

1. If the dataset has exactly one own workflow with this trigger, it is this one.
2. If it has no own one, but there is exactly one supplied workflow with this trigger, it is this one.
3. If the workflow of rule 1 or 2 cannot start, the page selects "Nothing" and shows the reason. Examples are a missing approval or a missing module.

In all other cases, the page selects "Nothing". The page shows the inputs of the selected workflow next to the field. Without such a workflow, the form has no such field. The form shows after the list of the datasets and the workflows are complete. Otherwise the button moves, and the browser can ignore a click.

After the start, the page opens the run. While a run operates on a study, each page of this study shows a notice with a link to the run. The notice tells that a workflow changes the data. A user can edit the data during this time. The page asks for such runs when it opens, and each 15 seconds while there is one. For a run in master data, there is no notice, because its tasks change no data.

Covers:
- `req~ui-study-workflow~2`

Needs: impl, utest

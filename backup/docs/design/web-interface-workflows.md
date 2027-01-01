# Design: Pages for Workflows

The requirements are in [web-interface-workflows.md](../requirements/web-interface-workflows.md). The service is in [workflows.md](workflows.md).

### Page for Workflows
`dsn~ui-workflows~3`

Status: approved

The menu entry "Workflows" has two pages: "Workflows" and "All runs".

The first page lists the workflows for the type of the dataset, with their steps. Thus a user of master data sees no workflow for a study, and the opposite. The page of a workflow shows its steps in a [diagram](#diagram-of-the-steps) and in a table. The column "After" names the steps before each step, and the answers of a [check](workflows.md#checks-with-a-module) with their titles. The column "Settings" also names the answers after which the workflow ends. "Start" is a form with the inputs. If the dataset has more than one branch, the user also selects the branch. For an input that is the authority of a result, the page offers the authorities of the data.

If the service gives no answer to a start, a second try uses the same `key`. Thus there is only one run.

A user with the right "Configure" can add or replace definitions from JSON files, save them as files, and delete them. Before the page replaces a definition, it asks. If the service rejects a file, the page shows all problems in a table with the step and the text. The page also offers the two [examples](../../src/ui/examples). Only this user also sees a list of the workflows for the other type, because a new study gets them from the master data. They have no start there, and a text tells the reason.

A [supplied workflow](supplied-workflows.md#workflows-from-files) has the mark "Supplied". It has no button "Delete". "Replace" saves an own definition in the dataset. After its deletion, the supplied one shows again. If the configuration does not permit a start, the page shows the problems in the place of the start form.

The [editor](#editor-for-workflows) makes, copies and changes definitions.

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

### Editor for Workflows
`dsn~ui-workflow-editor~1`

Status: approved

The page of a workflow has the buttons "Edit" and "Copy", and the list has "New workflow". All three need the right "Configure". The address contains the name, thus a reload opens the same workflow.

**Draft:** the draft is the JSON object of the definition. Each action changes only its own members. Thus a member that the form does not know, an unknown task and a module without an answer stay unchanged and visible. The functions are in `src/ui/lib/workflowdraft.js` and do not use the document. The browser keeps the draft only on this page.

**Views:** the tabs "Diagram", "List" and "JSON" show the same draft. On a small screen, "List" is the first tab.

- The diagram is the [component of the run](#diagram-of-the-steps) with the direction from top to bottom. The same calculation gives the positions, with the two axes exchanged. The box "End" is at the right of its step. A box is a button that selects its step. A loop has no place in the picture, thus its last arrow is absent, and the service tells the problem.
- The JSON text can have an error. The draft then keeps its last correct version, and the other tabs show it without a form. The user corrects the text or discards it.

**Form:** at the right of the diagram or of the list is the form of the selected step. Without a selected step, it contains the settings of the workflow. It shows a value if the task uses it, or if the definition contains it. The [service](workflows.md#examination-of-a-draft) tells which values a task uses, and the usual ones. Texts for persons, authorities and the short name are in the closed part "More". The parameters use the same form as a [calculation](web-interface.md#calculation-page). A time has a form such as "2 h 30 min". An input that the form cannot read goes into the draft without a change, and the service tells the problem. A text that is empty stays empty in its field.

**Short names:** the conditions of the steps use the short names of steps and answers. Thus a new short name goes into the draft only at the end of the input, and all conditions follow it. The draft never gets an empty name, or a name that a different step or answer of this check has. Otherwise, the conditions of two answers would become one, and no later change could separate them. The field then shows the reason, the draft keeps the old name, and "Save" is not possible until the user corrects the text.

| Action | With the mouse | With the keyboard |
|---|---|---|
| Add a step | A button for each function, above the diagram. The sign "+" at an arrow selects the place between two steps. Without a selection, the place is after the selected step. | The same buttons, and the field "Place". "Add a step after this one" at the end of the form goes to them. |
| Connect two steps | A line from the lower point of a box to a different box | "After the step" and "Wait for one more step" in the form |
| Go to the form of a step | A click on the box | "Enter" on the box. "Escape" goes back. |
| Undo and redo | Buttons | Ctrl+Z and Ctrl+Y outside of a field |

After some actions, the element with the focus is not there any more or not active. The focus then goes to a near element that the user needs next. For example, it goes from the last "Undo" to "Redo". A screen reader gets a text after each undo and redo.

If the type of the data does not permit all tasks, a line below the buttons tells this and offers the other type. The types of the tasks come from the service.

These actions change more than one member, because the user has one intention:

- A step between two others takes the condition of their arrow. After the deletion of a step, the steps after it wait for the steps before it.
- "With a new study" adds the trigger and the copy as the first step. Without this choice, both disappear.
- A calculation asks for the authority of the result at the start. This applies to a new step and after a change of the task. If no step uses a question any more, the question disappears.
- A check gets its answers from the supplied workflows, because a module does not describe them. The [service](workflows.md#examination-of-a-draft) tells them, also if the dataset has an own version of the workflow. If they do not contain the check, a workflow of the dataset with the same check supplies the answers. Without such a workflow, the user enters them. The short name of a new answer is empty, thus there is a problem until the user enters it.
- A new condition after a check applies to all answers without a remark. An answer with a remark usually tells why the work ends. If a condition applies to all answers, the check has no effect on this step. The arrow and the list then show "for each answer".

**Problems:** 0.3 seconds after each change, the page sends the draft to the [examination of the service](workflows.md#examination-of-a-draft). The box, the row of the list, the field with the incorrect value and the line at the bottom show the problems. The service names the member of each problem, thus the page finds the field. A problem without a field is at the start of the form. A click on a problem selects its step. The page writes these texts with the labels of the form and the titles of the steps, and `PT30M` as "30 min". It does not show the names of settings for the administrator. The tab "JSON" shows the original text. "Save" is not possible while there is a problem. If the examination gets no answer, a text tells this, and "Save" stays possible, because the service examines the definition again. The page itself knows only one rule: a short name must not be in use. It protects the conditions and the other workflows of the dataset.

**Save:** the request contains the newest commit of the dataset. If a different commit came first, the page compares the stored definition with the one that the user opened. If it is the same, the page saves again. If not, it asks: the user goes back to the draft, or replaces the other version, which the history keeps. After the save, the page of the workflow opens, because it contains the permissions, the approval and the start. A change of a supplied workflow makes an own definition with the same name. A stored workflow keeps its short name, because its runs and its permissions use it. The draft does not accept input during a save, because the service saves the version from the click.

**End of the session:** the page does not load again, and the draft stays. The line at the bottom contains a link to the login in a new window. When the user comes back, the page examines the draft again.

**Zoom:** in a window with a height of less than 480 pixels, the line at the bottom moves with the page. Otherwise, it would cover the field in which the user writes. If a new problem moves this field out of the window, the page scrolls to it. This also applies to the pages for rule sets and for reports.

If the user leaves the page with changes, the application [asks before](web-interface.md#input-that-is-not-saved).

Covers:
- `req~ui-workflow-editor~1`

Needs: impl, utest

### Workflow on the Page for Studies
`dsn~ui-study-workflow~3`

Status: approved

The form for a new study contains the field "After the copy". Its values are "Nothing" and the workflows of the source with the trigger `NEW_STUDY`. The page selects one of them with these rules:

1. If the dataset has exactly one own workflow with this trigger, it is this one.
2. If it has no own one, but there is exactly one supplied workflow with this trigger, it is this one.
3. If the workflow of rule 1 or 2 cannot start, the page selects "Nothing" and shows the reason. Examples are a missing approval or a missing module.

The rules 1 to 3 apply only if the study gets its data with times from a different study. Without such data, there is usually no time for a power flow, thus the page selects "Nothing", and the user can select a workflow. If files or deliveries follow, the field is absent, because the workflow would start before them.

In all other cases, the page selects "Nothing". The page shows the inputs of the selected workflow next to the field. Without such a workflow, the form has no such field. The button for the new study is not active until the workflows are complete.

After the start, the page opens the run. While a run operates on a study, each page of this study shows a notice with a link to the run. The notice tells that a workflow changes the data. A user can edit the data during this time. The page asks for such runs when it opens, and each 15 seconds while there is one. For a run in master data, there is no notice, because its tasks change no data.

Covers:
- `req~ui-study-workflow~2`

Needs: impl, utest

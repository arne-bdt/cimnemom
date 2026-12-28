# Design: Pages for Workflows

The requirements are in [web-interface-workflows.md](../requirements/web-interface-workflows.md). The service is in [workflows.md](workflows.md).

### Page for Workflows
`dsn~ui-workflows~1`

Status: proposed

The menu entry "Workflows" has two pages: "Workflows of the dataset" and "All runs".

The first page shows each workflow with its title and its steps in a table. The column "After" names the steps before each step. "Start" opens a form with the inputs, and in master data also with the branch. The button is not active in a dataset of the other type, and a text tells the reason.

A user with the right "Configure" can add or replace a definition from a JSON file, save it as a file, and delete it. If the service rejects a file, the page shows all problems in a table with the step and the text. The page also offers an example file for the type of the dataset.

A diagram and an editor [follow later](../studies/workflows-and-modules.md#steps).

Covers:
- `req~ui-workflows~1`

Needs: impl, utest

### Pages for Runs
`dsn~ui-workflow-runs~1`

Status: proposed

"All runs" shows one row for each run: workflow, dataset, branch, status, current step, complete and all steps, start, and duration. Filters select the dataset and the status. The own open runs come first. "Cancel" asks for a confirmation that names the run.

The page of a run shows its status, its person and the table of the steps. Each status has a symbol and a text. If a step waits, the row tells the reason: the pause, permanent data, a module, or an old attempt that is not closed. The links go to the commit, the report or the calculation. If the calculation is not in memory now, the row tells this and shows only the numbers.

After a failure, "Continue" starts the open steps. A complete step also has "Do again from here", except for the copy. The page first shows the steps that then start again.

The page asks for changes with the long request of the service. If the service does not answer, the page keeps the last state, tells its time, and tries again. A live region tells each new status to a screen reader.

Covers:
- `req~ui-workflow-runs~1`

Needs: impl, utest

### Workflow on the Page for Scenarios
`dsn~ui-scenario-workflow~1`

Status: proposed

The form for a new scenario contains the field "After the copy". Its values are "Nothing" and the workflows of the source with the trigger `NEW_SCENARIO`. If there is exactly one, the page selects it. The page shows the inputs of the selected workflow below the field.

After the start, the page opens the run. While a run operates on a scenario, each page of this scenario shows a notice with a link to the run. The notice tells that a workflow changes the data. A user can edit the data during this time.

Covers:
- `req~ui-scenario-workflow~1`

Needs: impl, utest

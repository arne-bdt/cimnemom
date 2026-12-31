# Design: Projects

The requirements are in [projects.md](../requirements/projects.md). The concept is in [ADR 27](../adr/0027-keep-each-project-in-a-branch.md).

### Records of Projects
`dsn~project-records~2`

Status: approved

The NMM service keeps the projects in the table `project`. The store does not know them. One row contains the complete project as JSON, together with its history.

| Request | Effect |
|---|---|
| `GET /{dataset}/projects` | All projects with their status and the number of findings. The parameter `branch` selects the project of a branch. The parameter `object` selects the open projects that change this object. |
| `GET /{dataset}/projects/{id}` | One project with all findings, examined at this time |
| `POST /{dataset}/projects` | A new project. It needs the members `title` and `target`. |
| `POST /{dataset}/projects/{id}` | One new entry in the history. Only the members in the request change, and an empty text clears a member. |
| `DELETE /{dataset}/projects/{id}` | The description goes away. The branch and its changes stay. |
| `POST /{dataset}/projects/{id}/update` | [The newest data of the parent](#update-of-a-project) |
| `POST /{dataset}/projects/grid` | [The grid of the future](#calculation-of-the-future-grid) |

The members of a request are `title`, `description`, `target`, `responsible`, `type`, `group`, `parent`, `needs`, `status`, `commit` and `comment`. A new project can also have the member `branch`. If this branch does not exist, the service makes it from the parent. Without this member, the service makes a name from the title. A branch can have only one project. The branch `main`, protected branches and temporary branches cannot be a project.

If somebody deletes the branch, the project stays with the member `closed`. If somebody deletes the dataset, the service deletes its projects. A study starts without projects, and the service rejects a new one with the status 400. Projects of an older study stay, and users can change, update and merge them. All users of the dataset can read the text of a project.

Covers:
- `req~project-records~1`
- `req~no-study-projects~1`

Needs: impl, utest

### Changes of the Project Status
`dsn~project-status~3`

Status: approved

| From | To | Who |
|---|---|---|
| `PLANNED` | `AGREED` | A user who can merge into the parent |
| `PLANNED`, `AGREED` | `CANCELLED` | A user with the right "Edit" |
| `AGREED`, `CANCELLED` | `PLANNED` | A user with the right "Edit" |
| `PLANNED`, `AGREED` | `IN_OPERATION` | Only a merge of the branch into the parent |

An agreement contains the commit that the user read. If it is not the newest commit of the branch, the answer has the status 412. A later commit does not change the status, but the project then shows that its branch changed after the agreement.

The interface `BranchGuard` connects the projects with the changes of data. It stops a change of a branch with a project in operation. It also stops the merge of a cancelled project.

A client can name a commit or a tag in place of the branch. The same rules apply if the commit belongs to a project. Such a commit has the branch of the project as its [origin](versions.md#origin-of-a-commit), and the parent does not contain it. Thus a commit that came from a different branch with a merge is free. After a merge of a commit of the project, the project is in operation only if the commit is the newest one of its branch.

After a merge, the projects with this branch as their parent get the parent of the merged project.

Covers:
- `req~project-status~1`

Needs: impl, utest

### Transfer of Changes
`dsn~project-transfer~3`

Status: approved

The usual [merge](versions.md#three-way-merge) compares graphs with the same name. A newer model has a different name. Thus the service calculates the transfer itself:

1. It reads the changes of the project since the common commit.
2. For each changed graph, it finds the newest model with the same authority and profile in the parent.
3. For each changed property of an object, it compares three sets of values: from the common commit, from the project and from the newest model.
4. If only the project changed the values, the newest model gets them. If the two sides changed them in different ways, it is a conflict.

If one side deleted an object that the other side changed, the complete object is one conflict. A graph that is not a model is one conflict for the complete graph.

If a project deletes an object, the service searches for references to it in all inputs of the parent. An [input topology](contexts.md#role-of-a-topology) is one of them.

This search needs many queries for a project with a complete new model. The setting `nmm.project-references` is the largest number of objects for one search. If the project refers to more objects, the service does not search for missing ones. If it deletes more objects, the service does not search for references to them. For each of the two cases, there is a finding with the severity `WARNING`, because without it, a planner thinks that there is no problem.

The service reads only the changed objects and not the complete graphs. If one of these objects refers to a blank node or is a blank node, it reads the complete graph. The identifiers of the objects must stay the same in the newer model.

Covers:
- `req~project-update~1`

Needs: impl, utest

### Update of a Project
`dsn~project-update~1`

Status: approved

The service makes a commit after the newest commit of the parent. It contains the transferred changes and names the old commit of the project as merged. Then the branch of the project moves to this commit. Thus the store keeps only the changes of the project, also after many updates. After an update, the history of the branch starts with the history of the parent. If a user reverts the commit of an update, the branch loses the changes of the project.

If a conflict has no decision, the answer has the status 409 with the list of the conflicts, and nothing changes. The member `choices` contains the decisions. Each one names the graph, the object, the property and the side `PROJECT` or `PARENT`.

If the update needed no decision, an agreement also applies to the new commit. Otherwise a new agreement is necessary.

While the parent has a newer model, a merge into the parent gets the status 412. The user first updates the project.

Covers:
- `req~project-update~1`

Needs: impl, utest

### Checks in the Background
`dsn~project-checks~4`

Status: approved

Every 5 seconds, the service compares the newest commits of the open projects and their parents with the last results. It calculates only the results with a new commit. The operator can change this time. The results are only in memory, because the service can calculate them again.

A finding has a kind, a severity and the values of all sides. The severity `CONFLICT` needs a decision of a person. `WARNING` needs attention, and `INFO` is only information. The findings are in five groups:

| Check | Findings |
|---|---|
| `PARENT` | [Conflicts of the transfer](#transfer-of-changes), and links to objects that the other side deleted. The kinds `MISSING_NOT_EXAMINED` and `USED_NOT_EXAMINED` tell that the service did not examine these links |
| `MODEL` | The parent has a newer model |
| `PROJECTS` | [Conflicts with other projects](#comparison-of-projects) |
| `RULES` | [Results of the rule sets](#rules-for-the-future-grids) |
| `DATES` | A target date in the past, or a necessary project that is later or cancelled |

A result contains the commits that it applies to. The member `isOld` tells that a newer commit exists. The member `isWaiting` tells that the service did not yet examine a different open project. Then the comparison with other projects is not complete.

The service leaves out each finding about a graph that the user cannot read. The member `isLimited` tells this. It also tells that there are more findings than the setting [`nmm.projects.max-findings`](../server-settings.md#comparisons-projects-and-events) permits in one answer.

A test used one model of 80 MB as CIMXML and 200 open projects. All checks needed 7 s after the start and 4 s after an import of a newer model. The list needed less than 0.1 s. The 200 branches needed less than 10 MB in the store.

Covers:
- `req~project-checks~1`

Needs: impl, utest

### Rules for the Future Grids
`dsn~project-rules~3`

Status: approved

A rule set has the member [`project`](validation.md#rule-sets) with the value `OFF` or `BACKGROUND`. For each branch with projects, the service calculates one future grid with all open projects. The projects with the same date are one stage. If a necessary project is later, its date applies.

For each stage, the service applies the rules only to the authorities whose grid changes. It compares the results with the stage before. A new result is a finding with the kind `RULE`. It belongs to the projects of this stage that change its object. If there are none, it belongs to all projects of this stage that change the grid of this authority.

In one dataset, the service does this for one grid at a time. It can do this for more than one dataset at the same time ([`nmm.projects.rule-threads`](../server-settings.md#comparisons-projects-and-events)). It writes no report. It keeps a result until a project, a rule, a shape or the structure of the grid changes. New operating data, for example SSH, has no effect. The structure is all data with the time resolution `global`. All other data is structure if its profile has the selected [type](studies.md#types-of-the-profiles) `structural`. If nobody selected a type, data without a resolution is also structure, if it needs no grid data with a different profile. For example, an EQ can need a different EQ. A result is never structure. But a [topology that is an input](contexts.md#role-of-a-topology) and applies to all times is structure.

The member `rules` tells the status and the date of the grid:

| Status | Meaning |
|---|---|
| `OFF` | No rule set applies to projects |
| `WAITING` | The service did not yet examine the project |
| `DONE` | The findings are complete |
| `LEFT_OUT` | The future grid does not contain the project |
| `INCOMPLETE` | Some shapes gave no result |

A user sees a finding only with the right to read all data that the rules used. The setting `nmm.projects.max-findings` also limits the findings that the service keeps for each project.

A test used one model of 80 MB as CIMXML, one set of shapes, and 20 projects with 5 dates. The first examination needed 9 s. After the change of one date, it needed 7 s.

Covers:
- `req~project-rules~1`

Needs: impl, utest

### Complete Models
`dsn~project-complete-models~5`

Status: approved

An imported complete model usually has a later scenario time, thus it is a new graph in the project. The service compares it with the newest graph of the same series at the start of the project. The differences become changes of this older graph. The [transfer](#transfer-of-changes), the comparison of projects and the future grid use only these changes. After an update, the project contains the changes and not the complete model. Links to the complete model then refer to the model of the parent.

Two numbers with the same value are equal, also in a different form. Two blank nodes with the same content are also equal. If there are more differences than [`nmm.projects.max-differences`](../server-settings.md#comparisons-projects-and-events), the service does not use them. The finding `DIFFERENT_MODEL` tells this. A usual cause is new identifiers.

If the parent changed its model, a merge gets the status 412, and the user first updates the project. This applies only to the [structure](#rules-for-the-future-grids) of the grid. Operating data applies to one time, thus it stays as it is.

Covers:
- `req~project-complete-models~1`

Needs: impl, utest

### Comparison of Projects
`dsn~project-comparison~1`

Status: approved

For each open project, the service keeps an index of its changed objects, properties and links. It compares only projects with an entry in common. The comparison uses the authority and the profile and not the name of the graph. Thus it also finds a conflict between projects that start from different models.

The service does not compare a project with its own parent project, because the parent check already does this.

Covers:
- `req~project-checks~1`

Needs: impl, utest

### Calculation of the Future Grid
`dsn~future-grid~2`

Status: approved

The request contains `date` or a list of `projects`. The member `planned` includes projects without an agreement. The member `from` selects the branch at the start, and the default is `main`.

The service sorts the projects by their relations and then by their target dates. On the same date, agreed projects are first. It [transfers](#transfer-of-changes) the changes of one project after the other. An agreed project supplies the version with the agreement. If a project has a conflict, or if a necessary project is not in the grid, the service leaves it out.

The result is a [temporary branch](versions.md#temporary-branches). Thus queries, tables, diagrams and rule sets operate on it. The answer also contains the included projects, and the reason for each project that is not in the grid.

If no input changed, the service supplies the same branch again. The setting [`nmm.projects.future-grids`](../server-settings.md#comparisons-projects-and-events) contains the number of results that it keeps. With 80 projects in the grid and 120 projects with a conflict, the calculation needed 3 s for the model above.

Covers:
- `req~future-grid~1`

Needs: impl, utest

### Pages of the Projects
`dsn~ui-projects~3`

Status: approved

| Page | Content |
|---|---|
| List of projects | A time line, a table with one column for each check, a form for a new project, and the calculation of the future grid. The new project gets a new branch or an existing one |
| Project | The description, the findings with the values of all sides, the next steps and the history |

The time line shows a shape and a color for the most important finding, and the table contains the same information as text. The page of a project tells to which grid the results of the rules apply. If a result is not complete, the page reads it again after 3 seconds.

If the parent has newer data, the page of the project shows each conflict with a selection of the correct side. The button "Use the newest data of the parent" sends the decisions. A merge into `main` uses the [review page](web-interface-editing.md#review-page).

If two projects are in conflict, the service does not select a side. The page names the responsible persons of the two projects, and shows these solutions:

- Links open the object in both projects. A user changes one of them, until the values are equal.
- The project with the later date uses the other one as its parent. A button opens the form with this parent. After that, the conflict is a conflict with the parent, and the user selects the correct side for each value.

The page also tells which of the two projects the future grid contains without a decision. The relation "Needs" alone gives a sequence, but it does not solve the conflict.

The page and the form of an object show the open projects that change this object. While a user reads a calculated grid, each page tells this. Nobody can edit the calculated grid.

Covers:
- `req~ui-projects~2`

Needs: impl, utest

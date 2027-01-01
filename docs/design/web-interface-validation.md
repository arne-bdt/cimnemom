# Design: Pages for the Validation

The requirements are in [web-interface-validation.md](../requirements/web-interface-validation.md). The general design is in [web-interface.md](web-interface.md).

### Sets of Shapes on the Rules Page
`dsn~ui-shapes~2`

Status: approved

Each file is a graph `cgmes:shapes:NAME` in the branch. The name comes from the name of the file, without the word `SHACL` at its end. A file with the same name replaces the set. The page shows the title and the version from the `owl:Ontology` in the file. It also shows the profiles of the set, the profiles that it needs, and the names that no schema contains.

Covers:
- `req~ui-shapes~1`

Needs: impl, utest

### Rules Page
`dsn~ui-rules~3`

Status: approved

A table shows the [rule sets](validation.md#rule-sets) with the time of each validation. Each rule set has its own address with its settings and the [severities of its rules](#severities-of-many-rules). The user changes a copy, and one commit contains all changes. The page reports incorrect input before the user can save it.

To save, the page reads all rule sets again, replaces the changed one, and sends the commit that it read. If a different user changed the same rule set, the page saves nothing, keeps the input and tells this. Changes of other rule sets and other data stop nobody.

The table also shows which rule sets are quality gates, and the number of their own severities. A form marks a rule set as a gate and selects the profiles whose data must exist. The form also selects if the rule set applies to master data, to studies, or to both. For studies only, it does not offer a validation of open projects, because a study has no projects. The table names the type only if there is a limit. If the rule set does not apply to this dataset, the table shows "not in this dataset" in place of its validations. "Copy" makes a variant of a rule set with its own severities. The actions of the variant are off. A rule set can name a set of shapes that the dataset does not contain. Then the table and the page of the rule set tell this. The page also offers to delete the name.

A second table is closed at first, because most users do not need it. Its title tells the number of the profiles with findings. It shows the profiles, their [descriptions](validation.md#descriptions-of-profiles) and the findings. For a profile without a description, the user can put the generated one into the dataset or save it as a file. A user can change the rules only in a branch, and not in an edit. The rule sets need the [right "Rules"](login.md#right-for-the-rules). The shapes and the descriptions need "Configure". Without the right, the page shows the same data and no buttons.

Covers:
- `req~ui-rules~2`

Needs: impl, utest

### Report on the Validation Page
`dsn~ui-validation~5`

Status: approved

The user selects a rule set and a context. The list contains only the rule sets for the [type of the dataset](validation.md#rule-sets), with the quality gates first. The service [validates](validation.md#queue-of-validations) in the background, and the page asks for the status. The address of the page contains the identifier of the report. The pages of a commit and of the unsaved changes list all reports about this version.

"Passed" is a word for a quality gate. Thus a report without a violation has the text "No violations". A gate with "all shapes that apply" is not examined if no set of shapes examined one of its necessary profiles. The report then has the text "Not examined" with these profiles, and does not look better than the gate. The first line of the report also tells how many sets of shapes the service did not use.

If the user edits, the page also starts a validation of the branch without the changes. A result is new if this second report does not contain it. The page shows only the new results first.

The page puts the results with the same shape and the same message together. Violations are first, after the [own severities](validation.md#own-severities). If the published severity is different, the page also shows it, with the reason, the person and the time. The CSV table has a column for each of the two severities.

The page names the rules that were off. Their results are not known. If the address contains a rule set, the page shows the stored results with its severities in the selected version, and tells this.

It shows 50 objects for each shape. The user can save all results as a CSV table with the names of the objects, or as a SHACL report in the format N-Triples. The page does not show a report of more than 16 MB. The user can save it as a file.

If the rules stop "Save", the message contains links to the reports.

Covers:
- `req~ui-validation~2`

Needs: impl, utest

### Results on the Object Page
`dsn~ui-findings~3`

Status: approved

The page reads the newest complete report of each rule set about the data of its context. The [service](validation.md#interface-for-quality-gates) also finds a report of an older commit with the same data, for example after a changed severity. If there is none, the page uses the newest report about the commit. It shows the results for the object, with the severity and the message. The severity is the [own one](validation.md#own-severities) of the rule set. If the published one is different, the page adds it. A result with a path is at its property. All other results are at the top of the page.

Two [limits](operation.md#limits-of-the-pages) protect the browser. The page does not read a report with more results than `nmm.ui.max-findings`, and it reads `nmm.ui.max-reports` reports at most. If the page did not read a report, for one of these limits or for a problem, it shows the results of all other reports. A list at the top of the page then contains a link to each absent report, the reason, and what the user can do. The reports above the maximum number have one line together, because a context can have many grids. A link contains the authority of the report. If the page cannot read the status of the rule sets, it tells that reports can be absent.

If there is no report with results, the page shows nothing. It does not start a validation.

Covers:
- `req~ui-findings~1`

Needs: impl, utest

### Severity from a Result
`dsn~ui-severities~1`

Status: approved

In a report, each group of results has a field for the severity next to its title. It contains: as published, violation, warning, info, and off. It shows the value of the rule set in the selected version. If the report has a different severity, a link shows the report with the present ones. The user can change more than one group. A bar then shows the names of the changed rules and the rule set, one field for the reason, and "Save the severities". All changes are one commit.

Then the page shows the same report again with the new severities. A message tells that they are saved, and it gets the focus. The changes belong to one report and one rule set. If the user opens a different one, the page deletes them after a [question](#question-before-the-user-leaves-a-page). If a rule changed to or from "off", the page offers a new validation.

The field appears only with the right "Rules" and in a branch. A group of a rule without an IRI has no field. A text tells that such a rule always keeps its published severity. It also names the two other ways. The user can stop the node shape around the rule, or leave out the set.

Covers:
- `req~ui-severities~1`

Needs: impl, utest

### Severities of Many Rules
`dsn~ui-rule-list~1`

Status: approved

The page "Rules" has a table with the rules of a rule set. It reads the shapes with SPARQL:

| Column | Content |
|---|---|
| Rule | `sh:name` with the message, or else the message, or else the last part of the IRI |
| Set | The sets of shapes. A rule in more than one set has one row, because its severity applies in all of them. |
| Published | `sh:severity`, or violation if the shape has none |
| Own | The own severity, or nothing |
| Reason, person, time | From the entry |

The table contains only the rules in the sets of this rule set, and 50 rows on a page. The user can filter by a text, a set, the published severity and the own severity. The user selects rows, or all rows of the filter, and sets one severity and one reason for them. The page then shows how many rules change, before the user saves them. "As published" deletes the own severities.

For a node shape, the table tells the number of its property shapes with an IRI. "Off" also stops them, and their rows tell this. A node shape without a condition of its own is a group. A different severity has no effect on it, thus the page does not set one. The user can select its rules instead.

Below the table, a list tells the number of the rules without an IRI in each set. The filter for the sets contains only the sets of this rule set. The page counts only blank nodes with a condition and not lists such as `sh:path`.

Above the table, the page names each own severity whose IRI no set of the dataset contains. It also names the ones whose rule is not in the sets of this rule set. The user can delete these entries together.

Covers:
- `req~ui-severities~1`

Needs: impl, utest

### Overview of the Quality Gates
`dsn~ui-gates~3`

Status: approved

One component shows the [status of the gates](validation.md#interface-for-quality-gates). The pages "Start", "Validation", "Commit", "Review" and "Your changes" use it for their version. Because a study is a dataset, it has the same overview.

| Status | Text |
|---|---|
| `PASSED` | Passed |
| `NOT_PASSED` | Not passed, with the numbers of the results, the error, or "no data for SSH". For unknown models, the page tells their number and has a link to the context. |
| `OUT_OF_DATE` | Out of date, with a link to the old report. The old numbers are not visible, because they do not agree with the present rules. |
| `NOT_EXAMINED` | Not examined, or "no shapes apply", or "no shapes examined the data of SSH" |
| `RUNNING` | Running |
| `LIMITED` | You cannot read all data of this gate |

With "Passed", the page tells the number of sets that operated, of rules that are off, and of results with an own severity. If warnings or all results also stop the gate, the page tells this. Thus the user sees what the word means.

All pages show each gate for each authority with data at the [scenario time of the page](web-interface.md#scenario-time-of-a-page). The own scenario time of an authority can be different, for example 14:00 for a page at 14:30. The page then shows the status at the own time, if the data is the same at the two times. If not, it asks the service for the status at the time of the page. An authority without an answer is "Not examined". Thus a gate is never passed while the status of an authority is absent. If the user selects an authority on "Validation", this page shows only the gates for this context. Without a selected authority, it adds a line for all authorities together, because "Validate the data" examines them in this way. On "Validation", a second table has one row for each authority and time, and one column for each gate. A page of the table contains the times of one answer of the service. The page reads it after the user opens it.

"Validate the data" always names the time in the request. If the data has only one authority, it also names this one. The report then has the same scope as the gate.

"Validate" starts the validation of a gate for each authority in the table that is out of date or not examined. The line for all authorities together has its own button, because this validation is larger. After an error, a button starts the validation again, because the cause can be temporary. During a validation, the component reads the status again, with longer and longer pauses.

Without a gate, a user with the right "Rules" sees a link to the drafts on the page "Validation". All other users see nothing.

Covers:
- `req~ui-gates~1`

Needs: impl, utest

### Drafts of Quality Gates
`dsn~ui-gate-drafts~3`

Status: approved

The page "Rules" makes the drafts from the [sets of shapes](validation.md#interface-for-profiles) in the dataset. The product contains no shapes and no list of rules.

| Draft | Sets of these profiles | Profiles whose data must exist |
|---|---|---|
| Ready for power flow (draft) | EQ, EQBD, SSH, TP | EQ, SSH |
| Ready for short circuit (draft) | EQ, EQBD, SC, SSH, TP | EQ, SC, SSH |

SSH is necessary for a short circuit, because it contains the states of the switches.

A draft is a proposal for studies, because a calculation is only possible there. The names of the profiles are also only a proposal. The user can change each part of a draft before the first save.

A draft contains a set if all its profiles are in the list, or if the set is for all data. It has no own severities. All its actions are off, and only violations stop. A text tells which action to set, so that each commit gives the gate a new status. The severity of a rule is a decision of an expert, thus the draft does not guess it.

The page shows the sets of the draft, and the profiles of the list without shapes. A text tells: "This is a draft. Nobody examined if these rules are sufficient for this task." If the dataset has no shapes for a profile whose data must exist, the page shows the reason and does not offer the draft.

"Use this draft" opens the form for a new rule set with these values. Only "Save the rule set" makes a commit. The word "draft" stays in the title until the user deletes it. The service does not know drafts.

Covers:
- `req~ui-gate-drafts~1`

Needs: impl, utest

### Question before the User Leaves a Page
`dsn~ui-unsaved~3`

Status: approved

These pages can contain input that is not saved:

- the form of an object, and the copy of an object
- the [table with many objects](web-interface-editing.md#table-with-many-objects)
- the message and the answers to conflicts on the page "Your changes", and the comments and titles of a review
- the form and the comments of a project
- a report, the page of a rule set, and the reason for a severity
- the forms for a workflow, a permission, an archive and the notice

If the user then selects a link, a different dataset, version, authority or scenario time, or "Back" of the browser, a window asks. "Stay" keeps the input and the address. "Leave without saving" deletes the input. The browser itself asks before it closes or loads the page.

Filters, the parameters of a calculation and forms with only one name need no question. A new rule set or a draft without a change by the user needs no question. The next page of a table also needs none, because the table keeps the input. The input of a table belongs to one context. Thus a value for one scenario time never goes into the data of a different one.

Covers:
- `req~ui-unsaved~2`

Needs: impl, utest

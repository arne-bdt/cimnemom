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
`dsn~ui-rules~1`

Status: approved

A table shows the [rule sets](validation.md#rule-sets) with the time of each validation. A form changes one of them and sends all rule sets together. The page reports incorrect input before the user can save it.

A second table is closed at first, because most users do not need it. Its title tells the number of the profiles with findings. It shows the profiles, their [descriptions](validation.md#descriptions-of-profiles) and the findings. For a profile without a description, the user can put the generated one into the dataset or save it as a file. A user can change the rules only in a branch, and not in an edit.

Covers:
- `req~ui-rules~1`

Needs: impl, utest

### Report on the Validation Page
`dsn~ui-validation~2`

Status: approved

The user selects a rule set and a context. The service [validates](validation.md#queue-of-validations) in the background, and the page asks for the status. The address of the page contains the identifier of the report. The pages of a commit and of the unsaved changes list all reports about this version.

If the user edits, the page also starts a validation of the branch without the changes. A result is new if this second report does not contain it. The page shows only the new results first.

The page puts the results with the same shape and the same message together. Violations are first. It shows 50 objects for each shape. The user can save all results as a CSV table with the names of the objects, or as a SHACL report in the format N-Triples. The page does not show a report of more than 16 MB. The user can save it as a file.

If the rules stop "Save", the message contains links to the reports.

Covers:
- `req~ui-validation~2`

Needs: impl, utest

### Results on the Object Page
`dsn~ui-findings~1`

Status: approved

The page reads the newest complete report of each rule set about the commit. It does not read a report with more than 5,000 results. It shows the results for the object, with the severity and the message. A result with a path is at its property. All other results are at the top of the page.

If there is no such report, the page shows nothing. It does not start a validation.

Covers:
- `req~ui-findings~1`

Needs: impl, utest

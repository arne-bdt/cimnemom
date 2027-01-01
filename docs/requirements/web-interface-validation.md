# Requirements: Pages for the Validation

The general requirements are in [web-interface.md](web-interface.md).

### Sets of Shapes in the Browser
`req~ui-shapes~1`

Status: approved

The web interface must let a user add files with shapes to a dataset and delete them. It must let the user select the sets and the shapes for a validation.

Rationale: The published shapes for one standard are in many files, and not all of them apply to each model.

Covers:
- `feat~web-interface~1`
- `feat~validation~1`

Needs: dsn

### Validation in the Browser
`req~ui-validation~2`

Status: approved

The web interface must validate the data of a context, also with changes that the user did not save. For each result, it must show the severity, the message and a link to the object.

It must show which results the changes of the user cause.

It must let the user save the report as a file, and open the reports that the server keeps.

Rationale: A user can correct an error before other users see it.

Covers:
- `feat~web-interface~1`
- `feat~validation~1`

Needs: dsn

### Rules in the Browser
`req~ui-rules~2`

Status: approved

The web interface must let a user make, change and delete rule sets. The user must be able to select the type of the datasets to which a rule set applies. It must show the profiles of each set of shapes, the source of this information and the errors in it.

Covers:
- `feat~web-interface~1`
- `feat~validation~1`

Needs: dsn

### Results at the Object
`req~ui-findings~1`

Status: approved

The page of an object and its form must show the results of the last validation, each one at the property with the problem.

Rationale: The user then corrects the value where the user sees it.

Covers:
- `feat~web-interface~1`
- `feat~validation~1`

Needs: dsn

### Severities in the Browser
`req~ui-severities~1`

Status: approved

A user with the necessary right must be able to set the severity of a rule directly from a result in a report. The user must also be able to set it for many rules together.

The web interface must show the published severity, the own severity, the reason and the person. It must name each own severity whose rule the shapes do not contain.

Rationale: A new version of the published shapes can contain other rules.

Covers:
- `feat~web-interface~1`
- `feat~validation~1`

Needs: dsn

### Quality Gates in the Browser
`req~ui-gates~1`

Status: approved

The web interface must show for the selected version which quality gates the data passes. For a dataset with more than one scenario time, it must also show this for each time.

Covers:
- `feat~web-interface~1`
- `feat~validation~1`

Needs: dsn

### Drafts for Quality Gates
`req~ui-gate-drafts~1`

Status: approved

The web interface must supply a draft of a quality gate for a power flow and one for a short-circuit calculation. The user must see that they are drafts. A draft must have no effect before a user with the necessary right changes or accepts it and saves it.

Rationale: The product contains no rules, and only an expert can tell which rules a task needs.

Covers:
- `feat~web-interface~1`
- `feat~validation~1`

Needs: dsn

### Keep Unsaved Changes of the Rules
`req~ui-unsaved~2`

Status: approved

A user can enter values, texts or settings into a form and not save them. The web interface must ask before it deletes this input.

Rationale: A user can change many values or rules together, and one incorrect click must not delete this work.

Covers:
- `feat~web-interface~1`
- `feat~validation~1`

Needs: dsn

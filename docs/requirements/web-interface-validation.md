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
`req~ui-rules~1`

Status: approved

The web interface must let a user make, change and delete rule sets. It must show the profiles of each set of shapes, the source of this information and the errors in it.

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

# Requirements: Projects

[ADR 27](../adr/0027-keep-each-project-in-a-branch.md) contains the reasons for the concept.

### Description of a Project
`req~project-records~1`

Status: approved

A user who can change data must be able to describe the changes of a branch as a project.

A project must contain a title, a target date, a status and a parent. It can contain a description, a responsible person, a type, a group and the projects that must be ready before. The target date is a day without a time.

The server must keep each change of the description with its author and its time. It must reject relations in which a project waits for itself.

Rationale: Planners prepare many changes of the grid at the same time. Each change has its own date.

Covers:
- `feat~projects~1`

Needs: dsn

### No New Projects in a Study
`req~no-study-projects~1`

Status: approved

The server must reject a new project in a study. A project that is already there must stay readable, and users must be able to change it and to complete it.

Rationale: A project is a plan for the master data. A study is a copy for a period.

Covers:
- `feat~projects~1`

Needs: dsn

### Status of a Project
`req~project-status~1`

Status: approved

A project must have one of these statuses: planned, agreed, in operation or cancelled.

- Only a user who can merge into the parent can agree to a project. The agreement applies to the version that this user read.
- Only a merge into the parent gives a project the status "in operation". Then nobody can change the project or its branch.
- The server must not merge a cancelled project into its parent.
- At the target date, the server must not change the status or the data.

Rationale: Target dates often move. A person decides when the change is in the real grid.

Covers:
- `feat~projects~1`

Needs: dsn

### Newest Data of the Parent
`req~project-update~1`

Status: approved

A user must be able to put the changes of a project on top of the newest data of its parent. This also applies if the parent has a newer model of the same authority and profile.

If the project and its parent changed the same property in different ways, the user must decide. Without a decision about each conflict, the server must not change the project.

The server must not merge a project into its parent while the parent has a newer model than the project.

Rationale: Without this function, the changes of a project stay in an old model, and the new model does not contain them.

Covers:
- `feat~projects~1`

Needs: dsn

### Checks of Open Projects
`req~project-checks~1`

Status: approved

The server must compare each open project with its parent and with the other open projects, without a request from a user. It must tell the user about these cases:

- The project and its parent changed the same property, or one of them deleted an object that the other one uses.
- The parent has a newer model.
- Two projects change the same object, or one of them deletes an object that the other one uses.
- The target date is in the past, or a necessary project has a later date or is cancelled.

A result must tell to which versions it applies. A finding must not prevent work in the project.

A user must not see findings about data that this user cannot read.

Rationale: Planners must see a conflict when it occurs, and not at the merge.

Covers:
- `feat~projects~1`
- `feat~permissions~1`

Needs: dsn

### Rules for Open Projects
`req~project-rules~1`

Status: approved

An administrator must be able to select rule sets for the open projects. The server must apply them in the background to the grid of each target date. This grid contains all open projects up to this date.

If a date brings a new result, the server must show it as a finding at the projects that cause it. Problems that the grid already has are not findings of a project.

Rationale: Two projects can each conform to the rules, and together they do not.

Covers:
- `feat~projects~1`
- `feat~validation~1`

Needs: dsn

### Complete Models in a Project
`req~project-complete-models~1`

Status: approved

A user must be able to change the grid in a different program and import the complete model into a project. The server must use the differences between this model and the model of the parent as the changes of the project.

An imported complete model must not hide later changes of the parent or of other projects.

Rationale: Many planning tools can only export complete models.

Covers:
- `feat~projects~1`

Needs: dsn

### Grid of the Future
`req~future-grid~1`

Status: approved

A user must be able to get the grid for a date in the future. It must contain the parent and all agreed projects with a target date up to this date. The user can also include the planned projects, or select the projects.

If a project does not agree with the grid at this date, the server must leave it out and tell the reason. All functions that read data must operate with this grid.

Rationale: Planners calculate and examine the grid in which their change will operate.

Covers:
- `feat~projects~1`

Needs: dsn

### Pages for Projects
`req~ui-projects~2`

Status: approved

The web interface must show all open projects by target date, together with the findings of each check. For each finding, it must show the values of all sides. A user must be able to decide about conflicts there. For a conflict between two projects, it must tell who decides, and which solutions there are.

The page and the form of an object must show the open projects that change this object.

Covers:
- `feat~projects~1`
- `feat~web-interface~1`

Needs: dsn

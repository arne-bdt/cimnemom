# 27. Keep each project in a branch

Date: 2026-12-26

## Status

Accepted. The [design](../design/projects.md) contains the details. For datasets with the type master data, [ADR 35](0035-keep-no-times-in-master-data.md) replaces these parts:

- The check "New model". A new model is a new version of the same graph.
- The section "Newer models of the parent". The transfer stays, but it compares graphs with the same name.

## Context

Planners prepare changes of the grid for a date in the future. For example, one planner adds a wind park to station A, and a different planner adds a transformer to station B. The two projects are open at the same time, and each has its own target date.

A project can become wrong while it is open. The parent branch changes, or a different project changes the same object. Planners must see this early. They also need the grid for each date in the future.

This decision is the basis for the requirements of [M3](../roadmap.md#m3-power-system-projects-and-future-models).

## Options

1. A project is a list of patches with a date. The service applies them for each request. This needs new functions for history, permissions, forms and reviews.
2. A project is a dataset, like a study. It is isolated. Thus the service cannot compare it with other projects.
3. A project is a branch with more information. All functions for branches operate immediately. A grid for a date in the future needs a merge of many branches.

## Decision

We will use option 3.

### Project

A project has one branch, a title, a description, a target date, a responsible person and a type. It also has a parent and relations to other projects. The parent is a branch, usually `main`, or a different project. The relation "needs" tells that a different project must be ready first. A group connects projects that belong together. A project with more than one step is a group with one project for each step.

| Status | Meaning |
|---|---|
| planned | Planners change the branch. |
| agreed | The project is a part of the future grid. Each change of its content needs a new agreement. |
| in operation | The project is in its parent. Nobody can change it. |
| cancelled | The project is not a part of the future grid. The branch stays. |

At the target date, nothing changes automatically, because dates often move. The page shows that the project is due. A person then merges it with the usual [review](../design/reviews.md).

### Checks in the background

| Check | It finds |
|---|---|
| Parent | The parent and the project changed the same property. Or the parent deleted an object that the project uses. |
| New model | The parent has a newer model of the same series. The changes of the project are in the older model. |
| Other projects | Two open projects change the same property, or one deletes what the other uses. |
| Same object | Two projects change different properties of one object. This is only information. |
| Dates | A project is ready before a project that it needs, or its target date is in the past. |

The service also applies [rule sets](../design/projects.md#rules-for-the-future-grids) to the grids of the future.

The service keeps an index with the changed objects and properties of each open project. It compares only projects that have an entry in common. Thus wind park A and transformer B need no comparison.

A check starts after a commit in the project or its parent, and after a change of a date or a relation. The service examines only the projects with an effect. A result contains the commits that it applies to. If a commit is not the newest one, the page shows the result as old.

A finding does not stop the work in a branch. Only the merge into the parent needs a solution for each conflict.

### Newer models of the parent

An import with a later scenario time makes a new graph. A usual merge puts the changes of the project into the older graph, and finds no conflict. Then the project has no effect on the new model. Thus the service must transfer the changes of a project to the newest model of the same authority and profile. It compares them for each object and property. This is a new function, and we make it first.

### Grid of the future

A client asks for the grid of a date, for example 2030-06-30. The service uses the parent and adds all agreed projects with a target date up to this date. It uses the sequence of the relations and the dates. The client can also send a list of projects, or include planned projects. The result is a temporary branch. Thus all queries, tables, diagrams and rules operate on it. After a change of an input, the client asks for a new one. A study keeps a copy, and thus it does not change.

### Overviews

- **Time line**: all projects with their target dates, relations and findings, in groups for grids or types.
- **List**: one line for each project, with one column for each type of check.
- **Project**: the changes, the findings with the values of all sides, and the action "Use the newest data of the parent".
- **All other pages**: they can show the grid of the future. An object shows the open projects that change it, also in the form for changes.

## Consequences

- Reviews, permissions, history, forms and diagrams operate for projects without a new concept.
- Planners see conflicts when they occur, and not at the merge.
- The store must keep the branches of all open projects in memory. They share the data of their parent. A [test with 200 projects](../design/projects.md#checks-in-the-background) needed only little memory.
- The transfer to a newer model needs stable identifiers. If a source gives new identifiers to the same objects, the service cannot transfer the changes.
- Text about a project is visible to all users of the dataset.

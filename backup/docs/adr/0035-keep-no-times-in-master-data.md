# 35. Keep no times in master data

Date: 2026-12-31

## Status

Accepted. For master data, this decision replaces parts of [ADR 13](0013-separate-working-data-from-exchanged-models.md) and [ADR 27](0027-keep-each-project-in-a-branch.md). ADR 13 applies to studies without a change. [ADR 36](0036-let-administrators-decide-about-profiles.md) replaces the third point of the decision. The [design](../design/master-data.md) contains the details.

## Context

The project owner gave [rules](../studies/master-data-and-scenarios.md#rules-of-the-project-owner) for master data: its data has no times, and it contains only some of the profiles. A user looks at master data for today, or for a later date with all projects up to this date.

ADR 13 makes the scenario time a part of the key of working data. Thus a new EQ is a second graph next to the old one. This has three results that contradict the rules:

- A DL or an ER that refers to the old EQ hides the new EQ.
- Projects need special code to find a newer model.
- The history of the equipment is in many graphs.

## Options

1. Keep the time in the name, and let the context select the newest graph. No name changes. The three results stay.
2. Remove the time from the name only, and keep it in the information about the data. The time slots read the information, thus the data would not apply before this time.
3. Remove the time from the name and from the information. The header in the register keeps it. The time then decides only the sequence of the versions.

## Decision

We will use option 3 for master data. A dataset is always master data or a study.

1. **Key.** The key of working data is the purpose, the profile and the authority. A new model is a new version of the same graph.
2. **One rule for each change.** The service examines each new commit. An existing commit obeyed the rule already. The rule is in one class. It reads names, the information of the changed data and the decisions about the profiles. It reads no objects.
3. **Only permitted profiles.** Data of a grid, a boundary and common data needs a profile that is permitted in master data. [ADR 36](0036-let-administrators-decide-about-profiles.md) tells who decides it.
4. **Sequence.** `Supersedes` decides first, then the scenario time, then the version number. The service compares a file with the last imported model of the branch. Exports do not decide. An identifier from the user is stronger than these rules.
5. **Two differences from one version stay an error**, also with different scenario times. Otherwise, the changes of one source would disappear without a message.
6. **Export.** Without a time from the user, the scenario time is the time of the commit that made the content. The identifier of the commit contains this time. It is never before the time of the version that the model replaces. This version is the last exchanged model of the same branch.
7. **Merge of a project.** The service always calculates it with the [transfer](../design/projects.md#transfer-of-changes). The same applies to each branch with a model for a later time. The parent keeps its own last exchanged model. The time of a planned model thus never decides about a later delivery.
8. **Equal values.** The transfer finds that `10` and `10.0` are equal, and that blank nodes with the same content are equal. The import does not change the values of a file.
9. **One place decides.** `DatasetTypes` tells if a dataset has no times.

## Consequences

- The [resolution of a context](../design/contexts.md#resolution-of-a-context) needs no change. A trial with a DL and a new EQ gave the new EQ for each time.
- A calculation needs a study, because master data has no times.
- An archive with the same model for many times makes many versions of one graph. All versions before the newest one get commits beside the branch.
- A difference model with a later time does not make a second graph. After a change of a different source, it is an error, and the user decides.
- The commit of a project merge always has two parents. The service does not only move the branch of the parent.
- Projects exist only in master data. Thus the special code for newer and complete models does not exist now.
- Master data and studies have different names for their graphs. Each test of an import or an export must tell which type it uses.

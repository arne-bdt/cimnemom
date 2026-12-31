# 35. Keep no times in master data

Date: 2026-12-31

## Status

Accepted. For datasets with the type master data, this decision replaces parts of [ADR 13](0013-separate-working-data-from-exchanged-models.md) and [ADR 27](0027-keep-each-project-in-a-branch.md). For all other datasets, the two ADRs apply without a change. The [design](../design/master-data.md) contains the details.

## Context

The project owner gave [rules](../studies/master-data-and-scenarios.md#rules-of-the-project-owner) for master data: its data has no times, and it contains only structural data. A user looks at master data for today, or for a later date with all projects up to this date.

ADR 13 makes the scenario time a part of the key of working data. Thus a new EQ is a second graph next to the old one. This has three results that contradict the rules:

- A DL or an ER that refers to the old EQ hides the new EQ.
- Projects need special code to find a newer model.
- The history of the equipment is in many graphs.

## Options

1. Keep the time in the name, and let the context select the newest graph. No name changes. The three results stay.
2. Remove the time from the name only, and keep it in the information about the data. The time slots read the information, thus the data would not apply before this time.
3. Remove the time from the name and from the information. The header in the register keeps it. The time then decides only the sequence of the versions.

## Decision

We will use option 3, only for a dataset whose selected type is master data.

1. **Key.** The key of working data is the purpose, the profile and the authority. A new model is a new version of the same graph.
2. **One rule for each change.** The service examines each new commit, and each commit that a branch gets. The rule is in one class. It reads names, the information of the changed data and the types of the profiles. It reads no objects.
3. **Only confirmed types.** Data of a grid needs a profile with the confirmed type "structural". A proposal is not sufficient.
4. **Sequence.** `Supersedes` decides first, then the scenario time, then the version number. The service compares a file with the last exchanged model of the branch. An identifier from the user is stronger than these rules.
5. **Two differences from one version stay an error**, also with different scenario times. Otherwise, the changes of one source would disappear without a message.
6. **Export.** Without a time from the user, the scenario time is the time of the commit that made the content. The identifier of the commit contains this time. It is never before the time of the version that the model replaces.
7. **Merge of a project.** The service always calculates it with the [transfer](../design/projects.md#transfer-of-changes). The parent keeps its own last exchanged model. The time of a planned model thus never decides about a later delivery.
8. **Equal values.** The transfer finds that `10` and `10.0` are equal, and that blank nodes with the same content are equal. The import does not change the values of a file.
9. **One place decides.** `DatasetTypes` tells if a dataset has no times. No other class compares the type for this question.

## Consequences

- The [resolution of a context](../design/contexts.md#resolution-of-a-context) needs no change. A trial with a DL and a new EQ gave the new EQ for each time.
- A calculation needs a study, because master data has no operating data.
- An archive with the same model for many times makes many versions of one graph. All versions before the newest one get commits beside the branch.
- A difference model with a later time does not make a second graph. After a change of a different source, it is an error, and the user decides.
- The commit of a project merge always has two parents. The service does not only move the branch of the parent.
- The special code for newer and complete models stays for datasets without a type, until the step TY7 of the [concept](../studies/master-data-and-scenarios.md#steps).
- Datasets with the two behaviors exist at the same time. Each test of an import, an export or a project must tell which one it uses.

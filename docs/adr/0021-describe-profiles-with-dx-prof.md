# 21. Describe profiles with DX-PROF and validate rule sets

Date: 2026-12-25

## Status

Accepted

## Context

A client selected the shapes and the data for each validation (`req~stored-shapes~1`). This gave incorrect reports: data of a necessary profile was missing, and a rule for a class did not apply to its subclasses. ENTSO-E describes the profiles of CGMES with DX-PROF, but most other profiles have no description. The project owner wants different rules for different steps of the work, and usual editing must not wait (`req~rule-triggers~1`, `req~background-validation~1`).

## Options

1. DX-PROF, together with an analysis of the shapes that makes missing descriptions. The disadvantage is that the analysis is our own work, and it can select an incorrect profile. A person can replace each description.
2. Only DX-PROF. The disadvantage is that there is no correct validation without a description.
3. A configuration of our own. The disadvantage is that nobody can exchange it, and each user must write it.

For the time of a validation, the store could validate each commit itself. The disadvantage is that the store does not know contexts and profiles ([ADR 9](0009-separate-the-store-from-the-nmm-service.md)).

## Decision

We will use option 1. The NMM service plans and starts the validations. An administrator combines sets of shapes into rule sets and selects an action for each of them. A mandatory validation operates on a commit beside the branch. Thus no other client sees data that the rules do not permit.

## Consequences

- With the shapes of ENTSO-E for CGMES 3.0, the analysis finds the same profiles as the published descriptions in most cases. It also finds names in the shapes that no schema contains.
- The descriptions and the rule sets have versions together with the data.
- The database of the NMM service becomes larger, because it contains all reports.
- A mandatory validation makes a commit slower. By default, no rule set is mandatory.
- The commits that the rules do not permit stay in the store beside the branch, together with their reports.

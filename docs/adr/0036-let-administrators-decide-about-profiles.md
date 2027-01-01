# 36. Let administrators decide about profiles

Date: 2027-01-01

## Status

Accepted. This decision replaces the third point of [ADR 35](0035-keep-no-times-in-master-data.md), and the time resolutions of [ADR 15](0015-keep-each-study-in-its-own-dataset.md). All other points of them stay.

## Context

Each profile had one of three types. The type decided if master data can contain the profile, and if its data has times in a study. The service proposed the type from the schema and from a small list. An administrator could change it.

This had three problems:

- The proposal was wrong for some profiles, and nobody saw it.
- One type answered two questions. Thus an organization could not keep typical loads in its master data and also have loads for each hour in a study.
- New profiles of ENTSO-E or of an organization do not always agree with the three types.

The project owner decided that administrators select the profiles of the master data, and that the system has no fixed logic for this.

## Options

1. Keep the types, and delete only the proposal. The second problem stays.
2. Two independent decisions for each profile, without a proposal. An administrator must decide before the first import.
3. As option 2, but with a list of defaults in the product. The first import then needs no decision, but the product has a fixed logic again.

## Decision

We will use option 2.

1. **Two decisions.** An administrator decides if a profile is in the master data. Independently, the administrator decides what one file applies to in a study. This is the whole study, one day, one hour, 15 minutes, or exactly its time. One graph of the dataset contains all decisions. It replaces the graph of the types and the graph of the time resolutions.
2. **No decision is a state of its own.** Master data refuses such a profile. In a study, its data applies exactly to its time. The pages tell both in words.
3. **No guess from a schema.** An independent profile declares that its data has no time. Only this statement counts, and only for the second decision.
4. **The operator can write usual decisions into the configuration.** The product has none.
5. **Master data is the substitute.** If a profile is in the master data and has times in a study, the copy applies to the times without data of their own. The system always tells it.

## Consequences

- An administrator has more work before the first import. The page asks for the missing decisions during the import, and it saves many decisions together.
- The rule for each change examines a new decision in the same way as new data. Thus a decision never disagrees with the data.
- The rule "no calculation in master data" belongs to the type of the dataset, and not to the profiles.
- A calculation can use values that nobody supplied for its time. Only the texts on the pages and in the answers protect the user from a wrong conclusion.
- A migration to new versions of the profiles cannot decide where a new profile lives. An administrator decides it.
- The archive of the deliveries has no dataset. Its setting tells only which files start no set.

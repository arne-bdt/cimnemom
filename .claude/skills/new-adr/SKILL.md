---
name: new-adr
description: Record an architecture decision. Use when a choice is difficult to change later, has effects on more than one component, or selects a technology.
argument-hint: "[decision]"
---

# Write an ADR

Decision: $ARGUMENTS

1. Read `docs/arc42/09-decisions.md`. Read an ADR only if it has an effect on this decision.
2. Copy [template.md](template.md) to `docs/adr/NNNN-short-title.md`. Use the next number.
3. Compare a minimum of two options. Include the disadvantages of the option that you recommend.
4. Refer to the applicable requirements by ID.
5. Set the status to `Accepted`. Record the decision in `docs/review.md`. Add a row to `docs/arc42/09-decisions.md`.
6. If the decision changes the structure, update `docs/architecture/workspace.dsl`. Then run `python tools/docs.py c4`.
7. Run `python tools/docs.py check`. Tell the user about the ADR.

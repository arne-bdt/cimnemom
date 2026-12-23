---
name: new-requirement
description: Write or change requirements for a capability. Use when the user describes a need, a feature or a limit that is not in docs/requirements.
argument-hint: "[need or capability]"
---

# Write a requirement

Need: $ARGUMENTS

1. Search `docs/requirements/` for items about the same subject. Change an item if it fits.
2. Find the data that is missing: actor, event, response, limit, error condition. Ask the user a maximum of four questions.
3. Write the feature in `features.md` if it is new. Write the requirements in one file for the capability.
4. Set `Status: proposed` on each new or changed item.
5. Examine each requirement. A person must be able to write a test for it. It must not contain a solution.
6. Run `python tools/docs.py ste` and `python tools/docs.py refs`. Correct the errors.
7. Show the user the items and the open questions. Stop. The user approves the items.

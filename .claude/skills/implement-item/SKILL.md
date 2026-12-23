---
name: implement-item
description: Implement an approved requirement from design to tests. Use when the user gives a requirement ID or asks to implement a requirement.
argument-hint: "[requirement ID]"
---

# Implement a requirement

Item: $ARGUMENTS

1. Run `python tools/docs.py show $ARGUMENTS`. If the status is not `approved`, stop and tell the user.
2. Read the design file with the same name. Read an ADR only if the design refers to it.
3. If there is no design item, write one with `Status: proposed`. Show it to the user and stop.
4. Write the tests first. Add the test tags. Make sure that the tests fail.
5. Write the code. Add the `impl` tags. Make sure that the tests pass.
6. Run `python tools/docs.py check`. Correct the errors.
7. Tell the user which items are complete and which files changed.

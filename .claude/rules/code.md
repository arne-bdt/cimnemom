---
paths:
  - "src/**/*"
  - "tests/**/*"
---

# Code and traces

- Put a trace tag in a comment immediately before the code: `[impl->dsn~short-name~1]`.
- Use `utest` for a unit test and `itest` for an integration or performance test.
- Put the tag on the smallest function or class that contains the behavior.
- Add a tag only if the code fully does what the item tells. A tag is a claim that a person reviews.
- If a trace is out of date, read the item again and correct the code. Do not change only the number.

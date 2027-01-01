---
paths:
  - "docs/requirements/**/*.md"
  - "docs/design/**/*.md"
---

# Specification items

Use this format. Keep this sequence of keywords.

```markdown
### Short Title
`req~short-name~1`

Status: proposed

When EVENT, the SYSTEM must RESPONSE.

Rationale: One or two sentences.

Covers:
- `feat~parent-name~1`

Needs: dsn
```

- The chain is `feat` → `req` → `dsn` → `impl` and `utest`. A quality requirement also needs `itest`.
- Write one requirement in each item. Use "must" one time.
- Give a number and a unit for each limit.
- A requirement tells what the system does. A design item tells how the system does it.
- Do not change the name in an ID. Other files refer to it.

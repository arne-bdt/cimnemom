---
paths:
  - "docs/adr/**/*.md"
  - "docs/arc42/**/*.md"
  - "docs/architecture/**/*"
---

# Architecture documents

- Keep an ADR shorter than one page. Do not change an accepted ADR. Write a new ADR that replaces it.
- Update `docs/arc42/09-decisions.md` when you add an ADR or change its status.
- In arc42 files, link to requirements, ADRs and diagrams. Do not write their content again.
- If an arc42 section is not necessary at this time, keep it empty. Do not write assumptions as facts.
- In the C4 model, use levels 1 to 3 only. Each element must have a description. Each container must have a technology.

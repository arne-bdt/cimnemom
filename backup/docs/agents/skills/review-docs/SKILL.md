---
name: review-docs
description: Compare the documents with the code and find errors that the automatic checks cannot find. Use before a release or when the user asks for a documentation review.
context: fork
---

# Review the documents

Do not change files. Report only.

1. Run `python tools/docs.py check`. Report the errors.
2. For each design item, read the code with the related tag. Report code that does not do what the item tells.
3. For each test tag, read the test. Report a test that does not prove the item.
4. Compare the containers and components in `docs/architecture/workspace.dsl` with the code. Report differences.
5. Find facts that occur in more than one document. Report each location.
6. Report words that have more than one meaning in the text.

Sort the findings by risk. Give the file, the line and the necessary correction for each finding.

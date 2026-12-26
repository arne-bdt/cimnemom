# 6. Runtime View

## A change of a model

This sequence applies to each update, merge and revert through the NMM service. The design is in `dsn~managed-change~2` and `dsn~validation-gate~1`. With a mandatory rule set, the branch moves only after the validation.

```mermaid
sequenceDiagram
    Client->>NMM: SPARQL update
    NMM->>NMM: Find the user and the permissions
    NMM->>Store: The same update with trial=true
    Store-->>NMM: Changes and the newest commit
    NMM->>Store: Read the information about the changed data
    NMM->>NMM: Update the revisions and the links
    NMM->>Store: Changes, permissions and If-Match
    Store->>Store: Compare the changed graphs with the permissions
    Store->>PostgreSQL: Event and changes in one transaction
    Store-->>NMM: New commit
    opt A rule set is mandatory
        NMM->>Store: Validate the new commit
        Store-->>NMM: Results
        NMM->>Store: Move the branch to the new commit
    end
    NMM-->>Client: New commit, or the results that stop the change
```

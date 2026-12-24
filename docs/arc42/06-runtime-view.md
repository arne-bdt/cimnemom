# 6. Runtime View

## A change of a model

This sequence applies to each update, merge and revert through the NMM service. The design is in `dsn~managed-change~2`.

```mermaid
sequenceDiagram
    Client->>NMM: SPARQL update
    NMM->>Store: The same update with trial=true
    Store-->>NMM: Changes and the newest commit
    NMM->>Store: Read the information about the changed data
    NMM->>NMM: Update the revisions and the links
    NMM->>Store: Changes and If-Match
    Store->>PostgreSQL: Event and changes in one transaction
    Store-->>NMM: New commit
    NMM-->>Client: New commit
```

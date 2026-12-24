# 6. Runtime View

## A change of a model

This sequence applies to each update, merge and revert through the NMM service. The design is in `dsn~managed-change~1`.

```mermaid
sequenceDiagram
    Client->>NMM: SPARQL update
    NMM->>Store: The same update with trial=true
    Store-->>NMM: Changes and the newest commit
    NMM->>Store: Read the headers of the changed models
    NMM->>NMM: Make the new headers
    NMM->>Store: Changes and If-Match
    Store->>PostgreSQL: Event and changes in one transaction
    Store-->>NMM: New commit
    NMM-->>Client: New commit
```

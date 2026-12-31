# 6. Runtime View

## A change of a model

This sequence applies to each update, merge and revert through the NMM service. The design is in `dsn~managed-change~3` and `dsn~validation-gate~3`. With a mandatory rule set, the branch moves only after the validation.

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

## An import in the background

This sequence applies to an import with `save=background`. The design is in `dsn~import-saving~2` and `dsn~background-saving~2`.

```mermaid
sequenceDiagram
    Client->>NMM: Files
    NMM->>NMM: Read the files and calculate the changes
    NMM->>PostgreSQL: Row with the result SAVING, and the register
    NMM->>Store: Changes with save=background
    Store->>Store: Make the commit visible and put it into the queue
    Store-->>NMM: Status 202
    NMM-->>Client: Status 202 and the address of the state
    par Save
        Store->>Store: Encode the graphs and read them again
        Store->>PostgreSQL: Event and contents in one transaction
    and Wait for the result
        NMM->>Store: State of the commit
        Store-->>NMM: SAVED or FAILED
    end
    NMM->>PostgreSQL: Result DONE, or FAILED without the register entries
```

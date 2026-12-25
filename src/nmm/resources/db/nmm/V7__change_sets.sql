-- One row for each change set. The content is JSON and contains the history. The other columns only find the row.
-- The name of the dataset is in lower case.
CREATE TABLE change_set (
    id       uuid PRIMARY KEY,
    dataset  text NOT NULL,
    branch   text NOT NULL,
    target   text NOT NULL,
    status   text NOT NULL,
    content  text NOT NULL
);
CREATE INDEX change_set_dataset ON change_set (dataset, id);
-- A branch cannot have two open change sets for the same target.
CREATE UNIQUE INDEX change_set_open ON change_set (dataset, branch, target) WHERE status IN ('DRAFT', 'IN_REVIEW');

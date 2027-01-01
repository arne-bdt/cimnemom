-- One row for each project. The content is JSON and contains the history. The other columns only find the row.
-- The name of the dataset is in lower case.
CREATE TABLE project (
    id       uuid PRIMARY KEY,
    dataset  text NOT NULL,
    branch   text NOT NULL,
    is_open  boolean NOT NULL,
    closed   boolean NOT NULL,
    content  text NOT NULL
);
CREATE INDEX project_dataset ON project (dataset, id);
-- A branch has one project. After the deletion of the branch, a new one can have the same name.
CREATE UNIQUE INDEX project_branch ON project (dataset, branch) WHERE NOT closed;

-- The newest attempt of each change with a name, and its commit. A client can thus save a change only one time.
-- There is no reference to "dataset": the row exists before the dataset, and it stays after its deletion.
CREATE TABLE operation (
    dataset text NOT NULL,
    name    text NOT NULL,
    attempt integer NOT NULL,
    commit  uuid,
    -- The identifier of the dataset that this operation made.
    created bigint,
    changed timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (dataset, name)
);
CREATE INDEX operation_changed ON operation (changed);

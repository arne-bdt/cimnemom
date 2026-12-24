-- One row for each import and export.
CREATE TABLE exchange (
    id       bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    dataset  text NOT NULL,
    time     timestamptz NOT NULL,
    type     text NOT NULL,
    result   text NOT NULL,
    author   text NOT NULL,
    commit   uuid,
    models   text[] NOT NULL,
    detail   text
);
CREATE INDEX exchange_dataset ON exchange (lower(dataset), id);

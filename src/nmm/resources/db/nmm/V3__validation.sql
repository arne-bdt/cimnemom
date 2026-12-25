-- One row for each validation. The name of the dataset is in lower case. The report is JSON, and the results are N-Triples with gzip.
CREATE TABLE validation (
    id       uuid PRIMARY KEY,
    dataset  text NOT NULL,
    commit   uuid NOT NULL,
    done     boolean NOT NULL,
    report   text NOT NULL,
    results  bytea
);
CREATE INDEX validation_commit ON validation (dataset, commit);
CREATE INDEX validation_open ON validation (id) WHERE NOT done;

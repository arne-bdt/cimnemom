-- One row for each version of the permissions. The service never changes a row, thus the table is also the audit log.
CREATE TABLE grant_version (
    number  bigint PRIMARY KEY,
    time    timestamptz NOT NULL,
    author  text NOT NULL,
    grants  text NOT NULL
);

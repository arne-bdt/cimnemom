-- The large new graphs of unsaved commits. Such a commit is only in the memory of one server, but the contents of its graphs are in this table.
-- A server changes "beat" regularly. If the number stays the same, the server stopped, and a different one deletes its contents.
CREATE TABLE server (
    id      uuid PRIMARY KEY,
    beat    bigint NOT NULL DEFAULT 0,
    started timestamptz NOT NULL DEFAULT now()
);
-- "write" is the identifier of the transaction that wrote the contents of one unsaved commit.
-- "size" is the number of the bytes of the content.
CREATE TABLE unsaved_content (
    server  uuid NOT NULL REFERENCES server,
    dataset bigint NOT NULL REFERENCES dataset,
    write   uuid NOT NULL,
    content bigint NOT NULL REFERENCES content,
    size    bigint NOT NULL,
    PRIMARY KEY (write, content)
);
CREATE INDEX unsaved_content_server ON unsaved_content (server);
CREATE INDEX unsaved_content_content ON unsaved_content (content);
CREATE INDEX unsaved_content_dataset ON unsaved_content (dataset);

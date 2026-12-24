-- The events are the only source of the truth. Nobody changes or deletes a row in "event" and "delta".
CREATE TABLE dataset (
    id      bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name    text NOT NULL,
    created timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX dataset_name ON dataset (lower(name));

-- The number of an event is unique in its dataset. Thus two servers cannot both write the next event.
CREATE TABLE event (
    dataset bigint NOT NULL REFERENCES dataset,
    number  bigint NOT NULL,
    time    timestamptz NOT NULL,
    content jsonb NOT NULL,
    PRIMARY KEY (dataset, number)
);

-- The changes of a commit in one graph: triples in Jelly, compressed with Zstandard. The default graph has an empty name.
CREATE TABLE delta (
    dataset   bigint NOT NULL REFERENCES dataset,
    commit    uuid NOT NULL,
    graph     text NOT NULL,
    additions bytea STORAGE EXTERNAL NOT NULL,
    deletions bytea STORAGE EXTERNAL NOT NULL,
    PRIMARY KEY (dataset, commit, graph)
);

-- A snapshot makes the start quicker. The server can calculate it again from the events.
CREATE TABLE content (
    id   bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    data bytea STORAGE EXTERNAL NOT NULL
);
CREATE TABLE snapshot (
    dataset bigint NOT NULL REFERENCES dataset,
    commit  uuid NOT NULL,
    graph   text NOT NULL,
    content bigint NOT NULL REFERENCES content,
    PRIMARY KEY (dataset, commit, graph)
);
